// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.nightscout.site

import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.integrations.nightscout.NsDocs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/** Android ends the app here: nothing after it is stored or sent. */
internal class AppEnds : Error()

/** Ends the app after [left] more things stored on the phone or changed on a site (null = never). */
internal class AppEnd {
    var left: Int? = null

    fun step() {
        val l = left ?: return
        if (l == 0) throw AppEnds()
        left = l - 1
    }
}

/**
 * A Nightscout site in memory (API v1, 15.x): a document's `_id` starts with the second it was made and stays when one with its
 * `identifier` replaces it, a question without a date gets four days, the newest come first.
 */
internal class FakeSite {
    var clock: () -> Instant = { Instant.EPOCH }
    var end = AppEnd()
    var treatments = listOf<JsonObject>()
    var entries = listOf<JsonObject>()

    /** The questions by identifier get a proxy's page, not the site's answer. */
    var errorPage = false

    /** What it is told is done, and its answer never arrives. */
    var losesAnswers = false

    /** The token can only read: nothing it is told is done. */
    var readOnly = false

    /** How often the phone changed something on it. */
    var changes = 0

    /** Called once, while the phone changes something on it. */
    var onChange: (() -> Unit)? = null

    /** Called once, while the phone reads the day's treatments. */
    var onRead: (() -> Unit)? = null

    /** Called once, while the phone asks for an entry by its identifier; and how often it did. */
    var onAsked: (() -> Unit)? = null
    var asked = 0

    fun objectId(at: Instant = clock()): String = "%08x%016x".format(at.epochSecond, made.incrementAndGet())

    fun answer(r: Request): Response {
        val path = r.url.encodedPath.substringAfter("/api/")
        return when {
            path.startsWith("v2/authorization/request/") -> {
                reply(r, """{"token":"jwt-1","exp":${clock().epochSecond + 3600}}""")
            }

            path == "v1/entries/sgv.json" -> {
                val from = r.url.queryParameter("find[date][\$gte]")?.toLong() ?: 0
                reply(r, JsonArray(entries.filter { it.number("date")!! >= from }.take(r.url.queryParameter("count")!!.toInt())))
            }

            path == "v1/treatments.json" -> {
                reply(r, asked(r))
            }

            r.method == "POST" && path == "v1/treatments" -> {
                val body = Buffer().also { r.body!!.writeTo(it) }.readUtf8()
                change(r) { (Json.parseToJsonElement(body) as JsonArray).forEach { put(it.jsonObject) } }
            }

            r.method == "DELETE" && path.startsWith("v1/treatments/") -> {
                change(r) { treatments = treatments.filter { it.text("_id") != path.substringAfterLast('/') } }
            }

            path == "v1/devicestatus.json" -> {
                reply(r, "[]")
            }

            else -> {
                reply(r, "", code = 404)
            }
        }
    }

    private fun asked(r: Request): String {
        fun q(k: String) = r.url.queryParameter(k)
        val identifier = q("find[identifier]")
        if (identifier != null && errorPage) return "<html>Bad gateway</html>"
        val event = q("find[eventType]")
        val from = q("find[created_at][\$gte]") ?: NsDocs.isoUtc(clock() - Duration.ofDays(4))
        val found =
            treatments
                .filter { d ->
                    d.text("created_at")!! >= from && (identifier == null || d.text("identifier") == identifier) &&
                        (event == null || d.text("eventType") == event)
                }.sortedByDescending { it.text("created_at") }
                .take(q("count")!!.toInt())
        val answer = JsonArray(found).toString()
        if (identifier == null && event == null) onRead?.also { onRead = null }?.invoke()
        if (identifier != null) {
            asked++
            onAsked?.also { onAsked = null }?.invoke()
        }
        return answer
    }

    private fun change(
        r: Request,
        what: () -> Unit,
    ): Response {
        if (readOnly) return reply(r, "", code = 401)
        end.step()
        changes++
        what()
        onChange?.also { onChange = null }?.invoke()
        if (losesAnswers) throw IOException("no answer")
        return reply(r, "[]")
    }

    private fun put(doc: JsonObject) {
        val had = treatments.firstOrNull { it.text("identifier") == doc.text("identifier") }
        val id = had?.text("_id") ?: objectId()
        treatments = treatments.filter { it !== had } + JsonObject(doc + ("_id" to JsonPrimitive(id)))
    }

    private fun reply(
        r: Request,
        body: Any,
        code: Int = 200,
    ) = Response
        .Builder()
        .request(r)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("")
        .body(body.toString().toResponseBody())
        .build()

    // MARK: what others do on it, and what it has

    /** Someone corrects the entry in the site's own editor, by the phone's [id] or the document's own: the document stays. */
    fun correct(
        id: String,
        vararg fields: Pair<String, Any>,
    ) {
        treatments = treatments.map { d -> if (d.isOf(id)) JsonObject(d + fields.map { (k, v) -> k to json(v) }) else d }
    }

    /** Someone deletes the entry on the site, by the phone's [id] or the document's own: nothing of it is left there. */
    fun delete(id: String) {
        treatments = treatments.filterNot { it.isOf(id) }
    }

    /** Another app's insulin on the site, given at [at], which gets there at [arrived]; its document's id. */
    fun add(
        units: Double,
        at: Instant,
        arrived: Instant = at,
    ): String {
        val id = objectId(arrived)
        treatments +=
            JsonObject(
                mapOf("_id" to id, "eventType" to "Correction Bolus", "enteredBy" to "AndroidAPS", "created_at" to NsDocs.isoUtc(at))
                    .mapValues { json(it.value) } + ("insulin" to JsonPrimitive(units)),
            )
        return id
    }

    /** Its database becomes a copy of [site]'s as it is now: every document with its own id. */
    fun copy(site: FakeSite) {
        entries = site.entries
        treatments = site.treatments
    }

    /** The insulin of each document the phone's entry [id] has on the site. */
    fun units(id: String): List<Double> = treatments.filter { it.text("identifier") == id }.mapNotNull { it.number("insulin") }

    /** The insulin of every document, the smallest first. */
    fun units(): List<Double> = treatments.mapNotNull { it.number("insulin") }.sorted()

    /** When each document of the phone's entry [id] says it was. */
    fun times(id: String): List<String?> = treatments.filter { it.text("identifier") == id }.map { it.text("created_at") }

    private fun JsonObject.isOf(id: String) = text("identifier") == id || text("_id") == id

    companion object {
        private val made = AtomicLong()

        fun json(v: Any): JsonElement =
            when (v) {
                is Number -> JsonPrimitive(v)
                is Boolean -> JsonPrimitive(v)
                else -> JsonPrimitive(v.toString())
            }

        fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull

        fun JsonObject.number(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull
    }
}

/**
 * This phone, its person's Nightscout site ([old], at [FIRST]), and what answers at the site's [NEXT] address: the same site, or
 * another one. Time goes on as a test says, and each step goes on until the phone has nothing left to do. What is stored
 * outlives the app: [reopened] starts it again over the same two stores.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class NightscoutWorld(
    private val scope: TestScope,
    val old: FakeSite = FakeSite(),
    val new: FakeSite = old,
    val third: FakeSite = new,
    /** The name of the phone's *Nightscout upload* on its site, null = never set up. */
    private val uploadName: String? = null,
) {
    val clock = FakeClock(Instant.parse("2026-11-18T12:00:00Z"))
    val now: Instant get() = clock.now()

    /** How far the phone's clock is ahead of the true time, which every site goes by; negative = behind it. */
    var ahead: Duration = Duration.ZERO
        set(by) {
            clock.advance(by - field)
            field = by
        }

    /** The true time. */
    val real: Instant get() = now - ahead

    /** The addresses that don't answer now. */
    val silent = HashSet<String>()

    val end = AppEnd()

    // MARK: what the phone stores

    /** The log, as Room keeps it. */
    val log = InMemoryTreatmentsRepository()

    /** false = a change of whose glucose isn't finished: [log] is the person's before still. */
    var settled = true

    private val written =
        object : TreatmentsRepository by log {
            override suspend fun upsertIfNewer(record: TreatmentRecord): Boolean {
                end.step()
                return log.upsertIfNewer(record)
            }
        }

    /** Called once, as the state file is written with a change. */
    var onSave: (suspend () -> Unit)? = null

    /** The state file, read back as it was written. */
    private val file = MutableStateFlow(NsSourceState())
    val state: NsSourceState get() = file.value

    private val store =
        object : StateStore<NsSourceState> {
            override val data: Flow<NsSourceState> = file

            override suspend fun update(transform: (NsSourceState) -> NsSourceState) {
                val next = transform(file.value)
                if (next == file.value) return
                end.step()
                file.value = json.decodeFromString(json.encodeToString(NsSourceState.serializer(), next))
                onSave?.also { onSave = null }?.invoke()
            }
        }

    private val config =
        object : NsSourceConfig {
            val flow = MutableStateFlow(NsSourceSettings())
            override val data: Flow<NsSourceSettings> = flow

            override suspend fun set(settings: NsSourceSettings) {
                flow.value = settings
            }
        }

    // MARK: the app

    private val io: CoroutineDispatcher = StandardTestDispatcher(scope.testScheduler)
    private val http =
        OkHttpClient
            .Builder()
            .addInterceptor { chain ->
                val r = chain.request()
                val root = "https://${r.url.host}"
                if (root in silent) throw IOException("silent")
                site(root).answer(r)
            }.build()
    private val account = NightscoutAccount(InMemorySecureStore(), http, clock, io)
    private var app: Job? = null
    private lateinit var source: NightscoutSource

    /** The app was ended ([AppEnd]). */
    var ended = false
        private set

    fun site(root: String) =
        when (root) {
            FIRST -> old
            NEXT -> new
            else -> third
        }

    init {
        for (s in listOf(old, new, third)) {
            s.clock = { real }
            s.end = end
        }
    }

    private fun open() {
        ended = false
        end.left = null
        source =
            NightscoutSource(
                config,
                account,
                store,
                written,
                { uploadName },
                NetworkState.Always,
                http,
                clock,
                io,
                log = { SentLog.line(it) },
                settled = { settled },
            )
        app =
            scope.backgroundScope.launch(io) {
                try {
                    source.readings.collect {}
                } catch (e: AppEnds) {
                    ended = true
                }
            }
    }

    fun close() {
        app?.cancel()
        scope.runCurrent()
    }

    suspend fun connect() {
        measure(old)
        assertTrue(account.connect(FIRST, TOKEN).second is NsConnectResult.Connected)
        config.set(NsSourceSettings(url = FIRST))
        open()
        scope.runCurrent()
    }

    /** The history is deleted while the site answers: another person's glucose from now on ([url] empty = no site yet). */
    suspend fun leavePerson(url: String) {
        config.set(NsSourceSettings(url = url))
        source.leavePerson()
        log.deleteAll()
    }

    /** The source is taken away, and nothing else is changed. */
    suspend fun disconnect() = config.set(NsSourceSettings())

    /** The token may write from now on, and the person says so. */
    suspend fun writesAgain(site: FakeSite) {
        site.readOnly = false
        source.retryWrites()
        scope.runCurrent()
    }

    /** The app closed, or ended, and started again. */
    fun reopened() {
        close()
        open()
        scope.runCurrent()
    }

    /** The same, and until now it was a version that remembered neither a site's documents nor who deleted what (0.26.1). */
    fun updated() {
        close()
        val was = json.encodeToJsonElement(NsSourceState.serializer(), state).jsonObject
        val newer = setOf("unsettled", "documents", "deletions", "past")
        file.value = json.decodeFromJsonElement(NsSourceState.serializer(), JsonObject(was - newer))
        open()
        scope.runCurrent()
    }

    // MARK: time

    /** [seconds] later [sites] have a new reading, and the phone asks the site it reads. */
    fun later(
        seconds: Long = 300,
        vararg sites: FakeSite = arrayOf(site(config.flow.value.url)),
    ) {
        clock.advance(Duration.ofSeconds(seconds))
        sites.forEach(::measure)
        source.kick()
        scope.runCurrent()
    }

    /** The site gets a reading of now, a document of its own. */
    fun measure(site: FakeSite) {
        site.entries =
            listOf(
                JsonObject(
                    mapOf("_id" to site.objectId(), "type" to "sgv", "sgv" to 120, "date" to real.toEpochMilli(), "device" to "xDrip")
                        .mapValues { FakeSite.json(it.value) },
                ),
            ) + site.entries
    }

    // MARK: what the person does

    /** Logs [entry] on this phone, or a newer version of it; it goes up at once ([sync]). */
    suspend fun log(
        entry: Treatment,
        sync: Boolean = true,
    ): Treatment {
        assertTrue("not stored", log.upsertIfNewer(log.get(entry.id)?.copy(treatment = entry) ?: TreatmentRecord(entry)))
        if (sync) {
            source.kick()
            scope.runCurrent()
        }
        return entry
    }

    fun treatment(
        units: Double,
        at: Instant = now,
        kind: TreatmentKind = TreatmentKind.RapidInsulin,
    ) = Treatment(UUID.randomUUID().toString(), kind, units, at, modifiedAt = now, origin = TreatmentOrigin.Phone)

    /** Logs [units] of rapid insulin on this phone, a minute later. */
    suspend fun dose(units: Double): Treatment {
        clock.advance(Duration.ofSeconds(60))
        return log(treatment(units))
    }

    /** Changes [entry] on this phone, now; a deletion too. As `TreatmentLog.rewrite` does. */
    suspend fun change(
        entry: Treatment,
        change: (Treatment) -> Treatment,
    ): Treatment = log(changed(entry, change))

    suspend fun changed(
        entry: Treatment,
        change: (Treatment) -> Treatment,
    ): Treatment {
        val had = log.get(entry.id)!!.treatment
        return change(had).copy(modifiedAt = maxOf(now, had.modifiedAt.plusMillis(1)))
    }

    suspend fun delete(entry: Treatment) = change(entry) { it.copy(deleted = true) }

    /** Types another address and answers *Same person* (`AppSiteSource.connect`). */
    suspend fun move(
        to: String = NEXT,
        from: String = FIRST,
    ) {
        val quiet = silent.remove(to)
        assertTrue(account.connect(to, TOKEN, savedRoot = from).second is NsConnectResult.Connected)
        if (quiet) silent += to
        source.moves(from, to, pump = true)
        config.set(NsSourceSettings(url = to))
        account.settled()
        scope.runCurrent()
    }

    /** A minute later, as many entries for in three hours as are always remembered: the ones before are no longer among the last. */
    fun manyMore() {
        clock.advance(Duration.ofSeconds(60))
        log.addImported(List(NEWEST_ENTRIES) { TreatmentRecord(treatment(0.01, at = now + Duration.ofHours(3))) })
    }

    /** The phone's *Nightscout upload*, called [name] there, sends everything the phone has to [site] ([NsDocs.treatment]). */
    fun upload(
        site: FakeSite,
        name: String,
    ) {
        site.treatments += here().map { JsonObject(NsDocs.treatment(it, name, clock.zone) + ("_id" to FakeSite.json(site.objectId()))) }
    }

    // MARK: what they see

    /** Everything this phone shows. */
    fun here(): List<Treatment> = log.all.map { it.treatment }.filter { !it.deleted }

    /** The entry [id] as this phone shows it (null = it doesn't). */
    fun here(id: String): Treatment? = here().firstOrNull { it.id == id }

    /** The units (or grams) of every entry this phone shows, the smallest first. */
    fun amounts(): List<Double> = here().map { it.amount }.sorted()

    /** The same live entries on this phone and on [site], each once. */
    fun assertBoth(
        site: FakeSite,
        vararg units: Double,
        why: String = "",
    ) {
        assertEquals("on the phone $why", units.toList(), amounts())
        assertEquals("on the site $why", units.toList(), site.units())
    }

    companion object {
        const val FIRST = "https://first.test"
        const val NEXT = "https://next.test"
        const val THIRD = "https://third.test"
        private const val TOKEN = "reader-0123456789abcdef"
        private val json = Json { ignoreUnknownKeys = true }
    }
}

/**
 * [test] over a phone that has read its site once. [new]: what the next address has (null = the same site). [uploadName]: a *Nightscout
 * upload* was set up before.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun world(
    new: FakeSite? = null,
    uploadName: String? = null,
    test: suspend NightscoutWorld.() -> Unit,
) = runTest {
    val old = FakeSite()
    val world = NightscoutWorld(this, old, new ?: old, uploadName = uploadName)
    world.connect()
    world.test()
    assertTrue("the app ended in a test that didn't ask for it", !world.ended)
    world.close()
}

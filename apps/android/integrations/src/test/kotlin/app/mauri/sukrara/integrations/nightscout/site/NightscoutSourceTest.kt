// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.nightscout.site

import app.mauri.sukrara.core.data.history.FillStatus
import app.mauri.sukrara.core.model.LifeSettings
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.AutoDose
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.integrations.nightscout.NsDocs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.net.URLDecoder
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The Nightscout source against a fake site (MockWebServer on loopback): no real Nightscout is ever contacted. */
class NightscoutSourceTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val server = MockWebServer()
    private val now = Instant.parse("2026-11-18T12:00:00Z")
    private val clock = FakeClock(now, ZoneOffset.UTC)
    private val secure = InMemorySecureStore()
    private val treatments = InMemoryTreatmentsRepository()
    private val state = InMemoryStateStore(NsSourceState())
    private val requests = CopyOnWriteArrayList<RecordedRequest>()
    private var entries = "[]"
    private var siteTreatments = "[]"
    private var deviceStatus = "[]"
    private var refuseExchange = false
    private var refuseWrites = false

    /** The site answers every 5 minutes of the asked range (`$gte` to `$lt` or now), newest first, `count` at most. */
    private var ranged = false

    /** A read-back's pages (an upper `$lt`) answer 500. */
    private var failPulls = false

    /** Called on each read-back page. */
    private var onPull: () -> Unit = {}

    /** Called before each entries answer is sent. */
    private var onEntries: () -> Unit = {}

    /** The site's first reading: a read-back of everything ends there. */
    private val firstOnSite = now - Duration.ofDays(120)

    private fun rangedEntries(path: String): String {
        fun param(k: String) = path.substringAfter("$k=", "").substringBefore('&').toLongOrNull()
        val count = param("count") ?: 10
        val gte = maxOf(param("find[date][\$gte]") ?: 0, firstOnSite.toEpochMilli())
        val lt = param("find[date][\$lt]") ?: (now.toEpochMilli() + 1)
        val step = 300_000L
        var t = (lt - 1) / step * step
        val out = ArrayList<String>()
        while (t >= gte && out.size < count) {
            out += entry(Instant.ofEpochMilli(t), 120)
            t -= step
        }
        return out.joinToString(",", "[", "]")
    }

    /** Pull requests: entries asked with an upper bound (a read-back), as (from, until) epoch ms. */
    private fun pulls(): List<Pair<Long, Long>> =
        requests.mapNotNull { r ->
            val p = URLDecoder.decode(r.path.orEmpty(), "UTF-8")
            if (!p.startsWith("/api/v1/entries/sgv.json") || !p.contains("[\$lt]")) return@mapNotNull null
            p.substringAfter("[\$gte]=").substringBefore('&').toLong() to p.substringAfter("[\$lt]=").substringBefore('&').toLong()
        }

    /**
     * Waits until the treatments of the first read are stored and sent: the pump is asked for after them. What the source remembers
     * of them is stored before they are.
     */
    private suspend fun aRoundIsOver() =
        withTimeout(10_000) {
            while (requests.none { it.path.orEmpty().startsWith("/api/v1/devicestatus.json") }) kotlinx.coroutines.delay(20)
        }

    private val http = OkHttpClient()
    private lateinit var root: String

    private val config =
        object : NsSourceConfig {
            val flow = MutableStateFlow(NsSourceSettings())
            override val data: Flow<NsSourceSettings> = flow

            override suspend fun set(settings: NsSourceSettings) {
                flow.value = settings
            }
        }

    @Before
    fun setUp() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests += request
                    val path = request.path.orEmpty()
                    return when {
                        path.startsWith("/api/v2/authorization/request/") -> {
                            if (refuseExchange) {
                                MockResponse().setResponseCode(401)
                            } else {
                                MockResponse().setBody("""{"token":"jwt-1","exp":${now.epochSecond + 3600}}""")
                            }
                        }

                        path.startsWith("/api/v1/entries/sgv.json") -> {
                            val p = URLDecoder.decode(path, "UTF-8")
                            val late = entries
                            onEntries()
                            when {
                                p.contains("[\$lt]") && failPulls -> MockResponse().setResponseCode(500)
                                ranged -> MockResponse().setBody(rangedEntries(p))
                                else -> MockResponse().setBody(late)
                            }.also { if (p.contains("[\$lt]")) onPull() }
                        }

                        path.startsWith("/api/v1/devicestatus.json") -> {
                            MockResponse().setBody(deviceStatus)
                        }

                        path.startsWith("/api/v1/treatments.json") -> {
                            MockResponse().setBody(if (path.contains("identifier")) "[]" else siteTreatments)
                        }

                        request.method == "POST" && path.startsWith("/api/v1/treatments") -> {
                            if (refuseWrites) MockResponse().setResponseCode(403) else MockResponse().setBody("[]")
                        }

                        else -> {
                            MockResponse().setResponseCode(404)
                        }
                    }
                }
            }
        server.start()
        root = server.url("/").toString().trimEnd('/')
    }

    @After
    fun tearDown() = server.shutdown()

    private fun account() = NightscoutAccount(secure, http, clock, Dispatchers.IO)

    /** The person's side of the sensor's life (the app's source file): whose glucose, the wear length, the manual start. */
    private val life = MutableStateFlow(LifeSettings(Person.Yours))

    private fun source(
        account: NightscoutAccount = account(),
        own: Boolean = false,
        treatments: TreatmentsRepository = this.treatments,
        movePump: suspend (String, String) -> Boolean = { _, _ -> true },
    ) = NightscoutSource(
        config,
        account,
        state,
        treatments,
        { "Sukrara-aaaaaa" },
        NetworkState.Always,
        http,
        clock,
        Dispatchers.IO,
        life,
        own = flowOf(own),
        pagePause = Duration.ZERO,
        slots = { from, to ->
            stored
                .filter { it.t >= from && it.t < to }
                .groupBy { it.t.epochSecond / 3600 }
                .mapValues { (_, rs) -> rs.map { it.t.epochSecond / 300 }.distinct().size }
        },
        log = { SentLog.line(it) },
        movePump = movePump,
    )

    /** What the phone holds (the hub's store, as far as the fill measures it). */
    private val stored = CopyOnWriteArrayList<Reading>()

    /** Every 5 minutes of [from, to) except [gap], held already. */
    private fun hold(
        from: Instant,
        to: Instant,
        gap: ClosedRange<Instant>? = null,
    ) {
        stored +=
            generateSequence(from) { it + Duration.ofMinutes(5) }
                .takeWhile { it < to }
                .filter { gap == null || it !in gap }
                .map { Reading(it, 110, null, SourceId.Nightscout) }
    }

    private fun entry(
        at: Instant,
        mgdl: Int,
        device: String = "xDrip-DexcomG7",
    ) = """{"type":"sgv","sgv":$mgdl,"date":${at.toEpochMilli()},"device":"$device"}"""

    private suspend fun connect(credential: String = "reader-0123456789abcdef"): NightscoutAccount {
        val a = account()
        val (site, r) = a.connect(root, credential)
        assertTrue("$r", r is NsConnectResult.Connected)
        config.set(NsSourceSettings(url = site!!.root))
        return a
    }

    @Test
    fun `connect saves the token only when the site answers, a refused one is never saved`() =
        runBlocking {
            refuseExchange = true
            val a = account()
            // a token that's refused, then tried as an API secret: the fake refuses the exchange but serves entries to
            // any api-secret, so the secret answers
            val (_, r) = a.connect(root, "reader-0123456789abcdef")
            assertTrue(r is NsConnectResult.Connected)
            assertTrue(requests.any { it.getHeader("api-secret") != null })
            refuseExchange = false
            assertEquals(NightscoutAccount.Saved.Readable, a.saved.value)
        }

    @Test
    fun `a pasted address with its token connects without typing it`() =
        runBlocking {
            val a = account()
            val (site, r) = a.connect("$root/?token=reader-0123456789abcdef", "")
            assertTrue(r is NsConnectResult.Connected)
            assertEquals(root, site!!.root)
            assertTrue(requests.any { it.path.orEmpty().startsWith("/api/v2/authorization/request/reader-0123456789abcdef") })
        }

    @Test
    fun `plain http to another device and a non-Nightscout answer are refused before saving`() =
        runBlocking {
            val a = account()
            assertEquals(NsConnectResult.NeedsHttps, a.connect("http://192.168.1.20:1337", "secret-1234567").second)
            entries = "<html>login</html>"
            assertEquals(NsConnectResult.NotNightscout, a.connect(root, "reader-0123456789abcdef").second)
            assertEquals(NightscoutAccount.Saved.None, a.saved.value)
        }

    @Test
    fun `the first call reads back 24 h and brings the site's readings, never this install's own`() =
        runBlocking {
            entries =
                "[${entry(
                    now.minusSeconds(60),
                    120,
                )},${entry(now.minusSeconds(120), 999, "Sukrara-aaaaaa")},${entry(now.minusSeconds(360), 118)}]"
            val s = source(connect())
            val batch = withTimeout(10_000) { s.readings.first() }
            assertEquals(listOf(118, 120), batch.map { it.mgdl })
            assertTrue(batch.all { it.source == SourceId.Nightscout })
            val read =
                requests.first { r ->
                    val p = URLDecoder.decode(r.path.orEmpty(), "UTF-8")
                    p.startsWith("/api/v1/entries/sgv.json") && p.contains("[\$gte]")
                }
            val from =
                URLDecoder
                    .decode(read.path, "UTF-8")
                    .substringAfter("[\$gte]=")
                    .substringBefore('&')
                    .toLong()
            assertEquals(now.minus(Duration.ofHours(24)).toEpochMilli(), from)
        }

    @Test
    fun `a Loop on the site is a pump source - its status, its automatic doses, one id per site`() =
        runBlocking {
            entries = "[${entry(now.minusSeconds(60), 120)}]"
            val at = NsDocs.isoUtc(now.minusSeconds(60))
            deviceStatus =
                """[{"device":"loop://iPhone","created_at":"$at","pump":{"clock":"$at","manufacturer":"Insulet","model":"Dash"},""" +
                """"uploader":{"battery":74},"loop":{"iob":{"timestamp":"$at","iob":1.21}}}]"""
            siteTreatments =
                """[{"_id":"b1","eventType":"Correction Bolus","created_at":"${NsDocs.isoUtc(now.minusSeconds(600))}",""" +
                """"enteredBy":"loop://iPhone","insulin":0.3,"automatic":true}]"""
            val s = source(connect())
            val pump =
                withTimeout(10_000) {
                    coroutineScope {
                        val job = launch { s.readings.collect {} }
                        val p = s.pumps.first { it != null }!!
                        val u = p.updates.first()
                        job.cancel()
                        p to u
                    }
                }
            assertEquals(NsPump.sourceId(config.flow.value.url), pump.first.info.id)
            assertEquals(PumpAlgorithm.Phone, pump.first.info.algorithm)
            assertEquals(
                1.21,
                pump.second.status
                    ?.iob
                    ?.units ?: 0.0,
                1e-9,
            )
            assertEquals(
                50.0,
                pump.second.status
                    ?.insulin
                    ?.atLeast ?: 0.0,
                1e-9,
            )
            assertEquals(listOf(AutoDose(now.epochSecond - 600, 0.3, bolus = true)), pump.second.doses)
            // the Loop's automatic bolus never became a treatment
            assertTrue(treatments.changedSince(now.minus(Duration.ofDays(1))).none { it.treatment.amount == 0.3 })
        }

    @Test
    fun `the site's Sensor Start gives the sensor's life, warming up and then ended`() =
        runBlocking {
            // started 30 min ago, the newest reading is older: warming up (the reminders, the card, no data read it)
            entries = "[${entry(now.minusSeconds(2400), 120)}]"
            siteTreatments = """[{"_id":"s1","created_at":"2026-11-18T11:30:00.000Z","eventType":"Sensor Start"}]"""
            val s = source(connect())
            val job = launch(Dispatchers.IO) { s.readings.collect { } }
            val warming = withTimeout(10_000) { s.sensor.first { it is SensorState.WarmingUp } }
            assertEquals(Instant.parse("2026-11-18T12:30:00Z"), (warming as SensorState.WarmingUp).readyAt)
            assertEquals("s1", withTimeout(10_000) { s.sensorLife.first { it != null } }!!.id)
            job.cancel()
            // 16 days later the default wear is over: past its end, and never ended by the source's word, also before its
            // first call (#343: no reading yet is not "it ended"); the hub decides that
            clock.advance(Duration.ofDays(16))
            entries = "[${entry(clock.now().minusSeconds(60), 110)}]"
            val said = java.util.concurrent.CopyOnWriteArrayList<SensorState>()
            val heard = launch(Dispatchers.IO) { s.sensor.collect { said += it } }
            val again = launch(Dispatchers.IO) { s.readings.collect { } }
            val end = Instant.parse("2026-11-18T11:30:00Z").plus(Duration.ofDays(15))
            withTimeout(10_000) { s.sensor.first { it == SensorState.PastEnd(end, "s1") } }
            withTimeout(10_000) { s.status.first { it is SourceStatus.Live } }
            assertTrue("$said", SensorState.Ended !in said)
            heard.cancel()
            again.cancel()
        }

    @Test
    fun `no Sensor Start on the site, a manual start gives the life at once, its length the wear setting`() =
        runBlocking {
            entries = "[${entry(now.minusSeconds(60), 120)}]"
            val s = source(connect())
            val job = launch(Dispatchers.IO) { s.readings.collect { } }
            // nothing known: an active sensor whose end isn't known (never Sensor ended, no reminders)
            assertEquals(SensorState.Active(null), withTimeout(10_000) { s.sensor.first { it is SensorState.Active } })
            assertEquals(null, s.sensorLife.first())
            // set 3 days ago with 10 days (a Dexcom G7): it ends in 7 days
            val start = now.minus(Duration.ofDays(3))
            life.value = LifeSettings(Person.Yours, 10 * 1440, start.epochSecond)
            val active = withTimeout(10_000) { s.sensor.first { it is SensorState.Active && it.endsAt != null } } as SensorState.Active
            assertEquals(start.plus(Duration.ofDays(10)), active.endsAt)
            assertEquals(true, s.sensorLife.first()!!.manual)
            // a start whose length is over: past its end (no data stays quiet)
            life.value = LifeSettings(Person.Yours, 2 * 1440, start.epochSecond)
            withTimeout(10_000) { s.sensor.first { it is SensorState.PastEnd } }
            // a start ahead of now (the clock moved back): not used, nothing claims the sensor ended
            life.value = LifeSettings(Person.Yours, 10 * 1440, now.plusSeconds(600).epochSecond)
            assertEquals(SensorState.Active(null), withTimeout(10_000) { s.sensor.first { it == SensorState.Active(null) } })
            job.cancel()
        }

    @Test
    fun `the site's newer Sensor Start wins over a manual start, someone else's glucose never takes one`() =
        runBlocking {
            entries = "[${entry(now.minusSeconds(60), 120)}]"
            siteTreatments = """[{"_id":"s2","created_at":"2026-11-17T12:00:00.000Z","eventType":"Sensor Start"}]"""
            life.value = LifeSettings(Person.Yours, 0, now.minus(Duration.ofDays(3)).epochSecond)
            val s = source(connect())
            val job = launch(Dispatchers.IO) { s.readings.collect { } }
            // the site's Sensor Start (yesterday) is newer than the manual one (3 days ago): a new sensor from the source
            val site = withTimeout(10_000) { s.sensorLife.first { it?.id == "s2" } }!!
            assertEquals(false, site.manual)
            assertEquals(Instant.parse("2026-11-17T12:00:00Z").plus(Duration.ofDays(15)), site.end)
            // a manual start after the site's: yours wins (a sensor the site doesn't know yet)
            life.value = LifeSettings(Person.Yours, 0, now.minusSeconds(3600).epochSecond)
            assertEquals(true, withTimeout(10_000) { s.sensorLife.first { it?.manual == true } }!!.manual)
            // someone else's glucose: their reminders are theirs, a manual start is never used
            life.value = LifeSettings(Person.Theirs, 0, now.minusSeconds(3600).epochSecond)
            assertEquals("s2", withTimeout(10_000) { s.sensorLife.first { it?.manual == false } }!!.id)
            job.cancel()
        }

    @Test
    fun `a refused token shows as signed out`() =
        runBlocking {
            val a = connect()
            refuseExchange = true
            val s = source(a)
            val job = launch(Dispatchers.IO) { s.readings.collect { } }
            val status = withTimeout(10_000) { s.status.first { it is SourceStatus.Interrupted } }
            job.cancel()
            assertEquals(SourceProblem.SignedOut, (status as SourceStatus.Interrupted).problem)
        }

    @Test
    fun `treatments go both ways, the site's arrive read-only and this phone's go up by identifier`() =
        runBlocking {
            entries = "[${entry(now.minusSeconds(60), 120)}]"
            siteTreatments =
                """[{"_id":"a1","created_at":"2026-11-18T11:50:00.000Z","eventType":"Meal Bolus","insulin":4.5,"carbs":40,"enteredBy":"AndroidAPS"}]"""
            val own =
                Treatment(
                    "6f1c2b9a-0d3e-4c5f-8a7b-0123456789ab",
                    TreatmentKind.RapidInsulin,
                    2.0,
                    now.minusSeconds(300),
                    modifiedAt = now.minusSeconds(290),
                    origin = TreatmentOrigin.Phone,
                )
            treatments.upsertIfNewer(TreatmentRecord(own))
            val s = source(connect())
            val job = launch(Dispatchers.IO) { s.readings.collect { } }
            withTimeout(10_000) { state.data.first { it.ledger.pushed.isNotEmpty() } }
            job.cancel()
            val pulled =
                treatments.all
                    .filter { it.fromSite }
                    .map { it.treatment.kind to it.treatment.amount }
                    .toSet()
            assertEquals(setOf(TreatmentKind.RapidInsulin to 4.5, TreatmentKind.Carbs to 40.0), pulled)
            val post = requests.first { it.method == "POST" && it.path.orEmpty().startsWith("/api/v1/treatments") }
            assertTrue(post.body.readUtf8().contains(own.id))
            assertEquals(
                own.modifiedAt.toEpochMilli(),
                state.data
                    .first()
                    .ledger.pushed[own.id],
            )
        }

    @Test
    fun `what Import history brought already isn't pulled a second time, nor sent to the site (issue 315)`() =
        runBlocking {
            entries = "[${entry(now.minusSeconds(60), 120)}]"

            fun bolus(
                id: String,
                at: String,
            ) = """{"_id":"$id","created_at":"2026-11-18T$at.000Z","eventType":"Correction Bolus","insulin":2,"enteredBy":"AndroidAPS"}"""
            siteTreatments = "[${bolus("a1", "11:50:00")},${bolus("a2", "11:51:30")}]"
            val at = Instant.parse("2026-11-18T11:50:20Z")
            treatments.upsertIfNewer(
                TreatmentRecord(
                    Treatment("imp", TreatmentKind.RapidInsulin, 2.0, at, modifiedAt = at, origin = TreatmentOrigin.Phone),
                    importedFrom = ImportSource.Tidepool,
                ),
            )
            val s = source(connect())
            val job = launch(Dispatchers.IO) { s.readings.collect { } }
            aRoundIsOver()
            job.cancel()
            // the second of two equal doses is one Import history didn't have
            assertEquals(listOf(90L), treatments.all.filter { it.fromSite }.map { it.treatment.at.epochSecond - at.epochSecond + 20 })
            assertTrue(requests.none { it.method == "POST" && it.path.orEmpty().startsWith("/api/v1/treatments") })
        }

    @Test
    fun `a token that can only read keeps pulling and stops sending, said on the page`() =
        runBlocking {
            refuseWrites = true
            entries = "[${entry(now.minusSeconds(60), 120)}]"
            treatments.upsertIfNewer(
                TreatmentRecord(
                    Treatment(
                        "0b7d2f4e-9a61-4c3b-8e2d-5f6a7b8c9d0e",
                        TreatmentKind.Carbs,
                        10.0,
                        now.minusSeconds(200),
                        modifiedAt = now.minusSeconds(190),
                        origin = TreatmentOrigin.Phone,
                    ),
                ),
            )
            val s = source(connect())
            val job = launch(Dispatchers.IO) { s.readings.collect { } }
            withTimeout(10_000) { state.data.first { it.readOnly } }
            assertEquals(NsTreatments.ReadOnly, withTimeout(10_000) { s.view.first { it.treatments == NsTreatments.ReadOnly } }.treatments)
            job.cancel()
        }

    // MARK: the automatic fill (#299)

    @Test
    fun `your own new site brings back everything it has by itself once, then only missing days`() =
        runBlocking {
            ranged = true
            val s = source(connect(), own = true)
            val job = launch(Dispatchers.IO) { s.readings.collect { stored += it } }
            val f = withTimeout(20_000) { state.data.first { it.fill.whole } }.fill
            assertEquals(0L, f.wholeTo)
            // newest first, from where the live 24 hours start back to the site's first reading
            assertEquals((now - Duration.ofHours(24)).toEpochMilli(), pulls().first().second)
            assertTrue(pulls().size > 30)
            assertTrue(
                withTimeout(10_000) {
                    while (stored.none { it.t <= firstOnSite + Duration.ofHours(1) }) kotlinx.coroutines.delay(50)
                    true
                },
            )
            // only the last 90 days settle, never the years
            val today = LocalDate.of(2026, 11, 18).toEpochDay()
            assertTrue(f.settled.isNotEmpty() && f.settled.keys.all { it > today - 90 })
            // later reads ask for nothing: the whole history came back once
            val pages = pulls().size
            val asked = requests.size
            clock.instant = now + Duration.ofHours(1)
            s.kick()
            withTimeout(10_000) { while (requests.size == asked) kotlinx.coroutines.delay(50) }
            kotlinx.coroutines.delay(500)
            assertEquals(pages, pulls().size)
            job.cancel()
        }

    @Test
    fun `a read-back of everything cut short by the app ending goes on where it got to, not before 30 minutes`() =
        runBlocking {
            ranged = true
            val a = connect()
            val first = source(a, own = true)
            var pages = 0
            lateinit var job: kotlinx.coroutines.Job
            onPull = { if (++pages == 4) job.cancel() }
            job = launch(Dispatchers.IO) { first.readings.collect { stored += it } }
            job.join()
            onPull = {}
            val cut = state.data.first().fill
            assertTrue("${cut.wholeTo}", cut.wholeTo > 0 && !cut.whole && !cut.off && cut.failures == 0)
            // after the last page stored: the one it was cut at is the next
            assertEquals(pulls().last().second, cut.wholeTo * 1000)
            val before = pulls().size
            // the app starts again 10 minutes later: the glucose comes, the read-back waits
            clock.instant = now + Duration.ofMinutes(10)
            val again = source(a, own = true)
            val asked = requests.size
            val job2 = launch(Dispatchers.IO) { again.readings.collect { stored += it } }
            withTimeout(10_000) { while (requests.size == asked) kotlinx.coroutines.delay(50) }
            kotlinx.coroutines.delay(500)
            assertEquals(before, pulls().size)
            // 30 minutes after it started: it goes on from where it got to, and ends at the site's first reading
            clock.instant = now + Duration.ofMinutes(31)
            again.kick()
            withTimeout(20_000) { state.data.first { it.fill.whole } }
            assertEquals(cut.wholeTo * 1000, pulls()[before].second)
            job2.cancel()
        }

    @Test
    fun `your own site's missing days come back by themselves after the live read, only those days, never twice`() =
        runBlocking {
            ranged = true
            wholeDone()
            hold(now - Duration.ofDays(91), now, Instant.parse("2026-11-10T00:00:00Z")..Instant.parse("2026-11-12T23:59:00Z"))
            val s = source(connect(), own = true)
            val job = launch(Dispatchers.IO) { s.readings.collect { stored += it } }
            val f = withTimeout(10_000) { state.data.first { it.fill.settled.isNotEmpty() } }.fill
            // the live 24 hours first, then the gap's three days: one read-back, its days settled
            assertEquals(
                listOf(Instant.parse("2026-11-10T00:00:00Z").toEpochMilli() to Instant.parse("2026-11-13T00:00:00Z").toEpochMilli()),
                pulls(),
            )
            assertEquals(setOf(10, 11, 12).map { LocalDate.of(2026, 11, it).toEpochDay() }.toSet(), f.settled.keys)
            // handed on before the days settled, stored a moment later
            val middle = Instant.parse("2026-11-11T00:00:00Z")..Instant.parse("2026-11-11T23:59:59Z")
            withTimeout(10_000) { while (stored.none { it.t in middle }) kotlinx.coroutines.delay(20) }
            // later reads: nothing is missing any more
            val asked = requests.size
            clock.instant = now + Duration.ofHours(1)
            s.kick()
            withTimeout(10_000) { while (requests.size == asked) kotlinx.coroutines.delay(50) }
            kotlinx.coroutines.delay(500)
            assertEquals(1, pulls().size)
            job.cancel()
        }

    @Test
    fun `someone else's site never fills by itself`() =
        runBlocking {
            ranged = true
            val s = source(connect(), own = false)
            val job = launch(Dispatchers.IO) { s.readings.collect { stored += it } }
            withTimeout(10_000) { s.view.first { it.health == OnlineHealth.Live } }
            kotlinx.coroutines.delay(500)
            assertTrue(pulls().isEmpty())
            assertEquals(FillStatus.None, s.view.first().fill)
            job.cancel()
        }

    /** The site's whole history came back once already: only missing days by themselves. */
    private suspend fun wholeDone() {
        state.update { it.copy(fill = it.fill.copy(account = NightscoutSite.parse(root).root, whole = true)) }
    }

    @Test
    fun `a stop sticks until the person brings the history back by hand`() =
        runBlocking {
            ranged = true
            val s = source(connect(), own = true)
            onPull = { s.stopPull() }
            val job = launch(Dispatchers.IO) { s.readings.collect { stored += it } }
            withTimeout(10_000) { state.data.first { it.fill.off } }
            assertEquals(1, pulls().size)
            assertEquals(FillStatus.Stopped, withTimeout(10_000) { s.view.first { it.fill == FillStatus.Stopped } }.fill)
            // a day later, reads go on and nothing comes back by itself
            onPull = {}
            clock.instant = now + Duration.ofDays(1)
            val asked = requests.size
            s.kick()
            withTimeout(10_000) { while (requests.size == asked) kotlinx.coroutines.delay(50) }
            kotlinx.coroutines.delay(500)
            assertEquals(1, pulls().size)
            // *Bring back your history*: it goes on where the stop left it, to everything the site has; the fill is on again
            val stoppedAt =
                state.data
                    .first()
                    .fill.wholeTo
            assertTrue(stoppedAt > 0)
            s.pullHistory()
            val after = withTimeout(10_000) { state.data.first { !it.fill.off && it.fill.whole && it.fill.settled.isNotEmpty() } }
            assertEquals(0, after.fill.failures)
            assertEquals(0L, after.fill.wholeTo)
            assertTrue(pulls().size > 1)
            assertEquals(stoppedAt * 1000, pulls()[1].second)
            // #302: back to the site's first reading, past the 90 days; only those 90 days settle
            assertTrue(pulls().minOf { it.first } <= firstOnSite.toEpochMilli())
            assertTrue(
                withTimeout(10_000) {
                    while (stored.none { it.t <= firstOnSite + Duration.ofDays(1) }) kotlinx.coroutines.delay(50)
                    true
                },
            )
            val today =
                clock
                    .now()
                    .atZone(clock.zone)
                    .toLocalDate()
                    .toEpochDay()
            assertTrue(
                after.fill.settled.keys
                    .all { it > today - 90 },
            )
            job.cancel()
        }

    @Test
    fun `a failed read-back backs off and leaves the glucose alone`() =
        runBlocking {
            ranged = true
            failPulls = true
            val s = source(connect(), own = true)
            val job = launch(Dispatchers.IO) { s.readings.collect { stored += it } }
            withTimeout(10_000) { state.data.first { it.fill.failures == 1 } }
            assertEquals(OnlineHealth.Live, withTimeout(10_000) { s.view.first { it.health == OnlineHealth.Live } }.health)
            // kept just before the page's end is seen
            withTimeout(10_000) { s.view.first { it.fill == FillStatus.Retrying } }
            // within the hour: not again
            val asked = requests.size
            clock.instant = now + Duration.ofMinutes(40)
            s.kick()
            withTimeout(10_000) { while (requests.size == asked) kotlinx.coroutines.delay(50) }
            kotlinx.coroutines.delay(500)
            assertEquals(1, pulls().size)
            job.cancel()
        }

    /** Over a real connection: the site never ends its first page, and a kick, like the alarm, asks for the glucose at once. */
    @Test
    fun `a page on its way is left at once for a live read, and the read-back goes on without it`() =
        runBlocking {
            ranged = true
            val ends = CountDownLatch(1)
            onPull = {
                onPull = {}
                ends.await(60, TimeUnit.SECONDS)
            }
            val s = source(connect(), own = true)
            val job = launch(Dispatchers.IO) { s.readings.collect { stored += it } }
            withTimeout(10_000) { while (pulls().isEmpty()) kotlinx.coroutines.delay(20) }

            fun live() = requests.count { it.path.orEmpty().startsWith("/api/v1/entries") } - pulls().size
            val before = live()
            s.kick()
            withTimeout(5_000) { while (live() == before) kotlinx.coroutines.delay(20) }
            val f = withTimeout(20_000) { state.data.first { it.fill.whole } }.fill
            assertEquals(0, f.failures)
            assertEquals("the page left is the next one asked", pulls()[0], pulls()[1])
            // its call has ended too, long before any time-out
            withTimeout(5_000) { while (http.dispatcher.runningCallsCount() > 0) kotlinx.coroutines.delay(20) }
            ends.countDown()
            job.cancel()
        }

    /** The site changes while the earlier one answers: what it sends late never reaches the new one's history. */
    @Test
    fun `a site still answering never comes into the next one's history`() =
        runBlocking {
            val a = connect()
            entries = "[${entry(now.minusSeconds(60), 120)}]"
            onEntries = {
                // another person's site, saved while this call is under way
                val other = if ("localhost" in root) root.replace("localhost", "127.0.0.1") else root.replace("127.0.0.1", "localhost")
                check(other != root)
                config.flow.value = NsSourceSettings(url = other)
                onEntries = {}
                entries = "[]"
            }
            val got = CopyOnWriteArrayList<Reading>()
            val job = launch(Dispatchers.IO) { source(a).readings.collect { got += it } }
            kotlinx.coroutines.delay(1_500)
            job.cancel()
            assertEquals(emptyList<Reading>(), got)
        }

    /** The person's site moved without its earlier entries: they aren't deleted there, so they stay on this phone. */
    @Test
    fun `a site that moved deletes nothing here, and gets this phone's own entries again`() =
        runBlocking {
            // connected at each address: a token is only ever sent to the site it was saved for (#323)
            val a = account()
            val token = "reader-0123456789abcdef"
            assertTrue(a.connect(otherRoot(), token).second is NsConnectResult.Connected)
            config.flow.value = NsSourceSettings(url = otherRoot())
            siteTreatments =
                """[{"_id":"c1","eventType":"Carb Correction","carbs":15,"created_at":"${now.minusSeconds(600)}"}]"""
            val before = launch(Dispatchers.IO) { source(a).readings.collect { } }
            aRoundIsOver()
            before.cancel()
            val pulled =
                state.data
                    .first()
                    .ledger.pulled
                    .single()
            siteTreatments = "[]"
            val s = source(a)
            assertTrue(a.connect(root, token, savedRoot = otherRoot()).second is NsConnectResult.Connected)
            s.moves(otherRoot(), root, pump = true)
            config.flow.value = NsSourceSettings(url = root)
            a.settled()
            val job = launch(Dispatchers.IO) { s.readings.collect { } }
            withTimeout(10_000) { state.data.first { it.site == root && !it.moved } }
            kotlinx.coroutines.delay(300)
            s.kick()
            kotlinx.coroutines.delay(700)
            job.cancel()
            assertEquals(setOf(pulled), state.data.first().kept)
            assertFalse(treatments.get(pulled)!!.treatment.deleted)
        }

    /** #324: the phone has no room when the site moves: the pump's rows follow at a later read, from every address before. */
    @Test
    fun `a moved site's pump rows follow once the phone can store it`() =
        runBlocking {
            val a = connect()
            val asked = CopyOnWriteArrayList<String>()
            var full = true
            val s =
                source(a, movePump = { from, to ->
                    asked += "$from>$to"
                    if (full && asked.size > 1) throw java.io.IOException("disk full")
                    !full
                })
            s.moves("https://first.example", otherRoot(), pump = true)
            s.moves(otherRoot(), root, pump = true)
            val job = launch(Dispatchers.IO) { s.readings.collect { } }
            withTimeout(10_000) { while (asked.isEmpty()) kotlinx.coroutines.delay(20) }
            s.kick()
            withTimeout(10_000) { while (asked.size < 2) kotlinx.coroutines.delay(20) }
            assertEquals(
                "kept until it is done",
                listOf("https://first.example", otherRoot()),
                state.data
                    .first()
                    .move
                    ?.from,
            )
            full = false
            asked.clear()
            s.kick()
            withTimeout(10_000) { state.data.first { it.move == null } }
            job.cancel()
            val here = NsPump.sourceId(root)
            assertEquals(listOf("https://first.example", otherRoot()).map { "${NsPump.sourceId(it)}>$here" }, asked.toList())
        }

    /** #323: a full phone's log refuses entries. Glucose and pump go on as if it didn't. */
    @Test
    fun `treatments the phone can't store never slow the site down, and come once it can`() =
        runBlocking {
            entries = "[${entry(now.minusSeconds(60), 120)}]"
            val at = NsDocs.isoUtc(now.minusSeconds(60))
            deviceStatus =
                """[{"device":"loop://iPhone","created_at":"$at","pump":{"clock":"$at","manufacturer":"Insulet","model":"Dash"},""" +
                """"loop":{"iob":{"timestamp":"$at","iob":1.21}}}]"""
            siteTreatments = """[{"_id":"c1","eventType":"Carb Correction","carbs":12,"created_at":"${now.minusSeconds(600)}"}]"""
            var refused = 0
            var full = true
            val refusing =
                object : TreatmentsRepository by treatments {
                    override suspend fun upsertIfNewer(record: TreatmentRecord): Boolean {
                        if (full) {
                            refused++
                            throw java.io.IOException("full")
                        }
                        return treatments.upsertIfNewer(record)
                    }
                }
            val s = source(connect(), treatments = refusing)
            val job = launch(Dispatchers.IO) { s.readings.collect { } }
            // the pump is read after the treatments of the same call
            withTimeout(10_000) { s.pumps.first { it != null } }
            assertTrue(refused > 0)
            assertEquals(OnlineHealth.Live, withTimeout(10_000) { s.view.first { it.newest != null } }.health)
            assertEquals(emptyList<TreatmentRecord>(), treatments.all)

            full = false
            s.kick()
            withTimeout(10_000) { while (treatments.all.isEmpty()) kotlinx.coroutines.delay(20) }
            job.cancel()
            assertEquals(listOf(12.0), treatments.all.map { it.treatment.amount })
        }

    private fun otherRoot() = if ("localhost" in root) root.replace("localhost", "127.0.0.1") else root.replace("127.0.0.1", "localhost")

    /** A batch the hub takes late (it is storing the one before) is the earlier site's: the site changed meanwhile. */
    @Test
    fun `what waits for the hub when the site changes never comes into the next one's history`() =
        runBlocking {
            val a = connect()
            entries = "[${entry(now.minusSeconds(60), 120)}]"
            val s = source(a)
            val got = CopyOnWriteArrayList<Reading>()
            val storing = CompletableDeferred<Unit>()
            val job =
                launch(Dispatchers.IO) {
                    s.readings.collect {
                        got += it
                        storing.await()
                    }
                }

            fun reads() = requests.count { it.path.orEmpty().startsWith("/api/v1/entries") }
            withTimeout(10_000) { while (got.isEmpty()) kotlinx.coroutines.delay(20) }
            val before = reads()
            s.kick()
            withTimeout(10_000) { while (reads() == before) kotlinx.coroutines.delay(20) }
            // the second batch is handed on and waits
            kotlinx.coroutines.delay(500)
            entries = "[]"
            config.flow.value = NsSourceSettings(url = otherRoot())
            storing.complete(Unit)
            kotlinx.coroutines.delay(700)
            job.cancel()
            assertEquals(1, got.size)
        }

    /** The person changes while a site's treatments are being stored, one by one: none is stored after the delete. */
    @Test
    fun `treatments under way when the person changes are never stored after the delete`() =
        runBlocking {
            val a = connect()
            siteTreatments =
                (1..5).joinToString(",", "[", "]") {
                    """{"_id":"c$it","eventType":"Carb Correction","carbs":1$it,"created_at":"${now.minusSeconds(600L * it)}"}"""
                }
            lateinit var s: NightscoutSource
            val left = CompletableDeferred<Unit>()
            val changes = CoroutineScope(Dispatchers.IO)
            val changing =
                object : TreatmentsRepository by treatments {
                    var first = true

                    override suspend fun upsertIfNewer(record: TreatmentRecord): Boolean {
                        if (first) {
                            first = false
                            val change =
                                changes.launch {
                                    config.flow.value = NsSourceSettings(url = "")
                                    s.leavePerson()
                                    treatments.deleteAll()
                                    left.complete(Unit)
                                }
                            withTimeoutOrNull(500) { change.join() }
                        }
                        return treatments.upsertIfNewer(record)
                    }
                }
            s = source(a, treatments = changing)
            val job = launch(Dispatchers.IO) { s.readings.collect { } }
            withTimeout(10_000) { left.await() }
            kotlinx.coroutines.delay(500)
            job.cancel()
            assertEquals(emptyList<TreatmentRecord>(), treatments.all)
            assertEquals(NsSourceState(device = state.data.first().device), state.data.first())
        }
}

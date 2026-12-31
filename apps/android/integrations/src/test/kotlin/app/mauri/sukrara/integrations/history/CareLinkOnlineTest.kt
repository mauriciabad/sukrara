// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.data.carelink.CareLink
import app.mauri.sukrara.core.data.carelink.CareLinkAnchor
import app.mauri.sukrara.core.data.carelink.CareLinkClocks
import app.mauri.sukrara.core.data.carelink.CareLinkRegion
import app.mauri.sukrara.core.data.carelink.CareLinkRole
import app.mauri.sukrara.core.data.carelink.CareLinkSignIn
import app.mauri.sukrara.core.data.history.FillMemory
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryHistoryImport
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.integrations.minimed.CareLinkAccount
import app.mauri.sukrara.integrations.nightscout.site.NetworkState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The online CareLink import (docs/52 H2) against a fake CareLink on loopback (MockWebServer), every import of
 * contracts/history/carelink-reports.json: the MiniMed source's session borrowed (one refresh on a 401, never a sign-in),
 * windows newest first, reportStatus polled, each window's CSV through THE import path, every outcome; then *Stop* and
 * *Continue*, the process ending under it, and never twice with a chosen file or the live channel. Synthetic data only.
 */
class CareLinkOnlineTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val contract = Json.parseToJsonElement(File(Contracts.root, "history/carelink-reports.json").readText()).jsonObject
    private val imports = contract["imports"]!!.jsonArray.map { it.jsonObject }
    private val csvs = contract["csv"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }

    /** A window's report this test serves instead of the contract's (the clock change's). */
    private val served = HashMap<String, String>()
    private val clock = FakeClock(Instant.parse("2026-12-13T12:00:00Z"), ZoneId.of("Africa/Lagos"))
    private val readings = InMemoryReadingsRepository()
    private val treatments = InMemoryTreatmentsRepository()
    private val store = InMemoryHistoryImport(readings, treatments)
    private val server = MockWebServer()
    private val secure = InMemorySecureStore()
    private lateinit var account: CareLinkAccount
    private val progress = InMemoryStateStore(CareLinkImportProgress())

    /** The case being served: its answers given first (per call), the range, the empty windows. */
    private var case: JsonObject = imports.first()
    private val queues = HashMap<String, ArrayDeque<JsonObject>>()
    private val asked = CopyOnWriteArrayList<String>()
    private val calls = CopyOnWriteArrayList<String>()

    /** Each generateReport's `aggregatedCsvEnabled`: automatic insulin as daily totals. */
    private val totals = CopyOnWriteArrayList<Boolean>()
    private var lastCode = 200
    private val pauses = CopyOnWriteArrayList<Pair<Long, Int>>()

    /** The 90-day import's readings and entries, each once. */
    private val full = imports.first()["expect"]!!.jsonObject
    private val allReadings = full["readings"]!!.jsonPrimitive.int
    private val allEntries = full["entries"]!!.jsonPrimitive.int

    /** Called on each pause (the test's way to stop half-way). */
    private var onPause: (Long) -> Unit = {}

    private object Online : NetworkState {
        override fun online() = true

        override val back: Flow<Unit> = emptyFlow()
    }

    private fun serve(c: JsonObject) {
        case = c
        queues.clear()
        for ((k, v) in c["answers"]!!.jsonObject) queues[k] = ArrayDeque(v.jsonArray.map { it.jsonObject })
    }

    private fun answer(a: JsonObject): MockResponse {
        lastCode = a["code"]!!.jsonPrimitive.int
        val r =
            MockResponse()
                .setResponseCode(lastCode)
                .setBody(a["body"]!!.jsonPrimitive.content)
                .setHeader("Content-Type", a["contentType"]?.jsonPrimitive?.content ?: "application/json")
        a["retryAfter"]?.jsonPrimitive?.longOrNull?.let { r.setHeader("Retry-After", it) }
        return r
    }

    private fun ok(
        body: String,
        type: String = "application/json",
    ): MockResponse {
        lastCode = 200
        return MockResponse().setBody(body).setHeader("Content-Type", type)
    }

    @Before
    fun setUp() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val url = request.requestUrl!!
                    val name =
                        when (url.encodedPath) {
                            "/patient/users/me" -> "users/me"
                            "/patient/reports/snapshotTimelinesRange" -> "range"
                            "/patient/reports/generateReport" -> "generateReport"
                            "/patient/reports/reportStatus" -> "reportStatus"
                            "/patient/reports/reportCsv" -> "reportCsv"
                            "/oauth/token" -> "token"
                            else -> return MockResponse().setResponseCode(404)
                        }
                    calls += name
                    if (name == "generateReport") {
                        val b = Json.parseToJsonElement(request.body.peek().readUtf8()).jsonObject
                        totals += b["aggregatedCsvEnabled"]!!.jsonPrimitive.boolean
                    }
                    queues[name]?.removeFirstOrNull()?.let { return answer(it) }
                    return when (name) {
                        "users/me" -> {
                            ok("""{"id":"SYNTHETIC-patient-1","accountId":99}""")
                        }

                        "range" -> {
                            answer(case["range"]!!.jsonObject)
                        }

                        "generateReport" -> {
                            val b = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
                            assertEquals("SYNTHETIC-patient-1", b["patientId"]!!.jsonPrimitive.content)
                            ok("""{"uuid":"${b["startDate"]!!.jsonPrimitive.content}..${b["endDate"]!!.jsonPrimitive.content}"}""")
                        }

                        "reportStatus" -> {
                            ok("""{"status":"READY"}""")
                        }

                        "reportCsv" -> {
                            val uuid = url.queryParameter("uuid")!!
                            assertEquals("false", url.queryParameter("dMInFileName"))
                            asked += uuid
                            val ws = case["windows"]!!.jsonArray.map { key(it) }
                            val empty = case["empty"]!!.jsonArray.map { it.jsonPrimitive.int }
                            ok(
                                served[uuid] ?: if (ws.indexOf(uuid) in empty) csvs.getValue("empty") else csvs[uuid] ?: covering(uuid),
                                "application/csv",
                            )
                        }

                        else -> {
                            ok("""{"access_token":"A2","refresh_token":"R2","expires_in":3600,"token_type":"Bearer"}""")
                        }
                    }
                }
            }
        server.start()
        account = CareLinkAccount(secure, CareLink(OkHttpClient(), "http" to "127.0.0.1:${server.port}"), clock)
        runBlocking { signIn() }
    }

    @After
    fun tearDown() = server.shutdown()

    private suspend fun signIn() {
        account.save(
            CareLinkAccount.Stored(
                "NG",
                CareLinkRegion(
                    "EU",
                    "https://carelink.minimed.eu/api/carepartner/v2",
                    "https://clcloud.minimed.eu/connect/carepartner/v13",
                    "https://clcloud.minimed.eu/connect/carepartner/v13/sso/auth0_sso_config_v1.json",
                ),
                CareLinkSignIn(
                    "https://carelink-login.minimed.eu/authorize",
                    "https://carelink-login.minimed.eu/oauth/token",
                    "https://carelink-login.minimed.eu/oauth/revoke",
                    "SYNTHETIC-public-client-0001",
                    "profile openid offline_access",
                    "carepartner.patient.ous",
                    "com.medtronic.carepartner:/sso",
                ),
                "wearer_a",
                CareLinkRole.Patient.id,
                "A1",
                "R1",
                clock.now().epochSecond + 3600,
            ),
        )
    }

    /** The automatic fill asks for its own days: the contract's window holding the newest of them answers. */
    private fun covering(uuid: String): String {
        val last = uuid.substringAfter("..")
        return csvs.entries.first { (k, _) -> k.contains("..") && k.substringBefore("..") <= last && last <= k.substringAfter("..") }.value
    }

    private fun key(w: JsonElement) = w.jsonArray.let { "${it[0].jsonPrimitive.content}..${it[1].jsonPrimitive.content}" }

    private val pause: suspend (Long) -> Unit = { ms ->
        pauses += ms to lastCode
        onPause(ms)
    }

    @Test
    fun `a live refill checks paired fills at the pump time without importing any doses`() =
        runBlocking {
            val csv =
                Json
                    .parseToJsonElement(Contracts.file("history/carelink-csv.json").readText())
                    .jsonObject
                    .getValue("cases")
                    .jsonArray
                    .map {
                        it.jsonObject
                            .getValue("csv")
                            .jsonPrimitive.content
                    }.single { it.contains("NEW_RESERVOIR_AND_SET") }
            val pump = (CareLinkCsv.parse(csv) as CareLinkCsv.Result.Ok).parsed.devices.single()
            val at = Instant.parse("2026-12-11T09:41:00Z").epochSecond
            val now = at + 900
            val clocks = CareLinkClocks(CareLinkCsv.pins(pump, 3600), listOf(CareLinkAnchor(-3600, now)))
            val online = CareLinkOnline(account, Online, clock, Dispatchers.IO, {}, pause)

            suspend fun check(body: String, on: CareLinkClocks = clocks): Long? {
                served["2026-12-11..2026-12-11"] = body
                return online.filledSet(at, now, on)
            }
            assertEquals(Instant.parse("2026-12-11T09:45:30Z").epochSecond, check(csv))
            assertEquals(listOf(true), totals)
            assertEquals(null, check(csv.replace("Tubing Fill", "")))
            assertEquals(null, check(csv.replace("Cannula Fill", "")))
            assertEquals(null, check(csv.replace("Tubing Fill", "Cannula Fill")))
            assertEquals(null, check(csv, clocks.copy(pins = mapOf("unrelated" to now))))
            assertEquals(null, check(csv, clocks.copy(doubtUntilS = now)))
            assertEquals(null, check(csv, clocks.copy(anchors = listOf(CareLinkAnchor(0, now)))))
            assertEquals(null, check("no report"))
            assertTrue(treatments.changedSince(Instant.EPOCH).isEmpty())
        }

    private fun importer(
        pump: Boolean = true,
        leftOut: Instant? = null,
    ) = HistoryImporter(
        store,
        { null },
        clock,
        Dispatchers.Unconfined,
        pumpEntries = { pump },
        pause = pause,
        careLink = CareLinkOnline(account, Online, clock, Dispatchers.IO, { SentLog.line(it) }, pause),
        progress = progress,
        appVersion = "1.0-test",
        leftOut = { leftOut },
    )

    /**
     * The import's end [T], once the importer's work in [scope] is over too: its state turns before its last writes (the
     * fill's memory, the card's place, the last import), and it ignores a new start until they are written.
     */
    private suspend inline fun <reified T : ImportState> HistoryImporter.ended(scope: CoroutineScope): T =
        withTimeout(20_000) {
            val end = state.first { it is T } as T
            scope.coroutineContext.job.children
                .toList()
                .joinAll()
            end
        }

    @Test
    fun `after the pump's clock was set back, the span the live read left out comes back placed by the stored readings`() =
        runBlocking {
            // docs/51 "Clocks" (#299 field report): a fresh sign-in after the pump was set back left out what came before
            // the live answer's two clocks; the fill asks today's report and lines it up with the live readings after it
            val cc = contract["clockChange"]!!.jsonObject
            val leftOut = Instant.parse(cc["leftOut"]!!.jsonPrimitive.content)
            val truth = cc["readings"]!!.jsonArray.associate { it.jsonArray[0].jsonPrimitive.long to it.jsonArray[1].jsonPrimitive.int }
            val window = cc["window"]!!.jsonPrimitive.content
            for ((report, all) in listOf("csv" to true, "lagging" to false)) {
                reset()
                serve(imports.first())
                served[window] = cc[report]!!.jsonPrimitive.content
                clock.instant = Instant.parse(cc["now"]!!.jsonPrimitive.content)
                val live = truth.filterKeys { it >= leftOut.epochSecond }
                readings.upsert(live.map { (t, v) -> Reading(Instant.ofEpochSecond(t), v, null, SourceId.CareLink) })
                // every day before today held: only today misses readings
                val from = clock.now().minus(Duration.ofDays(91))
                readings.upsert(
                    generateSequence(from) { it + Duration.ofMinutes(5) }
                        .takeWhile { it < Instant.parse("2026-12-12T23:00:00Z") }
                        .map { Reading(it, 120, null, SourceId.CareLink) }
                        .toList(),
                )
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
                val importer = importer(leftOut = leftOut)
                importer.start(scope)
                importer.fillCareLink("wearer_a")
                importer.ended<ImportState.Done>(scope)
                assertEquals(report, listOf(window), asked.toList())
                val dayStart = Instant.parse("2026-12-12T23:00:00Z")
                val today = readings.all.filter { it.t >= dayStart && it.t <= clock.now() }.associate { it.t.epochSecond to it.mgdl }
                if (all) {
                    // every reading at its own time, once: the hours before the change on the old clock too
                    assertEquals(report, truth, today)
                } else {
                    // nothing lines the report up yet: left out, never placed by the phone's zone; today asked again later
                    assertEquals(report, live, today)
                    val fill = withTimeout(20_000) { progress.data.first { !it.open } }.fill
                    assertTrue(report, LocalDate.of(2026, 12, 13).toEpochDay() !in fill.settled)
                }
                served.clear()
                scope.cancel()
            }
        }

    private fun reset() {
        runBlocking {
            readings.deleteAll()
            treatments.deleteAll()
        }
        asked.clear()
        calls.clear()
        totals.clear()
        pauses.clear()
        runBlocking {
            progress.update { CareLinkImportProgress() }
            secure.delete(CareLinkAccount.NAME)
            signIn()
        }
    }

    @Test
    fun `every import of the contract ends as it says`() =
        runBlocking {
            check(imports.size >= 15)
            for (c in imports) {
                reset()
                serve(c)
                val name = c["name"]!!.jsonPrimitive.content
                val done = c["startDone"]!!.jsonPrimitive.int
                if (done > 0) {
                    val ws = c["windows"]!!.jsonArray
                    progress.update {
                        CareLinkImportProgress(
                            ws
                                .last()
                                .jsonArray[0]
                                .jsonPrimitive.content,
                            ws
                                .first()
                                .jsonArray[1]
                                .jsonPrimitive.content,
                            done = done,
                            at = clock.now().epochSecond,
                        )
                    }
                }
                val importer = importer()
                importer.importCareLink()
                val e = c["expect"]!!.jsonObject
                val state = importer.state.value
                val outcome =
                    when (state) {
                        is ImportState.Done -> {
                            "done"
                        }

                        is ImportState.Failed -> {
                            when (state.why) {
                                ImportFailure.Refused -> "refused"
                                ImportFailure.SignedOut -> "signedOut"
                                ImportFailure.Unavailable -> "unavailable"
                                ImportFailure.TooSlow -> "tooSlow"
                                else -> state.why.toString()
                            }
                        }

                        else -> {
                            state.toString()
                        }
                    }
                assertEquals(name, e["outcome"]!!.jsonPrimitive.content, outcome)
                assertEquals(name, e["windowsAsked"]!!.jsonArray.map { key(it) }, asked.toList())
                val tally =
                    when (state) {
                        is ImportState.Done -> state.tally
                        is ImportState.Failed -> state.tally
                        else -> error(name)
                    }
                e["readings"]?.let { assertEquals(name, it.jsonPrimitive.int, tally.readings) }
                e["entries"]?.let { assertEquals(name, it.jsonPrimitive.int, tally.entries) }
                e["pumpEvents"]?.let { assertEquals(name, it.jsonPrimitive.int, tally.pumpEvents) }
                if (e["readings"] != null) assertEquals("$name: never 'already here'", 0, tally.alreadyHere)
                e["refreshes"]?.let { assertEquals(name, it.jsonPrimitive.int, calls.count { c -> c == "token" }) }
                e["statusAsks"]?.let { assertEquals(name, it.jsonPrimitive.int, calls.count { c -> c == "reportStatus" }) }
                e["busyWaitsMs"]?.let { w ->
                    assertEquals(
                        name,
                        w.jsonArray.map { it.jsonPrimitive.content.toLong() },
                        pauses.filter { it.second in setOf(429, 503) }.map { it.first },
                    )
                }
                e["signedOut"]?.let { assertEquals(name, it.jsonPrimitive.boolean, account.current()!!.signedOut) }
                val after = e["totalsAfter"]?.jsonPrimitive?.int
                if (after != null) {
                    // dose by dose asked once, then the daily totals only, kept for this version
                    assertEquals(name, List(totals.size) { it >= after }, totals.toList())
                    assertEquals(name, "1.0-test", progress.data.first().totalsIn)
                } else if (e["outcome"]!!.jsonPrimitive.content == "done") {
                    assertTrue(name, totals.none { it })
                }
                e["refusedKept"]?.let { assertEquals(name, "1.0-test", progress.data.first().refusedIn) }
                e["since"]?.let { assertEquals(name, it.jsonPrimitive.content, (state as ImportState.Done).online?.since.toString()) }
                e["none"]?.let { assertEquals(name, true, (state as ImportState.Done).online?.none) }
                // no request ever asked for a sign-in; the CareLink calls all carried the session's token
                assertTrue(name, calls.none { it == "authorize" })
                if (outcome == "done") assertFalse(name, progress.data.first().open)
            }
        }

    @Test
    fun `importing again adds nothing, and the shared days are never counted twice`() =
        runBlocking {
            serve(imports.first())
            importer().importCareLink()
            val again = importer()
            asked.clear()
            again.importCareLink()
            val done = again.state.value as ImportState.Done
            assertEquals(0, done.tally.added)
            assertEquals(7, asked.size)
            // every reading and entry, each once
            assertEquals(allReadings + allEntries, done.tally.alreadyHere)
        }

    @Test
    fun `Stop keeps the windows done, Continue asks only for the rest, the readings once`() =
        runBlocking {
            serve(imports.first())
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val importer = importer()
            importer.start(scope)
            val stopped = CompletableDeferred<Unit>()
            onPause = { if (asked.size == 2 && it == CareLinkOnline.BETWEEN_MS) importer.stop().also { stopped.complete(Unit) } }
            importer.launchCareLink()
            withTimeout(20_000) { stopped.await() }
            val s = importer.ended<ImportState.Stopped>(scope)
            assertNotNull(s.online)
            // its place: written as it ends (just after the card turns)
            val kept = withTimeout(20_000) { progress.data.first { !it.running } }
            assertEquals(2, kept.done)
            onPause = {}
            asked.clear()
            importer.launchCareLink()
            val done = withTimeout(20_000) { importer.state.first { it is ImportState.Done } } as ImportState.Done
            assertEquals(5, asked.size)
            assertEquals(allReadings, done.tally.readings)
            assertEquals(allEntries, done.tally.entries)
            assertEquals(allReadings, readings.range(clock.now() - Duration.ofDays(100), clock.now()).size)
            scope.cancel()
        }

    @Test
    fun `after the process ended under it, it goes on by itself once, then waits for Continue (its card)`() =
        runBlocking {
            serve(imports.first())
            val ws = imports.first()["windows"]!!.jsonArray
            val open =
                CareLinkImportProgress(
                    ws
                        .last()
                        .jsonArray[0]
                        .jsonPrimitive.content,
                    ws
                        .first()
                        .jsonArray[1]
                        .jsonPrimitive.content,
                    done = 3,
                    at = clock.now().epochSecond,
                    running = true,
                )
            progress.update { open }
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val importer = importer()
            importer.start(scope)
            importer.ended<ImportState.Done>(scope)
            assertEquals(4, asked.size)
            scope.cancel()
            // it already went on once: the next time the card says where it stopped, nothing is asked
            progress.update { open.copy(resumes = 1) }
            asked.clear()
            val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val second = importer()
            second.start(scope2)
            val s = withTimeout(20_000) { second.state.first { it is ImportState.Stopped } } as ImportState.Stopped
            assertEquals(3 * 13 + 1, s.online!!.daysDone)
            assertTrue(asked.isEmpty())
            scope2.cancel()
        }

    @Test
    fun `a chosen file first and the live channel's readings, then online adds only what's missing`() =
        runBlocking {
            serve(imports.first())
            // a reading the live channel brought (CareLink's own, ranked above imported): 17 Nov 08:00:18 on the pump
            val live = Instant.parse("2026-11-17T07:00:18Z")
            readings.upsert(listOf(Reading(live, 117, null, SourceId.CareLink)))
            val file = importer()
            file.importFile(csvs.getValue("2026-11-30..2026-12-13"))
            val fromFile = (file.state.value as ImportState.Done).tally
            assertTrue(fromFile.readings > 0 && fromFile.entries > 0)
            val i = importer()
            i.importCareLink()
            val done = i.state.value as ImportState.Done
            assertEquals(allReadings - fromFile.readings - 1, done.tally.readings)
            assertEquals(allEntries - fromFile.entries, done.tally.entries)
            val all = readings.range(clock.now() - Duration.ofDays(100), clock.now())
            assertEquals(allReadings, all.size)
            assertEquals(SourceId.CareLink, all.first { it.t == live }.source)
            assertEquals(allEntries, treatments.all.size)
            assertTrue(treatments.all.all { it.fromPump && it.importedFrom == ImportSource.CareLink })
        }

    @Test
    fun `boluses and meals from the pump off are counted, not added`() =
        runBlocking {
            serve(imports.first())
            val i = importer(pump = false)
            i.importCareLink()
            val done = i.state.value as ImportState.Done
            assertEquals(0, done.tally.entries)
            assertEquals(allEntries, done.tally.pumpOff)
            assertTrue(treatments.all.isEmpty())
        }

    // MARK: the automatic fill (#299)

    private suspend fun fill(): FillMemory = progress.data.first().fill

    @Test
    fun `an empty phone's 90 days come back by themselves at the first read, then nothing is asked again`() =
        runBlocking {
            serve(imports.first())
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val importer = importer()
            importer.start(scope)
            importer.fillCareLink("wearer_a")
            val done = importer.ended<ImportState.Done>(scope)
            assertTrue(done.tally.readings > 0)
            // today is the live channel's: its windows end yesterday, newest first, one at a time
            assertEquals("2026-11-29..2026-12-12", asked.first())
            assertEquals(7, asked.size)
            val f = withTimeout(20_000) { progress.data.first { !it.open } }.fill
            assertEquals("wearer_a", f.account)
            assertEquals(0, f.failures)
            // every day asked has ended: settled, so the next reads ask for nothing
            assertEquals((89L downTo 1L).map { LocalDate.of(2026, 12, 13).minusDays(it).toEpochDay() }.toSet(), f.settled.keys)
            asked.clear()
            for (i in 1..3) {
                clock.advance(Duration.ofMinutes(31))
                importer.fillCareLink("wearer_a")
            }
            assertEquals(f.triedAt, fill().triedAt)
            assertTrue(asked.isEmpty())
            scope.cancel()
        }

    @Test
    fun `a gap longer than the live 24 hours comes back by itself, only its days`() =
        runBlocking {
            serve(imports.first())
            // the phone held every 5 minutes of the 90 days but 5 to 7 Dec (it was off; MiniMed Mobile kept uploading)
            val zone = clock.zone
            val gap = LocalDate.of(2026, 12, 5).atStartOfDay(zone).toInstant()..LocalDate.of(2026, 12, 8).atStartOfDay(zone).toInstant()
            val from =
                LocalDate
                    .of(2026, 12, 13)
                    .minusDays(90)
                    .atStartOfDay(zone)
                    .toInstant()
            readings.upsert(
                generateSequence(from) { it + Duration.ofMinutes(5) }
                    .takeWhile { it < clock.now() }
                    .filter { it !in gap }
                    .map { Reading(it, 120, null, SourceId.CareLink) }
                    .toList(),
            )
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val importer = importer()
            importer.start(scope)
            importer.fillCareLink("wearer_a")
            withTimeout(20_000) { importer.state.first { it is ImportState.Done } }
            assertEquals(listOf("2026-12-05..2026-12-07"), asked.toList())
            assertEquals(
                setOf(5, 6, 7).map { LocalDate.of(2026, 12, it).toEpochDay() }.toSet(),
                withTimeout(20_000) { progress.data.first { !it.open } }.fill.settled.keys,
            )
            scope.cancel()
        }

    @Test
    fun `a stop sticks, nothing starts by itself until the person brings their history back`() =
        runBlocking {
            serve(imports.first())
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val importer = importer()
            importer.start(scope)
            onPause = { if (asked.size == 2 && it == CareLinkOnline.BETWEEN_MS) importer.stop() }
            importer.fillCareLink("wearer_a")
            importer.ended<ImportState.Stopped>(scope)
            assertTrue(withTimeout(20_000) { progress.data.first { !it.running } }.fill.off)
            onPause = {}
            asked.clear()
            val tried = fill().triedAt
            clock.advance(Duration.ofDays(2))
            importer.fillCareLink("wearer_a")
            assertEquals(tried, fill().triedAt)
            assertTrue(asked.isEmpty())
            // *Continue* (or *Bring back 90 days*, home's tip): the rest, and it fills by itself again after
            importer.launchCareLink()
            withTimeout(20_000) { importer.state.first { it is ImportState.Done } }
            assertEquals(5, asked.size)
            assertFalse(withTimeout(20_000) { progress.data.first { !it.open } }.fill.off)
            scope.cancel()
        }

    @Test
    fun `a failure backs off, then it tries again by itself`() =
        runBlocking {
            serve(imports.first { it["name"]!!.jsonPrimitive.content.startsWith("500") })
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val importer = importer()
            importer.start(scope)
            importer.fillCareLink("wearer_a")
            val failed = importer.ended<ImportState.Failed>(scope)
            assertEquals(ImportFailure.Unavailable, failed.why)
            assertEquals(1, withTimeout(20_000) { progress.data.first { it.fill.failures == 1 } }.fill.failures)
            // within the hour: nothing asked
            serve(imports.first())
            asked.clear()
            val tried = fill().triedAt
            clock.advance(Duration.ofMinutes(59))
            importer.fillCareLink("wearer_a")
            assertEquals(tried, fill().triedAt)
            clock.advance(Duration.ofMinutes(2))
            importer.fillCareLink("wearer_a")
            withTimeout(20_000) { importer.state.first { it is ImportState.Done } }
            assertTrue(asked.isNotEmpty())
            assertEquals(0, withTimeout(20_000) { progress.data.first { !it.open } }.fill.failures)
            scope.cancel()
        }

    @Test
    fun `another CareLink login starts its memory over`() =
        runBlocking {
            progress.update { it.copy(fill = FillMemory("wearer_a", off = true)) }
            serve(imports.first())
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val importer = importer()
            importer.start(scope)
            importer.fillCareLink("wearer_a")
            assertEquals(0L, fill().triedAt)
            importer.fillCareLink("wearer_b")
            withTimeout(20_000) { importer.state.first { it is ImportState.Done } }
            assertEquals("wearer_b", fill().account)
            scope.cancel()
        }
}

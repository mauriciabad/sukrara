// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.AutoDose
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryHistoryImport
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.core.testing.importRecords
import app.mauri.sukrara.integrations.tidepool.TidepoolUploader
import app.mauri.sukrara.integrations.tidepool.TpSignIn
import app.mauri.sukrara.integrations.tidepool.TpState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * Import history end to end through the shared import path (in-memory stores with the same rules as Room): a file and a
 * fake Tidepool (MockWebServer on loopback: no real account is ever contacted), each run twice (the second adds
 * nothing), Tidepool's rate limit honoured, a signed-out account said, and imported readings never newer than 15
 * minutes. Synthetic data only.
 */
class HistoryImporterTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val now = Instant.parse("2026-11-14T15:00:00Z")

    /** A reading Tidepool holds 10 months back: the walk back reaches it (less than a year of nothing before it). */
    private val tenMonthsAgo = Instant.parse("2026-01-05T08:00:00Z")
    private val clock = FakeClock(now, ZoneId.of("America/New_York"))
    private val readings = InMemoryReadingsRepository()
    private val treatments = InMemoryTreatmentsRepository()
    private val store = InMemoryHistoryImport(readings, treatments)
    private val server = MockWebServer()
    private val requests = mutableListOf<RecordedRequest>()
    private val waits = mutableListOf<Long>()
    private var busyOnce = true
    private lateinit var tidepool: TidepoolUploader

    private fun resource(name: String) = javaClass.getResource("/history/$name")!!.readText()

    private fun importer() =
        HistoryImporter(
            store,
            { block -> tidepool.withAccount(block) },
            clock,
            Dispatchers.Unconfined,
            pause = { waits += it },
            pump = { info, u -> pumped += info to u },
            log = { SentLog.line(it) },
        )

    /** What the import handed the pump hub's imported history. */
    private val pumped = mutableListOf<Pair<PumpSourceInfo, PumpUpdate>>()

    private suspend fun all() = readings.range(now - Duration.ofDays(4 * 365), now + Duration.ofDays(1))

    /**
     * One week of Tidepool data: readings in mmol/L, a bolus Sukrara sent itself, a loop's automatic bolus (never a
     * treatment: the automatic-dose guard), food, a calculator's carbs, a finger-stick.
     */
    private val week =
        """[
          {"type":"cbg","time":"2026-11-10T13:00:00.000Z","value":6.66,"units":"mmol/L","id":"c1"},
          {"type":"cbg","time":"2026-11-10T13:05:00.000Z","value":6.88,"units":"mmol/L","id":"c2"},
          {"type":"cbg","time":"2026-11-14T14:50:00.000Z","value":7.0,"units":"mmol/L","id":"c3"},
          {"type":"smbg","time":"2026-11-10T13:06:00.000Z","value":5.5,"units":"mmol/L","id":"s1"},
          {"type":"bolus","subType":"normal","normal":2.5,"time":"2026-11-10T13:10:00.000Z","id":"b1",
           "origin":{"id":"sukrara-tr-6f1c2b9a-0d3e-4c5f-8a7b-0123456789ab","name":"app.mauri.sukrara"}},
          {"type":"bolus","subType":"automated","normal":0.4,"time":"2026-11-10T13:20:00.000Z","id":"b2"},
          {"type":"insulin","dose":{"total":12,"units":"Units"},"formulation":{"simple":{"actingType":"long"}},
           "time":"2026-11-10T22:00:00.000Z","id":"i1"},
          {"type":"food","nutrition":{"carbohydrate":{"net":45,"units":"grams"}},"time":"2026-11-10T13:10:00.000Z","id":"f1",
           "notes":["pasta"]},
          {"type":"wizard","carbInput":30,"time":"2026-11-11T12:00:00.000Z","id":"w1"},
          {"type":"basal","deliveryType":"automated","rate":0.8,"duration":300000,"time":"2026-11-10T13:15:00.000Z","id":"p1"},
          {"type":"deviceEvent","subType":"reservoirChange","time":"2026-11-10T07:00:00.000Z","id":"p2"}
        ]"""

    @Before
    fun setUp() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests += request
                    val path = request.path.orEmpty()
                    if (path == "/auth/login" && request.method == "POST") {
                        return MockResponse().setHeader("X-Tidepool-Session-Token", "tok").setBody("""{"userid":"u1"}""")
                    }
                    if (request.getHeader("X-Tidepool-Session-Token") != "tok") return MockResponse().setResponseCode(401)
                    return when {
                        path.startsWith("/data/u1?") -> {
                            if (busyOnce) {
                                busyOnce = false
                                return MockResponse().setResponseCode(429).setHeader("Retry-After", "7")
                            }
                            val url = request.requestUrl!!
                            val start = Instant.parse(url.queryParameter("startDate"))
                            val end = Instant.parse(url.queryParameter("endDate"))
                            val inWeek = Instant.parse("2026-11-10T13:00:00Z").let { it >= start && it < end }
                            val inOld = tenMonthsAgo.let { it >= start && it < end }
                            MockResponse().setBody(
                                when {
                                    inWeek -> week
                                    inOld -> """[{"type":"cbg","time":"$tenMonthsAgo","value":5.0,"units":"mmol/L","id":"old"}]"""
                                    else -> "[]"
                                },
                            )
                        }

                        path.startsWith("/message/notes/u1?") -> {
                            MockResponse().setBody(
                                """{"messages":[{"id":"m1","timestamp":"2026-11-09T12:00:00.000Z","messagetext":"sick day"},
                                   {"id":"m2","parentmessage":"m1","timestamp":"2026-11-09T12:30:00.000Z","messagetext":"a reply"}]}""",
                            )
                        }

                        else -> {
                            MockResponse().setResponseCode(404)
                        }
                    }
                }
            }
        server.start()
        tidepool =
            TidepoolUploader(
                InMemorySettingsRepository(),
                InMemorySecureStore(),
                InMemoryStateStore(TpState()),
                readings,
                treatments,
                MutableStateFlow<SourceSpec?>(SourceSpec.YourSensor),
                OkHttpClient(),
                "1.0-test",
                clock,
                Dispatchers.Unconfined,
                baseUrl = server.url("/").toString(),
                log = { SentLog.line(it) },
            )
        runBlocking { tidepool.load() }
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun `a LibreView file - deduplicated, run twice adds nothing, the sensor's own reading wins`() =
        runBlocking {
            // the sensor already has 13:05 (New York): LibreView's copy of it stays out
            readings.upsert(listOf(Reading(Instant.parse("2026-11-08T18:05:30Z"), 117, null, SourceId.Libre3)))
            val importer = importer()
            importer.importFile(resource("libreview-us.csv"))
            val done = importer.state.value as ImportState.Done
            assertEquals(ImportSource.LibreView, done.source)
            // 7 readings: two copies of the sensor's 13:05 and a scan 2 minutes later stay out
            assertEquals(4, done.tally.readings)
            // 6 entries: the same bolus from two devices counts once
            assertEquals(5, done.tally.entries)
            assertEquals(2, done.tally.skipped)
            assertEquals(listOf(112, 117, 126, 98, 39), all().map { it.mgdl })

            importer.importFile(resource("libreview-us.csv"))
            val again = (importer.state.value as ImportState.Done).tally
            assertEquals(0, again.added)
            assertEquals(5, all().size)
            assertTrue(treatments.all.all { it.importedFrom == ImportSource.LibreView })
        }

    /** [days] of a Libre's file in the US layout, on the wall clock of [zone]: a reading every 5 minutes, two doses a day. */
    private fun libreFile(
        days: Int,
        zone: ZoneId,
    ): String {
        val fmt =
            java.time.format.DateTimeFormatter
                .ofPattern("MM-dd-yyyy hh:mm a", java.util.Locale.US)
        val device = "FreeStyle Libre 3,00000000-0000-0000-0000-00000000000a"
        return buildString {
            append(resource("libreview-us.csv").lineSequence().take(2).joinToString("\r\n", postfix = "\r\n"))
            for ((t, v) in libre(days)) append("$device,${fmt.format(t.atZone(zone))},0,$v,,,,,,,,,,,,,,\r\n")
            for (t in doses(days)) append("$device,${fmt.format(t.atZone(zone))},4,,,,3.0,,,,,,,,,,\r\n")
        }
    }

    private fun libre(days: Int) =
        (0 until days * 288).map { now - Duration.ofMinutes(5L * it + 20) to PumpWorld.glucose(it * 300L) }.sortedBy { it.first }

    private fun doses(days: Int) = (0 until days * 2).map { now - Duration.ofMinutes(720L * it + 90) }

    @Test
    fun `a file written on a trip lines up with the sensor's readings - no dose beside Sukrara's own (issue 315)`() =
        runBlocking {
            // three days in New York, the Libre phone and Sukrara's on the same readings; Sukrara logged the doses
            readings.upsert(libre(3).map { (t, v) -> Reading(t.plusSeconds(20), v, null, SourceId.Libre3) })
            doses(3).forEachIndexed { i, t ->
                treatments.upsertIfNewer(
                    TreatmentRecord(Treatment("own$i", TreatmentKind.RapidInsulin, 3.0, t, "", t, false, TreatmentOrigin.Phone)),
                )
            }
            val file = libreFile(3, ZoneId.of("America/New_York"))
            // back home in Madrid: the file's clock is six hours behind this phone's
            val home = FakeClock(now, ZoneId.of("Europe/Madrid"))
            val importer = HistoryImporter(store, { null }, home, Dispatchers.Unconfined, pause = {}, log = { SentLog.line(it) })
            importer.importFile(file)
            assertEquals(0, (importer.state.value as ImportState.Done).tally.added)
            assertEquals(6, treatments.all.size)
            assertEquals(3 * 288, all().size)
        }

    /** A change of whose glucose under a running import: it ends before the history goes, and none of it is continued. */
    @Test
    fun `an import ends with the person it was for`() =
        runBlocking {
            val scope = kotlinx.coroutines.CoroutineScope(Dispatchers.Unconfined)
            val importer = importer().also { it.start(scope) }
            importer.launchFile({ kotlinx.coroutines.awaitCancellation() })
            importer.leavePerson()
            assertEquals(ImportState.Idle, importer.state.value)
            assertEquals(null, importer.lastImport.first())
            // the next one starts
            importer.launchFile({ null })
            assertTrue(importer.state.value is ImportState.Failed)
            scope.cancel()
        }

    @Test
    fun `the same file imported at home and on a trip adds nothing the second time (issue 315)`() =
        runBlocking {
            val file = libreFile(2, clock.zone)
            importer().importFile(file)
            val stored = treatments.all.toSet() to all()
            assertEquals(4, stored.first.size)
            clock.zone = ZoneId.of("Europe/Madrid")
            val again = importer()
            again.importFile(file)
            assertEquals(stored.first, treatments.all.toSet())
            assertEquals(stored.second, all())
        }

    /**
     * #302: LibreView's whole file comes in, years of it, from its spool (a record at a time, never held whole): every
     * reading stored a week per transaction, the newest 15 minutes left to the sensor, the spool deleted after, the
     * outcome kept and handed back.
     */
    @Test
    fun `a spooled file of years - everything in it comes in, the spool goes, its outcome is kept and handed back`() =
        runBlocking {
            val importer = importer().apply { start(CoroutineScope(Dispatchers.Unconfined)) }
            val zone = clock.zone
            val fmt =
                java.time.format.DateTimeFormatter
                    .ofPattern("MM-dd-yyyy hh:mm a", java.util.Locale.US)
            val first = now - Duration.ofDays(3 * 365)
            val text =
                buildString {
                    append(resource("libreview-us.csv").lineSequence().take(2).joinToString("\r\n", postfix = "\r\n"))
                    // a reading an hour for three years, up to now (the last 15 minutes are the sensor's)
                    var t = first
                    while (t <= now) {
                        append(
                            "FreeStyle Libre 3,00000000-0000-0000-0000-00000000000a,${fmt.format(t.atZone(zone))},0,120,,,,,,,,,,,,,,\r\n",
                        )
                        t += Duration.ofHours(1)
                    }
                    append(
                        "FreeStyle Libre 3,00000000-0000-0000-0000-00000000000a,${fmt.format(
                            first.atZone(zone),
                        )},5,,,,,,40,,,,lunch,,,,,\r\n",
                    )
                }
            val spool =
                java.io.File
                    .createTempFile("history", ".csv")
                    .also { it.deleteOnExit() }
            val spooled = HistorySpool.copy(text.byteInputStream(), spool)!!
            var ended: ImportState? = null
            importer.launchFile({ spooled }, ended = { ended = it })
            val done = importer.state.value as ImportState.Done
            val hours = Duration.between(first, now).toHours().toInt() + 1
            // the hour a clock change repeats is read twice at the same time (an hourly file): once here
            assertEquals(hours, done.tally.readings + done.tally.tooNew + done.tally.alreadyHere)
            assertEquals(3, done.tally.alreadyHere)
            assertEquals(1, done.tally.entries)
            assertEquals(done.tally.readings, readings.range(first - Duration.ofDays(1), now).size)
            assertEquals(
                40.0,
                treatments.all
                    .single()
                    .treatment.amount,
                1e-9,
            )
            assertFalse("the spool is deleted", spool.exists())
            assertEquals(done, ended)
            val last = importer.lastImport.first()!!
            assertEquals(LastImport.Outcome.Done, last.outcome)
            assertEquals(ImportSource.LibreView, last.importSource)
            assertEquals(done.tally, last.tally)
            // *OK* puts the card away; the outcome stays
            importer.dismiss()
            assertEquals(ImportState.Idle, importer.state.value)
            assertEquals(done.tally, importer.lastImport.first()!!.tally)
        }

    /**
     * #213, the owner's file of 18 Nov (shape only, synthetic ids): the Libre 3 app holding the sensor logs a dose with a
     * note as two records of the same minute (insulin, then a custom note), next to Sukrara's own upload of a pen dose;
     * they come back as one dose with its note (#228).
     */
    @Test
    fun `issue 213 - the Libre app's dose and note come in from LibreView's file, Sukrara's own uploaded dose doesn't twice`() =
        runBlocking {
            // the pen dose Sukrara logged and later sent to LibreView (13 Nov 7:40 PM in New York)
            val pen = Instant.parse("2026-11-14T00:40:20Z")
            treatments.upsertIfNewer(
                TreatmentRecord(Treatment("pen", TreatmentKind.RapidInsulin, 8.5, pen, "", pen, false, TreatmentOrigin.Phone)),
            )
            val header =
                "Glucose Data,Generated on,14-11-2026 02:31 PM UTC,Generated by,Sample Person\n" +
                    "Device,Serial Number,Device Timestamp,Record Type,Historic Glucose mg/dL,Scan Glucose mg/dL," +
                    "Non-numeric Rapid-Acting Insulin,Rapid-Acting Insulin (units),Non-numeric Food,Carbohydrates (grams)," +
                    "Carbohydrates (servings),Non-numeric Long-Acting Insulin,Long-Acting Insulin (units),Notes,Strip Glucose mg/dL," +
                    "Ketone mmol/L,Meal Insulin (units),Correction Insulin (units),User Change Insulin (units)," +
                    "Historic Ketone mmol/L,Scan Ketone mmol/L\n"
            val app = "FreeStyle Libre 3,00000000-0000-0000-0000-0000000000a1"
            val sukrara = "FreeStyle Libre 3,00000000-0000-0000-0000-0000000000b2"
            val file =
                header +
                    "$app,13-11-2026 07:14 PM,0,257,,,,,,,,,,,,,,,,\n" +
                    "$app,13-11-2026 07:21 PM,1,,244,,,,,,,,,,,,,,,\n" +
                    "$app,13-11-2026 06:13 PM,6,,,,,,,,,,,,,,,,,\n" +
                    "$app,13-11-2026 08:19 PM,4,,,,,,,,,0.1,,,,,,,,\n" +
                    "$app,13-11-2026 08:19 PM,6,,,,,,,,,,Test treatment with note,,,,,,,\n" +
                    "$sukrara,13-11-2026 07:40 PM,4,,,,8.5,,,,,,,,,,,,,\n"
            val importer = importer()
            importer.importFile(file)
            val done = importer.state.value as ImportState.Done
            assertEquals(ImportSource.LibreView, done.source)
            // the 0.1 u long-acting dose with its note (LibreView keeps them as two records of one minute, #228: one entry
            // again); the pen dose is already here
            assertEquals(1, done.tally.entries)
            assertEquals(1, done.tally.alreadyHere)
            val added = treatments.all.filter { it.imported }.map { it.treatment }
            assertEquals(
                listOf(Triple(TreatmentKind.LongInsulin, 0.1, "Test treatment with note")),
                added.map { Triple(it.kind, it.amount, it.note) },
            )
            assertTrue(added.all { it.at == Instant.parse("2026-11-14T01:19:00Z") })
            // the pen dose stays Sukrara's own (it goes to LibreView; the imported ones never do)
            assertEquals(null, treatments.get("pen")!!.importedFrom)

            importer.importFile(file)
            assertEquals(0, (importer.state.value as ImportState.Done).tally.added)
            assertEquals(2, treatments.all.size)
        }

    @Test
    fun `issue 176 - LibreView's file after the earlier app's export adds nothing twice, unread dates say which`() =
        runBlocking {
            // what the owner imported instead: the earlier app's export of the same evening (its exact times)
            val evening = Instant.parse("2026-11-10T02:55:00Z") // 9:55 PM in New York
            store.importReadings(
                listOf(
                    Reading(evening + Duration.ofSeconds(40), 140, null, ImportSource.File.readings),
                    Reading(evening + Duration.ofMinutes(5).plusSeconds(40), 138, null, ImportSource.File.readings),
                ),
            )
            store.importRecords(
                listOf(
                    TreatmentRecord(
                        Treatment(
                            "earlier-app",
                            TreatmentKind.RapidInsulin,
                            3.5,
                            Instant.parse("2026-11-10T18:05:20Z"),
                            "lunch",
                            now,
                            false,
                            TreatmentOrigin.Phone,
                        ),
                        importedFrom = ImportSource.File,
                    ),
                ),
            )
            val importer = importer()
            importer.importFile(resource("libreview-us-12h.csv"))
            val done = importer.state.value as ImportState.Done
            assertEquals(5, done.tally.readings)
            // the carbs are new; the bolus is the export's
            assertEquals(1, done.tally.entries)
            assertEquals(3, done.tally.alreadyHere)
            assertEquals(7, all().size)
            assertEquals(2, treatments.all.size)

            importer.importFile(resource("libreview-us-12h.csv").replace("11-10-2026 11:55 AM", "11-10-2026 noon"))
            assertEquals(ImportFailure.UnknownDates("11-10-2026 noon"), (importer.state.value as ImportState.Failed).why)
            assertEquals(7, all().size)
        }

    @Test
    fun `a file that isn't a glucose file says so and adds nothing`() =
        runBlocking {
            val importer = importer()
            importer.importFile("just,some\nnumbers,1\n")
            assertEquals(ImportFailure.NotGlucoseData, (importer.state.value as ImportState.Failed).why)
            importer.importFile(null)
            assertEquals(ImportFailure.Unreadable, (importer.state.value as ImportState.Failed).why)
            assertTrue(all().isEmpty())
            importer.dismiss()
            assertEquals(ImportState.Idle, importer.state.value)
        }

    @Test
    fun `Tidepool - everything back to a year of nothing and the notes, mapped back, a rate limit waited out, run twice adds nothing`() =
        runBlocking {
            assertEquals(TpSignIn.Done, tidepool.signIn("me@example.com", "secret-pw"))
            val importer = importer()
            importer.importTidepool()
            val done = importer.state.value as ImportState.Done
            // newest first, 4 weeks at a time, back past a reading 10 months old until a year of nothing; then the notes
            val asked =
                requests
                    .filter {
                        it.path!!.startsWith(
                            "/data/u1?",
                        )
                    }.map { Instant.parse(it.requestUrl!!.queryParameter("startDate")) }
            val windows = (Duration.between(tenMonthsAgo, now).toDays() / 28 + 1).toInt() + HistoryImporter.TIDEPOOL_EMPTY
            assertEquals(windows, asked.size - 1)
            assertTrue(asked.last() < tenMonthsAgo - Duration.ofDays(28L * (HistoryImporter.TIDEPOOL_EMPTY - 1)))
            assertEquals(1, requests.count { it.path!!.startsWith("/message/notes/u1?") })
            assertTrue("Tidepool's Retry-After: $waits", 7_000L in waits)
            // readings in mg/dL; the one from 10 minutes ago is left to the sensor; a finger-stick isn't a reading
            assertEquals(listOf(90, 120, 124), all().map { it.mgdl })
            assertEquals(3, done.tally.readings)
            val entries = treatments.all.associateBy { it.treatment.kind to it.treatment.note }
            // Sukrara's own entry comes back with its own id
            assertEquals("6f1c2b9a-0d3e-4c5f-8a7b-0123456789ab", entries.getValue(TreatmentKind.RapidInsulin to "").treatment.id)
            assertEquals(12.0, entries.getValue(TreatmentKind.LongInsulin to "").treatment.amount, 1e-9)
            assertEquals(45.0, entries.getValue(TreatmentKind.Carbs to "pasta").treatment.amount, 1e-9)
            assertEquals(30.0, entries.getValue(TreatmentKind.Carbs to "").treatment.amount, 1e-9)
            assertEquals("sick day", entries.getValue(TreatmentKind.Note to "sick day").treatment.note)
            assertEquals(5, done.tally.entries)
            // the loop's automatic bolus is never a treatment (it would quiet highs)
            assertEquals(1, treatments.all.count { it.treatment.kind == TreatmentKind.RapidInsulin })
            assertTrue(treatments.all.all { it.importedFrom == ImportSource.Tidepool })
            // the pump's records to the imported history: the automatic bolus a dose, the basal an interval, the change a part
            val (info, u) = pumped.single()
            assertEquals(PumpRank.Imported, info.rank)
            assertEquals(listOf(AutoDose(Instant.parse("2026-11-10T13:20:00Z").epochSecond, 0.4, bolus = true)), u.doses)
            assertEquals(listOf(DeliveryKind.Automated), u.intervals.map { it.kind })
            assertEquals(listOf(PartKind.Insulin), u.parts.map { it.kind })

            importer.importTidepool()
            assertEquals(0, (importer.state.value as ImportState.Done).tally.added)
            // the same rows again: the stores' keys keep them once
            assertEquals(u, pumped.last().second)
        }

    @Test
    fun `Tidepool signed out - said, nothing asked`() =
        runBlocking {
            val importer = importer()
            importer.importTidepool()
            assertEquals(ImportFailure.SignedOut, (importer.state.value as ImportState.Failed).why)
            assertTrue(requests.none { it.path!!.startsWith("/data/") })
        }
}

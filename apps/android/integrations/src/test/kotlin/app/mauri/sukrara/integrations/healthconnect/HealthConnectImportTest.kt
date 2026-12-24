// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.healthconnect

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingRank
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.storage.HistoryImport
import app.mauri.sukrara.core.model.storage.HistoryImportStore
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryHistoryImport
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.integrations.history.HistoryImporter
import app.mauri.sukrara.integrations.history.ImportFailure
import app.mauri.sukrara.integrations.history.ImportState
import app.mauri.sukrara.integrations.history.LastImport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant

/**
 * Import history from Health Connect (docs/57) against contracts/history/healthconnect: the apps and the page per
 * permission, every record through the importer and THE import path, and what comes in by itself; then the importer
 * against a made-up Health Connect: stopping, refusals, leaving the screen, and never quieting *No data*.
 */
class HealthConnectImportTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val apps = contract("apps")
    private val imports = contract("import")
    private val fill = contract("fill")
    private val choice = contract("choice")
    private val delete = contract("delete")

    private fun contract(name: String) = Json.parseToJsonElement(Contracts.file("history/healthconnect/$name.json").readText()).jsonObject

    private fun JsonObject.str(k: String) = getValue(k).jsonPrimitive.content

    private fun JsonObject.list(k: String): JsonArray = getValue(k).jsonArray

    private fun JsonObject.bool(k: String) = getValue(k).jsonPrimitive.boolean

    private fun JsonObject.seconds(k: String): Instant? =
        getValue(k).takeIf { it !is JsonNull }?.let { Instant.ofEpochSecond(it.jsonPrimitive.long) }

    private fun s(t: Long): Instant = Instant.ofEpochSecond(t)

    private fun record(e: JsonElement): HcRecord {
        val r = e.jsonArray
        return HcRecord(
            s(r[0].jsonPrimitive.long),
            r[1].jsonPrimitive.content,
            r[2].jsonPrimitive.double,
            r[3].jsonPrimitive.int,
            r[4].jsonPrimitive.int,
        )
    }

    /** What the page counts of [records], read newest first as from Health Connect. */
    private fun counted(records: List<HcRecord>) =
        HealthConnectHistory
            .Counter()
            .apply {
                records.sortedByDescending { it.t }.chunked(5).forEach(::add)
            }.apps()

    // MARK: the contract

    @Test
    fun `the contract's rules are these`() {
        val r = apps.getValue("rules").jsonObject
        assertEquals(HealthConnectHistory.SPECIMENS, r.list("specimens").map { it.jsonPrimitive.int }.toSet())
        assertEquals(HealthConnectHistory.TYPED, r.getValue("typed").jsonPrimitive.int)
        assertEquals(HealthConnectHistory.MIN_READINGS, r.getValue("min_readings").jsonPrimitive.int)
        assertEquals(HealthConnectHistory.MAX_STEP.seconds, r.getValue("max_step_s").jsonPrimitive.long)
        assertEquals(HealthConnectHistory.CLIPPED, r.list("clipped").map { it.jsonPrimitive.content }.toSet())
        assertEquals(HistoryImport.NEWEST_AGE.seconds, imports.getValue("newest_age_s").jsonPrimitive.long)
        assertEquals(HistoryImport.SAME_READING.seconds, imports.getValue("window_s").jsonPrimitive.long)
        val f = fill.getValue("rules").jsonObject
        assertEquals(HealthConnectHistory.AGAIN.seconds, f.getValue("again_s").jsonPrimitive.long)
        assertEquals(HealthConnectHistory.LOOK_BACK.seconds, f.getValue("look_back_s").jsonPrimitive.long)
        assertEquals(HealthConnectHistory.OVERLAP.seconds, f.getValue("overlap_s").jsonPrimitive.long)
        assertEquals(HistoryImport.NEWEST_AGE.seconds, f.getValue("newest_age_s").jsonPrimitive.long)
    }

    @Test
    fun `the apps that saved glucose, in the page's order`() {
        for (e in apps.list("cases")) {
            val c = e.jsonObject
            val want =
                c.list("apps").map {
                    val a = it.jsonObject
                    HcApp(
                        a.str("app"),
                        HcKind.entries.single { k -> k.name.equals(a.str("kind"), ignoreCase = true) },
                        a.getValue("readings").jsonPrimitive.int,
                        a.seconds("first"),
                        a.seconds("last"),
                    )
                }
            assertEquals(c.str("name"), want, counted(c.list("records").map(::record)))
        }
    }

    @Test
    fun `what the page is per permission`() {
        for (e in apps.list("access")) {
            val a = e.jsonObject
            val p = HcPermissions(a.bool("available"), a.bool("write"), a.bool("read"), a.bool("history"))
            val page = HealthConnectHistory.access(p, a.bool("refused"))
            assertEquals("$a", a.str("page"), page.name.lowercase())
        }
    }

    @Test
    fun `records to readings, through the importer and THE import path`() =
        runBlocking {
            for (e in imports.list("cases")) {
                val c = e.jsonObject
                val world = World(s(c.getValue("now").jsonPrimitive.long), c.list("records").map(::record))
                world.start = c.seconds("source_start")
                world.readings.addImported(
                    c.list("stored").map { r ->
                        val (t, id, mgdl) = r.jsonArray.map { it.jsonPrimitive.content }
                        Reading(s(t.toLong()), mgdl.toInt(), null, SourceId(id))
                    },
                )
                val chosen = c.list("chosen").map { it.jsonPrimitive.content }.toSet()
                world.importer.importHealthConnect(counted(world.reader.records).filter { it.app in chosen })
                val name = c.str("name")
                val kept = c.list("kept").map { r -> r.jsonArray.map { it.jsonPrimitive.content } }
                assertEquals(name, kept, world.readings.all.map { listOf("${it.t.epochSecond}", it.source.id, "${it.mgdl}") })
                val done = world.importer.state.value as ImportState.Done
                val counts = c.getValue("counts").jsonObject.mapValues { it.value.jsonPrimitive.int }
                val got =
                    mapOf(
                        "added" to done.tally.readings,
                        "already" to done.tally.alreadyHere,
                        "spare" to done.tally.spare,
                        "too_new" to done.tally.tooNew,
                        "skipped" to done.tally.skipped,
                    )
                assertEquals(name, counts, got)
            }
        }

    @Test
    fun `which span comes in by itself`() {
        for (e in fill.list("cases")) {
            val c = e.jsonObject
            val got =
                HealthConnectHistory.fill(
                    c.seconds("now")!!,
                    c.bool("own_glucose"),
                    c.bool("read"),
                    c.list("apps").map { it.jsonPrimitive.content }.toSet(),
                    c.bool("importing"),
                    c.seconds("last"),
                    c.seconds("held"),
                    c.seconds("newest_live"),
                )
            val want =
                c
                    .getValue("expect")
                    .takeIf { it !is JsonNull }
                    ?.jsonArray
                    ?.map { s(it.jsonPrimitive.long) }
            assertEquals(c.str("name"), want, got?.toList())
        }
    }

    @Test
    fun `an app that isn't on the page keeps its switch`() =
        runBlocking {
            for (e in choice.list("cases")) {
                val c = e.jsonObject

                fun apps(k: String) = c.list(k).map { it.jsonPrimitive.content }.toSet()

                fun rows(k: String) = apps(k).map { HcApp(it, HcKind.Sensor, 20, now, now) }
                val world = World(now, emptyList())
                world.importer.importHealthConnect(rows("stored"))
                world.importer.importHealthConnect(rows("on"), rows("shown"))
                assertEquals(c.str("name"), apps("setting"), HealthConnectImport.parse(world.apps()))
            }
        }

    @Test
    fun `deleting takes what Health Connect brought and nothing else`() =
        runBlocking {
            for (e in delete.list("cases")) {
                val c = e.jsonObject
                val world = World(now, emptyList())

                fun readings(k: String) =
                    c.list(k).map { r ->
                        val (t, id, mgdl) = r.jsonArray.map { it.jsonPrimitive.content }
                        Reading(s(t.toLong()), mgdl.toInt(), null, SourceId(id))
                    }
                world.readings.addImported(readings("stored"))
                val before = world.importer.fromHealthConnect().count
                world.importer.start(this)
                world.deleted()
                assertEquals(c.str("name"), readings("kept"), world.readings.all)
                assertEquals(c.str("name"), c.getValue("deleted").jsonPrimitive.int, before)
                assertEquals(0, world.importer.fromHealthConnect().count)
            }
        }

    // MARK: the importer against a made-up Health Connect

    private val now = Instant.parse("2026-12-20T12:00:00Z")

    /** A Dexcom app's readings from [newest] hours ago back [hours], 5 minutes apart. */
    private fun dexcom(
        hours: Int,
        newest: Int = 3,
    ) = (0 until hours * 12).map { HcRecord(now - Duration.ofMinutes(newest * 60 + it * 5L), DEXCOM, 6.0 + it % 20 / 10.0, 0, 0) }

    private class FakeReader(
        var records: List<HcRecord>,
    ) : HealthReader {
        var allowed = HcPermissions(available = true, write = true, read = true, history = true)
        var front = true
        var pageSize = 100
        var fail: Exception? = null

        /** Runs before each page is answered. */
        var before: suspend (Int) -> Unit = {}
        var pages = 0

        override fun permissions() = allowed

        override fun inFront() = front

        override suspend fun page(
            app: String?,
            from: Instant?,
            until: Instant?,
            after: Long?,
        ): HcPage {
            before(++pages)
            fail?.let { throw it }
            val mine =
                records
                    .filter { app == null || it.app == app }
                    // out of the front only Sukrara's own, and no error
                    .filter { it.app == HealthConnectHistory.OWN || (allowed.read && front) }
                    .filter { (from == null || it.t >= from) && (until == null || it.t < until) }
                    .sortedByDescending { it.t }
            val start = minOf(after?.toInt() ?: 0, mine.size)
            val end = minOf(start + pageSize, mine.size)
            return HcPage(mine.subList(start, end), end.toLong().takeIf { end < mine.size })
        }
    }

    private class World(
        now: Instant,
        records: List<HcRecord>,
        otherApps: Boolean = true,
    ) {
        val clock = FakeClock(now)
        val readings = InMemoryReadingsRepository()
        val reader = FakeReader(records)
        val settings = InMemorySettingsRepository()
        val memory = InMemoryStateStore(HcMemory())

        /** When the glucose's source started, null: nothing is read. */
        var start: Instant? = null
        var waited = 0
        var onWait: () -> Unit = {}
        val health =
            HealthConnectImport(reader, settings, memory, otherApps, answerWithin = Duration.ofMillis(200)) {
                waited++
                onWait()
            }.also { it.recheck() }
        val store = InMemoryHistoryImport(readings, InMemoryTreatmentsRepository())
        val importer =
            HistoryImporter(
                store,
                { null },
                clock,
                Dispatchers.Unconfined,
                log = SentLog::line,
                pause = {},
                healthConnect = health,
                sourceStart = { start },
            )

        /** *Delete what came from Health Connect*, to its end. */
        suspend fun deleted() {
            val before = importer.changed.value
            importer.deleteHealthConnect()
            importer.changed.first { it > before }
            importer.deletion.first { it != HistoryImporter.Deletion.Running }
        }

        fun rows() = HealthConnectHistory.Counter().apply { add(reader.records.sortedByDescending { it.t }) }.apps()

        suspend fun apps() = settings.flow(HealthConnectImport.APPS).first()

        suspend fun memory() = memory.data.first()
    }

    private fun live(
        world: World,
        at: Instant,
    ) = world.readings.addImported(listOf(Reading(at, 110, null, SourceId.DexcomG7)))

    @Test
    fun `an import keeps the choice, counts up and remembers the look`() =
        runBlocking {
            val world = World(now, dexcom(48))
            world.importer.importHealthConnect(world.rows())
            assertEquals(48 * 12, world.readings.all.size)
            assertTrue(world.readings.all.all { it.source == ImportSource.HealthConnect.readings && it.imported })
            assertEquals(DEXCOM, world.apps())
            assertEquals(HcMemory(chosen = true, looked = now.epochSecond), world.memory())
        }

    @Test
    fun `a quiet source's No data still counts from its own last reading`() =
        runBlocking {
            val quiet = now - Duration.ofHours(10)
            val world = World(now, dexcom(48, newest = 0))
            live(world, quiet)
            world.importer.importHealthConnect(world.rows())
            assertEquals(quiet, world.readings.all.maxOf { it.t })
            assertEquals(quiet.epochSecond, world.memory().held)
            // it reads again: what was left out comes in, whatever happened meanwhile
            world.clock.advance(Duration.ofMinutes(20))
            live(world, world.clock.now())
            assertTrue(world.importer.fillFromHealthConnect(own = true) > 100)
            assertEquals(0L, world.memory().held)
            val times =
                world.readings.all
                    .map { it.t }
                    .sorted()
            val widest = times.zipWithNext { a, b -> Duration.between(a, b) }.max()
            assertTrue("$widest", widest <= Duration.ofMinutes(40))
        }

    /** The newest reading there is to see (`ImportNoDataTest` in `:app` has *No data* itself, through the real alert runtime). */
    private fun World.newest(): Instant? =
        readings.all
            .filterNot(readings.earlier)
            .maxOfOrNull { it.t }

    /** #355: the source's readings of the clock from before are ahead of it, and none of them is its last one now. */
    @Test
    fun `after the clock is set back an import stops at the last reading there is to see`() =
        runBlocking {
            val world = World(now, dexcom(48, newest = 0))
            val seen = now - Duration.ofHours(2)
            live(world, seen)
            live(world, now + Duration.ofMinutes(30))
            world.readings.earlier = { !it.imported && it.t > seen }
            world.importer.importHealthConnect(world.rows())
            assertEquals(seen, world.newest())
            world.clock.advance(Duration.ofMinutes(16))
            assertEquals(0, world.importer.fillFromHealthConnect(own = true))
            // all it has is of the clock from before: nothing comes in until it reads
            val none = World(now, dexcom(48, newest = 0))
            live(none, now + Duration.ofMinutes(30))
            none.readings.earlier = { it.t > now }
            none.importer.importHealthConnect(none.rows())
            assertEquals(1, none.readings.all.size)
            none.clock.advance(Duration.ofMinutes(16))
            none.readings.earlier = { it.t == now + Duration.ofMinutes(30) }
            live(none, none.clock.now())
            assertTrue(none.importer.fillFromHealthConnect(own = true) > 500)
        }

    @Test
    fun `a start ahead of the clock lets nothing in`() {
        assertEquals(HistoryImportStore.LONG_AGO, HealthConnectHistory.limit(now, null, now.plusSeconds(60)))
        assertEquals(now - HistoryImport.NEWEST_AGE, HealthConnectHistory.limit(now, null, null))
        assertNull(HealthConnectHistory.held(now, null, null))
    }

    @Test
    fun `a fill says nothing, waits for its time and needs an import before it`() =
        runBlocking {
            val world = World(now, dexcom(48))
            live(world, now)
            assertEquals(0, world.importer.fillFromHealthConnect(own = true))
            world.importer.importHealthConnect(emptyList())
            world.health.turn(DEXCOM, true)
            assertEquals(0, world.importer.fillFromHealthConnect(own = true))
            world.clock.advance(Duration.ofMinutes(16))
            assertEquals(0, world.importer.fillFromHealthConnect(own = false))
            val card = world.importer.state.value
            assertEquals(48 * 12, world.importer.fillFromHealthConnect(own = true))
            assertEquals(card, world.importer.state.value)
            assertEquals(1, world.importer.changed.value)
            // and again finds nothing new
            world.clock.advance(Duration.ofMinutes(16))
            assertEquals(0, world.importer.fillFromHealthConnect(own = true))
            assertEquals(1, world.importer.changed.value)
        }

    @Test
    fun `out of the front a fill ends without counting as a look, and an import waits`() =
        runBlocking {
            val world = World(now, dexcom(48))
            live(world, now)
            world.importer.importHealthConnect(emptyList())
            world.health.turn(DEXCOM, true)
            world.clock.advance(Duration.ofMinutes(16))
            // left in the middle of the second page: what it answers isn't believed
            world.reader.before = { if (it == 2) world.reader.front = false }
            world.reader.pages = 0
            assertEquals(100, world.importer.fillFromHealthConnect(own = true))
            assertEquals(now.epochSecond, world.memory().looked)
            world.reader.before = {}
            world.onWait = { if (world.waited == 3) world.reader.front = true }
            world.importer.importHealthConnect(world.rows())
            assertEquals(3, world.waited)
            assertEquals(48 * 12 + 1, world.readings.all.size)
        }

    @Test
    fun `Stop keeps what came and isn't a look`() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Default + Job())
            val world = World(now, dexcom(48))
            val second = CompletableDeferred<Unit>()
            world.reader.before = {
                if (it == 2) {
                    second.complete(Unit)
                    awaitCancellation()
                }
            }
            world.importer.start(scope)
            world.importer.launchHealthConnect(world.rows())
            second.await()
            world.importer.stop()
            val stopped = world.importer.state.first { it is ImportState.Stopped } as ImportState.Stopped
            assertEquals(100, stopped.tally.readings)
            assertEquals(100, world.readings.all.size)
            assertEquals(0L, world.memory().looked)
            assertTrue(
                world.health.choice
                    .first()
                    .unfinished,
            )
            assertEquals(
                LastImport.Outcome.Stopped,
                world.importer.lastImport
                    .first { it != null }
                    ?.outcome,
            )
            // the row says the app is on, so its holes fill, although no look ever ended
            world.reader.before = {}
            live(world, now)
            assertTrue(world.importer.fillFromHealthConnect(own = true) > 0)
            // and the rest comes with an import to its end
            world.importer.importHealthConnect(world.rows())
            assertEquals(48 * 12 + 1, world.readings.all.size)
            assertFalse(
                world.health.choice
                    .first()
                    .unfinished,
            )
            scope.cancel()
        }

    @Test
    fun `a refusal and a silence each say so, and what came stays`() =
        runBlocking {
            for ((error, why) in listOf(
                HealthReadException(HealthReadException.ERROR_SECURITY) to ImportFailure.Refused,
                SecurityException("no") to ImportFailure.Refused,
                HealthReadException(HealthConnectSync.ERROR_RATE_LIMIT) to ImportFailure.Unavailable,
            )) {
                val world = World(now, dexcom(48))
                world.reader.before = { if (it == 3) world.reader.fail = error }
                world.importer.importHealthConnect(world.rows())
                val failed = world.importer.state.value as ImportState.Failed
                assertEquals(why, failed.why)
                assertEquals(200, failed.tally.readings)
                assertEquals(0L, world.memory().looked)
            }
        }

    @Test
    fun `the Google Play version reads only what Sukrara saved, whatever is allowed`() =
        runBlocking {
            val world = World(now, dexcom(48), otherApps = false)
            assertEquals(HcAccess.Own, HealthConnectHistory.access(world.health.permissions.value!!, refused = false))
            live(world, now)
            world.importer.importHealthConnect(world.rows().map { it.copy(app = HealthConnectHistory.OWN) })
            // nothing comes in by itself
            world.clock.advance(Duration.ofHours(1))
            assertEquals(0, world.importer.fillFromHealthConnect(own = true))
        }

    @Test
    fun `another person's glucose forgets the apps`() =
        runBlocking {
            val world = World(now, dexcom(48))
            world.importer.importHealthConnect(world.rows())
            world.importer.leavePerson()
            assertEquals("", world.apps())
            assertEquals(HcMemory(), world.memory())
            assertNull(world.importer.lastImport.first())
        }

    @Test
    fun `no app is on before the person turns it on`() =
        runBlocking {
            val world = World(now, dexcom(48))
            for (row in world.rows()) {
                assertFalse(
                    world.health.choice
                        .first()
                        .on(row),
                )
            }
            assertEquals(0, world.importer.fillFromHealthConnect(own = true))
            assertTrue(HcChoice(true, setOf(DEXCOM)).on(HcApp(DEXCOM, HcKind.Sensor, 20, now, now)))
            assertEquals(setOf("a", "b"), HealthConnectImport.parse(HealthConnectImport.format(setOf("b", "a"))))
            assertEquals(emptySet<String>(), HealthConnectImport.parse(""))
        }

    // MARK: deleting what came in

    /** The child's Dexcom app on a parent's phone, noticed after the import: the whole way, and back. */
    @Test
    fun `what was deleted doesn't come back by itself, and importing again brings it`() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Unconfined + Job())
            val world = World(now, dexcom(48))
            live(world, now)
            world.importer.start(scope)
            world.importer.launchHealthConnect(world.rows())
            assertTrue(world.importer.state.first { it !is ImportState.Running && it != ImportState.Idle } is ImportState.Done)
            assertEquals(48 * 12, world.importer.fromHealthConnect().count)
            world.importer.lastImport.first { it != null }

            world.deleted()
            assertEquals(HistoryImporter.Deletion.None, world.importer.deletion.value)
            assertEquals(listOf(SourceId.DexcomG7), world.readings.all.map { it.source })
            // neither the card nor the last import speaks of them any more
            assertEquals(ImportState.Idle, world.importer.state.value)
            assertNull(world.importer.lastImport.first())
            assertEquals("", world.apps())
            assertEquals(HcMemory(), world.memory())
            world.clock.advance(Duration.ofHours(1))
            assertEquals(0, world.importer.fillFromHealthConnect(own = true))
            assertEquals(1, world.readings.all.size)

            world.importer.importHealthConnect(world.rows())
            assertEquals(48 * 12, world.importer.fromHealthConnect().count)
            scope.cancel()
        }

    @Test
    fun `a deletion that fails says so, leaves every app off, and works the next time`() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Unconfined + Job())
            val world = World(now, dexcom(48))
            world.importer.start(scope)
            world.importer.importHealthConnect(world.rows())
            world.store.beforeDelete = { throw IllegalStateException("full") }
            world.deleted()
            assertEquals(HistoryImporter.Deletion.Failed, world.importer.deletion.value)
            assertEquals("", world.apps())
            assertEquals(48 * 12, world.importer.fromHealthConnect().count)
            world.store.beforeDelete = {}
            world.deleted()
            assertEquals(HistoryImporter.Deletion.None, world.importer.deletion.value)
            assertEquals(0, world.importer.fromHealthConnect().count)
            scope.cancel()
        }

    @Test
    fun `another import's outcome stays when what came from Health Connect goes`() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Unconfined + Job())
            val world = World(now, dexcom(48))
            world.importer.importHealthConnect(world.rows())
            world.importer.start(scope)
            world.importer.launchFile({ null })
            val file = world.importer.lastImport.first { it != null }
            world.deleted()
            assertEquals(file, world.importer.lastImport.first())
            assertTrue(world.importer.state.value is ImportState.Failed)
            scope.cancel()
        }

    // MARK: Health Connect changing its mind, or silent

    /** Writing stays allowed: Health Connect then answers with Sukrara's own records and no error. */
    @Test
    fun `reading taken away in the middle is never a whole import`() =
        runBlocking {
            val world = World(now, dexcom(48))
            val rows = world.rows()
            world.reader.before = { if (it == 3) world.reader.allowed = HcPermissions(available = true, write = true) }
            world.importer.importHealthConnect(rows)
            val failed = world.importer.state.value as ImportState.Failed
            assertEquals(ImportFailure.Refused, failed.why)
            assertEquals(0L, world.memory().looked)
            assertTrue(world.memory().unfinished)
            // Sukrara's own need no more than the permission to write
            assertTrue(world.health.read(HealthConnectHistory.OWN) {})
        }

    @Test
    fun `an answer that never comes ends the import and frees the next fill`() =
        runBlocking {
            val world = World(now, dexcom(48))
            live(world, now)
            val rows = world.rows()
            world.reader.before = { if (it == 2) awaitCancellation() }
            withTimeout(20_000) { world.importer.importHealthConnect(rows) }
            assertEquals(ImportFailure.Unavailable, (world.importer.state.value as ImportState.Failed).why)
            world.reader.before = {}
            assertTrue(world.importer.fillFromHealthConnect(own = true) > 0)
        }

    /** What is too new comes in later only when something fills by itself. */
    @Test
    fun `left for later is said only with another app on`() =
        runBlocking {
            for ((app, otherApps, later) in listOf(
                Triple(DEXCOM, true, true),
                Triple(HealthConnectHistory.OWN, true, false),
                Triple(HealthConnectHistory.OWN, false, false),
            )) {
                val world = World(now, dexcom(2, newest = 0).map { it.copy(app = app) }, otherApps)
                world.importer.importHealthConnect(world.rows())
                val tally = (world.importer.state.value as ImportState.Done).tally
                assertTrue(tally.tooNew > 0)
                assertEquals("$app $otherApps", later, tally.later)
            }
        }

    /** History, so the lowest rank: a source's own reading always replaces it. */
    @Test
    fun `its readings rank as imported`() {
        assertEquals(ReadingRank.of(ImportSource.Tidepool.readings), ReadingRank.of(ImportSource.HealthConnect.readings))
    }

    private companion object {
        const val DEXCOM = "com.dexcom.g7"
    }
}

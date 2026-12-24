// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.data.DataModule
import app.mauri.sukrara.core.data.Retention
import app.mauri.sukrara.core.data.db.SukraraDatabase
import app.mauri.sukrara.core.model.DefaultDispatchers
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SystemClock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.time.Duration
import java.time.Instant

/** The process as it ships, by the real time: its start, its beat, its rings and its ends (docs/67 "A run", "When one of them dies"). */
class ProcessTest {
    @get:Rule val folder = TemporaryFolder()

    private val dir by lazy { folder.newFolder("with space ñ") }

    private fun theirs(
        server: FakeLibreLinkUp,
        hears: (Ring) -> Heard? = { Heard.SUKRARA },
    ) = LogicProcess(dir, "--llu", server.url, hears = hears)

    private fun LogicProcess.signIn() {
        assertNull(ask { Choose(it, "theirs", "libreLinkUp", same = false, history = history) })
        assertNull(ask { SignIn(it, "libreLinkUp", "ana@example.com", "right") })
    }

    private fun Ring.isLow() = kind == "low" && sound

    @Test fun startBeatAndQuit() =
        LogicProcess(dir).use { p ->
            assertTrue(p.await("anything", 10) { true }.m is Hello)
            val ready = p.ready()
            val before = p.got.filter { it.at < ready.at }.map { it.m }
            for (state in listOf(Glucose::class, Why::class, Readings::class, Alerts::class, Link::class, Plan::class)) {
                assertTrue("no $state before ready: $before", before.any { state.isInstance(it) })
            }
            assertTrue(before.any { it is Beat && it.starting != null })
            println("START: ready after ${p.ms(ready)} ms, nothing set up; longest silence ${p.longestSilence(ready)} ms")
            var last = p.await("beat") { it is Beat && it.ran != null }
            repeat(3) {
                val next = p.await("beat", 7) { it is Beat && it.ran != null }
                assertTrue("beats ${(next.at - last.at) / 1_000_000} ms apart", next.at - last.at < 6_500_000_000)
                assertTrue(System.currentTimeMillis() / 1000 - (next.m as Beat).ran!! < 65)
                last = next
            }
            println("MEMORY, nothing set up: ${p.memory()}")
            // what it doesn't know is refused, half a line changes nothing
            p.line("""{"m":"draw","q":901}""")
            assertEquals("unknown", (p.await("refusal") { it is Failed && it.q == 901 }.m as Failed).why)
            p.line("""{"m":"mute","q":902,"si""")
            assertNull(p.ask(1) { Sleeps(it) })
            assertNull(p.ask { Mute(it, "low", 30) })
            assertNull(p.ask { Unmute(it, "low") })
            val t = System.nanoTime()
            assertNull(p.ask(2) { Quit(it) })
            assertEquals(0, p.ended(3))
            println("QUIT: ${(System.nanoTime() - t) / 1_000_000} ms")
        }

    /** The native libraries stand in the folder: nothing is unpacked to the temporary files (only on Windows can a test move those). */
    @Test fun nothingIsUnpacked() {
        val natives = File(LogicProcess.KIT, "native").list().orEmpty().map { it.lowercase() }
        for (one in listOf("jnidispatch", "nostr_sdk_ffi", "sqlitejni")) assertTrue("no $one in $natives", natives.any { one in it })
        val temporary = folder.newFolder("temporary")
        LogicProcess(dir, "--relay", "ws://127.0.0.1:9", temporary = temporary).use { p ->
            p.ready()
            assertNull(p.ask { Choose(it, "theirs", "sukrara", history = p.history) })
            p.await("beat") { it is Beat && it.ran != null }
        }
        assertEquals(emptyList<String>(), temporary.list().orEmpty().toList())
    }

    /** What the window can't tell by `alerts` to have ended while no logic ran is cleared before `ready`, and nothing else. */
    @Test fun whatEndedMeanwhileIsCleared() =
        LogicProcess(dir).use { p ->
            val ready = p.ready()
            val cleared = p.got.filter { it.at < ready.at }.mapNotNull { (it.m as? Clear)?.slot }
            val pump = listOf("stopped", "blocked", "empty", "insulin_low", "battery_low", "automation", "bg").map { "pump_$it" }
            assertEquals(pump + "sensor_ended" + "high_check", cleared)
        }

    /**
     * A disk with 90 days, an account whose server never answers, a connection that is there: each state goes out before `ready`,
     * whole, for nobody asks again.
     */
    @Test fun everyStateBeforeReady() =
        FakeLibreLinkUp().use { server ->
            fill(90)
            theirs(server).use { p ->
                p.ready()
                p.signIn()
                p.await("a reading") { it is Glucose && it.reading != null }
                assertNull(p.ask { Quit(it) })
                p.ended(3)
            }
            server.slow = 60_000
            theirs(server).use { p ->
                val ready = p.ready()
                val before = p.got.filter { it.at < ready.at }.map { it.m }
                for (state in listOf(Glucose::class, Why::class, Sensor::class, Alerts::class, Link::class, WearerShares::class, Sources::class, Plan::class)) {
                    assertTrue("no $state before ready", before.any { state.isInstance(it) })
                }
                assertTrue(before.any { it is Readings && it.list.isNotEmpty() })
                assertEquals(Chosen("theirs", "libreLinkUp"), before.filterIsInstance<Sources>().single().chosen)
                assertEquals("ana@example.com", before.filterIsInstance<Sources>().single().list.first().account)
                println("SLOW: ready after ${p.ms(ready)} ms with a server that doesn't answer")
            }
        }

    /** Another person while the older days are still going out: from the new history's first line on, no line of the one before. */
    @Test fun anotherPersonEndsTheOldHistory() =
        FakeLibreLinkUp().use { server ->
            fill(90)
            theirs(server).use { p ->
                p.ready()
                p.signIn()
                p.await("a reading") { it is Glucose && it.reading != null }
                assertNull(p.ask { Quit(it) })
                p.ended(3)
            }
            theirs(server).use { p ->
                p.ready()
                assertNull(p.ask { Choose(it, "yours", "libreLinkUp", same = false, history = p.history) })
                val first = p.rows()
                Thread.sleep(8_000)
                val sent = p.got.mapNotNull { it.m as? Readings }
                val numbers = sent.map { it.history }
                assertEquals("a line of an older history after a newer one: $numbers", numbers.sorted(), numbers)
                // the window ignores a number it has replaced: each stands for one history, in one piece
                assertEquals(numbers.distinct().size, numbers.zipWithNext().count { (a, b) -> a != b } + 1)
                assertTrue("no new history: $numbers", numbers.last() > numbers.first())
                val old = sent.filter { it.history == numbers.first() }.sumOf { it.list.size }
                val new = sent.filter { it.history == numbers.last() }.flatMap { it.list }
                println("ANOTHER PERSON: $old rows of the one before had gone out, $first at the answer; ${new.size} of the new one")
                assertTrue("the older days had all gone out: nothing was cut off", old < 129_000)
                assertTrue("${new.size} rows of the person before", new.size < 100)
            }
        }

    /** An answer about readings that have given way to others meanwhile does nothing, nor does one that names none. */
    @Test fun anAnswerAboutTheReadingsBefore() =
        FakeLibreLinkUp().use { server ->
            theirs(server).use { p ->
                p.ready()
                p.signIn()
                p.await("a reading") { it is Glucose && it.reading != null }
                val old = p.history!!
                assertNull(p.ask { Choose(it, "yours", "libreLinkUp", same = false, history = old) })
                // its first line may come before the answer, which `ask` reads past
                val end = System.nanoTime() + 30_000_000_000
                while (p.history == old && System.nanoTime() < end) Thread.sleep(50)
                assertTrue("still history $old", p.history!! > old)

                fun chosen() = p.got.mapNotNull { it.m as? Sources }.last().chosen
                assertEquals("changed", p.ask { Choose(it, "theirs", "libreLinkUp", same = false, history = old) })
                assertEquals("changed", p.ask { Choose(it, "theirs", "libreLinkUp", same = false) })
                assertEquals("changed", p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.PATIENT, history = old) })
                Thread.sleep(1_000)
                assertEquals(Chosen("yours", "libreLinkUp"), chosen())
            }
        }

    /** The account that was there, or none, is there again, whether the sign-in was on its way or had just succeeded. */
    @Test fun aSignInCalledOff() =
        FakeLibreLinkUp().use { server ->
            theirs(server).use { p ->
                p.ready()
                assertNull(p.ask { Choose(it, "theirs", "libreLinkUp", same = false, history = p.history) })
                server.slow = 2_000
                p.send(SignIn(700, "libreLinkUp", "ana@example.com", "right"))
                Thread.sleep(500)
                assertNull(p.ask { CancelSignIn(it, "libreLinkUp") })
                val answer = p.got.map { it.m }.single { it is Failed && it.q == 700 }
                assertEquals(Failed(700, "cancelled"), answer)
                Thread.sleep(6_000)

                fun account() = p.got.mapNotNull { it.m as? Sources }.last().list.first { it.kind == "libreLinkUp" }
                assertNull("a late success signed in", account().account)
                assertTrue(p.got.none { (it.m as? Glucose)?.reading != null })
                // it had just succeeded
                server.slow = 0
                assertNull(p.ask { SignIn(it, "libreLinkUp", "ana@example.com", "right") })
                assertNull(p.ask { CancelSignIn(it, "libreLinkUp") })
                Thread.sleep(1_500)
                assertNull(account().account)
                // the one before is back
                assertNull(p.ask { SignIn(it, "libreLinkUp", "ana@example.com", "right") })
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.PATIENT, history = p.history) })
                server.slow = 1_000
                p.send(SignIn(701, "libreLinkUp", "bea@example.com", "right"))
                Thread.sleep(300)
                assertNull(p.ask { CancelSignIn(it, "libreLinkUp") })
                Thread.sleep(3_000)
                assertEquals("ana@example.com", account().account)
                assertEquals(FakeLibreLinkUp.PATIENT, account().reads)
                assertNull(p.ask { CancelSignIn(it, "libreLinkUp") }) // nothing to call off
            }
        }

    @Test fun anotherVersion() =
        LogicProcess(dir, version = VERSION + 1).use { p ->
            assertTrue(p.await("hello", 10) { true }.m is Hello)
            assertEquals(77, p.ended(5))
        }

    @Test fun theWindowGone() =
        LogicProcess(dir).use { p ->
            p.ready()
            p.process.outputStream.close()
            assertEquals(0, p.ended(5))
        }

    @Test fun endsBeforeReady() =
        LogicProcess(dir).use { p ->
            p.await("hello", 10) { it is Hello }
            p.send(Ends(1))
            assertNotNull(p.awaitOrNull(3) { it is Ok })
            assertEquals(0, p.ended(3))
        }

    /** `rang` goes past a `mute` that waits for the ring: the person's mute is done at once, not after the 3 s nobody would answer. */
    @Test fun rangGoesPastAMute() =
        FakeLibreLinkUp().use { server ->
            server.mgdl = 60
            theirs(server) { null }.use { p ->
                p.ready()
                p.signIn()
                val ring = p.await("ring", 90) { it is Ring && it.isLow() }
                p.send(Mute(500, "low", 30))
                Thread.sleep(300)
                val t = System.nanoTime()
                p.heard(ring.m as Ring)
                val ok = p.await("the mute's answer") { it is Ok && it.q == 500 }
                println("RANG past a mute: the mute is done ${(ok.at - t) / 1_000_000} ms after it, ${(ok.at - ring.at) / 1_000_000} ms after the ring")
                assertTrue("the mute waited ${(ok.at - t) / 1_000_000} ms", ok.at - t < 1_500_000_000)
            }
        }

    /** Nobody hears it: it rings again within a minute (a new reading brings it earlier, never in the first 10 s), and again after a process that died before it was heard; once heard it doesn't. */
    @Test fun nobodyHearsIt() =
        FakeLibreLinkUp().use { server ->
            server.mgdl = 60
            var id = ""
            theirs(server) { Heard.NOBODY }.use { p ->
                p.ready()
                p.signIn()
                val first = p.await("ring", 90) { it is Ring && it.isLow() }
                val again = p.await("the ring again", 80) { it is Ring && it.isLow() }
                id = (first.m as Ring).id
                assertEquals(id, (again.m as Ring).id)
                println("NOBODY heard: again after ${(again.at - first.at) / 1_000_000} ms")
                assertTrue("${again.at - first.at} ns", again.at - first.at in 9_000_000_000..75_000_000_000)
            }
            // killed there; no answer at all this time
            theirs(server) { null }.use { p ->
                val ring = p.await("the ring after a kill", 90) { it is Ring && it.isLow() }
                println("KILLED before it was heard: rings ${p.ms(ring)} ms after the new start")
                assertEquals(id, (ring.m as Ring).id)
            }
            theirs(server).use { p ->
                p.await("the ring after another kill", 90) { it is Ring && it.isLow() }
                Thread.sleep(1_500) // heard, and saved
            }
            staysQuiet(server)
        }

    /** After a start one that was heard before shows without a sound, and has nothing to answer. */
    private fun staysQuiet(server: FakeLibreLinkUp) =
        theirs(server).use { p ->
            p.ready()
            val ring = p.awaitOrNull(45) { it is Ring && it.isLow() }
            assertNull("heard before, and rings again: ${ring?.m}", ring)
            assertTrue(p.got.any { g -> (g.m as? Ring)?.let { it.kind == "low" && !it.sound && it.q == null } == true })
        }

    /** Windows' own sound counts as heard, also when Do Not Disturb kept it quiet: no second ring, not by a new start either. */
    @Test fun windowsHeardIt() =
        FakeLibreLinkUp().use { server ->
            server.mgdl = 60
            theirs(server) { Heard.WINDOWS }.use { p ->
                p.ready()
                p.signIn()
                p.await("ring", 90) { it is Ring && it.isLow() }
                assertNull(p.awaitOrNull(70) { it is Ring && it.isLow() })
            }
            staysQuiet(server)
        }

    /** The PC was said to sleep and never did, or nobody says that it woke: a low rings all the same. */
    @Test fun aSleepThatNeverCame() =
        FakeLibreLinkUp().use { server ->
            theirs(server).use { p ->
                p.ready()
                p.signIn()
                p.await("a reading", 30) { it is Glucose && it.reading?.mgdl == 120 }
                assertNull(p.ask(1) { Sleeps(it) })
                server.mgdl = 60
                p.await("the ring", 130) { it is Ring && it.isLow() }
                println("MEMORY, following LibreLinkUp: ${p.memory()}")
            }
        }

    /** Every reading of 90 days, one a minute, in the logic's own database. */
    private fun fill(days: Long): Int {
        val now = Instant.now().epochSecond / 60 * 60
        val data = DataModule(DesktopStorage(dir) { error(it) }, "test", DefaultDispatchers, SystemClock, Retention(), DesktopSecretBox(File(dir, "keys"), KeyLock.None)) { true }
        var n = 0
        runBlocking {
            for (day in days downTo 1) {
                val from = now - day * 86_400
                data.readings.upsert((0 until 1_440).map { i -> Reading(Instant.ofEpochSecond(from + i * 60), 100 + i % 60, null, SourceId.LibreLinkUp) })
                n += 1_440
            }
            data.database.close()
        }
        return n
    }

    private fun LogicProcess.rows() = got.mapNotNull { it.m as? Readings }.let { all -> all.filter { it.history == all.last().history }.sumOf { it.list.size } }

    /** Waits until no more readings come, 60 s at most: ms since the start. */
    private fun LogicProcess.all(least: Int): Long {
        val end = System.nanoTime() + 90_000_000_000
        while (rows() < least && System.nanoTime() < end) Thread.sleep(100)
        return (System.nanoTime() - began) / 1_000_000
    }

    @Test fun ninetyDaysThenDamaged() {
        val t = System.nanoTime()
        val n = fill(90)
        val db = File(dir, "databases/${SukraraDatabase.FILE}")
        println("FILLED: $n readings in ${Duration.ofNanos(System.nanoTime() - t).toMillis()} ms, ${db.length() / 1024} KB")
        LogicProcess(dir).use { p ->
            val ready = p.ready(120)
            println("90 DAYS: ready with 14 after ${p.ms(ready)} ms, ${p.rows()} rows; longest silence ${p.longestSilence(ready)} ms")
            println("90 DAYS: all ${p.all(n - 1_500)} ms after the start, ${p.rows()} rows")
            assertTrue("${p.rows()} of $n", p.rows() > n - 1_500)
            println("MEMORY, 90 days sent: ${p.memory()}")
            Thread.sleep(12_000)
            println("MEMORY, 12 s later: ${p.memory()}")
            assertNull(p.ask { Quit(it) })
            p.ended(3)
        }
        RandomAccessFile(db, "rw").use { f ->
            f.seek(f.length() / 2 / 4_096 * 4_096)
            f.write(ByteArray(4_096) { 0x5a })
        }
        broughtBack("DAMAGED", n)
        // a query found it, and the look at the start sees nothing wrong: set aside all the same
        File(dir, "databases/damaged-${SukraraDatabase.FILE}").createNewFile()
        broughtBack("DAMAGED by a query", n)
        LogicProcess(dir).use { p ->
            p.ready()
            assertTrue("told again: ${p.got.map { it.m }.filter { it is Damaged }}", p.got.none { it.m is Damaged })
        }
    }

    private fun broughtBack(
        what: String,
        n: Int,
    ) = LogicProcess(dir).use { p ->
        val ready = p.ready()
        println("$what: ready after ${p.ms(ready)} ms; longest silence ${p.longestSilence(ready)} ms")
        assertTrue(p.longestSilence(ready) < 5_000)
        val all = p.all(n - 3_000)
        println("$what: ${p.rows()} of $n rows back $all ms after the start; ${File(dir, "databases").list()?.sorted()}")
        assertEquals(listOf(Damaged("readings")), p.got.map { it.m }.filterIsInstance<Damaged>())
        assertTrue("${p.rows()} of $n", p.rows() > n - 3_000)
        Thread.sleep(11_000) // noted as done, and some beats
        val beats = p.got.filter { it.at > ready.at && it.m is Beat }.map { it.at }
        println("$what, BEATS: at most ${beats.zipWithNext { a, b -> b - a }.maxOrNull()?.div(1_000_000)} ms apart meanwhile")
        assertNull(p.ask { Quit(it) })
        p.ended(3)
    }
}

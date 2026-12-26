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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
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
            println("START: ready after ${p.ms(ready)} ms, nothing set up; longest silence ${p.longestSilence(ready)}")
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
                for (state in listOf(Glucose::class, Why::class, Sensor::class, Pump::class, Treatments::class, Flow::class, Alerts::class, Link::class, WearerShares::class, Sources::class, Plan::class, Saves::class)) {
                    assertTrue("no $state before ready", before.any { state.isInstance(it) })
                }
                assertTrue(before.any { it is Readings && it.list.isNotEmpty() })
                assertEquals(Chosen("theirs", "libreLinkUp"), before.filterIsInstance<Sources>().single().chosen)
                assertEquals("ana@example.com", before.filterIsInstance<Sources>().single().list.first().account)
                println("SLOW: ready after ${p.ms(ready)} ms with a server that doesn't answer")
            }
        }

    /** For the export: every reading once, in pieces that fit, and none of somebody else's. */
    @Test fun everyStoredReading() =
        FakeLibreLinkUp().use { server ->
            fill(90)
            theirs(server).use { p ->
                p.ready()
                p.signIn()
                p.await("a reading") { it is Glucose && it.reading != null }

                fun piece(since: Long, history: Int?): StoredReadings? {
                    val why = p.ask { Stored(it, since, history) }
                    if (why != null) return null.also { assertEquals("changed", why) }
                    return Wire.decodeFromJsonElement(StoredReadings.serializer(), p.got.mapNotNull { it.m as? Ok }.last { it.result != null }.result!!)
                }
                val all = ArrayList<Long>()
                var pieces = 0
                var next: Long? = 0
                while (next != null) {
                    val some = checkNotNull(piece(next, p.history)) { "changed" }
                    all += some.list.map { it[0].jsonPrimitive.long }
                    pieces++
                    next = some.next
                }
                println("STORED: ${all.size} readings in $pieces pieces")
                assertTrue("${all.size}", all.size in 129_000..131_500 && pieces in 2..4)
                assertEquals("each once, the oldest first", all.distinct().sorted(), all)
                server.two = true
                val hers = p.history!!
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.BEA, same = false, history = hers) })
                assertNull("somebody else's", piece(0, hers))
                assertTrue(piece(0, p.history)!!.list.size < 1_000)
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
            server.two = true
            theirs(server).use { p ->
                p.ready()
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.BEA, same = false, history = p.history) })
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
                server.two = true
                val old = p.history!!
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.BEA, same = false, history = old) })
                // its first line came before the answer
                assertTrue("still history $old", p.history!! > old)
                assertEquals("changed", p.ask { Choose(it, "yours", "libreLinkUp", same = false, history = old) })
                assertEquals("changed", p.ask { Choose(it, "yours", "libreLinkUp", same = false) })
                assertEquals("changed", p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.PATIENT, history = old) })
                Thread.sleep(1_000)
                assertEquals(FakeLibreLinkUp.BEA, p.sources().list.first { it.kind == "libreLinkUp" }.reads)
            }
        }

    /** The same person's history goes out anew when their trend is worked out in another way: it is theirs still, and no answer is refused for it. */
    @Test fun anAnswerAboutTheSamePersonsReadingsSentAnew() =
        FakeLibreLinkUp().use { server ->
            theirs(server).use { p ->
                p.ready()
                p.signIn()
                p.await("a reading") { it is Glucose && it.reading != null }
                for (trend in listOf("smooth", "quick")) {
                    val old = p.history!!
                    val how = mapOf("glucose.trendSame" to JsonPrimitive("off"), "glucose.trend" to JsonPrimitive(trend))
                    assertNull(p.ask { SetSettings(it, JsonObject(how)) })
                    // it may have come before the answer
                    val end = System.nanoTime() + 15_000_000_000
                    while (p.history!! == old && System.nanoTime() < end) Thread.sleep(50)
                    assertTrue("sent anew", p.history!! > old)
                    assertNull(p.ask { Choose(it, "theirs", "libreLinkUp", same = true, history = old) })
                }
                // none of hers is right once another person's is here
                val hers = p.history!!
                server.two = true
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.BEA, same = false, history = hers) })
                for (number in listOf(hers, hers - 1)) {
                    assertEquals("changed", p.ask { Choose(it, "theirs", "libreLinkUp", same = false, history = number) })
                }
            }
        }

    private fun LogicProcess.sources() = got.mapNotNull { it.m as? Sources }.last()

    /** The values of the history that the window has now. */
    private fun LogicProcess.values() =
        got.mapNotNull { it.m as? Readings }.let { all -> all.filter { it.history == all.last().history }.flatMap { it.list } }.map { it[1].jsonPrimitive.int }.toSet()

    /** The rows come a moment after the value. */
    private fun LogicProcess.awaitValues(all: Set<Int>) {
        val end = System.nanoTime() + 15_000_000_000
        while (values() != all && System.nanoTime() < end) Thread.sleep(50)
        assertEquals(all, values())
    }


    /**
     * Two people, each with a history of their own: whoever isn't read is kept, nobody's reading is among another's, and who comes
     * back finds everything, also after a new start and one that is killed as it changes. Nobody is picked among several.
     */
    @Test fun twoPeopleApart() {
        val ana = 100..199
        fill(3)
        FakeLibreLinkUp().use { server ->
            server.two = true
            var anas = ""
            theirs(server).use { p ->
                p.ready()
                p.signIn()
                Thread.sleep(3_000)
                assertTrue("picked by itself", p.got.none { (it.m as? Glucose)?.reading?.mgdl == 120 && (it.m as Glucose).name != null })
                assertNull(p.sources().list.first().reads)
                assertEquals(2, p.sources().list.first().people.size)
                assertTrue(p.sources().keepsApart)
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.PATIENT, same = true, history = p.history) })
                p.shows(120)
                assertTrue("${p.rows()}", p.rows() > 4_000)
                // Bea, whom nobody said anything of: apart
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.BEA, history = p.history) })
                p.shows(FakeLibreLinkUp.BEAS)
                p.awaitValues(setOf(FakeLibreLinkUp.BEAS))
                val kept = p.sources().kept.single()
                assertEquals("libreLinkUp" to "Ana", kept.kind to kept.name?.substringBefore(' '))
                anas = kept.id
                assertEquals("unknown", p.ask { DeleteKept(it, "9") })
            }
            // it was killed; Bea is still who is read
            theirs(server).use { p ->
                p.ready()
                p.awaitValues(setOf(FakeLibreLinkUp.BEAS))
                assertEquals(anas, p.sources().kept.single().id)
                p.send(Patient(800, "libreLinkUp", FakeLibreLinkUp.PATIENT, history = p.history))
                Thread.sleep(30)
            }
            // killed as it changed: one or the other, never both
            theirs(server).use { p ->
                p.ready()
                val now = p.values()
                assertTrue("mixed: $now", now == setOf(FakeLibreLinkUp.BEAS) || now.all { it in ana })
                // the change that was cut off may be done only now, behind `ready`: then the window asks anew
                val answer = p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.PATIENT, history = p.history) }
                if (answer != null) {
                    assertEquals("changed", answer)
                    assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.PATIENT, history = p.history) })
                }
                p.shows(120)
                assertTrue("${p.values()}", p.values().all { it in ana })
                assertTrue("${p.rows()} rows of hers came back", p.rows() > 4_000)
                val bea = p.sources().kept.single()
                assertEquals("Bea", bea.name?.substringBefore(' '))
                assertNull(p.ask { DeleteKept(it, bea.id) })
                assertEquals(emptyList<KeptHistory>(), p.sources().kept)
                assertEquals(listOf(anas), File(dir, "histories").list()?.toList())
                println("APART: ${p.rows()} rows of the first person back")
            }
        }
    }

    /** With both copies of the index lost, nothing is shown as anybody's and nothing is gone. */
    @Test fun theIndexLost() {
        fill(2)
        for (f in listOf("histories", "histories-backup")) File(dir, "files/state").apply { mkdirs() }.resolve("$f.json").writeText("{")
        LogicProcess(dir).use { p ->
            p.ready()
            assertEquals(0, p.rows())
            assertEquals(listOf("1"), p.sources().kept.map { it.id })
            assertEquals(setOf("1", "2"), File(dir, "histories").list()?.toSet())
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

    /** The folder without one of its native libraries: it says so by its end, at once, not by a silence. */
    @Test fun aLibraryMissing() {
        val kit = folder.newFolder("kit")
        LogicProcess.KIT.copyRecursively(kit, overwrite = true)
        File(kit, "bin/java").setExecutable(true)
        val gone = File(kit, "native").listFiles().orEmpty().filter { "sqlitejni" in it.name.lowercase() }
        assertTrue(gone.isNotEmpty() && gone.all { it.delete() })
        LogicProcess(dir, kit = kit).use { assertEquals(1, it.ended(20)) }
    }

    /** The test build takes no server but this PC's. */
    @Test fun noOtherServer() {
        for (wrong in listOf("https://api.libreview.io", "http://192.168.1.4:80", "http://127.0.0.1.example.com:80", "http://a@127.0.0.1:80", "nonsense")) {
            LogicProcess(folder.newFolder(), "--llu", wrong).use { assertEquals(wrong, 1, it.ended(20)) }
        }
        LogicProcess(folder.newFolder(), "--relay", "wss://relay.example.com").use { assertEquals(1, it.ended(20)) }
        // none named: the source has nobody to ask, and an invite no relay
        LogicProcess(dir).use { p ->
            p.ready()
            assertNull(p.ask { Choose(it, "yours", "libreLinkUp", history = p.history) })
            assertEquals("unreachable", p.ask { SignIn(it, "libreLinkUp", "made-up@example.com", "right") })
            assertEquals("offline", p.ask(120) { Invite(it, "https://sukrara.mauri.app/join#" + "A".repeat(32)) })
        }
    }

    @Test fun whateverAsksElsewhere() {
        for (host in listOf("https://api.libreview.io/", "wss://relay.example.com/", "http://192.168.1.4/")) {
            assertEquals(java.net.InetSocketAddress("127.0.0.1", 9), TestServers.OnlyThisPc.select(java.net.URI(host)).single().address())
        }
        assertEquals(java.net.Proxy.NO_PROXY, TestServers.OnlyThisPc.select(java.net.URI("http://127.0.0.1:8080/")).single())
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
            // the window waits 1 s when Windows ends the session and 2 s for a quit, and ends it then: nothing was taken from the person before
            // `ready`. It has only just begun here, so it takes 0.6 to 4 s on a PC, by what else runs there; that it answers and goes is what counts
            val hello = p.await("hello") { it is Hello }
            p.send(Ends(1))
            val ok = p.await("its answer") { it is Ok }
            println("ENDS before it is ready: answers after ${(ok.at - hello.at) / 1_000_000} ms")
            assertEquals(0, p.ended(PATIENCE_S))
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

    /** Told as heard while it waited behind another's sound, and then the speakers went: it rings once there are some, not at its repeat. */
    @Test fun itsTurnNeverCame() =
        FakeLibreLinkUp().use { server ->
            server.mgdl = 60
            theirs(server).use { p ->
                p.ready()
                p.signIn()
                val first = p.await("ring", 90) { it is Ring && it.isLow() }
                Thread.sleep(2_000)
                p.heard(first.m as Ring, Heard.NOBODY, "no_device")
                assertNull("no speakers, and it is tried", p.awaitOrNull(12) { it is Ring && it.isLow() })
                p.send(Audible)
                val again = p.await("the ring again", 5) { it is Ring && it.isLow() }
                assertEquals(first.m.id, (again.m as Ring).id)
            }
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

    /** For the tests themselves: a sign-in is at times answered after their low has rung, and that ring is still there for who waits for it. */
    @Test fun aQuestionNeverReadsPastARing() =
        FakeLibreLinkUp().use { server ->
            server.mgdl = 60
            theirs(server).use { p ->
                p.ready()
                p.signIn()
                val end = System.nanoTime() + 90_000_000_000
                while (p.got.none { g -> (g.m as? Ring)?.isLow() == true } && System.nanoTime() < end) Thread.sleep(20)
                assertNull(p.ask { Opened(it) })
                p.await("the ring from before the question", 1) { it is Ring && it.isLow() }
                assertNull("and only once", p.awaitOrNull(1) { it is Ring && it.isLow() })
            }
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
        val storage = DesktopStorage(dir) { error(it) }
        val data = DataModule(storage, "test", DefaultDispatchers, SystemClock, Retention(), DesktopSecretBox(File(dir, "keys"), KeyLock.None)) { true }
        var n = 0
        fun index(name: String) = data.typedStore(name, HistoryIndex.serializer(), HistoryIndex(), HistoryIndex())
        runBlocking {
            Histories(index("histories"), index("histories-backup"), storage, SystemClock).open()
            for (day in days downTo 1) {
                val from = now - day * 86_400
                data.readings.upsert((0 until 1_440).map { i -> Reading(Instant.ofEpochSecond(from + i * 60), 100 + i % 60, null, SourceId.LibreLinkUp) })
                n += 1_440
            }
            data.database.close()
        }
        return n
    }

    /** Of the numbering that goes out now. While a damaged history comes back it is sent anew again and again, each time from none. */
    private fun LogicProcess.rows() = got.mapNotNull { it.m as? Readings }.let { all -> all.filter { it.history == all.last().history }.sumOf { it.list.size } }

    /** Waits until there are so many readings: ms since the start. */
    private fun LogicProcess.all(least: Int): Long {
        val end = System.nanoTime() + PATIENCE_S * 1_000_000_000
        while (true) {
            // once: asked again it may be none, as they go out anew
            val now = rows()
            if (now >= least) return (System.nanoTime() - began) / 1_000_000
            check(System.nanoTime() < end) { "$now readings, not $least, after $PATIENCE_S s; ${files()}; its log: ${log()}" }
            Thread.sleep(100)
        }
    }

    @Test fun ninetyDaysThenDamaged() {
        val t = System.nanoTime()
        val n = fill(90)
        val db = File(dir, "histories/1/${SukraraDatabase.FILE}")
        println("FILLED: $n readings in ${Duration.ofNanos(System.nanoTime() - t).toMillis()} ms, ${db.length() / 1024} KB")
        LogicProcess(dir).use { p ->
            val ready = p.ready(120)
            println("90 DAYS: ready with 14 after ${p.ms(ready)} ms, ${p.rows()} rows; longest silence ${p.longestSilence(ready)}")
            assertTrue("90 days: ${p.longestSilence(ready)}", p.longestSilence(ready).ms < LogicProcess.WITHOUT_A_LINE_MS)
            println("90 DAYS: all ${p.all(n - 1_500)} ms after the start, ${p.rows()} rows")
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
        File(dir, "histories/1/damaged-${SukraraDatabase.FILE}").createNewFile()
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
        println("$what: ready after ${p.ms(ready)} ms; longest silence ${p.longestSilence(ready)}")
        assertTrue("$what: ${p.longestSilence(ready)}", p.longestSilence(ready).ms < LogicProcess.WITHOUT_A_LINE_MS)
        val all = p.all(n - 3_000)
        println("$what: ${p.rows()} of $n rows back $all ms after the start; ${File(dir, "histories/1").list()?.sorted()}")
        assertEquals(listOf(Damaged("readings")), p.got.map { it.m }.filterIsInstance<Damaged>())
        Thread.sleep(11_000) // noted as done, and some beats
        p.all(n - 3_000) // sent for the last time, and all there
        val noted = p.files().orEmpty().filter { it.endsWith("-owed") }.map { File(dir, "histories/1/$it-done").takeIf(File::exists)?.readText()?.toInt() }
        assertTrue("noted as done: $noted, ${p.files()}", noted.all { it != null && it > n - 3_000 })
        val beats = p.got.filter { it.at > ready.at && it.m is Beat }.map { it.at }
        println("$what, BEATS: at most ${beats.zipWithNext { a, b -> b - a }.maxOrNull()?.div(1_000_000)} ms apart meanwhile")
        assertNull(p.ask { Quit(it) })
        p.ended(3)
    }
}

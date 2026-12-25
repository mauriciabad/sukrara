// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.time.Instant
import java.util.UUID

/** tools/dexcom-share-fake on this machine. */
private class LocalDexcom : AutoCloseable {
    private val port = ServerSocket(0).use { it.localPort }
    val url = "http://127.0.0.1:$port"
    private val process: Process

    init {
        val python = if ("windows" in System.getProperty("os.name").lowercase()) "python" else "python3"
        val file = File(System.getProperty("sukrara.contracts")).resolveSibling("tools/dexcom-share-fake/fake.py")
        process = ProcessBuilder(python, file.path, "--port", "$port").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        val end = System.nanoTime() + 20_000_000_000
        while (runCatching { Socket("127.0.0.1", port).close() }.isFailure) {
            check(System.nanoTime() < end && process.isAlive) { "no Dexcom Share" }
            Thread.sleep(50)
        }
    }

    /** What it does from now on ([knobs]: its `/_fake`), and what it counted. */
    fun does(knobs: String = ""): JsonObject = Json.parseToJsonElement(URI("$url/_fake?$knobs").toURL().readText()) as JsonObject

    val signIns get() = does().getValue("signIns").jsonPrimitive.int
    val reads get() = does().getValue("reads").jsonPrimitive.int

    override fun close() {
        process.destroyForcibly().waitFor()
    }
}

/** Dexcom Share as a source (docs/67 "The sources"), over the process as it ships and a made-up Dexcom Share on this machine. */
class DexcomAccountTest {
    @get:Rule val folder = TemporaryFolder()

    private val dir by lazy { folder.newFolder() }

    private fun with(block: (LocalDexcom) -> Unit) = LocalDexcom().use { it.does("value=118&other=205"); block(it) }

    private fun process(dexcom: LocalDexcom) = LogicProcess(dir, "--dexcom", dexcom.url)

    private inline fun <reified T> LogicProcess.last() = got.mapNotNull { it.m as? T }.last()

    /** The last line of Dexcom Share in `sources` is [so], now or in [s] s. */
    private fun LogicProcess.sees(
        what: String,
        s: Long = PATIENCE_S,
        so: (SourceSetUp) -> Boolean,
    ): SourceSetUp {
        val end = System.nanoTime() + s * 1_000_000_000
        while (!so(account())) {
            check(System.nanoTime() < end) { "no $what in $s s: ${account()}" }
            Thread.sleep(50)
        }
        return account()
    }

    private fun within(
        seconds: Long,
        so: () -> Boolean,
    ): Boolean {
        val end = System.nanoTime() + maxOf(seconds, PATIENCE_S) * 1_000_000_000
        while (!so() && System.nanoTime() < end) Thread.sleep(100)
        return so()
    }

    private fun LogicProcess.account() = last<Sources>().list.first { it.kind == KIND }

    private fun LogicProcess.choose(
        kind: String = KIND,
        same: Boolean? = null,
    ) = ask { Choose(it, "yours", kind, same = same, history = history) }

    private fun LogicProcess.signIn(
        name: String,
        password: String = "right",
        region: String = "ous",
    ) = ask(60) { SignIn(it, KIND, name, password, region) }

    private fun LogicProcess.pick(
        id: String?,
        same: Boolean? = null,
    ) = ask { Patient(it, KIND, id, same, history) }

    /** Dexcom Share is chosen, and the account [name] read. */
    private fun LogicProcess.reads(name: String) {
        ready()
        assertNull(choose())
        assertNull(signIn(name))
        shows(118)
    }

    private fun LogicProcess.values() =
        got.mapNotNull { it.m as? Readings }.let { all -> all.filter { it.history == all.last().history }.flatMap { it.list } }.map { it[1].jsonPrimitive.int }.toSet()

    /** The rows come a moment after the value. */
    private fun LogicProcess.holds(all: Set<Int>) {
        within(15) { values() == all }
        assertEquals(all, values())
    }

    private fun LogicProcess.logs(grams: Int) {
        val entry =
            buildJsonObject {
                put("id", UUID.randomUUID().toString())
                put("k", "carbs")
                put("a", grams)
                put("t", Instant.now().epochSecond)
                put("n", "")
                put("u", Instant.now().toEpochMilli())
                put("del", false)
                put("o", "mac")
            }
        assertNull(ask { LogTreatment(it, entry, history) })
    }

    private fun LogicProcess.amounts() = last<Treatments>().entries.mapNotNull { it["a"]?.jsonPrimitive?.doubleOrNull }.sorted()

    @Test fun anAccountOfOnesOwn() =
        with { dexcom ->
            process(dexcom).use { p ->
                p.ready()
                assertEquals(SourceSetUp(kind = KIND), p.account())
                assertNull(p.choose())
                assertEquals("refused", p.signIn("made-up", "wrong"))
                // a wrong country is refused like a wrong password
                assertEquals("refused", p.signIn("made-up", region = "us"))
                Thread.sleep(6_000)
                assertEquals("tried again by itself", 2, dexcom.signIns)
                assertEquals(SourceSetUp(kind = KIND), p.account())
                assertNull(p.signIn(" made-up "))
                p.shows(118)
                val a = p.sees("it live") { it.state == "live" }
                assertEquals(listOf("made-up", "ous"), listOf(a.account, a.region))
                assertTrue("${a.reads}", a.reads!!.startsWith("ous:"))
                assertEquals(a.reads, a.held)
                assertNull(a.waits)
                assertFalse(p.last<Glucose>().someoneElse)
                // another source is read: nothing more is asked of this one
                assertNull(p.choose("libreLinkUp"))
                Thread.sleep(1_000)
                val reads = dexcom.reads
                assertNull(p.ask { Network(it, online = true, again = true) })
                Thread.sleep(3_000)
                assertEquals("asked although another source is chosen", reads, dexcom.reads)
                assertNull(p.choose())
                p.shows(118)
            }
            val signIns = dexcom.signIns
            process(dexcom).use { p ->
                p.ready()
                p.shows(118)
                p.sees("it live again") { it.state == "live" }
                assertEquals("a start signs in anew", signIns, dexcom.signIns)
                assertNull(p.ask { SignOut(it, KIND) })
                val left = p.account()
                assertEquals(listOf(null, null, null), listOf(left.account, left.reads, left.state))
                assertNotNull("its readings stay", left.held)
                assertEquals(setOf(118), p.values())
            }
            val wrote = File(dir, "files/diag").walk().filter { it.isFile }.joinToString("") { it.readText() }
            assertFalse("the account in the log", "made-up" in wrote || "ous:" in wrote)
        }

    /** Dexcom's lock: told with its end, never made longer by a try, also after a start; the account in use goes on. */
    @Test fun aLockedAccount() =
        with { dexcom ->
            var until = 0L
            process(dexcom).use { p ->
                p.reads("made-up")
                val mine = p.account()
                assertEquals("refused", p.signIn("second", "wrong"))
                dexcom.does("login=locked")
                assertEquals("locked", p.signIn("second", "wrong"))
                val locked = p.account().locked!!
                assertEquals(listOf("second", "ous"), listOf(locked.account, locked.region))
                assertTrue("${locked.until}", locked.until - Instant.now().epochSecond in 600L..900L)
                until = locked.until
                val tried = dexcom.signIns
                assertEquals("locked", p.signIn("Second", "right"))
                // taken back: for Dexcom it stays locked
                assertNull(p.ask { CancelSignIn(it, KIND) })
                assertEquals(until, p.account().locked?.until)
                assertEquals("each try makes it longer", tried, dexcom.signIns)
                assertEquals(listOf(mine.account, mine.reads), p.account().let { listOf(it.account, it.reads) })
            }
            process(dexcom).use { p ->
                p.ready()
                assertEquals(until, p.account().locked?.until)
                p.shows(118)
                // its session is over, and Dexcom takes its password no more: tried once, and then left alone
                val tried = dexcom.signIns
                dexcom.does("login=ok") // the lock of before is over
                dexcom.does("login=refused&read=expired")
                assertNull(p.ask { Retry(it, KIND) })
                p.sees("that it is refused") { it.state == "signedOut" }
                repeat(3) {
                    p.ask { q -> Retry(q, KIND) }
                    Thread.sleep(1_500)
                }
                assertEquals("tried again although it was refused", tried + 1, dexcom.signIns)
                dexcom.does("login=ok")
                assertNull(p.signIn("made-up"))
                p.sees("it live") { it.state == "live" }
            }
        }

    /** A sign-in taken back, on its way or just done: the account is as it was, or there is none. */
    @Test fun aSignInCalledOff() =
        with { dexcom ->
            process(dexcom).use { p ->
                p.ready()
                assertNull(p.choose())
                dexcom.does("delay=20")
                p.send(SignIn(700, KIND, "made-up", "right", "ous"))
                Thread.sleep(700)
                val t = System.nanoTime()
                assertNull(p.ask { CancelSignIn(it, KIND) })
                assertTrue("it waited for Dexcom", System.nanoTime() - t < 5_000_000_000)
                assertEquals(Failed(700, "cancelled"), p.got.map { it.m }.single { it is Failed && it.q == 700 })
                dexcom.does("delay=0")
                assertNull(p.account().account)
                // it had just succeeded
                assertNull(p.signIn("made-up"))
                assertNull(p.ask { CancelSignIn(it, KIND) })
                Thread.sleep(1_500)
                assertEquals(listOf(null, null, null), p.account().let { listOf(it.account, it.reads, it.waits) })
                assertNull(p.last<Glucose>().reading)
                assertTrue("${p.last<Sources>().kept}", within(20) { p.last<Sources>().kept.isEmpty() })
                // the one before is back, and is read on
                assertNull(p.signIn("made-up"))
                p.shows(118)
                val mine = p.account()
                assertNull(p.choose())
                dexcom.does("delay=20")
                p.send(SignIn(701, KIND, "other", "right", "ous"))
                Thread.sleep(700)
                assertNull(p.ask { CancelSignIn(it, KIND) })
                dexcom.does("delay=0&value=122")
                assertNull(p.signIn("other"))
                assertNotNull(p.account().waits)
                assertNull(p.ask { CancelSignIn(it, KIND) })
                assertEquals(listOf(mine.account, mine.reads, null), p.account().let { listOf(it.account, it.reads, it.waits) })
                assertNull(p.ask { Retry(it, KIND) })
                p.shows(122)
                assertNull(p.ask { CancelSignIn(it, KIND) }) // nothing to call off
            }
        }

    /** Another account: read only once somebody said whose it is, and nothing of one person's beside another's, also after an end in the middle. */
    @Test fun anotherPersonsAccount() =
        with { dexcom ->
            process(dexcom).use { p ->
                p.reads("made-up")
                p.logs(22)
                val mine = p.account()
                val history = p.history!!
                assertNull(p.signIn("other"))
                val waits = p.account().waits!!
                assertEquals(listOf(true, true, "other"), listOf(waits.glucose, waits.other, waits.name))
                assertEquals(history to mine.reads, p.history to p.account().reads)
                assertEquals("unknown", p.pick("nobody"))
                assertNull(p.pick(waits.id, same = false))
                assertTrue(p.history!! > history)
                assertEquals(emptyList<Double>(), p.amounts())
                p.shows(205)
                p.holds(setOf(205))
                assertEquals("other", p.account().account)
                assertNull(p.account().waits)
                assertEquals(KIND, p.last<Sources>().kept.single().kind)
                p.logs(33)
                assertNull(p.signIn("made-up"))
                p.send(Patient(800, KIND, p.account().waits!!.id, same = false, history = p.history))
                Thread.sleep(40)
            }
            process(dexcom).use { p ->
                p.ready()
                val now = p.values()
                assertTrue("mixed: $now", now == setOf(205) || now == setOf(118))
                Thread.sleep(2_000)
                if (p.account().account != "made-up") {
                    assertNull(p.signIn("made-up"))
                    p.account().waits?.let { assertNull(p.pick(it.id, same = false)) }
                }
                p.shows(118)
                p.holds(setOf(118))
                assertEquals(listOf(22.0), p.amounts())
                // the same person's other account: the history goes on
                val history = p.history
                dexcom.does("value=121")
                assertNull(p.signIn("made-up-2"))
                assertNull(p.pick(p.account().waits!!.id, same = true))
                p.shows(121)
                assertEquals(history to listOf(22.0), p.history to p.amounts())
            }
        }

    /**
     * The same account, and it is somebody else's: said after a sign-out, while Share has no glucose, and in a process that ends as it is
     * said. Nothing of theirs stands in the history before, and nothing of that one beside theirs.
     */
    @Test fun theSameAccountOfSomeoneElse() =
        with { dexcom ->
            var anas = ""
            process(dexcom).use { p ->
                p.reads("made-up")
                p.logs(22)
                assertNull(p.ask { SignOut(it, KIND) })
            }
            dexcom.does("share=off&value=205")
            process(dexcom).use { p ->
                p.ready()
                assertEquals(setOf(118) to listOf(22.0), p.values() to p.amounts())
                val before = p.history!!
                assertNull(p.signIn("made-up"))
                val waits = p.account().waits!!
                assertEquals(listOf(false, true), listOf(waits.glucose, waits.other))
                assertNull(p.pick(waits.id, same = false))
                assertTrue("in the history before", p.history!! > before)
                assertEquals(emptySet<Int>() to emptyList<Double>(), p.values() to p.amounts())
                anas = p.last<Sources>().kept.single().id
                dexcom.does("share=on")
                assertNull(p.ask { Retry(it, KIND) })
                p.shows(205)
                p.holds(setOf(205))
                p.logs(33)
                // of the one that is read nobody was asked: never done when nothing was
                assertEquals("unknown", p.pick(p.account().reads, same = false))
                // and once more, cut short
                assertNull(p.ask { SignOut(it, KIND) })
                dexcom.does("share=off")
                assertNull(p.signIn("made-up"))
                p.send(Patient(800, KIND, p.account().waits!!.id, same = false, history = p.history))
                Thread.sleep(40)
            }
            dexcom.does("share=on")
            process(dexcom).use { p ->
                p.ready()
                assertTrue("mixed: ${p.values()}", p.values().all { it == 205 })
                Thread.sleep(2_000)
                if (p.account().reads == null) assertNull(p.signIn("made-up"))
                p.shows(205)
                p.holds(setOf(205))
                assertTrue("${p.amounts()}", p.amounts() in listOf(emptyList(), listOf(33.0)))
            }
            LogicProcess.opensNext(dir, anas)
            process(dexcom).use { p ->
                p.ready()
                assertEquals("the history before", setOf(118) to listOf(22.0), p.values() to p.amounts())
            }
        }

    /**
     * The process ended as an account took the place of another: it was kept, and not yet the one that is read. With what the person said of
     * it, it is read, over a history of its own; without, it has to be signed in to again, and No data goes on counting meanwhile.
     */
    @Test fun endedAsTheAccountChanged() =
        with { dexcom ->
            var id = ""
            process(dexcom).use { p ->
                p.reads("made-up")
                id = p.account().reads!!
            }
            // said to be someone else's than whom it was read for until then, after a sign-out
            LogicProcess.edit(dir, "histories") { i ->
                val said = """{"kind":"$KIND","same":false,"of":"$KIND:$id"}"""
                val all = i.getValue("all").jsonArray.map { JsonObject(it.jsonObject - "people") }
                JsonObject(i + ("said" to Json.parseToJsonElement(said)) + ("all" to JsonArray(all)))
            }
            LogicProcess.edit(dir, "source") { JsonObject(it - "dexcomShareAccount") }
            dexcom.does("value=205")
            process(dexcom).use { p ->
                p.ready()
                p.shows(205)
                p.holds(setOf(205))
                assertEquals(id, p.account().reads)
                assertEquals(1, p.last<Sources>().kept.size)
            }
            // nobody had said whose it is, and another one is still the one that is read
            LogicProcess.edit(dir, "source") { JsonObject(it + ("dexcomShareAccount" to JsonPrimitive("ous:00000000-0000-0000-0000-000000000001"))) }
            process(dexcom).use { p ->
                p.ready()
                p.sees("that it has to be signed in to") { it.state == "signedOut" && it.account == null }
                p.noDataCounts(true)
                assertNull(p.signIn("made-up"))
                // the other one's history may be opening still, behind `ready`: then the window asks anew
                p.account().waits?.let { w ->
                    val end = System.nanoTime() + 20_000_000_000
                    var said = p.pick(w.id, same = true)
                    while (said == "changed" && System.nanoTime() < end) {
                        Thread.sleep(200)
                        said = p.pick(w.id, same = true)
                    }
                    assertNull(said)
                }
                p.sees("it live") { it.state == "live" }
                assertEquals(id, p.account().reads)
            }
        }

    /**
     * Rows that nobody can read are no answer, and neither is what an account answered that isn't the one read: either would keep No data
     * quiet past a sensor's known end.
     */
    @Test fun rowsNobodyCanRead() =
        with { dexcom ->
            process(dexcom).use { p ->
                p.reads("made-up")
                p.answered(true)
                val history = p.history
                assertNull(p.signIn("made-up-2"))
                val waits = p.account().waits!!
                dexcom.does("value=1000000000000000") // no glucose is this large (AnswerNumber)
                assertNull(p.pick(waits.id, same = true))
                assertEquals(history, p.history)
                p.answered(false, 10)
                val from = p.got.size
                repeat(3) {
                    val reads = dexcom.reads
                    assertNull(p.ask { q -> Retry(q, KIND) })
                    assertTrue("asked no more", within(20) { dexcom.reads > reads })
                    Thread.sleep(1_500)
                }
                // somebody else's account, with glucose, that only waits
                assertNull(p.signIn("other"))
                assertEquals(true, p.account().waits?.glucose)
                Thread.sleep(1_500)
                assertTrue("rows nobody can read count", p.got.drop(from).mapNotNull { it.m as? Glucose }.all { it.answered == null })
                assertNull(p.pick(null))
                dexcom.does("value=121")
                assertNull(p.ask { Retry(it, KIND) })
                p.answered(true)
                // its last word says nothing of the one that comes next
                assertNull(p.ask { SignOut(it, KIND) })
                p.answered(false, 10)
            }
        }

    /** Signed out, nothing may ring, also not what Windows keeps for when Sukrara is gone, nor after a start; signed in again it counts anew. */
    @Test fun signedOutNothingRings() =
        with { dexcom ->
            process(dexcom).use { p ->
                p.reads("made-up")
                p.noDataCounts(true)
                assertNull(p.ask { SignOut(it, KIND) })
                p.noDataCounts(false)
            }
            process(dexcom).use { p ->
                p.ready()
                p.noDataCounts(false)
                assertNull(p.signIn("made-up"))
                p.noDataCounts(true)
            }
        }

    /** An account without glucose waits, and is read again without a new sign-in; Dexcom away and back. */
    @Test fun anAccountWithoutGlucose() =
        with { dexcom ->
            process(dexcom).use { p ->
                p.ready()
                assertNull(p.choose())
                dexcom.does("share=off")
                assertNull(p.signIn("made-up"))
                val waits = p.account().waits!!
                assertEquals(listOf(false, false, "made-up"), listOf(waits.glucose, waits.other, waits.name))
                assertNull(p.account().account)
                val tried = dexcom.signIns
                assertNull(p.ask { Retry(it, KIND) })
                assertEquals(waits, p.account().waits)
                assertNull(p.pick(null))
                assertNull(p.account().waits)
                assertNull(p.signIn("made-up"))
                dexcom.does("share=on")
                assertNull(p.ask { Retry(it, KIND) })
                p.shows(118)
                assertEquals("made-up", p.account().account)
                assertEquals("a try that nobody asked for", tried + 2, dexcom.signIns)
                p.sees("it live") { it.state == "live" }
                dexcom.does("read=down")
                assertNull(p.ask { Retry(it, KIND) })
                p.sees("that Dexcom is away") { it.state == "unreachable" }
                assertTrue("${p.last<Why>()}", within(10) { p.last<Why>().problem == "unreachable" })
                dexcom.does("read=ok")
                assertNull(p.ask { Retry(it, KIND) })
                p.sees("that it is back") { it.state == "live" }
            }
        }

    @Test fun onlyADexcomOfThisMachine() {
        for (wrong in listOf("https://share2.dexcom.com", "http://192.168.1.4:80")) {
            LogicProcess(folder.newFolder(), "--dexcom", wrong).use { assertEquals(wrong, 1, it.ended(20)) }
        }
        LogicProcess(dir).use { p ->
            p.ready()
            assertNull(p.choose())
            assertEquals("unreachable", p.signIn("made-up"))
        }
    }

    private companion object {
        const val KIND = "dexcomShare"
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.integrations.minimed.CareLinkAccount
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList

/** The logic in this process, begun as `main` does it, over a made-up CareLink: for what a test must see behind the pipe. */
private class OverCareLink(
    dir: File,
    private val fake: FakeCareLink,
    behindMs: Long = 0,
) : AutoCloseable {
    /** By how much the PC's clock is behind. */
    @Volatile var behindMs = behindMs

    /** Every message, as the window would get it. */
    val said: MutableList<ToWindow> = CopyOnWriteArrayList()
    private val lines =
        object : OutputStream() {
            override fun write(b: Int): Unit = error("a line at a time")

            override fun write(b: ByteArray) {
                said += messageOf(b.decodeToString())
            }
        }
    private val moment =
        object : Moment {
            override val clock =
                object : Clock {
                    override fun now(): Instant = Instant.now().minusMillis(this@OverCareLink.behindMs)

                    override val zone: ZoneId get() = ZoneId.systemDefault()
                }

            override fun elapsedMs() = System.nanoTime() / 1_000_000

            override fun slept() = 0L
        }
    private val pipe = Pipe(InputStream.nullInputStream(), lines) { }
    val logic =
        Logic(
            Setup(
                dir = dir,
                lock = if ("windows" in System.getProperty("os.name").lowercase()) KeyLock.Dpapi else KeyLock.None,
                lluServer = "http" to "127.0.0.1:9",
                careLinkServer = "http" to fake.url.substringAfter("://"),
                easyViewServer = "http" to "127.0.0.1:9",
                nightscoutServer = "http://127.0.0.1:9",
                dexcomServer = "http://127.0.0.1:9",
                home = TestServers(emptyArray()).home,
                restart = { error(it) },
            ),
            pipe::send,
            moment,
        )
    private val states: States
    private val answers: Answers
    private var q = 0

    init {
        logic.given.put(JsonObject(emptyMap()))
        logic.network.set(true)
        states = runBlocking { withTimeout(60_000) { begin(logic, pipe) } }
        answers = Answers(logic, pipe::send) { states.now() }
    }

    inline fun <reified T> last() = said.filterIsInstance<T>().last()

    val history: Int get() = last<Readings>().history
    val account get() = last<Sources>().list.single { it.kind == KIND }

    /** The readings here of the last day. */
    val day: List<Reading> get() = runBlocking { logic.data.readings.range(Instant.now() - Duration.ofDays(1), Instant.now() + Duration.ofHours(1)) }

    fun send(question: (Int) -> Question): Int {
        val asked = ++q
        runBlocking { answers.answer(question(asked)) }
        return asked
    }

    fun answer(asked: Int): String? {
        until("an answer") { said.any { it is Ok && it.q == asked || it is Failed && it.q == asked } }
        return said.filterIsInstance<Failed>().firstOrNull { it.q == asked }?.why
    }

    fun ask(question: (Int) -> Question): String? = answer(send(question))

    fun until(
        what: String,
        s: Long = PATIENCE_S,
        so: () -> Boolean,
    ) {
        val end = System.nanoTime() + s * 1_000_000_000
        while (!so()) {
            check(System.nanoTime() < end) { "not $what in $s s; $account; ${last<Glucose>()}; ${last<Why>()}" }
            Thread.sleep(20)
        }
    }

    fun page(region: String = "ES"): PageToSignIn {
        val asked = send { SignInPage(it, KIND, region) }
        assertNull(answer(asked))
        return Wire.decodeFromJsonElement(PageToSignIn.serializer(), said.filterIsInstance<Ok>().single { it.q == asked }.result!!)
    }

    fun endsAt(address: String?) = ask { SignIn(it, KIND, redirectedTo = address) }

    fun signIn(who: String) = endsAt(fake.signsIn(page(), who))

    fun choose(
        kind: String = KIND,
        same: Boolean? = null,
    ) = ask { Choose(it, "yours", kind, same, history) }

    fun patient(
        id: String?,
        same: Boolean? = null,
    ) = ask { Patient(it, KIND, id, same, history) }

    fun live(who: String) = until("live") { account.state == "live" && account.reads == who && day.size > 250 }

    /** Nothing is asked of CareLink, whatever may bring it about. */
    fun asksNothing() {
        Thread.sleep(1_000)
        val asked = fake.asked
        assertNull(ask { Network(it, online = true, again = true) })
        Thread.sleep(2_000)
        assertEquals(asked, fake.asked)
    }

    /** As a process that ends: what is on the disk is there for the next one. */
    override fun close() {
        logic.scope.cancel()
        Thread.sleep(300)
        logic.data.database.close()
        logic.data.pumpDatabase.close()
    }

    companion object {
        const val KIND = "miniMed"
    }
}

/**
 * MiniMed through the window's questions (docs/67 "Medtronic's own page", "The sources"), over tools/carelink-probe/fake.py on this
 * machine. A care partner follows Alex (`wearer_a`) and Leo (`wearer_e`), whose glucose is another; every own account has Alex's.
 */
class MiniMedTest {
    @get:Rule val folder = TemporaryFolder()

    private var dir = File("")

    @Before fun aDisk() {
        dir = folder.newFolder()
    }

    /** What is on the disk as the logic of this process ended, for the next one: two of one process never share a file. */
    private fun again() {
        dir = folder.newFolder().also { dir.copyRecursively(it, overwrite = true) }
    }

    private val secret get() = File(dir, "files/secure/${CareLinkAccount.NAME}.bin")

    private fun with(block: (FakeCareLink) -> Unit) = FakeCareLink().use(block)

    private fun List<Reading>.areOf(leo: Boolean) = isNotEmpty() && all { FakeCareLink.isOf(it.t.epochSecond, it.mgdl, leo) }

    @Test fun fromThePageToTheGlucose() =
        with { cl ->
            OverCareLink(dir, cl).use { p ->
                assertEquals(SourceSetUp("miniMed"), p.account)
                // the glucose isn't missed before anybody is signed in
                assertNull(p.choose())
                assertEquals("refused", p.endsAt("com.medtronic.carepartner:/sso?code=made-up&state=made-up"))
                p.page()
                assertEquals("refused", p.endsAt("com.medtronic.carepartner:/sso?code=made-up&state=another"))
                p.page()
                assertEquals("cancelled", p.endsAt("com.medtronic.carepartner:/sso?error=access_denied"))
                assertEquals("noRegion", p.ask { SignInPage(it, "miniMed", "FR") })
                cl.set("down=1")
                assertEquals("unreachable", p.ask { SignInPage(it, "miniMed", "ES") })
                cl.set("down=0")
                assertNull(p.account.account)
                assertNull(p.last<Glucose>().start)
                val page = p.page()
                assertEquals("com.medtronic.carepartner:/sso", page.redirect)
                assertNull(p.endsAt(cl.signsIn(page, ME)))
                p.live(ME)
                val a = p.account
                assertEquals(listOf(ME, ME, ME, "ES"), listOf(a.account, a.reads, a.held, a.region))
                assertEquals(emptyList<Someone>() to false, a.people to a.follows)
                assertTrue("not its glucose", p.day.areOf(leo = false))
                p.until("its value") { p.last<Glucose>().let { it.reading != null && it.answered != null && it.start != null } }
                assertEquals(false to true, p.last<Glucose>().let { it.someoneElse to it.pumpArrows })
                p.until("its pump") { p.logic.pumpHub.state.value.let { it.source?.id == "minimed" && it.status?.iob != null } }
                // hers alone: never the doses the pump gave by itself
                p.until("the pump's log") { p.last<Treatments>().let { it.fromPump.size in 4..16 && it.fromPump.size == it.entries.size } }
                p.until("the sensor") { p.last<Sensor>().let { it.start != null && it.end != null } }
                // no secret, no name in the log, and none beside the sealed file
                val files = File(dir, "files").walk().filter { it.isFile && it.parentFile.name != "secure" }.associate { it.name to it.readText() }
                for ((name, text) in files) for (one in listOf("SYNTHETIC-refresh", "SYNTHETIC.access", "SYNTHETIC-code")) assertFalse("$one in $name", one in text)

                fun log() = File(dir, "files/diag").walk().filter { it.isFile }.joinToString { it.readText() }
                p.until("a log") { "carelink" in log() }
                for (one in listOf(ME, "SYNTHETIC", "redirect_uri")) assertFalse("$one in the log", one in log())
            }
        }

    /** Nobody is picked among several; each has a history of their own, and never a reading of the other's. */
    @Test fun aCarePartnerOfTwo() =
        with { cl ->
            cl.set("role=carepartner")
            OverCareLink(dir, cl).use { p ->
                assertNull(p.choose())
                assertNull(p.signIn("sam"))
                assertEquals(listOf(Someone(ALEX, "Alex Example"), Someone(LEO, "Leo Example")) to null, p.account.let { it.people to it.reads })
                assertTrue(p.account.follows)
                Thread.sleep(1_500)
                assertEquals("read before anybody was picked", 0, cl.asked("/display/message"))
                assertEquals("unknown", p.patient("nobody"))
                assertNull(p.patient(ALEX))
                p.live(ALEX)
                assertTrue(p.day.areOf(leo = false))
                p.until("his value") { p.last<Glucose>().let { it.reading != null && it.someoneElse && it.name == "Alex Example" } }
                val his = p.history
                assertNull(p.patient(LEO))
                assertNotEquals(his, p.history)
                p.live(LEO)
                assertTrue("mixed", p.day.areOf(leo = true))
                p.until("the other's value") { p.last<Glucose>().let { it.reading != null && it.name == "Leo Example" } }
                assertTrue(p.said.filterIsInstance<Glucose>().filter { it.reading != null && it.name != null }.all { g -> FakeCareLink.isOf(g.reading!!.t, g.reading!!.mgdl, g.name == "Leo Example") })
                assertEquals("Alex Example", p.last<Sources>().kept.single().name)
                assertNull(p.patient(ALEX))
                p.live(ALEX)
                assertTrue("mixed", p.day.areOf(leo = false))
            }
        }

    /** Nobody shares yet; then one does; then whoever is read stops, and the only other one isn't read before somebody says so. */
    @Test fun whoShares() =
        with { cl ->
            cl.set("role=carepartner&patients=none")
            OverCareLink(dir, cl).use { p ->
                assertNull(p.choose())
                assertEquals("noOne", p.signIn("sam"))
                assertEquals("sam" to null, p.account.let { it.account to it.reads })
                p.until("nobody") { p.account.state == "notShared" }
                assertEquals("noOne", p.ask { Retry(it, "miniMed") })
                cl.set("patients=two")
                assertNull(p.ask { Retry(it, "miniMed") })
                assertNull(p.account.reads)
                assertNull(p.patient(LEO))
                p.live(LEO)
                cl.set("patients=one")
                assertNull(p.ask { Retry(it, "miniMed") })
                assertEquals(LEO to ALEX, p.account.let { it.reads to it.waits?.id })
                Thread.sleep(1_500)
                assertTrue("read before anybody said so", p.day.areOf(leo = true))
                assertNull(p.patient(null))
                assertEquals(LEO to null, p.account.let { it.reads to it.waits })
                assertNull(p.ask { Retry(it, "miniMed") })
                assertNull(p.patient(ALEX, same = false))
                p.live(ALEX)
                assertTrue("mixed", p.day.areOf(leo = false))
            }
        }

    /** Another account waits: whoever is read goes on, with their session, until the person says so. */
    @Test fun anotherAccountWaits() =
        with { cl ->
            OverCareLink(dir, cl).use { p ->
                assertNull(p.choose())
                assertNull(p.signIn("ana"))
                p.live("ana")
                assertNull(p.signIn("bea"))
                assertEquals(listOf("ana", "ana", "bea"), p.account.let { listOf(it.account, it.reads, it.waits?.id) })
                assertEquals(listOf(true), cl.alive("ana"))
                assertNull(p.patient(null))
                assertNull(p.account.waits)
                p.until("the other session's end") { cl.alive("bea") == listOf(false) }
                assertNull(p.signIn("bea"))
                val before = p.history
                assertNull(p.patient("bea", same = false))
                assertEquals(listOf("bea", "bea", null), p.account.let { listOf(it.account, it.reads, it.waits) })
                assertNotEquals(before, p.history)
                p.live("bea")
                p.until("the session's end") { cl.alive("ana") == listOf(false) }
                assertEquals(listOf(false, true), cl.alive("bea"))
                assertEquals("miniMed", p.last<Sources>().kept.single().kind)
            }
        }

    /** Taken back, also when it had just succeeded: the account that was there, or none, is there again. */
    @Test fun aSignInTakenBack() =
        with { cl ->
            OverCareLink(dir, cl).use { p ->
                assertNull(p.choose())
                assertNull(p.signIn("ana"))
                assertNull(p.ask { CancelSignIn(it, "miniMed") })
                assertNull(p.account.account)
                assertFalse(secret.exists())
                p.until("its session's end") { cl.alive("ana") == listOf(false) }
                p.until("nothing of it, here or kept") { p.day.isEmpty() && p.last<Sources>().kept.isEmpty() }
                p.asksNothing()
                assertNull(p.signIn("ana"))
                p.live("ana")
                // the page alone: its code is of no use then
                val at = cl.signsIn(p.page(), "bea")
                assertNull(p.ask { CancelSignIn(it, "miniMed") })
                assertEquals("refused", p.endsAt(at))
                // one that took the place of hers
                cl.set("role=carepartner")
                assertNull(p.signIn("sam"))
                assertEquals("sam" to null, p.account.let { it.account to it.reads })
                assertNull(p.ask { CancelSignIn(it, "miniMed") })
                assertEquals("ana" to "ana", p.account.let { it.account to it.reads })
                p.live("ana")
                assertEquals(listOf(false, true), cl.alive("ana"))
                p.until("the other session's end") { cl.alive("sam") == listOf(false) }
            }
        }

    /** A token that is renewed goes on; one that another device ended is said once, and never asked about again by itself. */
    @Test fun tokens() =
        with { cl ->
            // so short that each call renews it
            cl.set("ttl=200")
            OverCareLink(dir, cl).use { p ->
                assertNull(p.choose())
                assertNull(p.signIn("ana"))
                p.live("ana")
                val renewed = cl.renewed("ana")
                assertNull(p.ask { Retry(it, "miniMed") })
                p.until("renewed again") { cl.renewed("ana") > renewed }
                p.live("ana")
                assertEquals(listOf(true), cl.alive("ana"))
                cl.set("signedout=1")
                assertEquals("refused", p.ask { Retry(it, "miniMed") })
                p.until("it says so") { p.account.state == "signedOut" && p.last<Why>().problem == "signedOut" }
                assertEquals("ana", p.account.account)
                p.asksNothing()
                assertEquals("refused", p.ask { Retry(it, "miniMed") })
                p.asksNothing()
                // the token is good still, and its session has ended
                cl.set("ttl=10800")
                assertNull(p.signIn("ana"))
                p.live("ana")
                cl.set("signedout=1")
                assertNull(p.ask { Retry(it, "miniMed") })
                p.until("it says so again") { p.account.state == "signedOut" }
                p.asksNothing()
            }
        }

    /** CareLink asked to wait: nothing is asked before, whoever wants to; another sign-in ends the wait. */
    @Test fun askedToWait() =
        with { cl ->
            OverCareLink(dir, cl).use { p ->
                assertNull(p.choose())
                assertNull(p.signIn("ana"))
                p.live("ana")
                cl.set("ratelimit=1")
                assertNull(p.ask { Retry(it, "miniMed") })
                p.until("it says so") { p.account.state == "rateLimited" }
                assertTrue(p.account.until!! - Instant.now().epochSecond in 580..601)
                assertEquals("rateLimited", p.ask { Retry(it, "miniMed") })
                p.asksNothing()
                // through another source and back it stands
                assertNull(p.choose("libreLinkUp"))
                assertNull(p.choose())
                p.asksNothing()
                assertEquals("rateLimited", p.account.state)
                cl.set("ratelimit=0")
                assertNull(p.signIn("ana"))
                p.live("ana")
            }
        }

    /** Signed in and not the source: CareLink isn't asked, before it is chosen nor after another is. */
    @Test fun onlyWhileItIsTheSource() =
        with { cl ->
            OverCareLink(dir, cl).use { p ->
                assertNull(p.signIn("ana"))
                assertEquals(listOf("ana", "ana", "connecting"), p.account.let { listOf(it.account, it.reads, it.state) })
                p.asksNothing()
                assertEquals(0, cl.asked("/display/message"))
                assertNull(p.choose())
                p.live("ana")
                p.until("its pump") { p.logic.pumpHub.state.value.source?.id == "minimed" }
                assertNull(p.choose("libreLinkUp"))
                p.asksNothing()
                assertEquals("ana" to "connecting", p.account.let { it.account to it.state })
                assertNull(p.logic.pumpHub.state.value.source)
                assertNull(p.choose())
                p.live("ana")
            }
        }

    /** A new start says who is signed in before it is ready, and reads on; who waited is forgotten. A damaged file is said, and signing in mends it. */
    @Test fun aNewStart() =
        with { cl ->
            OverCareLink(dir, cl).use { p ->
                assertNull(p.choose())
                assertNull(p.signIn("ana"))
                p.live("ana")
                assertNull(p.signIn("bea"))
                assertNotNull(p.account.waits)
            }
            again()
            OverCareLink(dir, cl).use { p ->
                assertEquals(listOf("ana", "ana", null), p.said.filterIsInstance<Sources>().first().list.single { it.kind == "miniMed" }.let { listOf(it.account, it.reads, it.waits) })
                p.live("ana")
                assertEquals(0 to listOf(true), cl.renewed("ana") to cl.alive("ana"))
            }
            again()
            secret.writeText("made up")
            OverCareLink(dir, cl).use { p ->
                p.until("it says so") { p.account.let { it.trouble == "lost" && it.state == "signedOut" && it.account == "ana" && it.reads == "ana" } }
                p.until("the glucose is missed") { p.last<Glucose>().start != null && p.last<Why>().problem == "signedOut" }
                assertEquals("refused", p.ask { Retry(it, "miniMed") })
                assertNull(p.signIn("ana"))
                p.live("ana")
                assertNull(p.account.trouble)
            }
        }

    /** The PC's clock an hour behind CareLink's: it says so, and never shows as new what is an hour old. Put right, everything is there. */
    @Test fun theClockBehind() =
        with { cl ->
            OverCareLink(dir, cl, behindMs = 3_600_000).use { p ->
                assertNull(p.choose())
                assertNull(p.signIn("ana"))
                p.until("it says so") { p.last<Why>().clockBehind in 55L..62L }
                Thread.sleep(1_000)
                assertEquals(emptyList<Reading>(), p.day)
                assertNull(p.last<Glucose>().reading)
                p.behindMs = 0
                assertNull(p.ask { ClockChanged(it) })
                p.live("ana")
                p.until("nothing wrong any more") { p.last<Why>().clockBehind == null }
                assertTrue(p.day.areOf(leo = false))
            }
        }

    /** A clock put back keeps nobody waiting until it has caught up. */
    @Test fun theClockPutBack() =
        with { cl ->
            OverCareLink(dir, cl).use { p ->
                assertNull(p.choose())
                assertNull(p.signIn("ana"))
                p.live("ana")
                Thread.sleep(500)
                val asked = cl.asked("/display/message")
                p.behindMs = 3_600_000
                assertNull(p.ask { ClockChanged(it) })
                p.until("asked again", 15) { cl.asked("/display/message") > asked }
            }
        }

    @Test fun signedOut() =
        with { cl ->
            OverCareLink(dir, cl).use { p ->
                assertNull(p.choose())
                assertNull(p.signIn("ana"))
                p.live("ana")
                p.until("counted") { p.last<Glucose>().start != null }
                assertNull(p.ask { SignOut(it, "miniMed") })
                assertEquals(listOf(null, null, null, "ana"), p.account.let { listOf(it.account, it.state, it.reads, it.held) })
                assertEquals(listOf(false), cl.alive("ana"))
                assertFalse(secret.exists())
                // no reading is missed, and those that are here stay
                p.until("nothing counts") { p.last<Glucose>().start == null }
                p.asksNothing()
                assertNull(p.last<Glucose>().start)
                assertTrue(p.day.size > 250)
            }
        }

    /** The test build takes no CareLink but this PC's, and has none without one. */
    @Test fun noOtherServer() {
        for (wrong in listOf("https://carelink.minimed.eu", "http://carelink.minimed.eu:80", "http://192.168.1.4:8767", "http://127.0.0.1.example.com:80")) {
            assertThrows(wrong, IllegalArgumentException::class.java) { TestServers(arrayOf("--carelink", wrong)) }
        }
        assertEquals("http" to "127.0.0.1:9", TestServers(emptyArray()).careLink)
        assertEquals("http" to "127.0.0.1:8767", TestServers(arrayOf("--carelink", "http://127.0.0.1:8767")).careLink)
    }

    private companion object {
        const val ME = "made-up-person"
        const val ALEX = "wearer_a"
        const val LEO = "wearer_e"
    }
}

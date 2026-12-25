// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.integrations.medtrum.EasyViewPump
import app.mauri.sukrara.share.transport.RelayAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Medtrum EasyView through the window's questions, over a made-up EasyView and LibreLinkUp of this machine: the account (docs/67 "The
 * sources", `pumps`), and whose pump it is. Lucía's pump has 2.5 units, Marc's 1.25; Ana's glucose is 120, Bea's 211.
 */
class EasyViewTest {
    @get:Rule val folder = TemporaryFolder()

    private var dir = File("")

    @Before fun aDisk() {
        dir = folder.newFolder()
    }

    /** What is on the disk as the logic of this process ended, for the next one: two of one process never share a file. */
    private fun again() {
        dir = folder.newFolder().also { dir.copyRecursively(it, overwrite = true) }
    }

    private val secret get() = File(dir, "files/secure/${EasyViewPump.NAME}.bin")

    private fun with(block: (FakeLibreLinkUp, FakeEasyView) -> Unit) = FakeLibreLinkUp().use { llu -> FakeEasyView().use { block(llu, it) } }

    private fun LogicHere.readsAna() {
        assertNull(ask { Choose(it, "yours", "libreLinkUp", history = history) })
        assertNull(ask { SignIn(it, "libreLinkUp", "ana@example.com", "right") })
        until("Ana's glucose") { shows(ANAS) }
    }

    private fun LogicHere.shows(mgdl: Int) = logic.hub.state.value.latest?.mgdl == mgdl

    private fun LogicHere.signIn(
        password: String = FakeEasyView.PASSWORD,
        email: String = ME,
    ) = ask { SignIn(it, "medtrum", email, password, "fr") }

    private fun LogicHere.account() = last<Sources>().pumps.single()

    /** The active insulin that any window would show. */
    private val LogicHere.units get() = logic.pumpHub.state.value.status?.iob?.units

    private fun LogicHere.question(): JsonObject? = runBlocking { logic.accountPump.first() }

    private fun JsonObject.text(key: String) = getValue(key).let { if (it == JsonNull) null else (it as JsonPrimitive).content }

    private fun LogicHere.itIs(same: Boolean) = question()!!.let { asked -> ask { PumpIs(it, asked, same) } }

    /** Signed in, and somebody said that Lucía's pump is Ana's. */
    private fun LogicHere.lucias() {
        readsAna()
        assertNull(signIn())
        assertNull(itIs(true))
        until("her insulin") { units == LUCIAS }
        until("live") { account().let { it.state == "live" && it.last != null } }
    }

    private fun rows(
        p: LogicHere,
        uid: Int,
    ) = runBlocking { p.logic.data.pumpStore.rows(EasyViewPump.idOf(ME, "$uid")) }

    /** Refused, then in: until somebody says whose pump it is nothing of it shows, and EasyView isn't asked for it. */
    @Test fun nobodySaidWhosePumpItIs() =
        with { llu, ev ->
            LogicHere(dir, llu, ev).use { p ->
                p.readsAna()
                assertEquals(SourceSetUp("medtrum"), p.account())
                assertEquals("refused", p.signIn("wrong"))
                assertEquals(SourceSetUp("medtrum"), p.account())
                assertNull(p.signIn())
                val lucia = Someone("70002", "Lucía")
                assertEquals(
                    SourceSetUp("medtrum", ME, "connecting", listOf(lucia), reads = "70002", region = "fr", follows = true),
                    p.account(),
                )
                Thread.sleep(1_000)
                val asked = ev.asked.get()
                Thread.sleep(3_000)
                assertEquals("asked for a pump nobody said anything of", asked, ev.asked.get())
                assertNull(p.units)
                val q = p.question()!!
                assertEquals("Lucía", q.text("follows"))
                assertTrue("${q.text("shownName")}", q.text("shownName")!!.startsWith("Ana"))
                assertNull(q.text("said"))
                // another pump, another person, another name than it is about now
                for ((key, other) in listOf("id" to "medtrum:00000001", "shown" to "2", "shownName" to "Bea")) {
                    assertEquals(key, "changed", p.ask { PumpIs(it, JsonObject(q + (key to JsonPrimitive(other))), true) })
                }
                Thread.sleep(1_000)
                assertNull(p.units)
                assertNull(p.ask { PumpIs(it, q, true) })
                p.until("her insulin") { p.units == LUCIAS }
                p.until("live") { p.account().let { it.state == "live" && it.last != null } }
                assertEquals("true", p.question()!!.text("said"))
                // someone else's after all: nothing of it stays
                assertNull(p.itIs(false))
                assertNull(p.units)
                assertNull(rows(p, 70002))
                assertEquals("false", p.question()!!.text("said"))
                // the account answers, and nothing is about to come: not *Connecting* for good, nor the time of what isn't asked for
                assertEquals("live" to null, p.account().let { it.state to it.last })
            }
            again()
            LogicHere(dir, llu, ev).use { p -> p.until("the account answers") { p.account().state == "live" } }
        }

    /** Nobody's glucose: nothing to be the same person as. */
    @Test fun withoutGlucoseNothingIsAsked() =
        with { llu, ev ->
            LogicHere(dir, llu, ev).use { p ->
                assertNull(p.signIn())
                val q = p.question()!!
                assertNull(q.text("shown"))
                assertEquals("changed", p.ask { PumpIs(it, q, true) })
                Thread.sleep(1_000)
                assertNull(p.units)
            }
        }

    /**
     * **Another person's insulin beside this glucose would be dangerous**: Bea's glucose, never with the pump that is Ana's, not for a moment
     * on the way there or back. With Ana's it is there again, as on the Mac; what is said beside Bea takes its place.
     */
    @Test fun anotherPersonsGlucose() =
        with { llu, ev ->
            LogicHere(dir, llu, ev).use { p ->
                p.lucias()
                val was = p.question()!!
                val mixed = CopyOnWriteArrayList<Double>()
                val watch = CoroutineScope(Dispatchers.Default)
                watch.launch { p.logic.hub.state.collect { p.mixes()?.let { mixed += it } } }
                watch.launch { p.logic.pumpHub.state.collect { p.mixes()?.let { mixed += it } } }
                llu.two = true
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.BEA, history = p.history) })
                p.until("Bea's glucose") { p.shows(FakeLibreLinkUp.BEAS) }
                Thread.sleep(2_000)
                assertNull(p.units)
                val now = p.question()!!
                assertNull(now.text("said"))
                assertNotEquals(was.text("shown"), now.text("shown"))
                assertEquals("changed", p.ask { PumpIs(it, was, true) })
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.PATIENT, same = false, history = p.history) })
                p.until("her insulin again") { p.units == LUCIAS }
                assertTrue(p.shows(ANAS))
                assertEquals(was.text("shown") to "true", p.question()!!.let { it.text("shown") to it.text("said") })
                // Bea once more, beside whom it is said to be someone else's: nothing is known of it beside Ana then
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.BEA, same = false, history = p.history) })
                p.until("Bea's glucose") { p.shows(FakeLibreLinkUp.BEAS) }
                assertEquals(now.text("shown"), p.question()!!.text("shown"))
                assertNull(p.itIs(false))
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.PATIENT, same = false, history = p.history) })
                p.until("Ana's glucose") { p.shows(ANAS) }
                Thread.sleep(1_000)
                assertNull(p.units)
                assertNull(p.question()!!.text("said"))
                watch.cancel()
                assertEquals(emptyList<Double>(), mixed)
                assertEquals(emptyList<ToWindow>(), mixedInAWindow(p.said))
            }
        }

    /**
     * Bea joined to Ana by mistake (*Same person*), then parted from her: whose pump it is was said of the two as one, so it counts beside
     * neither, whoever is read first.
     */
    @Test fun joinedByMistake() =
        with { llu, ev ->
            LogicHere(dir, llu, ev).use { p ->
                fun reads(
                    patient: String,
                    same: Boolean,
                ) = assertNull(p.ask { Patient(it, "libreLinkUp", patient, same, p.history) })

                fun asksAnew(whom: String) {
                    p.until("$whom's pump is asked about anew") { p.question()?.let { it.text("shown") != null && it.text("said") == null } == true }
                    Thread.sleep(1_500)
                    assertNull("another's insulin beside $whom", p.units)
                    assertNull(p.question()!!.text("said"))
                }
                p.lucias()
                llu.two = true
                reads(FakeLibreLinkUp.BEA, same = true)
                p.until("her insulin") { p.units == LUCIAS }
                reads(FakeLibreLinkUp.PATIENT, same = false)
                asksAnew("Ana")
                reads(FakeLibreLinkUp.BEA, same = false)
                asksAnew("Bea")
            }
        }

    /** The messages after which a window has Bea's glucose, or a line of her chart, beside any insulin. */
    private fun mixedInAWindow(said: List<ToWindow>): List<ToWindow> {
        var glucose: Int? = null
        var history = 0
        var hers = false
        var insulin = false
        return said.filter { m ->
            when (m) {
                is Glucose -> {
                    glucose = m.reading?.mgdl
                }

                is Readings -> {
                    if (m.history != history) hers = false
                    history = m.history
                    hers = hers || m.list.any { it[1].jsonPrimitive.int == FakeLibreLinkUp.BEAS }
                }

                is Pump -> {
                    insulin = m.status != null || m.iob.isNotEmpty()
                }

                else -> {
                    Unit
                }
            }
            insulin && (hers || glucose == FakeLibreLinkUp.BEAS)
        }
    }

    /** The whole way as a window has it, over the process as it ships. */
    @Test fun throughThePipe() =
        with { llu, ev ->
            LogicProcess(dir, "--llu", llu.url, "--easyview", ev.url).use { p ->
                fun insulin() = p.got.mapNotNull { it.m as? Pump }.last().status?.get("iob")?.jsonObject?.get("units")?.jsonPrimitive?.double

                fun question() = p.got.mapNotNull { it.m as? Flow }.last().account

                fun until(
                    what: String,
                    so: () -> Boolean,
                ) {
                    val end = System.nanoTime() + 60_000_000_000
                    while (!so()) {
                        check(System.nanoTime() < end) { "not $what: ${p.got.map { it.m }.filter { it is Sources || it is Flow || it is Pump }.takeLast(3)}" }
                        Thread.sleep(50)
                    }
                }
                p.ready()
                assertNull(question())
                assertNull(p.ask { Choose(it, "yours", "libreLinkUp", history = p.history) })
                assertNull(p.ask { SignIn(it, "libreLinkUp", "ana@example.com", "right") })
                p.shows(ANAS)
                assertNull(p.ask { SignIn(it, "medtrum", ME, FakeEasyView.PASSWORD, "eu") })
                until("asked") { question()?.text("shown") != null }
                assertNull(question()!!.text("said"))
                assertNull(insulin())
                assertNull(p.ask { PumpIs(it, question()!!, true) })
                until("her insulin") { insulin() == LUCIAS }
                until("said") { question()?.text("said") == "true" }
                llu.two = true
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.BEA, history = p.history) })
                p.shows(FakeLibreLinkUp.BEAS)
                assertNull(insulin())
                until("asked again") { question()?.let { it.text("shown") != null && it.text("said") == null } == true }
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.PATIENT, history = p.history) })
                until("her insulin again") { insulin() == LUCIAS }
                assertEquals(emptyList<ToWindow>(), mixedInAWindow(p.got.map { it.m }))
            }
        }

    /** Any insulin while Bea's glucose shows: it did before the look at the pump, and does after it. */
    private fun LogicHere.mixes(): Double? = if (shows(FakeLibreLinkUp.BEAS)) units?.takeIf { shows(FakeLibreLinkUp.BEAS) } else null

    /** The process ends while Bea is read: nothing of the pump beside her at the next start, and beside Ana it is there again. */
    @Test fun rememberedAfterAStart() =
        with { llu, ev ->
            LogicHere(dir, llu, ev).use { p ->
                p.lucias()
                llu.two = true
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.BEA, history = p.history) })
            }
            again()
            LogicHere(dir, llu, ev).use { p ->
                p.until("Bea's glucose") { p.shows(FakeLibreLinkUp.BEAS) }
                Thread.sleep(2_000)
                assertNull(p.units)
                assertNull(p.question()!!.text("said"))
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.PATIENT, history = p.history) })
                p.until("her insulin again") { p.units == LUCIAS }
                assertTrue(p.shows(ANAS))
            }
        }

    /** The next one read is the same person, as somebody said: the pump goes on. */
    @Test fun theSamePersonsGlucose() =
        with { llu, ev ->
            LogicHere(dir, llu, ev).use { p ->
                p.lucias()
                llu.two = true
                assertNull(p.ask { Patient(it, "libreLinkUp", FakeLibreLinkUp.BEA, same = true, history = p.history) })
                p.until("her insulin") { p.units == LUCIAS }
                // of the same minute the first one stays
                p.until("the other glucose", 200) { p.shows(FakeLibreLinkUp.BEAS) }
                assertEquals(LUCIAS, p.units)
            }
        }

    /**
     * Beside a followed phone: the source in use keeps its pump while the follow waits; then what was said of it counts no more, not even for
     * the same person, for a phone names its own wearer. Nobody followed any more: nothing shows.
     */
    @Test fun besideAFollowedPhone() =
        with { llu, ev ->
            LocalRelay().use { relay ->
                Wearer("Ana", relay).use { ana ->
                    ana.reads(143)
                    LogicHere(dir, llu, ev, RelayAccess.Local(listOf(relay.url))).use { p ->
                        p.lucias()
                        assertNull(p.ask(60) { Invite(it, ana.invite()) })
                        assertNull(p.ask { Join(it, "A PC", same = true, history = p.history) })
                        ana.request()
                        assertEquals(LUCIAS, p.units)
                        ana.allow()
                        p.until("following", 60) { p.last<Link>().state == "following" }
                        p.until("off the card") { p.units == null }
                        Thread.sleep(1_000)
                        assertNull(p.units)
                        val q = p.question()!!
                        assertEquals("Ana" to null, q.text("shownName") to q.text("said"))
                        assertNull(p.itIs(true))
                        p.until("her insulin") { p.units == LUCIAS }
                        assertNull(p.ask { LeaveThem(it, keep = true) })
                        p.until("off the card again") { p.units == null }
                        assertNull(p.question()!!.text("shown"))
                        // one answer a pump: it was said beside the phone's wearer last
                        assertNull(p.ask { Choose(it, "yours", "libreLinkUp", history = p.history) })
                        p.until("asked again") { p.question()!!.let { it.text("shown") != null && it.text("said") == null } }
                        assertNull(p.units)
                    }
                }
            }
        }

    @Test fun severalPeople() =
        with { llu, ev ->
            ev.people = listOf(FakeEasyView.ANNA, FakeEasyView.LUCIA, FakeEasyView.MARC)
            LogicHere(dir, llu, ev).use { p ->
                p.readsAna()
                assertNull(p.signIn())
                assertEquals("notShared" to null, p.account().let { it.state to it.reads })
                assertEquals(listOf("70002", "70003"), p.account().people.map { it.id })
                assertNull(p.question())
                fun read(id: String?) = p.ask { Patient(it, "medtrum", id, history = p.history) }
                assertEquals("unknown", read("99"))
                assertNull(read(null))
                assertNull(p.account().reads)
                assertNull(read("70003"))
                assertEquals("connecting" to "70003", p.account().let { it.state to it.reads })
                assertNull(p.itIs(true))
                p.until("Marc's insulin") { p.units == MARCS }
                p.until("live") { p.account().last != null }
                // another one: a pump of its own, that nobody said anything of
                assertNull(read("70002"))
                assertNull(p.units)
                assertEquals(null to "70002", p.account().let { it.last to it.reads })
                Thread.sleep(1_000)
                assertNull(p.units)
                assertNull(p.itIs(true))
                p.until("Lucía's insulin") { p.units == LUCIAS }
                p.until("the one before's gone") { rows(p, 70003) == null }
            }
        }

    /** Whoever is read stops sharing: the only one left is another pump, that nobody said anything of. */
    @Test fun anotherOneByItself() =
        with { llu, ev ->
            LogicHere(dir, llu, ev).use { p ->
                p.lucias()
                ev.people = listOf(FakeEasyView.MARC)
                assertNull(p.ask { Retry(it, "medtrum") })
                p.until("Marc") { p.account().reads == "70003" }
                p.until("off the card") { p.units == null }
                Thread.sleep(1_000)
                assertNull(p.units)
                assertNull(p.account().last)
                assertNull(p.question()!!.text("said"))
            }
        }

    @Test fun nobodySharesAPump() =
        with { llu, ev ->
            ev.people = listOf(FakeEasyView.ANNA)
            LogicHere(dir, llu, ev).use { p ->
                p.readsAna()
                assertNull(p.signIn())
                assertEquals(SourceSetUp("medtrum", ME, "notShared", region = "fr", follows = true), p.account())
                ev.people = listOf(FakeEasyView.ANNA, FakeEasyView.LUCIA)
                assertNull(p.ask { Retry(it, "medtrum") })
                assertEquals("connecting" to "70002", p.account().let { it.state to it.reads })
            }
        }

    /** The one read has no pump data any more: said, with no time of it. */
    @Test fun noPumpData() =
        with { llu, ev ->
            LogicHere(dir, llu, ev).use { p ->
                p.lucias()
                ev.people = listOf(FakeEasyView.LUCIA.copy(units = null))
                assertNull(p.ask { Retry(it, "medtrum") })
                p.until("no data") { p.account().last == null }
                assertEquals("live" to "70002", p.account().let { it.state to it.reads })
            }
        }

    @Test fun silentAndBack() =
        with { llu, ev ->
            LogicHere(dir, llu, ev).use { p ->
                p.readsAna()
                ev.silent = true
                assertEquals("unreachable", p.signIn())
                assertNull(p.ask { Network(it, online = false, again = false) })
                assertEquals("offline", p.signIn())
                ev.silent = false
                ev.code = 429
                assertEquals("rateLimited", p.signIn())
                ev.code = 0
                assertNull(p.account().account)
                assertNull(p.ask { Network(it, online = true, again = true) })
                assertNull(p.signIn())
                // nobody said whose it is yet: *Try again* says how it went
                ev.silent = true
                assertEquals("unreachable", p.ask { Retry(it, "medtrum") })
                assertEquals("unreachable", p.account().state)
                ev.silent = false
                assertNull(p.ask { Retry(it, "medtrum") })
                assertNull(p.itIs(true))
                p.until("her insulin") { p.units == LUCIAS }
                p.until("live") { p.account().state == "live" }
                // while the hub reads it `sources` does
                ev.silent = true
                assertNull(p.ask { Retry(it, "medtrum") })
                p.until("silent") { p.account().state == "unreachable" }
                assertEquals("what it said last stays, with its time", LUCIAS, p.units)
                assertNull(p.ask { Network(it, online = false, again = false) })
                assertNull(p.ask { Retry(it, "medtrum") })
                p.until("offline") { p.account().state == "offline" }
                ev.silent = false
                assertNull(p.ask { Network(it, online = true, again = true) })
                p.until("back by itself", 10) { p.account().state == "live" }
            }
        }

    /** The names didn't come with the sign-in, and nobody said whose it is: they are asked for again. */
    @Test fun signedInWithoutNames() =
        with { llu, ev ->
            LogicHere(dir, llu, ev).use { p ->
                p.readsAna()
                assertNull(p.signIn())
                ev.silent = true
            }
            again()
            LogicHere(dir, llu, ev).use { p ->
                // from the disk
                assertEquals(listOf(Someone("70002", "Lucía")), p.account().people)
                p.until("silent") { p.account().state == "unreachable" }
                ev.silent = false
                assertNull(p.ask { Network(it, online = true, again = true) })
                p.until("answered") { p.account().state == "connecting" }
            }
        }

    @Test fun signedOutAndInAgain() =
        with { llu, ev ->
            LogicHere(dir, llu, ev).use { p ->
                p.lucias()
                assertNull(p.ask { SignOut(it, "medtrum") })
                assertNull(p.units)
                assertEquals(SourceSetUp("medtrum"), p.account())
                assertNull(p.question())
                assertFalse(secret.exists())
            }
            again()
            LogicHere(dir, llu, ev).use { p ->
                assertEquals(SourceSetUp("medtrum"), p.account())
                p.until("Ana's glucose") { p.shows(ANAS) }
                Thread.sleep(1_000)
                assertNull(p.units)
                // the same account, beside the same person
                assertNull(p.signIn())
                p.until("her insulin") { p.units == LUCIAS }
            }
        }

    /** A sign-in taken back at once, also while EasyView is silent, and one that had just succeeded: the account is as before. */
    @Test fun aSignInCalledOff() =
        with { llu, ev ->
            LogicHere(dir, llu, ev).use { p ->
                p.readsAna()
                assertNull(p.signIn())
                assertNull(p.ask { CancelSignIn(it, "medtrum") })
                assertEquals(SourceSetUp("medtrum"), p.account())
                assertFalse(secret.exists())

                assertNull(p.signIn())
                assertNull(p.itIs(true))
                p.until("her insulin") { p.units == LUCIAS }
                ev.slow = 20_000
                val other = p.send { SignIn(it, "medtrum", "other@example.com", FakeEasyView.PASSWORD, "eu") }
                Thread.sleep(500)
                val t = System.nanoTime()
                assertNull(p.ask { CancelSignIn(it, "medtrum") })
                assertTrue("it waited for EasyView", System.nanoTime() - t < 5_000_000_000)
                assertEquals("cancelled", p.answer(other))
                ev.slow = 0
                assertEquals(ME to "fr", p.account().let { it.account to it.region })

                assertNull(p.signIn(email = "other@example.com"))
                assertEquals("other@example.com", p.account().account)
                p.until("off the card") { p.units == null }
                assertNull(p.ask { CancelSignIn(it, "medtrum") })
                assertEquals(ME to "70002", p.account().let { it.account to it.reads })
                p.until("her insulin again") { p.units == LUCIAS }
                assertNull(p.ask { CancelSignIn(it, "medtrum") }) // nothing to call off
                assertEquals(ME, p.account().account)
            }
        }

    /** What is kept of the account can't be read for a moment, its file or its key, while a sign-in is taken back: the account is as before. */
    @Test fun aSignInCalledOffOverOneThatCantBeRead() =
        with { llu, ev ->
            LogicHere(dir, llu, ev).use { p ->
                assertNull(p.signIn())
                for (file in listOf(secret, File(dir, "keys/sukrara.${EasyViewPump.NAME}.key"))) {
                    val aside = File(dir, "aside")
                    // what is no file fails as one that another program holds
                    assertTrue(file.renameTo(aside) && file.mkdir())
                    ev.slow = 20_000
                    val other = p.send { SignIn(it, "medtrum", "other@example.com", FakeEasyView.PASSWORD, "eu") }
                    Thread.sleep(1_000)
                    assertTrue(file.delete() && aside.renameTo(file))
                    assertNull(p.ask { CancelSignIn(it, "medtrum") })
                    assertEquals("cancelled", p.answer(other))
                    ev.slow = 0
                    assertTrue("${file.name}: a good account was deleted", secret.exists())
                }
            }
            again()
            LogicHere(dir, llu, ev).use { p -> assertEquals(ME to null, p.account().let { it.account to it.trouble }) }
        }

    /**
     * EasyView asked to wait: nothing asks it again before, not as another person's glucose is read and hers again, nor after a start. Who
     * signs in does.
     */
    @Test fun askedToWait() =
        with { llu, ev ->
            fun calls() = ev.asked.get() + ev.logins.get()
            LogicHere(dir, llu, ev).use { p ->
                p.lucias()
                ev.code = 429
                assertNull(p.ask { Retry(it, "medtrum") })
                p.until("asked to wait") { p.account().state == "rateLimited" }
                ev.code = 0
                val asked = calls()
                llu.two = true
                for (patient in listOf(FakeLibreLinkUp.BEA, FakeLibreLinkUp.PATIENT)) {
                    assertNull(p.ask { Patient(it, "libreLinkUp", patient, history = p.history) })
                }
                p.until("her pump again") { p.logic.pumpHub.state.value.source != null }
                Thread.sleep(2_000)
                assertEquals("asked before its time", asked, calls())
                assertEquals("rateLimited", p.account().state)
            }
            val asked = calls()
            again()
            LogicHere(dir, llu, ev).use { p ->
                p.until("it waits still") { p.account().state == "rateLimited" }
                assertEquals("rateLimited", p.ask { Retry(it, "medtrum") })
                Thread.sleep(1_000)
                assertEquals("asked before its time after a start", asked, calls())
                assertNull(p.signIn())
                assertTrue(calls() > asked)
            }
            // the PC's clock was put back: nobody waits for it to come round
            assertEquals(listOf(600L, 1L, 0L, 0L), listOf(1_000L, 1_599L, 1_600L, 999L).map(AskedToWait(1_000, 600)::left))
        }

    /** Nothing that a person does about an alert waits for what was asked of a source, or about one, before it. */
    @Test fun aMuteWaitsForNobody() =
        with { llu, ev ->
            LogicHere(dir, llu, ev).use { p ->
                p.lucias()
                val q = p.question()!!
                // as while another person's readings take the place of hers, which the answer about the pump waits for
                p.logic.changing.update { it + 1 }
                val t = System.nanoTime()
                val before = p.send { PumpIs(it, q, true) }
                assertNull(p.ask { Mute(it, "high", 30) })
                assertTrue("it waited", System.nanoTime() - t < 3_000_000_000)
                assertTrue("nothing was there to wait for", p.said.none { it is Ok && it.q == before || it is Failed && it.q == before })
                p.logic.changing.update { it - 1 }
                assertNull(p.answer(before))
            }
        }

    /** The password was changed at EasyView: its pump leaves the card, and nothing tries the old one again, not after a start either. */
    @Test fun thePasswordRefusedLater() =
        with { llu, ev ->
            LogicHere(dir, llu, ev).use { p ->
                p.lucias()
                ev.password = "another"
                ev.session = 2
                assertNull(p.ask { Retry(it, "medtrum") })
                p.until("signed out") { p.account().state == "signedOut" }
                p.until("off the card") { p.units == null }
                assertEquals(ME, p.account().account)
            }
            val tried = ev.logins.get()
            again()
            LogicHere(dir, llu, ev).use { p ->
                assertEquals(ME to "signedOut", p.account().let { it.account to it.state })
                Thread.sleep(3_000)
                assertEquals(tried, ev.logins.get())
                assertNull(p.units)
                assertNull(p.signIn("another"))
                p.until("her insulin") { p.units == LUCIAS }
            }
        }

    /** What is kept of the account is damaged: said, and signing in again is the way out. */
    @Test fun theAccountDamaged() =
        with { llu, ev ->
            LogicHere(dir, llu, ev).use { p -> assertNull(p.signIn()) }
            again()
            secret.writeText("damaged")
            LogicHere(dir, llu, ev).use { p ->
                assertEquals(SourceSetUp("medtrum", trouble = "lost"), p.account())
                assertNull(p.signIn())
                assertEquals(ME to null, p.account().let { it.account to it.trouble })
            }
        }

    /** The pump chosen on this PC; null = not answered. */
    private fun uses(pump: String?) = JsonObject(mapOf("source.pump" to JsonPrimitive(pump)))

    /**
     * A pump may be correcting a high by itself: while one is used that nothing is heard of, the window is told so in the same message that
     * has nothing of it (contracts/alerts/SPEC.md §2: no *Take insulin* then, a dose on top would be a double one). Never beside a pen.
     */
    @Test fun aPumpNothingIsHeardOf() =
        with { llu, ev ->
            LogicHere(dir, llu, ev).use { p ->
                fun unheard(
                    why: String,
                    want: Boolean,
                ) = p.until("$why: $want") { p.last<Pump>().unheard == want }
                p.readsAna()
                assertFalse("a pen", p.last<Pump>().unheard)
                assertNull(p.ask { SetSettings(it, uses("medtrum")) })
                unheard("chosen, nobody signed in", true)
                val from = p.said.size
                assertNull(p.signIn())
                assertTrue("nobody said whose it is", p.last<Pump>().unheard)
                assertNull(p.itIs(true))
                p.until("her insulin") { p.last<Pump>().status != null }
                assertFalse("it is heard", p.last<Pump>().unheard)
                assertNull(p.itIs(false))
                p.until("off the card") { p.last<Pump>().status == null }
                assertTrue("someone else's", p.last<Pump>().unheard)
                assertEquals(emptyList<Pump>(), p.said.drop(from).filterIsInstance<Pump>().filter { (it.status == null) != it.unheard })
                assertNull(p.ask { SetSettings(it, uses("none")) })
                unheard("no pump", false)
                assertNull(p.ask { SetSettings(it, uses(null)) })
                unheard("signed in, and no pump chosen", true)
                assertNull(p.ask { SignOut(it, "medtrum") })
                unheard("signed out", false)
            }
        }

    @Test fun anotherPumpInUse() =
        with { llu, ev ->
            LogicHere(dir, llu, ev).use { p ->
                p.lucias()
                assertNull(p.ask { SetSettings(it, uses("none")) })
                p.until("off the card") { p.units == null }
                assertNull(p.ask { SetSettings(it, uses("medtrum")) })
                p.until("on it again") { p.units == LUCIAS }
            }
        }

    /** The process as it ships, killed again and again: the account, whom it reads and what was said stay, and nothing secret is written down. */
    @Test fun killedAndStarted() =
        with { llu, ev ->
            LogicHere(dir, llu, ev).use { it.lucias() }

            fun start() = LogicProcess(dir, "--llu", llu.url, "--easyview", ev.url).also { it.ready() }

            fun LogicProcess.account() = got.mapNotNull { it.m as? Sources }.last().pumps.single()

            // `last` is there only once the hub reads the pump: it is still said to be hers
            fun LogicProcess.live() {
                val end = System.nanoTime() + 60_000_000_000
                while (account().let { it.state != "live" || it.last == null }) {
                    check(System.nanoTime() < end) { "her pump isn't read: ${account()}; ${got.mapNotNull { it.m as? Flow }.lastOrNull()}; ${log()}" }
                    Thread.sleep(50)
                }
            }
            repeat(2) {
                start().use { p ->
                    assertEquals(ME to "70002", p.account().let { it.account to it.reads })
                    p.live()
                }
            }
            start().use { p ->
                assertNull(p.ask { SignOut(it, "medtrum") })
                assertNull(p.account().account)
                ev.slow = 3_000
                p.send(SignIn(700, "medtrum", ME, FakeEasyView.PASSWORD, "fr"))
                Thread.sleep(500)
            }
            ev.slow = 0
            // killed as it signed in: nobody is
            start().use { p ->
                assertEquals(SourceSetUp("medtrum"), p.account())
                assertNull(p.ask { SignIn(it, "medtrum", ME, FakeEasyView.PASSWORD, "fr") })
                p.live()
                assertNull(p.ask { Quit(it) })
                p.ended(3)
            }
            val log = File(dir, "files/diag").walk().filter { it.isFile }.joinToString("\n") { it.readText() }
            assertTrue("no log", "easyview" in log)
            for (word in listOf(ME, FakeEasyView.PASSWORD, "Luc", "session=")) assertFalse("$word is in the log", word in log)
        }

    /** A made-up EasyView of this PC alone; without one it asks nowhere. */
    @Test fun noOtherServer() {
        for (wrong in listOf("https://easyview.medtrum.eu", "http://easyview.medtrum.eu:80", "http://192.168.1.4:80")) {
            LogicProcess(folder.newFolder(), "--easyview", wrong).use { assertEquals(wrong, 1, it.ended(20)) }
        }
        LogicProcess(dir).use { p ->
            p.ready()
            assertEquals("unreachable", p.ask { SignIn(it, "medtrum", ME, FakeEasyView.PASSWORD, "eu") })
        }
    }

    private companion object {
        const val ME = "me@example.com"
        const val ANAS = 120
        const val LUCIAS = 2.5
        const val MARCS = 1.25
    }
}

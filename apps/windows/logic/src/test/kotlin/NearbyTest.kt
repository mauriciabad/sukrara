// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import kotlinx.serialization.json.buildJsonObject
import app.mauri.sukrara.protocol.ble.BleFraming
import java.util.Base64
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The phone nearby (docs/67), over the process as it ships and made-up wearers whose phones are Android's own code ([PhoneNearby]): every frame goes
 * through the pipe, and no radio is anywhere.
 */
class NearbyTest {
    @get:Rule val folder = TemporaryFolder()

    private val dir by lazy { folder.newFolder() }

    private inline fun <reified T> LogicProcess.last() = got.mapNotNull { it.m as? T }.last()

    private fun LogicProcess.values() =
        got.mapNotNull { it.m as? Readings }.let { all -> all.filter { it.history == all.last().history }.flatMap { it.list } }.map { it[1].jsonPrimitive.int }.toSet()

    private fun LogicProcess.times() =
        got.mapNotNull { it.m as? Readings }.let { all -> all.filter { it.history == all.last().history }.flatMap { it.list } }.map { it[0].jsonPrimitive.long }.toSet()

    private fun LogicProcess.until(
        what: String,
        s: Long = PATIENCE_S,
        so: () -> Boolean,
    ) {
        val end = System.nanoTime() + s * 1_000_000_000
        while (!so()) {
            check(System.nanoTime() < end) { "not $what in $s s; ${last<Link>()}; ${got.map { it.m }.filter { it !is Beat && it !is SendFrame }.takeLast(5)}" }
            Thread.sleep(50)
        }
    }

    private fun LogicProcess.link(state: String) = until("link $state") { last<Link>().state == state }

    /** [ana]'s glucose is [mgdl] from now on, and shows here. A minute's reading may stay as it was: the next one says it. */
    private fun LogicProcess.shows(
        ana: Wearer,
        mgdl: Int,
    ) = until("$mgdl", 150) {
        ana.reads(mgdl)
        Thread.sleep(300)
        last<Glucose>().reading?.mgdl == mgdl
    }

    private fun LogicProcess.lows() = got.count { g -> (g.m as? Ring)?.let { it.kind == "low" && it.sound } == true }

    private fun id(n: Int) = "2d9be2ad-6d3a-4bd1-a3f1-9df0c5b6a%03d".format(n)

    private fun carbs(
        n: Int,
        amount: Double,
    ) = buildJsonObject {
        put("id", id(n))
        put("k", "carbs")
        put("a", amount)
        put("t", System.currentTimeMillis() / 1_000 - 60)
        put("n", "")
        put("u", System.currentTimeMillis())
        put("del", false)
        put("o", "mac")
    }

    private fun LogicProcess.path(path: String) = until("path $path") { last<Link>().path == path }

    /** *Pair nearby* is open on [ana]'s phone, and asked: the code both show. */
    private fun LogicProcess.asks(
        ana: Wearer,
        same: Boolean? = null,
    ): String {
        assertNull(ask { SearchNearby(it, on = true) })
        ana.pairs()
        until("an offer") { last<Offers>().list.any { it.name == "Ana" } }
        val offer = last<Offers>().list.first { it.name == "Ana" }
        assertNull(offer.update)
        // the page goes as the person asks
        assertNull(ask { SearchNearby(it, on = false) })
        until("no offer") { last<Offers>().list.isEmpty() }
        assertNull(ask { JoinNearby(it, offer.id, "A PC", same = same, history = history) })
        assertTrue("${last<Link>()}", last<Link>().state in setOf("joining", "requested"))
        until("a code") { last<Link>().pairing?.code != null }
        val code = last<Link>().pairing!!.code!!
        assertEquals("both show the same", ana.request().code, code)
        return code
    }

    private fun LogicProcess.own() {
        ready()
        assertNull(ask { Choose(it, "yours", "libreLinkUp", history = history) })
        assertNull(ask { SignIn(it, "libreLinkUp", "made-up@example.com", "right") })
        shows(OWN)
    }

    /** From the first look to the leave, and no internet anywhere: not here, not there. */
    @Test fun withoutInternet() {
        val phone = PhoneNearby("A1")
        Wearer("Ana", null, phone).use { ana ->
            ana.reads(HERS, minutes = DAY)
            ana.isFollowed()
            LogicProcess(dir, radio = MadeUpRadio(phone)).use { p ->
                p.ready()
                Thread.sleep(1_000)
                assertTrue("nobody looks yet", p.got.none { it.m is Radio })
                assertTrue(p.got.any { (it.m as? Offers)?.list?.isEmpty() == true })
                assertEquals("noInvite", p.ask { JoinNearby(it, "made-up", "A PC", history = p.history) })
                assertEquals("changed", p.ask { JoinNearby(it, "made-up", "A PC", history = p.history!! - 1) })
                val code = p.asks(ana)
                assertEquals("changed", p.ask { SameCode(it, "x$code", same = true) })
                assertEquals("changed", p.ask { SameCode(it, "x$code", same = false) })
                assertNull(p.ask { SameCode(it, code, same = true) })
                assertEquals(Pairing(code, confirmed = true), p.last<Link>().pairing)
                assertNull("nothing of hers yet", p.last<Glucose>().reading)
                ana.allow()
                p.link("following")
                p.path("nearby")
                p.shows(HERS)
                p.until("her whole day, without a hole") { p.times().size >= DAY }
                ana.alert("low", 60)
                p.until("a ring") { p.lows() == 1 }
                ana.writers(true)
                p.until("leave to write") { p.last<Treatments>().canWrite }
                assertNull(p.ask { LogTreatment(it, carbs(1, 12.0)) })
                p.until("sent") { p.last<Treatments>().deliveries[id(1)] == "sent" }
                assertEquals(12.0, ana.entry(id(1))?.amount)
                assertEquals("Ana", p.last<Link>().name)
                assertEquals(2, ana.followers())
                // out of reach, and back with what came meanwhile
                phone.inRange = false
                p.path("offline")
                ana.reads(HERS + 5)
                assertNull(p.ask { LogTreatment(it, carbs(2, 20.0)) })
                Thread.sleep(1_000)
                assertNull("she is out of reach", ana.entry(id(2)))
                phone.inRange = true
                p.path("nearby")
                p.shows(ana, HERS + 5)
                p.until("sent") { p.last<Treatments>().deliveries[id(2)] == "sent" }
                assertEquals(20.0, ana.entry(id(2))?.amount)
                // from the start: the phone is found anew
                val looked = p.got.count { it.m == Radio(true) }
                assertNull(p.ask { Retry(it, "sukrara") })
                p.until("looked for again") { p.got.count { it.m == Radio(true) } > looked }
                p.path("nearby")
                p.shows(ana, HERS + 9)
                // she hears of the leave over Bluetooth
                assertNull(p.ask { LeaveThem(it, keep = true) })
                p.until("told") { ana.followers() == 1 }
                p.until("nobody left to tell") { p.last<Link>().untold == null }
                p.until("the radio off") { p.last<Radio>() == Radio(false) }
            }
        }
    }

    /** Over both ways at once, and over the internet alone while there is no Bluetooth: what comes twice counts once. */
    @Test fun bothWays() {
        val phone = PhoneNearby("A1")
        LocalRelay().use { relay ->
            Wearer("Ana", relay, phone).use { ana ->
                ana.reads(HERS)
                val radio = MadeUpRadio(phone)
                radio.blocked = "off"
                LogicProcess(dir, "--relay", relay.url, radio = radio).use { p ->
                    p.ready()
                    assertNull(p.ask(60) { Invite(it, ana.invite()) })
                    assertNull(p.ask { Join(it, "A PC", history = p.history) })
                    ana.allow()
                    p.link("following")
                    p.shows(HERS)
                    p.path("internet")
                    radio.blocked = null
                    p.path("nearby")
                    p.shows(ana, 60)
                    // her own alert, over both
                    ana.alert("low", 60)
                    p.until("a ring") { p.lows() > 0 }
                    Thread.sleep(5_000)
                    assertEquals("the same low twice", 1, p.lows())
                    var value = HERS
                    for (why in listOf("off", "refused", "missing")) {
                        radio.blocked = why
                        p.path("internet")
                        p.shows(ana, ++value)
                        radio.blocked = null
                        p.path("nearby")
                    }
                }
            }
        }
    }

    /** A follow that is there, and another person's phone nearer than hers: that one is told nothing and left, and nothing of it shows. */
    @Test fun anotherPersonsPhoneIsLeft() {
        val phone = PhoneNearby("A1")
        val another = PhoneNearby("B1")
        LocalRelay().use { relay ->
            Wearer("Ana", relay, phone).use { ana ->
                Wearer("Bea", null, another).use { bea ->
                    ana.reads(HERS)
                    bea.reads(BEAS)
                    bea.isFollowed()
                    phone.inRange = false
                    another.inRange = false
                    val radio = MadeUpRadio(another, phone)
                    LogicProcess(dir, "--relay", relay.url, radio = radio).use { p ->
                        p.ready()
                        assertNull(p.ask(60) { Invite(it, ana.invite()) })
                        assertNull(p.ask { Join(it, "A PC", history = p.history) })
                        ana.allow()
                        p.link("following")
                        p.shows(HERS)
                        another.inRange = true
                        p.until("left") { LeavePhone("B1", 600) in radio.left }
                        assertEquals(setOf("HELLO"), another.heard.toSet())
                        assertEquals("internet", p.last<Link>().path)
                        phone.inRange = true
                        p.path("nearby")
                        p.shows(ana, HERS + 1)
                        assertTrue("${p.values()}", p.values().none { it == BEAS })
                        assertTrue(p.got.none { (it.m as? Glucose)?.reading?.mgdl == BEAS })
                    }
                }
            }
        }
    }

    /** Codes that differ, and a request that is taken back: what was read goes on, and nothing else is left of them. */
    @Test fun aPairingThatEnds() {
        val phone = PhoneNearby("A1")
        FakeLibreLinkUp().use { llu ->
            Wearer("Ana", null, phone).use { ana ->
                ana.reads(HERS)
                ana.isFollowed()
                LogicProcess(dir, "--llu", llu.url, radio = MadeUpRadio(phone)).use { p ->
                    p.own()
                    val history = p.history
                    val code = p.asks(ana, same = true)
                    // she says yes, but the person sees another code there: whoever answered isn't believed
                    ana.allow()
                    Thread.sleep(2_000)
                    assertEquals("requested", p.last<Link>().state)
                    assertEquals(Pairing(code, confirmed = false), p.last<Link>().pairing)
                    val followers = ana.followers()
                    assertNull(p.ask { SameCode(it, code, same = false) })
                    assertEquals("notFollowing", p.last<Link>().state)
                    assertNull(p.last<Link>().untold)
                    Thread.sleep(2_000)
                    assertEquals("nobody is told", followers, ana.followers())
                    // again, and taken back: this time she is told
                    p.asks(ana)
                    assertEquals("following", p.ask { JoinNearby(it, p.offersEver().last(), "A PC", history = p.history) })
                    assertNull(p.ask { CancelJoin(it) })
                    assertEquals("notFollowing", p.last<Link>().state)
                    p.until("withdrawn") { ana.waiting() == 0 }
                    assertEquals(Chosen("yours", "libreLinkUp"), p.last<Sources>().chosen)
                    assertEquals(history, p.history)
                    assertEquals(setOf(OWN), p.values())
                    p.until("the radio off") { p.last<Radio>() == Radio(false) }
                }
            }
        }
    }

    private fun LogicProcess.offersEver() = got.mapNotNull { it.m as? Offers }.flatMap { o -> o.list.map { it.id } }

    /** Whatever is near and says it is a wearer's phone: a message nested thousands deep ends no process, and with it no alert. */
    @Test fun aPhoneThatMeansHarm() =
        LogicProcess(dir).use { p ->
            p.ready()
            assertNull(p.ask { SearchNearby(it, on = true) })
            p.until("looked for") { p.got.any { it.m == Radio(true) } }
            val tooDeep = "[\"EVENT\"," + "{\"a\":".repeat(40_000) + "1" + "}".repeat(40_000) + "]"
            repeat(2) {
                p.send(Nearby("open", "C1", 517))
                for (f in BleFraming.frames(3, tooDeep.encodeToByteArray(), 517)) p.send(Frame("C1", Base64.getEncoder().encodeToString(f)))
                p.send(Nearby("closed", "C1"))
            }
            assertNull(p.ask { Sleeps(it) })
            p.await("beat", 7) { it is Beat && it.ran != null }
            assertTrue(p.process.isAlive)
        }

    /**
     * Killed while the codes are compared, and again while it follows: each time it looks for the phone by itself. Nobody else follows her: her
     * phone stays there until this PC has the code, and after her yes the key waits for the person's here.
     */
    @Test fun aRestartInBetween() {
        val phone = PhoneNearby("A1")

        fun process() = LogicProcess(dir, radio = MadeUpRadio(phone))
        Wearer("Ana", null, phone).use { ana ->
            ana.reads(HERS)
            process().use { p ->
                p.ready()
                assertNull(p.ask { SearchNearby(it, on = true) })
                ana.pairs()
                p.until("an offer") { p.last<Offers>().list.isNotEmpty() }
                assertNull(p.ask { JoinNearby(it, p.last<Offers>().list.single().id, "A PC", history = p.history) })
                val code = ana.request().code
                p.until("a code") { p.last<Link>().pairing?.code != null }
                assertEquals(Pairing(code, confirmed = false), p.last<Link>().pairing)
            }
            process().use { p ->
                p.ready()
                p.link("requested")
                assertEquals(emptyList<Offer>(), p.last<Offers>().list)
                p.until("looked for") { p.got.any { it.m == Radio(true) } }
                val code = ana.request().code
                ana.allow()
                p.until("a code") { p.last<Link>().pairing?.code != null }
                assertEquals(code, p.last<Link>().pairing?.code)
                Thread.sleep(1_000)
                assertEquals("requested", p.last<Link>().state)
            }
            process().use { p ->
                p.ready()
                p.link("requested")
                assertNull(p.last<Glucose>().reading)
                val code = checkNotNull(p.last<Link>().pairing?.code)
                assertNull(p.ask { SameCode(it, code, same = true) })
                p.link("following")
                p.path("nearby")
                p.shows(HERS)
            }
            ana.reads(HERS + 3)
            process().use { p ->
                p.ready()
                p.path("nearby")
                p.shows(ana, HERS + 3)
            }
        }
    }

    /** She stopped sharing, and this PC asks again beside her phone: the new code comes and her yes is heard, without a restart. */
    @Test fun stoppedAndPairedAgain() {
        val phone = PhoneNearby("A1")
        LocalRelay().use { relay ->
            Wearer("Ana", relay, phone).use { ana ->
                ana.reads(HERS)
                LogicProcess(dir, "--relay", relay.url, radio = MadeUpRadio(phone)).use { p ->
                    p.ready()
                    val first = p.asks(ana)
                    assertNull(p.ask { SameCode(it, first, same = true) })
                    ana.allow()
                    p.link("following")
                    p.shows(HERS)
                    ana.remove()
                    p.link("revoked")
                    val second = p.asks(ana)
                    assertNull(p.ask { SameCode(it, second, same = true) })
                    ana.allow()
                    p.link("following")
                    p.shows(ana, HERS + 1)
                }
            }
        }
    }

    private companion object {
        const val OWN = 120
        const val HERS = 143
        const val BEAS = 211

        /** In minutes, whole hours of which the wearer's phone gives a new follower. */
        const val DAY = 22 * 60
    }
}

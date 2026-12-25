// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.desktop.FakePhones.Companion.DAY
import app.mauri.sukrara.desktop.FakePhones.Companion.now
import app.mauri.sukrara.desktop.FakePhones.Phone
import app.mauri.sukrara.desktop.FakePhones.Worn
import app.mauri.sukrara.sensor.juggluco.JugglucoSecret
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** docs/67 "Juggluco on this network", over the process as it ships and made-up phones on this machine ([FakePhones]). */
class OnThisNetworkTest {
    @get:Rule val folder = TemporaryFolder()

    private val dir by lazy { folder.newFolder() }

    private fun home(
        vararg addresses: String,
        block: (FakePhones) -> Unit,
    ) = FakePhones(*addresses).use(block)

    private fun process(phones: FakePhones) = LogicProcess(dir, "--juggluco", phones.argument)

    /** Ana's phone, with the second sensor she has had; Leo's. Their values never meet. */
    private fun ana(secret: String? = null) = Phone(Worn("ANA0", now() - 23 * DAY, 110, end = now() - 9 * DAY), Worn("ANA1", now() - 9 * DAY, 110), secret = secret)

    private fun leo() = Phone(Worn("LEO1", now() - 6 * DAY, 200, second = 20))

    private fun LogicProcess.sources() = got.mapNotNull { it.m as? Sources }.last()

    private fun LogicProcess.lan() = sources().list.first { it.kind == "lanJuggluco" }

    private fun LogicProcess.sensor() = got.mapNotNull { it.m as? Sensor }.last()

    private fun LogicProcess.why() = got.mapNotNull { it.m as? Why }.last()

    private fun LogicProcess.shown() = got.mapNotNull { it.m as? Glucose }.last().reading?.mgdl

    /** Until [so] holds of what was said last: it may have come before an answer. */
    private fun LogicProcess.until(
        what: String,
        s: Long = PATIENCE_S,
        so: LogicProcess.() -> Boolean,
    ) {
        val end = System.nanoTime() + s * 1_000_000_000
        while (!so()) {
            check(System.nanoTime() < end) { "not $what in $s s: ${lan()}; shows ${shown()}" }
            Thread.sleep(50)
        }
    }

    /** The rows of the history that the window has now. */
    private fun LogicProcess.rows() =
        got.mapNotNull { it.m as? Readings }.let { all -> all.filter { it.history == all.last().history }.flatMap { it.list } }.map { it[0].jsonPrimitive.long to it[1].jsonPrimitive.int }

    private fun LogicProcess.values() = rows().map { it.second }.toSet()

    private fun LogicProcess.site(
        url: String,
        token: String? = null,
        same: Boolean? = null,
    ) = ask(60) { Site(it, "lanJuggluco", url, token, treatments = false, same = same, history = history) }

    private fun LogicProcess.choose() = ask { Choose(it, "yours", "lanJuggluco", history = history) }

    private fun LogicProcess.patient(
        id: String?,
        same: Boolean?,
    ) = ask { Patient(it, "lanJuggluco", id, same, history) }

    /** Reads the phone at [url], and shows a value of it. */
    private fun LogicProcess.reads(
        url: String,
        phone: Phone,
    ) {
        ready()
        assertNull(site(url))
        assertNull(choose())
        until("a value of $url") { shown() in phone.values() }
    }

    /** Nothing is asked before the person's yes, one step at a time: a look reads nothing, one phone found isn't taken, and only the chosen one is read. */
    @Test fun aFoundPhoneIsReadOnlyOnceItIsChosen() =
        home("192.168.1.23", "192.168.1.42", "192.168.1.50") { phones ->
            val ana = ana()
            phones["192.168.1.23"] = ana
            phones["192.168.1.42"] = leo().let { Phone(*it.sensors.toTypedArray(), secret = SECRET) }
            phones.at("192.168.1.50").other = { x -> with(FakePhones) { x.say("a printer") } }
            val all = listOf("192.168.1.23", "192.168.1.42", "192.168.1.50").map(phones::at)
            process(phones).use { p ->
                p.ready()
                assertEquals(SourceSetUp("lanJuggluco"), p.lan())
                Thread.sleep(2_000)
                assertEquals("before anybody asked for it", 0, all.sumOf { it.asked.size })
                assertNull(p.ask(60) { LookFor(it, "lanJuggluco") })
                assertEquals(listOf(Found("192.168.1.23", false), Found("192.168.1.42", true)), p.lan().found)
                assertEquals("one question each", listOf(1, 1, 1), all.map { it.asked.size })
                assertTrue(all.all { place -> place.asked.all { it.secret == null && it.path == "/api/v1/status.json?" } })
                assertNull(p.lan().account)
                // what isn't one of the home, and what isn't Juggluco
                for (no in listOf("8.8.8.8", "phone.local", "127.0.0.1", "127.0.0.1:${phones.argument.substringAfterLast(':')}", "http://192.168.1.23", "")) {
                    assertEquals(no, "notHome", p.site(no, SECRET))
                }
                assertEquals("notJuggluco", p.site("192.168.1.50", SECRET))
                assertEquals("unreachable", p.site("192.168.1.99", SECRET))
                assertEquals("refused", p.site("192.168.1.42"))
                assertNull(p.lan().account)
                assertTrue(phones.at("192.168.1.50").asked.all { it.secret == null })
                // chosen: it says how it is, and is no source yet
                assertNull(p.site("192.168.1.23"))
                val set = p.lan()
                assertEquals(listOf("192.168.1.23", "live", "ANA1"), listOf(set.account, set.state, set.reads))
                assertTrue("${set.last}", now() - set.last!! < 120)
                assertNull(p.sources().chosen)
                assertTrue(p.got.none { (it.m as? Glucose)?.reading != null })
                assertNull(p.choose())
                assertEquals(Chosen("yours", "lanJuggluco"), p.sources().chosen)
                p.until("a value") { shown() in ana.values() }
                p.until("its history", 120) { rows().any { it.first < now() - 20 * DAY } && lan().fill == Fill("fills") }
                assertEquals(ana.values(), p.values())
                assertNull(p.lan().waits)
                assertNotNull(p.lan().held)
                // its sensor, as long as the person says it lasts
                p.until("its sensor") { sensor().let { it.id == "ANA1" && it.start != null && it.end != null } }
                val end = p.sensor().end!!
                assertEquals("its start", end - 15 * DAY, p.sensor().start)
                assertEquals("fifteen days", 15 * DAY.toDouble(), (end - (now() - 9 * DAY)).toDouble(), 120.0)
                assertNull(p.ask { SetSettings(it, JsonObject(mapOf("source.jugglucoWear" to JsonPrimitive(10 * 1_440)))) })
                p.until("ten days") { sensor().end == end - 5 * DAY }
                assertEquals("another is asked for nothing it wasn't chosen for", 2, phones.at("192.168.1.42").asked.size)
            }
        }

    /** The API secret: missing, wrong, right, still there after a start, taken off; nowhere on the disk as it is, nor sent to anyone else. */
    @Test fun itsSecret() =
        home("192.168.1.23", "192.168.1.42") { phones ->
            phones["192.168.1.23"] = leo()
            val ana = ana(SECRET)
            phones["192.168.1.42"] = ana
            process(phones).use { p ->
                p.ready()
                assertEquals("refused", p.site("192.168.1.42", ""))
                assertEquals("refused", p.site("192.168.1.42", "another"))
                assertNull(p.lan().account)
                assertNull(p.site("192.168.1.42", " $SECRET "))
                assertTrue(p.lan().token)
                assertNull(p.choose())
                p.until("a value") { shown() in ana.values() }
            }
            process(phones).use { p ->
                p.ready()
                assertEquals("192.168.1.42" to true, p.lan().let { it.account to it.token })
                p.until("live") { lan().state == "live" }
                // taken off, or another one: the phone refuses, and everything stays as it was
                assertEquals("refused", p.site("192.168.1.42", ""))
                assertTrue(p.lan().token)
                p.reads(60, ana)
                assertNull(p.ask { SignOut(it, "lanJuggluco") })
                assertEquals(listOf(null, null, false), p.lan().let { listOf(it.account, it.state, it.token) })
                assertNotNull("whose readings are here is still known", p.lan().held)
                assertTrue(p.rows().isNotEmpty())
                assertEquals("refused", p.site("192.168.1.42"))
            }
            assertTrue(phones.at("192.168.1.23").asked.isEmpty())
            assertNowhere(SECRET)
        }

    /** On the disk, as it is or as it is sent. */
    private fun assertNowhere(secret: String) {
        for (f in dir.walk().filter { it.isFile }) {
            val text = f.readBytes().toString(Charsets.ISO_8859_1)
            assertTrue("in $f", secret !in text && JugglucoSecret.header(secret) !in text)
        }
    }

    /** A reading the phone takes now comes at once, over the open stream. */
    private fun LogicProcess.reads(
        mgdl: Int,
        phone: Phone,
    ) {
        phone.reads(mgdl)
        until("$mgdl", 15) { shown() == mgdl }
    }

    /** A low rings; killed in the middle, it goes on with the same phone, asks nobody anything, and reads its weeks no second time. */
    @Test fun killedInTheMiddle() =
        home("192.168.1.23") { phones ->
            val ana = ana()
            phones["192.168.1.23"] = ana
            // the readings themselves, not how many lines: one whose trend changed goes out a second time
            var before = emptySet<Pair<Long, Int>>()
            process(phones).use { p ->
                p.reads("192.168.1.23", ana)
                p.until("its history", 90) { lan().fill == Fill("fills") }
                p.reads(60, ana)
                p.await("the ring", 30) { it is Ring && it.kind == "low" && it.sound }
                before = p.rows().toSet()
            }
            ana.asked.clear()
            process(phones).use { p ->
                p.ready()
                p.until("live") { lan().state == "live" }
                assertEquals("ANA1", p.lan().reads)
                try {
                    p.until("everything of before") { rows().toSet().containsAll(before) }
                } catch (e: IllegalStateException) {
                    val gone = (before - p.rows().toSet()).map { (now() - it.first) / 60 }.sorted()
                    throw AssertionError("${gone.size} readings of ${before.size} aren't back, ${gone.take(9)} … ${gone.takeLast(3)} min old; it has ${p.rows().size}; its log: ${p.log()}", e)
                }
                assertNull(p.lan().waits)
                // the PC slept: the phone is asked again before the rules look
                val asked = ana.asked.size
                assertNull(p.ask(20) { Awake(it, online = true) })
                assertTrue("not asked anew", ana.asked.size > asked)
                p.reads(100, ana)
                assertTrue(ana.asked.none { "interval=270" in it.path })
                assertNull(p.ask { BringBack(it, "lanJuggluco", on = true) })
                p.until("asked for again") { ana.asked.any { "interval=270" in it.path } }
            }
        }

    /** The phone gone: it is said, looked for in its own network after three tries, and read on at its new address without a question. */
    @Test fun theSamePhoneElsewhere() =
        home("192.168.1.23", "192.168.1.77", "10.0.0.5") { phones ->
            val ana = ana(SECRET)
            val leo = leo()
            phones["192.168.1.23"] = ana
            process(phones).use { p ->
                p.ready()
                assertNull(p.site("192.168.1.23", SECRET))
                assertNull(p.choose())
                p.until("a value") { shown() in ana.values() }
                phones["192.168.1.23"] = null
                p.until("gone") { lan().state == "unreachable" && why().problem == "unreachable" }
                phones["192.168.1.77"] = ana
                phones["10.0.0.5"] = leo
                p.until("elsewhere", 120) { lan().account == "192.168.1.77" && lan().state == "live" }
                p.reads(101, ana)
                // and there the address goes to somebody else
                phones["192.168.1.77"] = leo
                phones["192.168.1.23"] = ana
                p.until("back", 150) { lan().account == "192.168.1.23" && lan().state == "live" }
                p.reads(102, ana)
                assertTrue("${p.values()}", p.values().all { it in ana.values() || it in 101..102 })
                assertTrue("asked about", p.got.mapNotNull { it.m as? Sources }.none { s -> s.list.any { it.waits != null } })
            }
            // another network was never looked at, and nobody else was sent the secret
            assertEquals(0, phones.at("10.0.0.5").asked.size)
            assertTrue(ana.asked.any { it.secret != null })
            assertTrue("his was never asked", leo.asked.isNotEmpty())
            assertEquals(emptyList<String>(), leo.asked.mapNotNull { it.secret })
        }

    /** Another person's phone where hers was: nothing of it is read until somebody says whose it is, also after *Cancel* and a start; then two histories, never mixed. */
    @Test fun anotherPersonsPhone() =
        home("192.168.1.23", "192.168.1.77") { phones ->
            val ana = ana()
            val leo = leo()
            phones["192.168.1.23"] = ana
            var anas = ""
            process(phones).use { p ->
                p.reads("192.168.1.23", ana)
                phones["192.168.1.23"] = null
                phones["192.168.1.77"] = leo
                p.until("asked about", 120) { lan().waits == Waits("192.168.1.77", "192.168.1.77", glucose = true, other = true) }
                assertEquals("192.168.1.23", p.lan().account)
                // Cancel
                assertNull(p.patient(null, null))
                assertEquals(true, p.lan().waits?.declined)
                Thread.sleep(3_000)
                assertTrue("${p.values()}", p.values().all { it in ana.values() })
            }
            process(phones).use { p ->
                val ready = p.ready()
                val said = p.got.filter { it.at <= ready.at }.mapNotNull { it.m as? Sources }.last().list.first { it.kind == "lanJuggluco" }
                assertEquals("192.168.1.77" to true, said.waits?.let { it.id to it.declined })
                assertEquals("whose", p.patient("192.168.1.77", null))
                assertEquals("changed", p.patient("192.168.1.99", true))
                assertNull(p.patient("192.168.1.77", false))
                p.until("Leo's") { shown() in leo.values() }
                assertEquals(leo.values() + p.values(), leo.values())
                assertEquals("192.168.1.77", p.lan().account)
                assertNull(p.lan().waits)
                val kept = p.sources().kept.single()
                assertEquals("lanJuggluco", kept.kind)
                anas = kept.id
                // hers is back and his has gone: nobody changes person by themselves
                phones["192.168.1.77"] = null
                phones["192.168.1.23"] = ana
                p.until("asked about hers", 120) { lan().waits?.id == "192.168.1.23" }
                assertEquals(false, p.lan().waits?.declined)
                assertTrue(p.values().all { it in leo.values() })
                assertNull(p.patient("192.168.1.23", false))
                p.until("Ana's") { shown() in ana.values() }
                p.until("only Ana's") { values() == ana.values() }
                assertTrue("not her own history", p.sources().kept.none { it.id == anas })
                // his is deleted: his phone is a stranger's again
                assertNull(p.ask { DeleteKept(it, p.sources().kept.single().id) })
                assertEquals(emptyList<KeptHistory>(), p.sources().kept)
            }
        }

    /** The same person's new phone, typed while hers is read: hers goes on until the answer, also after *Cancel*. Then the history goes on with the new one, and nobody is asked again. */
    @Test fun theSamePersonsNewPhone() =
        home("192.168.1.23", "192.168.1.77") { phones ->
            val ana = ana()
            val leo = leo()
            phones["192.168.1.23"] = ana
            phones["192.168.1.77"] = leo
            process(phones).use { p ->
                p.reads("192.168.1.23", ana)
                assertNull(p.site("192.168.1.77"))
                assertEquals(Waits("192.168.1.77", "192.168.1.77", glucose = true, other = true), p.lan().waits)
                assertEquals(listOf("192.168.1.23", "ANA1"), p.lan().let { listOf(it.account, it.reads) })
                p.reads(100, ana)
                // the PC slept: a new connection to hers, and the question is still there
                assertNull(p.ask(20) { Awake(it, online = true) })
                p.reads(101, ana)
                assertEquals("192.168.1.77" to false, p.lan().waits?.let { it.id to it.declined })
                // Cancel
                assertNull(p.patient(null, null))
                assertEquals("192.168.1.77" to true, p.lan().waits?.let { it.id to it.declined })
                p.reads(102, ana)
                assertEquals("192.168.1.23", p.lan().account)
                assertTrue("${p.values()}", p.values().all { it in ana.values() || it in 100..102 })
                assertTrue("his was read", leo.asked.none { "/x/live" in it.path })
            }
            process(phones).use { p ->
                p.ready()
                p.until("live") { lan().state == "live" }
                assertEquals("192.168.1.23" to true, p.lan().let { it.account to it.waits?.declined })
                // hers again: there is nothing left to answer
                assertNull(p.site("192.168.1.23"))
                assertNull(p.lan().waits)
                // chosen again it is asked about again
                assertNull(p.site("192.168.1.77"))
                assertEquals(false, p.lan().waits?.declined)
                assertNull(p.patient("192.168.1.77", true))
                assertEquals("192.168.1.77", p.lan().account)
                p.until("the new phone's", 90) { shown() in leo.values() }
                assertTrue("a history was lost", p.values().any { it in ana.values() })
                assertEquals(emptyList<KeptHistory>(), p.sources().kept)
            }
            process(phones).use { p ->
                p.ready()
                p.until("live") { lan().state == "live" }
                assertEquals("192.168.1.77" to null, p.lan().let { it.account to it.waits })
                // it was somebody else's after all: from now on beside hers
                assertNull(p.site("192.168.1.77", same = false))
                assertEquals(1, p.sources().kept.size)
                p.until("his own") { values() == leo.values() }
            }
        }

    /** Leo is read by another source: *the same person* is said of his history, not of Ana's, whom Juggluco read last. */
    @Test fun anotherSourceInBetween() =
        home("192.168.1.23", "192.168.1.77") { phones ->
            FakeLibreLinkUp().use { cloud ->
                val ana = ana()
                val leo = leo()
                phones["192.168.1.23"] = ana
                phones["192.168.1.77"] = leo
                cloud.mgdl = 207
                LogicProcess(dir, "--juggluco", phones.argument, "--llu", cloud.url).use { p ->
                    p.reads("192.168.1.23", ana)
                    assertNull(p.ask { SignIn(it, "libreLinkUp", "leo@example.com", "right") })
                    assertNull(p.ask { Choose(it, "yours", "libreLinkUp", history = p.history) })
                    p.until("Leo's from the cloud") { shown() == 207 }
                    // hers has its phone still: it comes back by choosing Juggluco
                    assertEquals(emptyList<KeptHistory>(), p.sources().kept)
                    assertNull(p.site("192.168.1.77"))
                    assertEquals("192.168.1.77", p.lan().waits?.id)
                    assertNull(p.patient("192.168.1.77", true))
                    assertNull(p.choose())
                    p.until("Leo's phone") { lan().reads == "LEO1" && shown() in leo.values() }
                    // only hers is apart
                    val anas = p.sources().kept.single().id
                    assertTrue("${p.values()}", p.values().all { it in leo.values() || it == 207 })
                    // and her phone is still hers alone
                    assertNull(p.site("192.168.1.23"))
                    assertEquals("192.168.1.23", p.lan().waits?.id)
                    assertNull(p.patient("192.168.1.23", false))
                    p.until("Ana's") { shown() in ana.values() }
                    p.until("only Ana's") { values() == ana.values() }
                    assertTrue("not her own history", p.sources().kept.none { it.id == anas })
                }
            }
        }

    /** The secret typed for a phone that waits goes to it alone: hers is read on with her own. */
    @Test fun theSecretOfAPhoneThatWaits() =
        home("192.168.1.23", "192.168.1.77") { phones ->
            val ana = ana(SECRET)
            val leo = Phone(*leo().sensors.toTypedArray(), secret = HIS)
            phones["192.168.1.23"] = ana
            phones["192.168.1.77"] = leo
            process(phones).use { p ->
                p.ready()
                assertNull(p.site("192.168.1.23", SECRET))
                assertNull(p.choose())
                p.until("a value") { shown() in ana.values() }
                assertNull(p.site("192.168.1.77", HIS))
                assertEquals("192.168.1.77", p.lan().waits?.id)
                assertNull(p.ask(20) { Awake(it, online = true) })
                p.reads(100, ana)
                assertEquals("live", p.lan().state)
            }
            assertNowhere(HIS)
            process(phones).use { p ->
                p.ready()
                assertNull(p.patient("192.168.1.77", true))
                p.until("his", 90) { shown() in leo.values() }
                assertTrue(p.lan().token)
            }
            assertEquals(setOf(null, JugglucoSecret.header(SECRET)), phones.at("192.168.1.23").asked.map { it.secret }.toSet())
            assertEquals(setOf(null, JugglucoSecret.header(HIS)), phones.at("192.168.1.77").asked.map { it.secret }.toSet())
            assertNowhere(HIS)
        }

    /** A Juggluco that names no sensor can't be told from any other: it waits, is known by its readings once somebody said whose it is, and the next one waits too. */
    @Test fun aPhoneThatNamesNoSensor() =
        home("192.168.1.23", "192.168.1.77") { phones ->
            val ana = ana()
            val leo = Phone(*leo().sensors.toTypedArray(), names = false)
            phones["192.168.1.23"] = ana
            process(phones).use { p ->
                p.reads("192.168.1.23", ana)
                phones["192.168.1.23"] = null
                phones["192.168.1.77"] = leo
                p.until("asked about", 120) { lan().waits?.id == "192.168.1.77" }
                assertNull(p.patient(null, null))
                assertEquals(true, p.lan().waits?.declined)
                assertTrue("${p.values()}", p.values().all { it in ana.values() })
                assertTrue("his was read", leo.asked.none { "/x/live" in it.path })
                assertNull(p.patient("192.168.1.77", false))
                p.until("Leo's") { shown() in leo.values() && lan().reads == "192.168.1.77" }
                assertEquals(1, p.sources().kept.size)
            }
            process(phones).use { p ->
                p.ready()
                p.until("live") { lan().state == "live" }
                assertNull("known by its readings", p.lan().waits)
                val mia = Phone(Worn("MIA1", now() - 4 * DAY, 160, second = 40), names = false)
                phones["192.168.1.77"] = null
                phones["192.168.1.23"] = mia
                p.until("asked about hers", 120) { lan().waits?.id == "192.168.1.23" }
                assertEquals("192.168.1.77", p.lan().account)
                assertTrue("${p.values()}", p.values().all { it in leo.values() })
                assertTrue("hers was read", mia.asked.none { "/x/live" in it.path })
            }
        }

    /** One stamped later than now doesn't make an old phone live. */
    @Test fun aReadingFromLaterThanNow() =
        home("192.168.1.23") { phones ->
            val ana = ana().apply { until = now() - 20 * 60 }
            ana.ahead = now() + 3_600 to 115
            phones["192.168.1.23"] = ana
            process(phones).use { p ->
                p.ready()
                assertNull(p.site("192.168.1.23"))
                assertEquals("noNewReadings", p.lan().state)
                assertTrue(p.lan().last!! <= now() - 20 * 60)
                assertNull(p.choose())
                p.until("read") { rows().isNotEmpty() && ana.asked.any { "/x/live" in it.path } }
                Thread.sleep(3_000)
                assertEquals("noNewReadings", p.lan().state)
                assertTrue(p.lan().last!! <= now() - 20 * 60)
            }
        }

    /** Her old phone is still on and reads nothing more: the one with her sensor is found beside it. One with another's is asked about, and hers goes on. */
    @Test fun aPhoneThatHasGoneQuiet() =
        home("192.168.1.23", "192.168.1.77", "192.168.1.80") { phones ->
            val old = ana().apply { until = now() - 20 * 60 }
            phones["192.168.1.23"] = old
            phones["192.168.1.80"] = leo()
            process(phones).use { p ->
                p.ready()
                assertNull(p.site("192.168.1.23"))
                assertEquals("noNewReadings", p.lan().state)
                assertNull(p.choose())
                p.until("asked about") { lan().waits?.id == "192.168.1.80" }
                assertEquals("192.168.1.23", p.lan().account)
                p.until("read on") { values() == old.values() }
                old.until = null
                p.until("live again", 90) { lan().state == "live" && lan().waits == null }
            }
            old.until = now() - 20 * 60
            phones["192.168.1.77"] = ana()
            process(phones).use { p ->
                p.ready()
                p.until("the new one", 60) { lan().account == "192.168.1.77" && lan().state == "live" }
                assertNull(p.lan().waits)
                assertTrue(p.values().all { it in old.values() })
            }
        }

    /** The next sensor is on already (#374): one's readings count, the person can change to the other, and a start in between keeps it. */
    @Test fun twoSensorsAtOnce() =
        home("192.168.1.23") { phones ->
            val phone = Phone(Worn("OLD1", now() - 13 * DAY, 100, second = 5), Worn("NEW1", now() - 3 * 3_600, 160, second = 35))
            phones["192.168.1.23"] = phone
            process(phones).use { p ->
                p.ready()
                assertNull(p.site("192.168.1.23"))
                assertNull(p.choose())
                p.until("both") { lan().people.map { it.id }.toSet() == setOf("OLD1", "NEW1") }
                assertEquals("OLD1", p.lan().reads)
                p.until("a value") { shown() != null }
                Thread.sleep(2_000)
                assertTrue("mixed: ${p.values()}", p.values().all { it in 100..106 })
                assertEquals("changed", p.patient("OTHER", true))
                assertNull(p.patient("NEW1", true))
                assertEquals("said before the answer", "NEW1", p.lan().reads)
                p.until("the new one's", 90) { shown() in 160..166 }
            }
            process(phones).use { p ->
                p.ready()
                p.until("both") { lan().people.size == 2 }
                assertEquals("NEW1", p.lan().reads)
                assertTrue(p.shown() in 160..166)
            }
        }

    /** A phone whose sensor has given no reading yet: taken, said so without a time, and read from its first one on. */
    @Test fun noReadingYet() =
        home("192.168.1.23") { phones ->
            val ana = Phone(Worn("ANA1", now(), 110))
            phones["192.168.1.23"] = ana
            process(phones).use { p ->
                p.ready()
                assertNull(p.site("192.168.1.23"))
                assertEquals(listOf("192.168.1.23", "noNewReadings", null, null), p.lan().let { listOf(it.account, it.state, it.last, it.reads) })
                assertNull(p.choose())
                p.until("why") { why().let { it.problem == "noNewReadings" && it.since == null } }
                ana.reads(115)
                p.until("its first reading", 90) { shown() == 115 && lan().reads == "ANA1" }
                assertNull(p.lan().waits)
            }
        }

    /** The PC was off for ten days: every one of them comes back, and never more at once than this process has room for. */
    @Test fun daysAway() =
        home("192.168.1.23") { phones ->
            val ana = ana().apply { until = now() - 10 * DAY }
            phones["192.168.1.23"] = ana
            process(phones).use { p ->
                p.ready()
                assertNull(p.site("192.168.1.23"))
                assertNull(p.choose())
                // it has answered once its history is stored: killed before that, everything is read again, after half an hour
                p.until("its history") { got.mapNotNull { it.m as? Glucose }.last().answered != null }
            }
            ana.until = null
            ana.asked.clear()
            process(phones).use { p ->
                p.ready()
                p.until("asked for the days away") { ana.asked.any { "interval=270" in it.path } }

                // a stretch of five minutes counts once
                fun day(n: Long) = p.rows().map { it.first }.filter { it in now() - n * DAY until now() - (n - 1) * DAY }.map { it / 300 }.distinct().size
                val end = System.nanoTime() + 120_000_000_000
                while ((1L..10L).any { day(it) <= 260 } && System.nanoTime() < end) Thread.sleep(200)
                assertEquals("stretches of each day", emptyList<Pair<Long, Int>>(), (1L..10L).map { it to day(it) }.filter { it.second <= 260 })
                assertTrue(ana.asked.filter { "entries.json" in it.path }.all { Regex("count=(\\d+)").find(it.path)!!.groupValues[1].toInt() <= 5_000 })
            }
        }

    /** The test build takes no phone but this machine's, and no address that a real one couldn't have. */
    @Test fun noOtherPhone() {
        for (wrong in listOf("192.168.1.23=http://192.168.1.4:80", "8.8.8.8=http://127.0.0.1:80", "127.0.0.1=http://127.0.0.1:80", "nonsense")) {
            LogicProcess(folder.newFolder(), "--juggluco", wrong).use { assertEquals(wrong, 1, it.ended(20)) }
        }
        // none named: there is no network
        LogicProcess(dir).use { p ->
            p.ready()
            assertEquals("offline", p.ask { LookFor(it, "lanJuggluco") })
            assertEquals("unreachable", p.site("192.168.1.23"))
        }
    }

    private companion object {
        const val SECRET = "made-up-S3CRET"
        const val HIS = "made-up-0THER"
    }
}

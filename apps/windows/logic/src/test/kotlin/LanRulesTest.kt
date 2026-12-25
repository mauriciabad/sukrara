// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.sensor.juggluco.JugglucoEntry
import app.mauri.sukrara.sensor.juggluco.lan.HomeNetwork
import app.mauri.sukrara.sensor.juggluco.lan.LanAddress
import app.mauri.sukrara.sensor.juggluco.lan.LanAnswer
import app.mauri.sukrara.sensor.juggluco.lan.LanHttp
import app.mauri.sukrara.sensor.juggluco.lan.LanMemory
import app.mauri.sukrara.sensor.juggluco.lan.LanNetwork
import app.mauri.sukrara.sensor.juggluco.lan.LanPage
import app.mauri.sukrara.sensor.juggluco.lan.LanPerson
import app.mauri.sukrara.sensor.juggluco.lan.LanRecord
import app.mauri.sukrara.sensor.juggluco.lan.LanStranger
import app.mauri.sukrara.sensor.juggluco.lan.LanWhose
import app.mauri.sukrara.sensor.juggluco.lan.whose
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ProtocolException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.time.Instant
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The rules of the plain http in the home network, and whose phone it is (docs/67 "Juggluco on this network"). */
class LanRulesTest {
    // region where it may go

    /** The windows' own table (`JugglucoTests.OnlyAHomeNetworksAddress`). */
    @Test fun onlyAHomeNetworksAddress() {
        val table =
            mapOf(
                "192.168.1.23" to "192.168.1.23",
                " 10.0.0.2 " to "10.0.0.2",
                "172.16.0.1:17580" to "172.16.0.1",
                "172.31.255.254:8080" to "172.31.255.254:8080",
                "172.32.0.1" to null,
                "172.15.0.1" to null,
                "8.8.8.8" to null,
                "169.254.1.1" to null,
                "127.0.0.1" to null,
                "127.0.0.1:17580" to null,
                "0.0.0.0" to null,
                "255.255.255.255" to null,
                "phone.local" to null,
                "localhost" to null,
                "http://192.168.1.23" to null,
                "192.168.1.23/x" to null,
                "192.168.1.23@example.com" to null,
                "192.168.1" to null,
                "192.168.1.256" to null,
                "0300.0250.1.1" to null,
                "192.168.1.023" to null,
                "3232235799" to null,
                "0xC0A80117" to null,
                "192.168.1.23:" to null,
                "192.168.1.23:0" to null,
                "192.168.1.23:70000" to null,
                "192.168.1.23:80:80" to null,
                "::ffff:192.168.1.23" to null,
                "\u0661\u0669\u0662.168.1.23" to null,
                "" to null,
            )
        for ((typed, address) in table) assertEquals(typed, address, LanAddress.of(typed)?.toString())
        assertEquals("http://192.168.1.23:17580", LanAddress.of("192.168.1.23")!!.url)
        assertTrue("one that isn't can't be made either", runCatching { LanAddress(LanAddress.ipOf("8.8.8.8")!!) }.isFailure)
    }

    /** Every other address of a home network of at most a /22; no public one, no link-local one, not this computer itself. */
    @Test fun theAddressesOfANetwork() {
        fun network(own: String, prefix: Int) = LanNetwork(LanAddress.ipOf(own)!!, prefix)
        val home = network("192.168.1.10", 24)
        val all = home.others().map { it.toString() }
        assertEquals(253, all.size)
        assertEquals(listOf("192.168.1.1", "192.168.1.254"), listOf(all.first(), all.last()))
        assertFalse("192.168.1.10" in all)
        assertEquals(1021, network("10.0.4.7", 22).others().size)
        assertEquals(listOf("192.168.7.2"), network("192.168.7.1", 30).others().map { it.toString() })
        for (none in listOf(network("10.0.4.7", 21), network("192.168.1.10", 32), network("8.8.8.8", 24), network("169.254.3.3", 24))) {
            assertEquals("$none", emptyList<LanAddress>(), none.others())
        }
        assertTrue(LanAddress.of("192.168.1.77")!! in home)
        assertFalse(LanAddress.of("192.168.2.77")!! in home)
    }

    private fun fails(
        http: LanHttp,
        url: String,
    ) = try {
        http.client.newCall(Request.Builder().url(url).build()).execute().use { error("$url answered ${it.code}") }
    } catch (_: IOException) {
        Unit
    }

    /** As in a release: this computer itself is no address of its home network, and a name isn't one at all. */
    @Test fun aReleaseNeverAsksThisComputer() =
        FakePhones("192.168.1.23").use { phones ->
            phones["192.168.1.23"] = ana()
            val port = phones.argument.substringAfterLast(':')
            val http = LanHttp(HomeNetwork.Real)
            for (url in listOf("http://127.0.0.1:$port/", "http://localhost:$port/", "http://[::1]:$port/", "https://127.0.0.1:$port/", "http://example.com/", "http://8.8.8.8/")) {
                fails(http, url)
            }
            assertEquals("asked", 0, phones.at("192.168.1.23").asked.size)
        }

    /** Without an address a test build has no home network at all; only what the release build is made with (`src/release`) asks for the real one. */
    @Test fun onlyAReleaseHasTheRealHome() {
        val home = TestServers(emptyArray()).home
        assertEquals(emptyList<LanNetwork>(), home.networks())
        assertNull(home.way(address("192.168.1.23")))
        assertSame(HomeNetwork.Real, RealServers.home)
        assertNull(RealServers.libreLinkUp)
    }

    private fun home(phones: FakePhones) = TestServers(arrayOf("--juggluco", phones.argument)).home

    private fun address(text: String) = LanAddress.of(text)!!

    private fun ana(secret: String? = null) = FakePhones.Phone(FakePhones.Worn("ANA1", FakePhones.now() - 9 * FakePhones.DAY, 110), secret = secret)

    /** A redirect would take the request, and the secret, wherever it says. */
    @Test fun noRedirectIsFollowed() =
        FakePhones("192.168.1.23", "192.168.1.77").use { phones ->
            phones["192.168.1.77"] = ana()
            for (code in listOf(301, 302, 303, 307, 308)) {
                phones.at("192.168.1.23").other = { x ->
                    x.responseHeaders.add("Location", "http://192.168.1.77:17580${x.requestURI}")
                    x.sendResponseHeaders(code, -1)
                }
                assertEquals(LanAnswer.Other, runBlocking { LanHttp(home(phones)).ask(address("192.168.1.23"), "made-up") }.answer)
            }
            assertEquals("followed", 0, phones.at("192.168.1.77").asked.size)
        }

    /** One set for the whole system, http or SOCKS, isn't even asked for. */
    @Test fun noProxyIsUsed() =
        FakePhones("192.168.1.23", "192.168.1.77").use { phones ->
            phones["192.168.1.23"] = ana()
            val before = ProxySelector.getDefault()
            val asked = ArrayList<URI>()
            val port = phones.argument.substringAfterLast(':').toInt()
            ProxySelector.setDefault(
                object : ProxySelector() {
                    override fun select(uri: URI): List<Proxy> {
                        asked += uri
                        return listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", port)))
                    }

                    override fun connectFailed(uri: URI?, sa: SocketAddress?, e: IOException?) = Unit
                },
            )
            try {
                assertEquals(LanAnswer.Juggluco, runBlocking { LanHttp(home(phones)).ask(address("192.168.1.23"), null) }.answer)
            } finally {
                ProxySelector.setDefault(before)
            }
            assertEquals(emptyList<URI>(), asked)
            assertEquals(0, phones.at("192.168.1.77").asked.size)
        }

    /** The secret is sent, hashed, only to one that refused without it. */
    @Test fun theSecretOnlyToWhoeverWantsIt() =
        FakePhones("192.168.1.23", "192.168.1.42", "192.168.1.50").use { phones ->
            phones["192.168.1.23"] = ana()
            phones["192.168.1.42"] = ana(secret = "made-up")
            phones.at("192.168.1.50").other = { x -> with(FakePhones) { x.say("""{"name":"a printer"}""") } }
            runBlocking {
                val http = LanHttp(home(phones))
                assertEquals(LanAnswer.Juggluco to null, http.ask(address("192.168.1.23"), "made-up").let { it.answer to it.secret })
                assertEquals(LanAnswer.Juggluco to "made-up", http.ask(address("192.168.1.42"), "made-up").let { it.answer to it.secret })
                assertEquals(LanAnswer.Refused, http.ask(address("192.168.1.42"), "another").answer)
                assertEquals(LanAnswer.Refused, http.ask(address("192.168.1.42"), null).answer)
                assertEquals(LanAnswer.Other, http.ask(address("192.168.1.50"), "made-up").answer)
                assertEquals(LanAnswer.Nobody, http.ask(address("192.168.1.99"), "made-up").answer)
                val found = java.util.concurrent.ConcurrentHashMap<String, LanAnswer>()
                http.sweep(home(phones).networks().single().others()) { at, answer -> found[at.toString()] = answer }
                assertEquals(mapOf("192.168.1.23" to LanAnswer.Juggluco, "192.168.1.42" to LanAnswer.Refused), found.toMap())
            }
            val sent = phones.at("192.168.1.42").asked.mapNotNull { it.secret }
            assertEquals(2, sent.size)
            assertTrue("$sent", sent.none { "made-up" in it } && sent.all { it.length == 40 })
            for (other in listOf("192.168.1.23", "192.168.1.50")) assertTrue(phones.at(other).asked.all { it.secret == null })
        }

    /** Whatever stands at an address may send anything: it is something else, and costs neither the memory nor the time. */
    @Test fun anAnswerWithoutAnEnd() =
        FakePhones("192.168.1.23").use { phones ->
            val answers =
                listOf<(com.sun.net.httpserver.HttpExchange) -> Unit>(
                    { x ->
                        x.sendResponseHeaders(200, 0)
                        val much = ByteArray(1 shl 20) { '['.code.toByte() }
                        repeat(4_000) { x.responseBody.write(much) }
                    },
                    { x -> with(FakePhones) { x.say("[".repeat(60_000)) } },
                    { x -> with(FakePhones) { x.say("""{"name":{"name":"juggluco"}}""") } },
                    { x -> with(FakePhones) { x.say("") } },
                )
            for (answer in answers) {
                phones.at("192.168.1.23").other = answer
                val began = System.nanoTime()
                assertEquals(LanAnswer.Other, runBlocking { LanHttp(home(phones)).ask(address("192.168.1.23"), null) }.answer)
                assertTrue(System.nanoTime() - began < 6_000_000_000)
            }
        }

    /** What a page or the live stream sends without an end, much at once or a little for good, takes neither the memory nor the reader. */
    @Test fun aReadersQuestionHasAnEnd() =
        FakePhones("192.168.1.23").use { phones ->
            val http = LanHttp(home(phones), longest = 3_000)
            val reader = http.client.newBuilder().callTimeout(20, TimeUnit.SECONDS).build()

            fun ask(path: String): Pair<IOException?, Long> {
                val began = System.nanoTime()
                val how =
                    try {
                        reader.newCall(Request.Builder().url("http://192.168.1.23:17580$path").build()).execute().use { it.body?.source()?.readUtf8Line() }
                        null
                    } catch (e: IOException) {
                        e
                    }
                return how to (System.nanoTime() - began) / 1_000_000
            }
            phones.at("192.168.1.23").other = { x ->
                x.sendResponseHeaders(200, 0)
                val much = ByteArray(1 shl 16) { 'x'.code.toByte() }
                repeat(200) { x.responseBody.write(much) }
            }
            for (path in listOf("/x/live", "/api/v1/entries.json?count=10")) {
                val (how, _) = ask(path)
                assertTrue("$path: $how", how is ProtocolException)
            }
            phones.at("192.168.1.23").other = { x ->
                x.sendResponseHeaders(200, 0)
                while (true) {
                    x.responseBody.write('['.code)
                    x.responseBody.flush()
                    Thread.sleep(50)
                }
            }
            for (path in listOf("/api/v1/entries.json?count=10", "/x/stream?starttime=0&endtime=1", "/sgv.json?count=1")) {
                val (how, ms) = ask(path)
                assertTrue("$path: $how after $ms ms", how != null && ms < 10_000)
            }
        }

    /** A reading stamped later than now isn't the newest, and still names its sensor. */
    @Test fun aReadingFromLaterThanNow() =
        FakePhones("192.168.1.23").use { phones ->
            phones["192.168.1.23"] = ana().apply { ahead = FakePhones.now() + 3_600 to 115 }
            val page = runBlocking { LanHttp(home(phones)).newest(address("192.168.1.23"), null) }!!
            assertTrue("${page.newest}", page.newest!! <= Instant.now())
            assertEquals(setOf("ANA1") to "ANA1", page.sensors to page.last)
        }

    /** docs/67: 64 at a time, each once. */
    @Test fun sixtyFourAtATime() =
        FakePhones("192.168.1.1").use { phones ->
            val asked = AtomicInteger()
            val now = AtomicInteger()
            val most = AtomicInteger()
            phones.at("192.168.1.1").other = { x ->
                asked.incrementAndGet()
                val n = now.incrementAndGet()
                most.updateAndGet { maxOf(it, n) }
                Thread.sleep(200)
                now.decrementAndGet()
                with(FakePhones) { x.say("") }
            }
            val here = phones.argument.substringAfter('=')
            val all = (1..200).map { "192.168.1.$it" }
            val http = LanHttp(TestServers(arrayOf("--juggluco", all.joinToString(",") { "$it=$here" })).home)
            runBlocking { http.sweep(all.map(::address)) { at, _ -> error("$at is something else") } }
            assertEquals(200, asked.get())
            assertTrue("${most.get()} at a time", most.get() in 33..64)
        }

    // endregion
    // region whose it is

    private val now = 1_800_000_000L

    /** One reading of each of [sensors], the last one's the newest; "" = one the phone doesn't name. */
    private fun page(vararg sensors: String): LanPage {
        val all = sensors.mapIndexed { i, s -> JugglucoEntry(Reading(Instant.ofEpochSecond(now + i * 60), 110, null, SourceId.Juggluco), s, 5) }
        return LanPage(all.map { it.reading }, all.filter { it.serial.isNotEmpty() })
    }

    private fun LanPerson.of(
        page: LanPage,
        older: LanPage? = page(),
        waits: LanStranger? = null,
        same: Boolean = false,
    ) = runBlocking { whose(page, waits, { older }, { same }) }

    @Test fun whoseItIs() {
        val ana = LanPerson(sensors = setOf("ANA1"), seenS = now - 86_400)
        assertEquals(LanWhose.Theirs(setOf("ANA1")), ana.of(page("ANA1")))
        assertEquals("two on at once", LanWhose.Theirs(setOf("ANA1", "ANA2")), ana.of(page("ANA1", "ANA2")))
        // a new sensor put on meanwhile: the phone still has the one before
        assertEquals(LanWhose.Theirs(setOf("ANA2", "ANA1")), ana.of(page("ANA2"), older = page("ANA1")))
        assertEquals(LanWhose.Another(setOf("LEO2", "LEO1")), ana.of(page("LEO2"), older = page("LEO1")))
        assertEquals(LanWhose.Another(setOf("LEO1")), ana.of(page("LEO1")))
        // it didn't say what it had then: nobody is asked for want of an answer
        assertNull(ana.of(page("LEO1"), older = null))
        assertEquals(LanWhose.Unsaid, ana.of(page()))
        assertEquals("one without names can't be told from any other", LanWhose.Another(emptySet()), ana.of(page("")))
        assertEquals("whatever it reads", LanWhose.Another(emptySet()), ana.of(page(""), same = true))
        // the one that is known to be another's isn't asked for its weeks again
        val leo = LanStranger("192.168.1.77", setOf("LEO1", "LEO0"))
        assertEquals(LanWhose.Another(leo.sensors), ana.of(page("LEO1"), older = null, waits = leo))
        assertEquals("said to be hers since", LanWhose.Theirs(setOf("LEO1")), ana.copy(sensors = setOf("ANA1", "LEO1")).of(page("LEO1"), waits = leo))
        // the first one read is whose it is said to be
        assertEquals(LanWhose.Theirs(setOf("LEO1")), LanPerson().of(page("LEO1"), older = null))
        // read by a Juggluco that named none: by its readings
        assertEquals(LanWhose.Theirs(setOf("ANA1")), LanPerson(seenS = now).of(page("ANA1"), same = true))
        assertEquals(LanWhose.Another(setOf("ANA1")), LanPerson(seenS = now).of(page("ANA1")))
    }

    /** Hers names no sensor: the first one chosen is hers, and from then on the one that has the readings that are here. */
    @Test fun onesThatNameNoSensor() {
        assertEquals("the first one", LanWhose.Theirs(emptySet()), LanPerson().of(page(""), older = null))
        val ana = LanPerson(seenS = now, unnamed = true)
        assertEquals(LanWhose.Theirs(emptySet()), ana.of(page(""), same = true))
        assertEquals(LanWhose.Another(emptySet()), ana.of(page("")))
        assertNull("it didn't say", ana.of(page(""), older = null, same = true))
        assertEquals("it has learnt to name them", LanWhose.Theirs(setOf("ANA1")), ana.of(page("ANA1"), same = true))
        // another one that names none waits: that says nothing of this one
        val leo = LanStranger("192.168.1.77", emptySet())
        assertEquals(LanWhose.Theirs(emptySet()), ana.of(page(""), waits = leo, same = true))
        assertEquals(setOf("192.168.1.77"), leo.names)
        // said to be hers, whose sensors were read before
        val said = LanPerson(setOf("ANA1"), seenS = now).joined(emptySet())
        assertTrue(said.untold)
        assertEquals(LanWhose.Theirs(emptySet()), said.of(page("")))
        assertEquals("not whoever else has the address by then", LanWhose.Another(setOf("LEO1")), said.of(page("LEO1")))
        assertEquals(LanWhose.Theirs(setOf("ANA1")), said.of(page("ANA1")))
        assertEquals(LanWhose.Another(emptySet()), said.copy(seenS = now).of(page("")))
    }

    /** What the person says is said of the history that is here, whoever Juggluco read last. */
    @Test fun intoWhoseHistory() {
        val r = LanRecord(read = "a", people = mapOf("a" to LanPerson(setOf("ANA1")), "l" to LanPerson(setOf("LEO1"))))
        val leos = setOf("LEO1")
        val new = { key: String -> key !in r.people && key.isNotEmpty() }
        assertEquals("a", r.whom(leos, theirs = false, same = true, here = setOf("a")))
        assertTrue("another source's history is here", new(r.whom(leos, theirs = false, same = true, here = emptySet())))
        assertEquals("l", r.whom(setOf("LEO2"), theirs = false, same = true, here = setOf("l")))
        assertEquals("l", r.whom(leos, theirs = false, same = false, here = setOf("a")))
        assertTrue("not the one it was said not to be", new(r.whom(leos, theirs = false, same = false, here = setOf("l"))))
        assertEquals("nobody was asked", "a", r.whom(setOf("ANA1"), theirs = true, same = null, here = emptySet()))
        assertEquals("beside another source's", "a", r.whom(setOf("ANA1"), theirs = true, same = false, here = emptySet()))
        // a wrong *the same person* is taken back, though its sensor is known by now
        val wrong = r.with("a") { it.joined(leos).copy(reads = "LEO1") }
        assertEquals("l", wrong.whom(leos, theirs = true, same = false, here = setOf("a")))
        assertEquals(LanPerson(setOf("ANA1")), wrong.parted(setOf("a"), leos).people["a"])
        assertEquals(leos, wrong.parted(setOf("a"), leos).people["l"]?.sensors)
    }

    @Test fun theOtherPerson() {
        val r = LanRecord(read = "a", people = mapOf("a" to LanPerson(setOf("ANA1")), "l" to LanPerson(setOf("LEO1")), "m" to LanPerson(setOf("LEO1", "MIA1"))))
        assertEquals("m", r.other(setOf("MIA1")))
        assertNull("two have it: nobody is taken for either", r.other(setOf("LEO1")))
        assertNull("the one that is read is no other", r.other(setOf("ANA1")))
        assertEquals("", r.without(setOf("a")).read)
        assertEquals("a", r.without(setOf("l")).read)
        assertTrue(LanRecord.newKey() != LanRecord.newKey())
    }

    /** One damaged file, or a write cut between the two, never forgets the phone. */
    @Test fun keptTwice() =
        runBlocking {
            val one = InMemoryStateStore(LanRecord())
            val two = InMemoryStateStore(LanRecord())
            val memory = LanMemory(one, two)
            memory.update { it.copy(address = "192.168.1.23", read = "a", people = mapOf("a" to LanPerson(setOf("ANA1")))) }
            assertEquals("a", memory.who.value)
            assertEquals(one.data.first(), two.data.first())
            one.update { LanRecord() }
            val next = LanMemory(one, two)
            assertEquals("", next.who.value)
            next.load()
            assertEquals("192.168.1.23", next.now.value.address)
            assertEquals("a", next.who.value)
            next.update { it.copy(address = "") }
            assertEquals("nothing is read into anybody's without a phone", "", next.who.value)
            // of somebody whose history was deleted nothing is written any more
            next.update { it.without(setOf("a")) }
            next.fillOf("a").update { it.copy(whole = true) }
            assertEquals(emptyMap<String, LanPerson>(), next.now.value.people)
        }

    // endregion
}

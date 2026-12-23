// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import app.mauri.sukrara.core.data.dexcomshare.DexcomAnswer
import app.mauri.sukrara.core.data.dexcomshare.DexcomAsk
import app.mauri.sukrara.core.data.dexcomshare.DexcomCall
import app.mauri.sukrara.core.data.dexcomshare.DexcomIds
import app.mauri.sukrara.core.data.dexcomshare.DexcomOutcome
import app.mauri.sukrara.core.data.dexcomshare.DexcomPoll
import app.mauri.sukrara.core.data.dexcomshare.DexcomRegion
import app.mauri.sukrara.core.data.dexcomshare.DexcomRound
import app.mauri.sukrara.core.data.dexcomshare.DexcomShare
import app.mauri.sukrara.core.data.dexcomshare.DexcomTries
import app.mauri.sukrara.core.data.dexcomshare.dexcomRound
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.testing.Contracts
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

/** THE Dexcom Share client's rules against contracts/sources/dexcomshare: every case of the five files. */
class DexcomShareContractTest {
    private fun file(name: String) = Json.parseToJsonElement(Contracts.file("sources/dexcomshare/$name").readText()).jsonObject

    private fun JsonObject.list(k: String = "cases") = getValue(k).jsonArray.map { it.jsonObject }

    private fun JsonObject.prim(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it != JsonNull }

    private fun JsonObject.str(k: String) = prim(k)?.contentOrNull

    private fun JsonObject.long(k: String) = prim(k)?.longOrNull

    private fun JsonObject.bool(k: String) = prim(k)?.booleanOrNull

    private fun DexcomAnswer.word() =
        when (this) {
            is DexcomAnswer.Id, is DexcomAnswer.Readings -> "ok"
            is DexcomAnswer.RateLimited -> "rateLimited"
            DexcomAnswer.Refused -> "refused"
            DexcomAnswer.Locked -> "locked"
            DexcomAnswer.Retired -> "retired"
            DexcomAnswer.Expired -> "expired"
            DexcomAnswer.Server -> "server"
            DexcomAnswer.Odd -> "odd"
            DexcomAnswer.Network -> "network"
        }

    @Test
    fun `where each region is asked, the one offered first and the name as sent`() {
        val f = file("regions.json")
        assertEquals(
            f.getValue("regions").jsonObject.mapValues { (_, r) -> r.jsonObject.str("host") to r.jsonObject.str("applicationId") },
            DexcomRegion.entries.associate { it.id to (it.host to it.applicationId) },
        )
        for (c in f.list("countries")) assertEquals("$c", c.str("region"), DexcomRegion.of(c.str("country")).id)
        for (c in f.list("names")) assertEquals(c.str("sent"), DexcomShare.accountName(c.str("typed")!!))
        val s = f.getValue("service").jsonObject
        assertEquals(s.str("path"), DexcomShare.PATH)
        assertEquals(
            listOf("authenticate", "login", "read").map { s.str(it) },
            listOf(DexcomCall.Authenticate, DexcomCall.Login, DexcomCall.Read).map { it.path },
        )
        assertEquals(s.long("timeout_s"), DexcomShare.TIMEOUT.seconds)
    }

    @Test
    fun `every sign-in answer means what the contract says`() {
        for (c in file("signin.json").list()) {
            val e = c.getValue("expect").jsonObject
            val got = DexcomShare.parseId(c.long("code")!!.toInt(), c.str("text")!!, c.long("retryAfter"))
            assertEquals(c.str("name"), e.str("answer"), got.word())
            if (got is DexcomAnswer.Id) assertEquals(c.str("name"), e.str("id"), got.id)
            if (got is DexcomAnswer.RateLimited) assertEquals(c.str("name"), e.long("retryAfter_s"), got.retryAfterS)
        }
    }

    @Test
    fun `every readings answer gives the contract's readings`() {
        val f = file("readings.json")
        for (c in f.list()) {
            val e = c.getValue("expect").jsonObject
            val got = DexcomShare.parseReadings(c.long("code")!!.toInt(), c.str("text")!!, c.long("retryAfter"))
            assertEquals(c.str("name"), e.str("answer"), got.word())
            if (got is DexcomAnswer.RateLimited) assertEquals(c.str("name"), e.long("retryAfter_s"), got.retryAfterS)
            if (got !is DexcomAnswer.Readings) continue
            val want =
                e.getValue("readings").jsonArray.map { r ->
                    val (t, v, rate) = r.jsonArray.map { it.jsonPrimitive }
                    Triple(t.longOrNull, v.longOrNull?.toInt(), rate.doubleOrNull)
                }
            assertEquals(c.str("name"), want, got.readings.map { Triple(it.t.epochSecond, it.mgdl, it.sensorRate) })
            assertTrue(got.readings.all { it.source == SourceId.DexcomShare })
        }
        assertEquals(
            f.getValue("rates").jsonObject.mapValues { (_, v) -> v.jsonPrimitive.doubleOrNull },
            DexcomShare.RATE,
        )
    }

    @Test
    fun `each call asks for as much as the contract says`() {
        val f = file("readings.json")
        val now = f.long("now")!!
        for (c in f.list("asks")) {
            val e = c.getValue("expect").jsonObject
            assertEquals(
                c.str("name"),
                DexcomAsk(e.long("minutes")!!.toInt(), e.long("maxCount")!!.toInt()),
                DexcomShare.ask(now, c.long("newest"), c.long("lastFull")),
            )
        }
    }

    @Test
    fun `every round makes the contract's calls and keeps its ids`() =
        runTest {
            val f = file("rounds.json")
            assertEquals(
                f.getValue("health").jsonObject.mapValues { (_, v) -> v.jsonPrimitive.content },
                DexcomOutcome.entries.associate { it.name.low() to it.health.name.low() },
            )
            for (c in f.list()) {
                val e = c.getValue("expect").jsonObject
                val left = ArrayDeque(c.list("answers"))
                val calls = ArrayList<String>()
                var saved = DexcomIds(c.str("account"), c.str("session"))
                val got =
                    dexcomRound(
                        saved,
                        save = { saved = it },
                        maySignIn = c.bool("maySignIn") ?: true,
                        renew = c.bool("renew") ?: false,
                    ) { call, ids ->
                        // the ids are kept before the call that uses them
                        assertEquals(c.str("name"), saved, ids)
                        calls += call.name.low()
                        val a = left.removeFirst()
                        val parse = if (call == DexcomCall.Read) DexcomShare::parseReadings else DexcomShare::parseId
                        parse(a.long("code")!!.toInt(), a.str("text")!!, a.long("retryAfter"))
                    }
                assertEquals(c.str("name"), e.getValue("calls").jsonArray.map { it.jsonPrimitive.content }, calls)
                assertEquals(c.str("name"), e.str("outcome"), got.outcome.name.low())
                assertEquals(c.str("name"), DexcomIds(e.str("account"), e.str("session")), got.ids)
                assertEquals(c.str("name"), got.ids, saved)
                assertEquals(c.str("name"), e.long("readings")?.toInt() ?: 0, got.readings.size)
                assertEquals(c.str("name"), e.long("retryAfter_s"), got.retryAfterS)
                assertEquals(c.str("name"), e.bool("signedIn"), got.signedIn)
                assertEquals(c.str("name"), e.bool("odd") ?: false, got.odd)
            }
        }

    @Test
    fun `no answer keeps the session and is the network's`() =
        runTest {
            val ids = DexcomIds("a", "s")
            val got = dexcomRound(ids) { _, _ -> DexcomAnswer.Network }
            assertEquals(DexcomOutcome.Network, got.outcome)
            assertEquals(ids, got.ids)
        }

    @Test
    fun `the next call goes when the contract says`() {
        val f = file("poll.json")
        val now = f.long("now")!!
        val p = f.getValue("poll").jsonObject
        assertEquals(
            listOf("cadence_s", "margin_s", "margin_down_s", "margin_hold", "margin_max_s", "min_s", "rateLimited_min_s", "retired_s")
                .plus(listOf("renew_after", "renew_every_s"))
                .map { p.long(it) },
            listOf(
                DexcomPoll.CADENCE_S,
                DexcomPoll.MARGIN_S,
                DexcomPoll.MARGIN_DOWN_S,
                DexcomPoll.MARGIN_HOLD.toLong(),
                DexcomPoll.MARGIN_MAX_S,
                DexcomPoll.MIN_S,
                DexcomPoll.RATE_LIMITED_MIN_S,
                DexcomPoll.RETIRED_S,
                DexcomPoll.RENEW_AFTER.toLong(),
                DexcomPoll.RENEW_EVERY_S,
            ),
        )
        for (c in f.list("after")) {
            val timing = DexcomPoll.Timing(c.long("margin") ?: DexcomPoll.MARGIN_S, misses = c.long("misses")?.toInt() ?: 0)
            val outcome = c.str("outcome")?.let { o -> DexcomOutcome.entries.first { it.name.low() == o } }
            val failures = c.long("failures")?.toInt() ?: 1
            assertEquals(
                c.str("name"),
                c.long("wait_s"),
                DexcomPoll.afterS(outcome, failures, now, c.long("newest"), timing, c.long("retryAfter")),
            )
        }
        for (c in f.list("learned")) {
            val e = c.getValue("expect").jsonObject

            fun JsonObject.timing() = DexcomPoll.Timing(long("margin")!!, long("streak")!!.toInt(), long("misses")!!.toInt())
            assertEquals(c.str("name"), e.timing(), DexcomPoll.learned(c.timing(), now, c.long("before"), c.long("found")))
        }
    }

    @Test
    fun `one account's sign-ins wait as the contract says, whatever comes between two refusals`() {
        val f = file("poll.json")
        val now = f.long("now")!!
        for (c in f.list("tries")) {
            var t = DexcomTries()
            for (s in c.list("steps")) {
                val at = now + s.long("at_s")!!
                val outcome = s.str("outcome")
                t =
                    if (outcome == "signedIn") {
                        t.after(DexcomRound(DexcomOutcome.Ok, DexcomIds("a", "s"), signedIn = true), at)
                    } else {
                        t.after(outcome?.let { o -> DexcomOutcome.entries.first { it.name.low() == o } }, at)
                    }
                assertEquals("${c.str("name")}: $s", s.long("wait_s"), t.waitS(at))
            }
        }
        for (c in f.list("renewals")) {
            assertEquals(c.str("name"), c.bool("renew"), DexcomPoll.renews(c.long("odd")!!.toInt(), now, c.long("renewed")))
        }
    }

    @Test
    fun `a call goes to its region with Share's headers, follows no redirect and leaves nothing to read in a log`() {
        val seen = ArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { x ->
            val body = x.requestBody.readBytes().decodeToString()
            seen += "${x.requestMethod} ${x.requestURI} ${x.requestHeaders.getFirst("Content-Type")} " +
                "${x.requestHeaders.getFirst("Accept")} ${x.requestHeaders.getFirst("Cookie")} $body"
            x.responseHeaders.add("Set-Cookie", "a=b")
            if ("Login" in x.requestURI.path) {
                x.responseHeaders.add("Location", "/elsewhere")
                x.sendResponseHeaders(302, -1)
            } else {
                val text = if ("Read" in x.requestURI.path) "[]" else "\"0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0\""
                x.sendResponseHeaders(200, text.length.toLong())
                x.responseBody.write(text.toByteArray())
            }
            x.close()
        }
        server.start()
        try {
            val api = DexcomShare(OkHttpClient()) { "http://127.0.0.1:${server.address.port}" }
            val id = api.authenticate(DexcomRegion.Japan, " ana_example ", "p w ")
            assertFalse("0f1e" in "$id")
            assertEquals(DexcomAnswer.Server, api.login(DexcomRegion.Elsewhere, "x", "p"))
            assertEquals(DexcomAnswer.Readings(emptyList()), api.read(DexcomRegion.UnitedStates, "s", DexcomAsk(60, 24)))
        } finally {
            server.stop(0)
        }
        val json = "application/json application/json null"
        assertEquals(
            listOf(
                "POST /jp${DexcomShare.PATH}General/AuthenticatePublisherAccount $json " +
                    """{"accountName":"ana_example","password":"p w ","applicationId":"${DexcomRegion.Japan.applicationId}"}""",
                "POST /ous${DexcomShare.PATH}General/LoginPublisherAccountById $json " +
                    """{"accountId":"x","password":"p","applicationId":"${DexcomRegion.Elsewhere.applicationId}"}""",
                "POST /us${DexcomShare.PATH}Publisher/ReadPublisherLatestGlucoseValues?sessionId=s&minutes=60&maxCount=24 $json ",
            ),
            seen,
        )
        assertEquals(
            DexcomAnswer.Network,
            DexcomShare(OkHttpClient()) { "http://127.0.0.1:1" }.read(DexcomRegion.Japan, "s", DexcomAsk(60, 24)),
        )
    }

    private fun String.low() = replaceFirstChar(Char::lowercase)
}

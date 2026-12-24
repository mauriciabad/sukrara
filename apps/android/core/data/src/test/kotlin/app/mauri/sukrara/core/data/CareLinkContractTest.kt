// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import app.mauri.sukrara.core.data.CareLinkPumpForms.norm
import app.mauri.sukrara.core.data.carelink.CareLink
import app.mauri.sukrara.core.data.carelink.CareLinkAnchor
import app.mauri.sukrara.core.data.carelink.CareLinkAuth
import app.mauri.sukrara.core.data.carelink.CareLinkCall
import app.mauri.sukrara.core.data.carelink.CareLinkClocks
import app.mauri.sukrara.core.data.carelink.CareLinkFound
import app.mauri.sukrara.core.data.carelink.CareLinkParse
import app.mauri.sukrara.core.data.carelink.CareLinkPatient
import app.mauri.sukrara.core.data.carelink.CareLinkPoll
import app.mauri.sukrara.core.data.carelink.CareLinkRedirect
import app.mauri.sukrara.core.data.carelink.CareLinkRole
import app.mauri.sukrara.core.data.carelink.CareLinkSensor
import app.mauri.sukrara.core.data.carelink.CareLinkSignIn
import app.mauri.sukrara.core.data.carelink.CareLinkTokenAnswer
import app.mauri.sukrara.core.data.carelink.CareLinkTreatment
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * THE CareLink client's rules ([CareLinkParse], [CareLinkAuth], [CareLinkPoll]) against contracts/sources/carelink:
 * discovery and the SSO config, the sign-in, the tokens, the calls, display/message and the poll timing. The answers go
 * through [CareLink] over a MockWebServer (the fake's scheme, host and port swapped in, as the debug `CARELINK` does), so
 * the status codes, bodies and Retry-After are read as the app reads them.
 */
class CareLinkContractTest {
    private lateinit var server: MockWebServer
    private lateinit var api: CareLink

    @Before
    fun start() {
        server = MockWebServer()
        server.start()
        api = CareLink(OkHttpClient(), "http" to "127.0.0.1:${server.port}")
    }

    @After
    fun stop() = server.shutdown()

    private fun file(name: String) = Json.parseToJsonElement(Contracts.file("sources/carelink/$name").readText()).jsonObject

    private fun JsonObject.list(k: String) = getValue(k).jsonArray.map { it.jsonObject }

    private fun JsonElement?.isNull() = this == null || this == JsonNull

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it != JsonNull }?.contentOrNull

    private fun JsonObject.long(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it != JsonNull }?.longOrNull

    private fun JsonObject.dbl(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it != JsonNull }?.doubleOrNull

    /** The case's answer served once, then [call] made through the client. */
    private fun <T> served(
        c: JsonObject,
        call: () -> T,
    ): T {
        val r = MockResponse().setResponseCode(c.getValue("code").jsonPrimitive.intOrNull!!)
        c["body"]?.takeUnless { it.isNull() }?.let { r.setBody(it.toString()) }
        c.long("retryAfter")?.let { r.setHeader("Retry-After", it) }
        server.enqueue(r)
        return call()
    }

    @Test
    fun `discovery finds the region's endpoints on Medtronic's hosts only`() {
        val f = file("discovery.json")
        assertEquals(CareLinkParse.discoverUrl(us = false), f.getValue("discover").jsonObject.str("eu"))
        assertEquals(CareLinkParse.discoverUrl(us = true), f.getValue("discover").jsonObject.str("us"))
        assertEquals(f.getValue("hosts").jsonArray.map { it.jsonPrimitive.content }, CareLinkParse.HOSTS)
        for (c in f.list("cases")) {
            val name = c.str("name")!!
            val e = c.getValue("expect").jsonObject
            server.enqueue(MockResponse().setBody(c.getValue("answer").toString()))
            val a = api.get(CareLinkParse.discoverUrl(us = false))!!
            val got = CareLinkParse.discover(CareLinkParse.parse(a.body)!!, c.str("country")!!)
            when (e.str("outcome")) {
                "ok" -> {
                    val r = (got as CareLinkFound.Ok).value
                    assertEquals(
                        name,
                        listOf(e.str("region"), e.str("careLink"), e.str("cumulus"), e.str("sso")),
                        listOf(r.region, r.careLink, r.cumulus, r.sso),
                    )
                }

                "unsupportedCountry" -> {
                    assertEquals(name, CareLinkFound.UnsupportedCountry, got)
                }

                "changed" -> {
                    assertEquals(name, CareLinkFound.Changed, got)
                }

                "badHost" -> {
                    assertEquals(name, CareLinkFound.BadHost, got)
                }

                else -> {
                    error(name)
                }
            }
        }
        for (c in f.list("sso")) {
            val name = c.str("name")!!
            val e = c.getValue("expect").jsonObject
            val got = CareLinkParse.sso(c.getValue("config").jsonObject)
            when (e.str("outcome")) {
                "ok" -> {
                    val s = (got as CareLinkFound.Ok).value
                    assertEquals(
                        name,
                        CareLinkSignIn(
                            e.str("authorize")!!,
                            e.str("token")!!,
                            e.str("revoke"),
                            e.str("clientId")!!,
                            e.str("scope")!!,
                            e.str("audience")!!,
                            e.str("redirect")!!,
                        ),
                        s,
                    )
                }

                "changed" -> {
                    assertEquals(name, CareLinkFound.Changed, got)
                }

                "badHost" -> {
                    assertEquals(name, CareLinkFound.BadHost, got)
                }

                else -> {
                    error(name)
                }
            }
        }
    }

    @Test
    fun `an address off Medtronic's hosts is never asked`() {
        for (url in listOf("http://clcloud.minimed.eu/x", "https://minimed.eu.example.com/x", "https://evilminimed.eu/x")) {
            assertNull(url, api.target(url))
            assertEquals(url, 404, api.get(url)!!.code)
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `the sign-in page, its redirect and the tokens`() {
        val f = file("auth.json")
        for (c in f.list("authorize")) {
            val s = c.getValue("sso").jsonObject
            val signIn =
                CareLinkSignIn(
                    s.str("authorize")!!,
                    s.str("token")!!,
                    s.str("revoke"),
                    s.str("clientId")!!,
                    s.str("scope")!!,
                    s.str("audience")!!,
                    s.str("redirect")!!,
                )
            val e = c.getValue("expect").jsonObject
            val params = e.getValue("params").jsonObject.mapValues { it.value.jsonPrimitive.content }
            assertEquals(c.str("name"), params, CareLinkAuth.authorizeParams(signIn, c.str("verifier")!!, c.str("state")!!))
            // the URL's own query, decoded, is the same parameters
            val url = CareLinkAuth.authorizeUrl(signIn, c.str("verifier")!!, c.str("state")!!)
            assertEquals(e.str("base"), url.substringBefore('?'))
            val decoded =
                url.substringAfter('?').split('&').associate {
                    java.net.URLDecoder.decode(it.substringBefore('='), "UTF-8") to
                        java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8")
                }
            assertEquals(params, decoded)
            assertTrue("no raw '+' or space", '+' !in url && ' ' !in url)
        }
        for (c in f.list("redirect")) {
            val name = c.str("name")!!
            val e = c.getValue("expect").jsonObject
            val got = CareLinkAuth.redirect(c.str("url")!!, c.str("redirect")!!, c.str("state")!!)
            val want =
                when (e.str("outcome")) {
                    "ok" -> CareLinkRedirect.Ok(e.str("code")!!)
                    "refused" -> CareLinkRedirect.Refused(e.str("error")!!, e.str("description"))
                    "stateMismatch" -> CareLinkRedirect.StateMismatch
                    "noCode" -> CareLinkRedirect.NoCode
                    "notOurs" -> CareLinkRedirect.NotOurs
                    else -> error(name)
                }
            assertEquals(name, want, got)
        }
        for (k in listOf("token", "refresh")) {
            for (c in f.list(k)) {
                val name = c.str("name")!!
                val e = c.getValue("expect").jsonObject
                val a = served(c) { api.form("https://carelink-login.minimed.eu/oauth/token", mapOf("grant_type" to k)) }!!
                val got = CareLinkParse.token(a.code, a.body, c.long("now")!!, c.str("oldRefresh"), a.retryAfterS)
                when (e.str("outcome")) {
                    "ok" -> {
                        val t = (got as CareLinkTokenAnswer.Ok).tokens
                        assertEquals(name, e.str("access"), t.access)
                        assertEquals(name, e.str("refresh"), t.refresh)
                        assertEquals(name, e.getValue("rotated").jsonPrimitive.booleanOrNull, t.rotated)
                        assertEquals(name, e.long("expiresAt"), t.expiresAtS)
                    }

                    "signedOut" -> {
                        assertEquals(name, CareLinkTokenAnswer.SignedOut, got)
                    }

                    "rateLimited" -> {
                        assertEquals(name, CareLinkTokenAnswer.RateLimited(e.long("retryAfter")), got)
                    }

                    "server" -> {
                        assertEquals(name, CareLinkTokenAnswer.Server, got)
                    }

                    "changed" -> {
                        assertEquals(name, CareLinkTokenAnswer.Changed, got)
                    }

                    else -> {
                        error(name)
                    }
                }
                val sent = server.takeRequest()
                assertTrue(name, sent.getHeader("Content-Type")!!.startsWith("application/x-www-form-urlencoded"))
            }
        }
    }

    @Test
    fun `PKCE's challenge is base64url of SHA-256 without padding`() {
        val v = CareLinkAuth.random(48)
        assertTrue(Regex("[A-Za-z0-9_-]{64}").matches(v))
        assertTrue(Regex("[A-Za-z0-9_-]{43}").matches(CareLinkAuth.challenge(v)))
    }

    @Test
    fun `the calls after the sign-in`() {
        val f = file("calls.json")
        for (c in f.list("me")) {
            val name = c.str("name")!!
            val e = c.getValue("expect").jsonObject
            val a = served(c) { api.get("https://carelink.minimed.eu/api/carepartner/v2/users/me", "SYNTHETIC.access") }!!
            val got = CareLinkParse.me(a.code, a.body)
            when (e.str("outcome")) {
                "ok" -> {
                    assertEquals(name, CareLinkCall.Ok, got.call)
                    assertEquals(name, e.str("role"), got.role?.id)
                    assertEquals(name, e.str("username"), got.username)
                    assertEquals(name, e.str("country"), got.country)
                }

                "changed" -> {
                    assertEquals(name, CareLinkCall.Changed, got.call)
                }

                "refresh" -> {
                    assertEquals(name, CareLinkCall.Refresh, got.call)
                }

                else -> {
                    error(name)
                }
            }
            assertEquals(name, "Bearer SYNTHETIC.access", server.takeRequest().getHeader("Authorization"))
        }
        for (c in f.list("patients")) {
            val name = c.str("name")!!
            val e = c.getValue("expect").jsonObject
            val patients = CareLinkParse.patients(c.getValue("answer").toString())
            assertEquals(name, e.str("why") == "unreadable", patients == null)
            if (patients == null) continue
            val got = CareLinkParse.pick(patients, c.str("saved"))
            assertEquals(name, e.str("pick"), got.pick)
            assertEquals(name, e.str("why"), got.why?.id)
            e["choices"]?.jsonArray?.let { ch -> assertEquals(name, ch.map { it.jsonPrimitive.content }, got.choices) }
        }
        // names as CareLink says them
        assertEquals(
            listOf(CareLinkPatient("wearer_a", "Alex Example")),
            CareLinkParse.patients("""[{"username":"wearer_a","firstName":"Alex","lastName":"Example","status":"ACTIVE"}]"""),
        )
        for (c in f.list("body")) {
            val role = CareLinkRole.entries.single { it.id == c.str("role") }
            val want = c.getValue("expect").jsonObject.mapValues { it.value.jsonPrimitive.content }
            val body = CareLinkParse.displayBody(role, c.str("username")!!, c.str("patient"))
            assertEquals(c.str("name"), want, body)
            // as sent: the JSON object
            server.enqueue(MockResponse().setBody("{}"))
            api.post("https://clcloud.minimed.eu/connect/carepartner/v13/display/message", body, "x")
            val sent = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
            assertEquals(c.str("name"), want, sent.mapValues { it.value.jsonPrimitive.content })
        }
        for (c in f.list("display")) {
            val name = c.str("name")!!
            val e = c.getValue("expect").jsonObject
            val a = served(c) { api.post("https://clcloud.minimed.eu/connect/carepartner/v13/display/message", mapOf(), "x") }!!
            val got = CareLinkParse.call(a.code, a.body, c.getValue("refreshed").jsonPrimitive.booleanOrNull == true)
            assertEquals(name, e.str("outcome"), got.name.replaceFirstChar { it.lowercase() })
            if (got == CareLinkCall.RateLimited) assertEquals(name, e.long("retryAfter"), a.retryAfterS)
            server.takeRequest()
        }
    }

    @Test
    fun `display message's readings, markers, sensor and pump`() {
        val f = file("display.json")
        assertEquals(f.getValue("trends").jsonObject.mapValues { it.value.jsonPrimitive.doubleOrNull }, CareLinkParse.TRENDS)
        assertEquals(
            f.getValue("sensorStates").jsonObject.mapValues {
                it.value.jsonPrimitive.contentOrNull
            },
            CareLinkParse.SENSOR_STATES.mapValues { it.value?.id },
        )
        assertEquals(f.long("newSensor_s"), CareLinkParse.NEW_SENSOR_S)
        for (c in f.list("cases")) {
            val name = c.str("name")!!
            val e = c.getValue("expect").jsonObject
            val prev = (c["previousSensor"] as? JsonObject)?.let { CareLinkSensor(it.str("id")!!, it.long("end")!!) }
            val got = CareLinkParse.display(c.getValue("payload").jsonObject, prev, clocks(c["clocks"] as? JsonObject))
            if (e.str("outcome") == "noAnchor") {
                assertNull(name, got)
                continue
            }
            got!!
            assertEquals(name, e.long("offset_s"), got.offsetS)
            assertEquals(name, e.getValue("blank").jsonPrimitive.booleanOrNull, got.blank)
            assertEquals(name, e.long("lastUpload"), got.lastUploadS)
            val readings =
                e.getValue("readings").jsonArray.map { r ->
                    val a = r.jsonArray
                    Triple(a[0].jsonPrimitive.longOrNull, a[1].jsonPrimitive.intOrNull, a[2].jsonPrimitive.doubleOrNull)
                }
            assertEquals(name, readings, got.readings.map { Triple(it.t.epochSecond, it.mgdl, it.sensorRate) })
            assertTrue(name, got.readings.all { it.source.id == "carelink" })
            val treatments =
                e.getValue("treatments").jsonArray.map { it.jsonObject }.map { t ->
                    val kind = if (t.str("kind") == "rapid") CareLinkTreatment.Kind.Rapid else CareLinkTreatment.Kind.Carbs
                    CareLinkTreatment(t.str("id")!!, t.long("t")!!, kind, (t.dbl("units") ?: t.dbl("grams"))!!, t.dbl("programmed"))
                }
            assertEquals(name, treatments, got.treatments)
            val s = e["sensor"] as? JsonObject
            assertEquals(
                name,
                s?.let {
                    listOf(it.str("id"), it.long("end"), it.str("state"))
                },
                got.sensor?.let { listOf(it.id, it.end, it.state?.id) },
            )
            assertEquals(name, e.str("sensorState"), got.sensorState?.id)
            assertEquals("$name: pump", norm(e["pump"]), CareLinkPumpForms.pump(got.pump))
            assertEquals("$name: doses", norm(e["doses"]), got.doses.map { listOf(it.t.toDouble(), it.units, it.bolus) })
            assertEquals("$name: boluses", norm(e["boluses"]), got.boluses.map(CareLinkPumpForms::bolus))
            assertEquals("$name: suspends", norm(e["suspends"]), got.suspends.map { listOf(it.first.toDouble(), it.second) })
            assertEquals("$name: maxBasal", norm(e["maxBasal"]), got.maxBasal)
            assertEquals(
                "$name: pumpCovers",
                norm(e["pumpCovers"]),
                got.pumpCovers?.let { listOf(it.first.toDouble(), it.last.toDouble()) },
            )
        }
    }

    private fun clocks(o: JsonObject?) =
        CareLinkClocks(
            o
                ?.get("pins")
                ?.jsonObject
                ?.mapValues { it.value.jsonPrimitive.longOrNull!! }
                .orEmpty(),
            (o?.get("anchors") as? kotlinx.serialization.json.JsonArray)
                ?.map {
                    CareLinkAnchor(it.jsonArray[0].jsonPrimitive.longOrNull!!, it.jsonArray[1].jsonPrimitive.longOrNull!!)
                }.orEmpty(),
        )

    private fun entry(e: kotlinx.serialization.json.JsonArray): CareLinkTreatment =
        CareLinkTreatment(
            e[0].jsonPrimitive.contentOrNull!!,
            e[1].jsonPrimitive.longOrNull!!,
            if (e[2].jsonPrimitive.contentOrNull == "rapid") CareLinkTreatment.Kind.Rapid else CareLinkTreatment.Kind.Carbs,
            e[3].jsonPrimitive.doubleOrNull!!,
            e[4].jsonPrimitive.doubleOrNull,
        )

    @Test
    fun `travel and a pump clock set by hand never move or double a reading or a pump entry`() {
        for (c in file("clock.json").list("cases")) {
            val name = c.str("name")!!
            var kept = (c["kept"] as? kotlinx.serialization.json.JsonArray)?.map { entry(it.jsonArray) }?.associateBy { it.id }.orEmpty()
            var clocks = CareLinkClocks()
            var sensor: CareLinkSensor? = null
            for ((i, step) in c.list("steps").withIndex()) {
                val at = "$name, step $i"
                val e = step.getValue("expect").jsonObject
                val d = CareLinkParse.display(step.getValue("payload").jsonObject, sensor, clocks)!!
                val r = CareLinkParse.reconcile(kept, d, d.lastUploadS - CareLinkChannelDays.KEEP_S)
                assertEquals(at, e.long("offset_s"), d.offsetS)
                assertEquals(
                    at,
                    e
                        .getValue(
                            "readings",
                        ).jsonArray
                        .map { listOf(it.jsonArray[0].jsonPrimitive.longOrNull, it.jsonArray[1].jsonPrimitive.longOrNull) },
                    d.readings.map { listOf(it.t.epochSecond, it.mgdl.toLong()) },
                )
                assertEquals(at, e.getValue("fresh").jsonArray.map { it.jsonPrimitive.contentOrNull }, r.fresh.map { it.id }.sorted())
                assertEquals(at, e.getValue("gone").jsonArray.map { it.jsonPrimitive.contentOrNull }, r.gone)
                assertEquals(
                    at,
                    e.getValue("kept").jsonArray.map { entry(it.jsonArray) },
                    r.kept.values.sortedWith(compareBy({ it.t }, { it.kind.name.lowercase() }, { it.id })),
                )
                kept = r.kept
                clocks = d.clocks
                sensor = d.sensor ?: sensor
            }
        }
    }

    /** clock.json keeps the pump entries of the last 7 days (the channel's `KEEP_PUMP_DAYS`). */
    private object CareLinkChannelDays {
        const val KEEP_S = 7 * 86_400L
    }

    @Test
    fun `when the channel asks again`() {
        val f = file("poll.json")
        assertEquals(f.long("cadence_s"), CareLinkPoll.CADENCE_S)
        assertEquals(f.long("margin_s"), CareLinkPoll.MARGIN_S)
        assertEquals(f.long("margin_up_s"), CareLinkPoll.MARGIN_UP_S)
        assertEquals(f.long("margin_max_s"), CareLinkPoll.MARGIN_MAX_S)
        assertEquals(f.long("min_s"), CareLinkPoll.MIN_S)
        assertEquals(f.long("renewBefore_s"), CareLinkPoll.RENEW_BEFORE_S)
        assertEquals(f.getValue("backoff_s").jsonArray.map { it.jsonPrimitive.longOrNull }, CareLinkPoll.BACKOFF_S)
        assertEquals(f.long("rateLimited_min_s"), CareLinkPoll.RATE_LIMITED_MIN_S)
        assertEquals(f.long("retired_s"), CareLinkPoll.RETIRED_S)
        val h = f.getValue("headers").jsonObject
        assertEquals(h.str("appVersion"), CareLinkParse.APP_VERSION)
        assertEquals(h.str("os"), CareLinkParse.OS)
        assertEquals(h.str("discoverVersion"), CareLinkParse.DISCOVER_VERSION)
        for (c in f.list("cases")) {
            val name = c.str("name")!!
            val e = c.getValue("expect").jsonObject
            val outcome = CareLinkPoll.Outcome.entries.single { it.id == c.str("outcome") }
            val got =
                CareLinkPoll.after(
                    outcome,
                    c.long("now")!!,
                    c.long("newest"),
                    c.getValue("fresh").jsonPrimitive.booleanOrNull!!,
                    c.long("margin")!!,
                    c.getValue("failures").jsonPrimitive.intOrNull!!,
                    c.long("retryAfter"),
                )
            assertEquals(name, e.long("next"), got.atS)
            assertEquals(name, e.long("margin"), got.marginS)
        }
        for (c in f.list("renew")) {
            assertEquals(
                c.str("name"),
                c.getValue("renew").jsonPrimitive.booleanOrNull,
                CareLinkPoll.renew(c.long("expiresAt")!!, c.long("now")!!),
            )
        }
        val n = f.getValue("news").jsonObject
        assertEquals(n.long("delay_s"), CareLinkPoll.NEWS_DELAY_S)
        assertEquals(n.long("gap_s"), CareLinkPoll.NEWS_GAP_S)
        assertEquals(n.long("again_s"), CareLinkPoll.NEWS_AGAIN_S)
        assertEquals(n.long("changes_h"), CareLinkPoll.NEWS_CHANGES_H.toLong())
        for (c in n.list("cases")) {
            assertEquals(c.str("name"), c.long("next"), CareLinkPoll.news(c.long("seen")!!, c.long("last")!!, c.long("planned")!!))
        }
        for (c in n.list("again")) {
            val got = CareLinkPoll.again(c.long("seen")!!, c.long("heard"), c.long("now")!!, c.long("planned")!!)
            assertEquals(c.str("name"), c.long("next"), got)
        }
    }
}

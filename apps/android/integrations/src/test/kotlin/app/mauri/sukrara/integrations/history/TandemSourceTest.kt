// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryHistoryImport
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Base64

/**
 * Tandem Source's sign-in and download end to end against a fake Tandem (MockWebServer on loopback: no real account is
 * ever contacted), the debug swap moving every Tandem URL there: the sign-in page's parameters (PKCE, state), the code
 * exchanged, the account's pumps, each pump's log in windows newest first with a day more on each side, the import path
 * (run twice adds nothing) and every way it ends. Synthetic data only (contracts/history/tandem-source.json).
 */
class TandemSourceTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val now = Instant.parse("2026-11-14T15:00:00Z")
    private val clock = FakeClock(now, ZoneId.of("America/New_York"))
    private val readings = InMemoryReadingsRepository()
    private val treatments = InMemoryTreatmentsRepository()
    private val store = InMemoryHistoryImport(readings, treatments)
    private val server = MockWebServer()
    private val requests = mutableListOf<RecordedRequest>()
    private val waits = mutableListOf<Long>()
    private val pumped = mutableListOf<Pair<PumpSourceInfo, PumpUpdate>>()
    private val forms = mutableListOf<String>()

    /** The answer to the pump log, by its path (null: the fixture's first case when the window holds 10 Nov). */
    private var logs: (() -> MockResponse)? = null

    private val doc = Json.parseToJsonElement(Contracts.file("history/tandem-source.json").readText()).jsonObject
    private val events: JsonArray =
        doc
            .getValue("cases")
            .jsonArray[0]
            .jsonObject
            .getValue("events")
            .jsonArray

    private fun idToken(claims: String): String {
        val b = { s: String -> Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray()) }
        return b("""{"alg":"RS256","kid":"k"}""") + "." + b(claims) + ".c2ln"
    }

    @Before
    fun setUp() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests += request
                    val path = request.path.orEmpty()
                    if (path == "/accounts/api/connect/token" && request.method == "POST") {
                        val form = request.body.readUtf8().also { forms += it }
                        if (!form.contains("code=the-code")) return MockResponse().setResponseCode(400)
                        val id = idToken("""{"sub":"s","pumperId":"pumper-1","accountId":"acc-1"}""")
                        return MockResponse().setBody("""{"access_token":"at-1","id_token":"$id","expires_in":3600}""")
                    }
                    if (request.getHeader("Authorization") != "Bearer at-1") return MockResponse().setResponseCode(401)
                    if (path == "/api/reports/bff/pumper/pumper-1") {
                        return MockResponse().setBody(
                            """{"pumps":[{"assignmentId":"pump-a","serialNumber":"1111111","modelNumber":"0",
                               "modelName":"Tandem Mobi","softwareVersion":"1.0","maxDateOfEvents":"2026-11-14T09:00:00",
                               "availableDataRange":{"start":"2026-10-01T00:05:00","end":"2026-11-14T09:00:00"}},
                               {"assignmentId":"never","serialNumber":"2","modelNumber":"0","modelName":"t:slim X2",
                               "softwareVersion":"1","availableDataRange":{"start":null,"end":null}}]}""",
                        )
                    }
                    if (path.startsWith("/api/reports/bff/pump-logs/pump-a?")) {
                        logs?.let { return it() }
                        val u = request.requestUrl!!
                        val holds = u.queryParameter("startDate")!! <= "2026-11-10" && u.queryParameter("endDate")!! >= "2026-11-10"
                        return MockResponse().setBody("""{"events":${if (holds) events else "[]"},"clockChanges":[]}""")
                    }
                    return MockResponse().setResponseCode(404)
                }
            }
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private val client get() = TandemSource(OkHttpClient(), "test", "http" to "${server.hostName}:${server.port}")

    private fun importer() =
        HistoryImporter(
            store,
            { null },
            clock,
            Dispatchers.Unconfined,
            pause = { waits += it },
            pump = { info, u -> pumped += info to u },
            tandem = client,
            log = { SentLog.line(it) },
        )

    private fun back(signIn: TandemSignIn) = "${signIn.redirect}?code=the-code&state=${signIn.state}"

    @Test
    fun `the sign-in page - Tandem's authorize with PKCE and a state, the redirect Tandem Source's own`() {
        for (region in TandemRegion.entries) {
            val s = TandemSource(OkHttpClient(), "test").begin(region)
            val u = s.page.toHttpUrl()
            assertTrue(s.page.startsWith(region.accounts + "/connect/authorize?"))
            assertEquals(region.clientId, u.queryParameter("client_id"))
            assertEquals("code", u.queryParameter("response_type"))
            assertEquals("openid profile email", u.queryParameter("scope"))
            assertEquals(region.redirect, u.queryParameter("redirect_uri"))
            assertEquals("S256", u.queryParameter("code_challenge_method"))
            assertEquals(TandemSource.challenge(s.verifier), u.queryParameter("code_challenge"))
            assertEquals(s.state, u.queryParameter("state"))
            assertEquals(region.redirect, s.redirect)
            assertFalse(s.toString().contains(s.verifier))
        }
        assertEquals(TandemRegion.US, TandemRegion.of("us"))
        assertEquals(TandemRegion.EU, TandemRegion.of("ES"))
    }

    @Test
    fun `a sign-in that didn't finish is signed out, never a guess`() {
        val c = client
        val s = c.begin(TandemRegion.EU)
        for (url in listOf(
            "${s.redirect}?code=the-code&state=another",
            "${s.redirect}?error=access_denied&state=${s.state}",
            "http://elsewhere.example/authorize/callback?code=the-code&state=${s.state}",
        )) {
            val e = runCatching { c.session(s, url) }.exceptionOrNull() as TandemFailure
            assertTrue(url, e.signedOut)
        }
        assertTrue(requests.isEmpty())
        val session = c.session(s, back(s))
        assertEquals("pumper-1", session.pumperId)
        assertFalse(session.toString().contains("at-1"))
        val form = forms.single()
        for (f in listOf("grant_type=authorization_code", "client_id=${TandemRegion.EU.clientId}", "code_verifier=${s.verifier}")) {
            assertTrue(f, form.contains(f))
        }
    }

    @Test
    fun `Tandem's hosts only, https`() {
        val c = TandemSource(OkHttpClient(), "test")
        assertTrue(c.hostOk("https://source.tandemdiabetes.com/api".toHttpUrl()))
        assertTrue(c.hostOk("https://tdcservices.eu.tandemdiabetes.com/accounts/api".toHttpUrl()))
        assertFalse(c.hostOk("http://source.tandemdiabetes.com/api".toHttpUrl()))
        assertFalse(c.hostOk("https://tandemdiabetes.com.example.org/api".toHttpUrl()))
    }

    @Test
    fun `the download - each pump's log newest first with a day more on each side, mapped, run twice adds nothing`() =
        runBlocking {
            val importer = importer()
            val s = client.begin(TandemRegion.US)
            importer.importTandem(s, back(s))
            val done = importer.state.value as ImportState.Done
            assertEquals(ImportSource.Tandem, done.source)
            val asked = requests.filter { it.path!!.startsWith("/api/reports/bff/pump-logs/") }.map { it.requestUrl!! }
            // 1 Oct – 14 Nov in windows of 26 days, newest first, each asked with a day more on either side
            assertEquals(
                listOf("2026-10-19T00:00:00Z" to "2026-11-15T23:59:59Z", "2026-09-30T00:00:00Z" to "2026-10-20T23:59:59Z"),
                asked.map { it.queryParameter("startDate") to it.queryParameter("endDate") },
            )
            for (u in asked) {
                assertEquals("pumper-1", u.queryParameter("pumperId"))
                assertEquals(TandemHistory.CODES.joinToString(","), u.queryParameter("eventCodes"))
            }
            val api = requests.filter { it.path!!.startsWith("/api/") }
            // Tandem's firewall wants its own site as the origin (the fake gets it as Tandem would)
            assertTrue(
                api.all {
                    it.getHeader("Origin") == "https://source.tandemdiabetes.com" &&
                        it.getHeader("Referer") == TandemRegion.US.site
                },
            )
            // a pump that never uploaded is never asked for
            assertTrue(api.none { it.path!!.contains("never") })
            assertEquals(5, done.tally.readings)
            assertEquals(2, done.tally.entries)
            val u = pumped.single { it.first == TandemHistory.INFO }.second
            assertEquals(1, u.boluses.size)
            val stored = treatments.get(u.boluses.single().treatment!!)!!
            assertEquals(ImportSource.Tandem, stored.importedFrom)
            assertEquals(3.53, stored.treatment.amount, 0.0)
            assertTrue(readings.range(now - Duration.ofDays(30), now).all { it.source == ImportSource.Tandem.readings })
            assertEquals(listOf(1000L), waits)

            importer.importTandem(s, back(s))
            assertEquals(0, (importer.state.value as ImportState.Done).tally.added)
        }

    @Test
    fun `every way it ends - signed out, refused, busy then not answering, an answer that isn't Tandem's`() =
        runBlocking {
            val cases =
                listOf(
                    { MockResponse().setResponseCode(401) } to ImportFailure.SignedOut,
                    { MockResponse().setResponseCode(403).setBody("The request is blocked") } to ImportFailure.Refused,
                    { MockResponse().setResponseCode(503) } to ImportFailure.Unavailable,
                    { MockResponse().setBody("<html>maintenance</html>") } to ImportFailure.Unavailable,
                )
            for ((answer, why) in cases) {
                logs = answer
                waits.clear()
                val importer = importer()
                val s = client.begin(TandemRegion.US)
                importer.importTandem(s, back(s))
                val failed = importer.state.value as ImportState.Failed
                assertEquals(why.toString(), why, failed.why)
                assertEquals(ImportSource.Tandem, failed.source)
            }
            // 503: tried again three times, 30 s apart without a Retry-After
            assertTrue(waits.isEmpty())
            logs = { MockResponse().setResponseCode(503) }
            val importer = importer()
            val s = client.begin(TandemRegion.US)
            importer.importTandem(s, back(s))
            assertEquals(listOf(30_000L, 30_000L, 30_000L), waits)
            // a sign-in that came back without its code: signed out before anything is asked
            requests.clear()
            importer.importTandem(s, "${s.redirect}?error=login_required")
            assertEquals(ImportFailure.SignedOut, (importer.state.value as ImportState.Failed).why)
            assertTrue(requests.isEmpty())
        }
}

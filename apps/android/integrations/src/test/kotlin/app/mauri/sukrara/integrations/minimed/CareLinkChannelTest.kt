// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.data.carelink.CareLink
import app.mauri.sukrara.core.data.carelink.CareLinkCall
import app.mauri.sukrara.core.data.carelink.CareLinkRole
import app.mauri.sukrara.core.data.carelink.CareLinkSensorState
import app.mauri.sukrara.core.data.carelink.CareLinkTreatment
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.integrations.nightscout.site.NetworkState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.net.URLDecoder
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * The CareLink channel against a fake CareLink (MockWebServer on loopback, the contract's synthetic answers, the way
 * `tools/carelink-probe/fake.py` behaves): the sign-in (PKCE, state, the code swapped), the tokens (one refresh at a time,
 * a lost answer asked again once, the rotated token stored before it is used, a reused one signs out), display/message's
 * readings and the blank payload. No real account is ever contacted.
 */
class CareLinkChannelTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val server = MockWebServer()
    private val discovery = Json.parseToJsonElement(Contracts.file("sources/carelink/discovery.json").readText()).jsonObject
    private val display = Json.parseToJsonElement(Contracts.file("sources/carelink/display.json").readText()).jsonObject

    private fun displayCase(name: String) =
        display
            .getValue("cases")
            .jsonArray
            .map { it.jsonObject }
            .single {
                it
                    .getValue("name")
                    .jsonPrimitive.content
                    .startsWith(name)
            }

    /** Now: the payloads' last upload plus a minute. */
    private val clock = FakeClock(Instant.ofEpochSecond(1797106584), ZoneOffset.UTC)

    // what the fake answers
    private val accessTtl = 10_800L
    private val tokens = AtomicInteger(0)
    private val refreshes = AtomicInteger(0)
    private val loseRefreshes = AtomicInteger(0)

    @Volatile private var currentRefresh = ""

    @Volatile private var currentAccess = ""

    @Volatile private var revoked = false

    @Volatile private var role = "PATIENT_OUS"

    /** Called before an answer of display/message is sent. */
    @Volatile private var onDisplay: () -> Unit = {}

    @Volatile private var payload: JsonObject = displayCase("an hour of readings").getValue("payload").jsonObject

    /** The access token display/message saw, and the refresh token stored at that moment. */
    private val seen = CopyOnWriteArrayList<Pair<String, String?>>()
    private lateinit var secure: SecureStore

    private fun form(r: RecordedRequest) =
        r.body.readUtf8().split('&').filter { it.isNotEmpty() }.associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }

    private fun json(
        code: Int,
        body: String,
    ) = MockResponse().setResponseCode(code).setBody(body).setHeader("Content-Type", "application/json")

    private fun issue(): MockResponse {
        val n = tokens.incrementAndGet()
        currentAccess = "SYNTHETIC.access.$n"
        currentRefresh = "SYNTHETIC-refresh-$n"
        return json(
            200,
            """{"access_token":"$currentAccess","refresh_token":"$currentRefresh","expires_in":$accessTtl,"token_type":"Bearer"}""",
        )
    }

    private fun bearerOk(r: RecordedRequest) = !revoked && r.getHeader("Authorization") == "Bearer $currentAccess"

    init {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.requestUrl!!.encodedPath
                    return when {
                        path.endsWith("/discover/android/3.6") -> {
                            json(
                                200,
                                discovery
                                    .getValue("cases")
                                    .jsonArray[0]
                                    .jsonObject
                                    .getValue("answer")
                                    .toString(),
                            )
                        }

                        path.endsWith("/sso/auth0_sso_config_v1.json") -> {
                            json(
                                200,
                                discovery
                                    .getValue("sso")
                                    .jsonArray[0]
                                    .jsonObject
                                    .getValue("config")
                                    .toString(),
                            )
                        }

                        path == "/oauth/token" -> {
                            val f = form(request)
                            when (f["grant_type"]) {
                                "authorization_code" -> {
                                    if (f["code"] == "SYNTHETIC-code-1" &&
                                        f["code_verifier"]?.length == 64
                                    ) {
                                        issue()
                                    } else {
                                        json(403, """{"error":"invalid_grant"}""")
                                    }
                                }

                                else -> {
                                    refreshes.incrementAndGet()
                                    when {
                                        loseRefreshes.getAndDecrement() > 0 -> {
                                            // the answer is lost on the way back: the server did rotate
                                            issue().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
                                        }

                                        revoked || f["refresh_token"] != currentRefresh -> {
                                            // a reused refresh token revokes the family
                                            revoked = true
                                            json(
                                                403,
                                                """{"error":"invalid_grant","error_description":"Unknown or invalid refresh token."}""",
                                            )
                                        }

                                        else -> {
                                            issue()
                                        }
                                    }
                                }
                            }
                        }

                        path == "/oauth/revoke" -> {
                            json(200, "")
                        }

                        path.endsWith("/users/me") -> {
                            if (bearerOk(
                                    request,
                                )
                            ) {
                                json(200, """{"role":"$role","username":"wearer_a","country":"ES"}""")
                            } else {
                                json(401, "{}")
                            }
                        }

                        path.endsWith("/links/patients") -> {
                            if (bearerOk(request)) {
                                json(200, """[{"username":"wearer_a","firstName":"Alex","lastName":"Example","status":"ACTIVE"}]""")
                            } else {
                                json(401, "{}")
                            }
                        }

                        path.endsWith("/display/message") -> {
                            val stored = runBlocking { secure.read(CareLinkAccount.NAME) }?.decodeToString()
                            seen +=
                                (
                                    request.getHeader("Authorization").orEmpty() to
                                        stored?.let { Regex("\"refresh\":\"([^\"]*)\"").find(it)?.groupValues?.get(1) }
                                )
                            onDisplay()
                            if (bearerOk(request)) json(200, payload.toString()) else json(401, "{}")
                        }

                        else -> {
                            json(404, "{}")
                        }
                    }
                }
            }
        server.start()
    }

    @After
    fun stop() = server.shutdown()

    private class Config(
        initial: CareLinkSettings?,
    ) : CareLinkConfig {
        val flow = MutableStateFlow(initial)
        override val data: Flow<CareLinkSettings?> = flow

        override suspend fun setPatient(patient: String) {
            flow.value = flow.value?.copy(patient = patient)
        }
    }

    private class Net(
        var on: Boolean = true,
    ) : NetworkState {
        override fun online() = on

        override val back: Flow<Unit> = kotlinx.coroutines.flow.emptyFlow()
    }

    private fun channel(
        config: Config = Config(CareLinkSettings("ES")),
        state: StateStore<CareLinkState> = InMemoryStateStore(CareLinkState()),
    ): CareLinkChannel {
        secure = InMemorySecureStore()
        val api = CareLink(OkHttpClient(), "http" to "127.0.0.1:${server.port}")
        return CareLinkChannel(CareLinkAccount(secure, api, clock), config, state, Net(), clock, Dispatchers.IO, log = { SentLog.line(it) })
    }

    /** A sign-in through the fake: the page's state echoed back with the code the fake hands out. */
    private suspend fun signIn(c: CareLinkChannel): CareLinkConnectResult {
        val page = c.begin("ES") as CareLinkBegin.Page
        assertTrue(page.url, page.url.startsWith("http://127.0.0.1:${server.port}/authorize?"))
        assertEquals("com.medtronic.carepartner", page.scheme)
        val state = Regex("[?&]state=([^&]+)").find(page.url)!!.groupValues[1]
        return c.finish("com.medtronic.carepartner:/sso?code=SYNTHETIC-code-1&state=$state")
    }

    @Test
    fun `a sign-in saves the account only once CareLink accepts it`() =
        runBlocking {
            val c = channel()
            assertEquals(CareLinkConnectResult.Connected("wearer_a", CareLinkRole.Patient, emptyList(), ""), signIn(c))
            val a = c.account.current()!!
            assertEquals("wearer_a", a.username)
            assertEquals("SYNTHETIC-refresh-1", a.refresh)
            assertEquals(clock.now().epochSecond + accessTtl, a.expiresAt)
            assertEquals("https://clcloud.minimed.eu/connect/carepartner/v13", a.region.cumulus)
            // closed, another state, a refused code: nothing saved
            val d = channel()
            d.begin("ES")
            assertEquals(CareLinkConnectResult.Cancelled, d.finish(null))
            d.begin("ES")
            assertEquals(CareLinkConnectResult.Refused, d.finish("com.medtronic.carepartner:/sso?code=SYNTHETIC-code-1&state=other"))
            val page = d.begin("ES") as CareLinkBegin.Page
            val state = Regex("[?&]state=([^&]+)").find(page.url)!!.groupValues[1]
            assertEquals(CareLinkConnectResult.Refused, d.finish("com.medtronic.carepartner:/sso?code=wrong&state=$state"))
            assertEquals(CareLinkConnectResult.Cancelled, d.finish("com.medtronic.carepartner:/sso?error=access_denied&state=$state"))
            assertNull(d.account.current())
            assertEquals(CareLinkBegin.UnsupportedCountry, d.begin("AR"))
        }

    @Test
    fun `two callers at once refresh once`() =
        runBlocking {
            val c = channel()
            signIn(c)
            clock.advance(java.time.Duration.ofSeconds(accessTtl))
            val got = (1..4).map { async(Dispatchers.IO) { c.account.session() } }.awaitAll()
            assertEquals(1, refreshes.get())
            assertTrue(got.all { it is CareLinkSession.Ready && it.account.access == "SYNTHETIC.access.2" })
            assertEquals("SYNTHETIC-refresh-2", c.account.current()!!.refresh)
        }

    @Test
    fun `a 401 refreshes once, even from two calls refused together`() =
        runBlocking {
            val c = channel()
            signIn(c)
            val a = c.account.current()!!
            // CareLink stops taking the token before its time
            currentAccess = "SYNTHETIC.access.elsewhere"
            val calls =
                (1..2)
                    .map {
                        async(Dispatchers.IO) { c.account.call(a) { t -> c.account.api.get(a.region.careLink + "/users/me", t) } }
                    }.awaitAll()
            assertEquals(1, refreshes.get())
            assertTrue(calls.all { it.call == CareLinkCall.Ok })
        }

    @Test
    fun `a lost refresh answer is asked again once, then the rotated token is kept`() =
        runBlocking {
            val c = channel()
            signIn(c)
            clock.advance(java.time.Duration.ofSeconds(accessTtl))
            loseRefreshes.set(1)
            val s = c.account.session()
            // the first answer never came: asked again with the same refresh token, which (no reuse interval) is refused
            assertEquals(2, refreshes.get())
            assertEquals(CareLinkSession.SignedOut, s)
            assertTrue(c.account.current()!!.signedOut)
        }

    @Test
    fun `a lost answer inside a reuse interval signs in on`() =
        runBlocking {
            val c = channel()
            signIn(c)
            clock.advance(java.time.Duration.ofSeconds(accessTtl))
            // Auth0's reuse interval: the old token still taken once (the fake: the lost answer didn't rotate)
            loseRefreshes.set(1)
            val issuedBefore = tokens.get()
            val keep = currentRefresh
            server.dispatcher.let { d ->
                server.dispatcher =
                    object : Dispatcher() {
                        override fun dispatch(request: RecordedRequest): MockResponse {
                            val r = d.dispatch(request)
                            if (request.requestUrl!!.encodedPath == "/oauth/token" &&
                                r.socketPolicy == SocketPolicy.DISCONNECT_AFTER_REQUEST
                            ) {
                                currentRefresh = keep
                            }
                            return r
                        }
                    }
            }
            val s = c.account.session()
            assertTrue(s is CareLinkSession.Ready)
            assertEquals(issuedBefore + 2, tokens.get())
            assertEquals(currentRefresh, c.account.current()!!.refresh)
        }

    @Test
    fun `the rotated refresh token is stored before the new access token is used`() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val c = channel()
                signIn(c)
                clock.advance(java.time.Duration.ofSeconds(accessTtl))
                c.start(scope)
                withTimeout(10_000) { c.readings.first() }
                val (auth, stored) = seen.last()
                assertEquals("Bearer SYNTHETIC.access.2", auth)
                assertEquals("SYNTHETIC-refresh-2", stored)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun `display message brings the day, then the blank payload brings nothing new`() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val c = channel()
                signIn(c)
                c.start(scope)
                val first: List<Reading> = withTimeout(10_000) { c.readings.first() }
                assertEquals(12, first.size)
                assertEquals(1.5, first.last().sensorRate)
                val v = withTimeout(10_000) { c.view.map { it }.first { it.health == OnlineHealth.Live } }
                assertEquals("wearer_a", v.username)
                assertEquals(CareLinkSensorState.Active, v.sensor?.state)
                assertEquals(first.last().t, v.newest)
                assertEquals(Math.floorMod(first.last().t.epochSecond, 300L).toInt(), c.phase.value)
                assertFalse(c.ahead.value)
                assertFalse(c.old.value)
                // MiniMed Mobile offline: the blank payload
                payload = displayCase("the offline-blank").getValue("payload").jsonObject
                c.retry()
                val blank = withTimeout(10_000) { c.view.first { it.blank } }
                assertEquals(Instant.ofEpochSecond(1797105624), blank.lastUpload)
                assertEquals(blank.lastUpload, blank.quietSince)
                assertNotNull(blank.sensor)
            } finally {
                scope.cancel()
            }
        }

    /** The phone's clock was set back half an hour (#355): what CareLink read then would look taken now. */
    @Test
    fun `an upload much later than the phone's clock says that its readings are old`() = phoneSlowBy(30, old = true)

    /** A phone 7 min behind CareLink: its newest readings are new, and a low among them has to ring. */
    @Test
    fun `a phone a few minutes slow still gets CareLink's newest readings`() = phoneSlowBy(8, old = false)

    private fun phoneSlowBy(
        minutes: Long,
        old: Boolean,
    ) =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val c = channel()
                signIn(c)
                clock.advance(Duration.ofMinutes(-minutes))
                c.start(scope)
                withTimeout(10_000) { c.readings.first() }
                assertTrue(c.ahead.value)
                assertEquals(old, c.old.value)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun `a fresh sign-in's manual boluses and meals reach the log with the switch untouched`() =
        runBlocking {
            payload = displayCase("manual boluses and meals").getValue("payload").jsonObject
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val config = Config(CareLinkSettings("ES"))
                val c = channel(config)
                val repo = InMemoryTreatmentsRepository()
                // as IntegrationsModule wires it: *Boluses and meals from the pump* never touched reads on
                CareLinkTreatments(
                    c.treatments,
                    c.pumpEntries,
                    config.data.map { it?.treatments },
                    repo,
                    clock,
                    log = { SentLog.line(it) },
                ).start(scope)
                signIn(c)
                c.start(scope)
                withTimeout(10_000) {
                    while (repo.changedSince(Instant.EPOCH).count { it.fromPump } < 3) delay(20)
                }
                val logged = repo.changedSince(Instant.EPOCH).filter { it.fromPump }.map { it.treatment }
                assertEquals(listOf(2.1, 6.5, 55.0), logged.map { it.amount }.sorted())
                // the log is told before the store remembers (at-least-once): wait for the store's copy
                val kept = withTimeout(10_000) { c.pumpEntries.first { m -> m.values.any { it.amount == 2.1 } } }.values
                assertEquals(4.0, kept.single { it.amount == 2.1 }.programmed)
                assertTrue(kept.none { it.kind == CareLinkTreatment.Kind.Rapid && it.amount == 0.6 })
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun `CareLink refusing the refresh token signs out and says so`() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val c = channel()
                signIn(c)
                // another device signed in with the login
                revoked = true
                c.start(scope)
                val v = withTimeout(10_000) { c.view.first { it.signInAgain } }
                assertEquals(OnlineHealth.SignedOut, v.health)
                assertFalse(v.signedIn)
                assertEquals("wearer_a", v.username)
                // signing out forgets it: no health, no username
                c.signOut()
                val off = withTimeout(10_000) { c.view.first { it.username.isEmpty() } }
                assertNull(off.health)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun `a care partner reads the only patient shared, and a second sign-in for someone else waits for an OK`() =
        runBlocking {
            role = "CARE_PARTNER_OUS"
            val config = Config(CareLinkSettings("ES"))
            val state = InMemoryStateStore(CareLinkState(held = "someone/else"))
            val c = channel(config, state)
            val r = signIn(c) as CareLinkConnectResult.Connected
            assertEquals("wearer_a", r.picked)
            assertTrue(r.another)
            assertEquals("", config.flow.value!!.patient)
            assertTrue(c.view.first().waiting)
            c.confirm("wearer_a")
            assertEquals("wearer_a", config.flow.value!!.patient)
            assertFalse(c.view.first().waiting)
        }

    /** Yours → someone else's (or back) keeps the sign-in: it was the other person's, so it reads nobody by itself. */
    @Test
    fun `after a change of whose glucose the account reads nothing until the person says whose it is`() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val state = InMemoryStateStore(CareLinkState())
                val c = channel(state = state)
                signIn(c)
                c.start(scope)
                withTimeout(10_000) { c.readings.first() }
                withTimeout(10_000) { state.data.first { it.held == "wearer_a/wearer_a" && it.newestS > 0 } }
                // what it read and nobody took yet goes with the history
                c.leavePerson()
                // a call already going out may still reach CareLink; its answer is nobody's
                delay(500)
                val calls = seen.size
                c.retry()
                assertNull(withTimeoutOrNull(1_000) { c.readings.first() })
                assertNull(withTimeoutOrNull(200) { c.pumpUpdates.first() })
                assertEquals(calls, seen.size)
                val v = c.view.first()
                assertTrue(v.waiting && v.signedIn)
                assertFalse(v.connected)
                assertEquals(OnlineHealth.ActionNeeded, v.health)
                assertEquals("", v.held)
                assertNull(v.newest)
                // *Try again* isn't the answer either, and the app ending meanwhile forgets nothing
                assertTrue((c.recheck() as CareLinkConnectResult.Connected).another)
                assertTrue(state.data.first().confirm)
                // the account picked: its 24 hours come again
                c.confirm("")
                assertTrue(withTimeout(10_000) { c.readings.first() }.isNotEmpty())
                assertTrue(c.view.first().connected)
            } finally {
                scope.cancel()
            }
        }

    /**
     * The channel's state where another thread runs at the worst moment: [between] runs once, after the next read (or before
     * the next change) has its value and before whoever asked goes on. What waits for that one to finish gets [WAIT_MS].
     */
    private class Meddled : StateStore<CareLinkState> {
        val inner = InMemoryStateStore(CareLinkState())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val atRead = AtomicReference<(suspend () -> Unit)?>(null)
        val atUpdate = AtomicReference<(suspend () -> Unit)?>(null)

        /** What ran between, finished. */
        val done = CompletableDeferred<Unit>()

        private suspend fun between(what: suspend () -> Unit) {
            val job = scope.launch { what() }
            // the round that is held here is being cancelled meanwhile: it goes on with what it has, as code that doesn't wait
            withContext(NonCancellable) { withTimeoutOrNull(WAIT_MS) { job.join() } }
            job.invokeOnCompletion { done.complete(Unit) }
        }

        override val data: Flow<CareLinkState> =
            flow {
                atRead.getAndSet(null)?.let {
                    val read = inner.data.first()
                    between(it)
                    emit(read)
                }
                emitAll(inner.data)
            }

        override suspend fun update(transform: (CareLinkState) -> CareLinkState) {
            atUpdate.getAndSet(null)?.let { between(it) }
            inner.update(transform)
        }

        companion object {
            const val WAIT_MS = 700L
        }
    }

    /** Nothing of the person left is here, and nothing more is read. */
    private suspend fun assertLeft(
        c: CareLinkChannel,
        state: Meddled,
    ) {
        withTimeout(10_000) { state.done.await() }
        assertNull(withTimeoutOrNull(1_000) { c.readings.first() })
        assertNull(withTimeoutOrNull(200) { c.treatments.first() })
        assertNull(withTimeoutOrNull(200) { c.answers.first() })
        assertNull(withTimeoutOrNull(200) { c.pumpUpdates.first() })
        assertEquals(CareLinkState(confirm = true), state.inner.data.first())
    }

    /** The person changes just after an answer was found to be the right person's, before it is handed on (parsed). */
    @Test
    fun `an answer checked just before the person changed is never handed on`() =
        runBlocking {
            val state = Meddled()
            try {
                payload = displayCase("manual boluses and meals").getValue("payload").jsonObject
                val c = channel(state = state)
                signIn(c)
                onDisplay = {
                    onDisplay = {}
                    state.atRead.set { c.leavePerson() }
                }
                c.start(state.scope)
                assertLeft(c, state)
            } finally {
                state.scope.cancel()
            }
        }

    /** The person changes just as a round writes down whose glucose it is about to read. */
    @Test
    fun `a round that starts as the person changes never takes the question back`() =
        runBlocking {
            val state = Meddled()
            try {
                val c = channel(state = state)
                signIn(c)
                state.atUpdate.set { c.leavePerson() }
                c.start(state.scope)
                assertLeft(c, state)
            } finally {
                state.scope.cancel()
            }
        }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.medtrum

import app.mauri.sukrara.core.data.medtrum.EasyView
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySecureStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * The Medtrum pump source against a fake EasyView (MockWebServer on loopback, contracts/sources/medtrum's synthetic
 * answers): the sign-in, the cookie sent, a cookie EasyView stops taking (one sign-in again), a refused password
 * (signed out, never retried), whose pump. No real account is ever contacted.
 */
class EasyViewPumpTest {
    private val server = MockWebServer()
    private val monitor = Json.parseToJsonElement(Contracts.file("sources/medtrum/monitor.json").readText()).jsonObject

    private fun body(name: String): JsonObject =
        monitor
            .getValue("cases")
            .jsonArray
            .map { it.jsonObject }
            .single { (it["name"] as JsonPrimitive).content.startsWith(name) }
            .getValue("body")
            .jsonObject

    @Volatile private var answer: JsonObject = body("the trace")

    @Volatile private var password = "right"

    @Volatile private var cookie = "session=1"

    private val logins = AtomicInteger(0)
    private val forms = CopyOnWriteArrayList<Map<String, String>>()
    private val cookiesSeen = CopyOnWriteArrayList<String?>()
    private val tags = CopyOnWriteArrayList<String?>()

    init {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    tags += request.getHeader("AppTag")
                    return when (request.requestUrl!!.encodedPath) {
                        EasyView.LOGIN -> {
                            logins.incrementAndGet()
                            val f =
                                request.body.readUtf8().split('&').associate {
                                    URLDecoder.decode(it.substringBefore('='), "UTF-8") to
                                        URLDecoder.decode(it.substringAfter('='), "UTF-8")
                                }
                            forms += f
                            if (f["password"] == password) {
                                MockResponse()
                                    .setBody(
                                        """{"res":"OK","uid":80001,"usertype":"M"}""",
                                    ).addHeader("Set-Cookie", "$cookie; Path=/; HttpOnly")
                            } else {
                                MockResponse().setBody("""{"res":"ERR","msg":"made-up"}""")
                            }
                        }

                        "/mobile/ajax/monitor" -> {
                            val c = request.getHeader("Cookie")
                            cookiesSeen += c
                            if (c == cookie) MockResponse().setBody(answer.toString()) else MockResponse().setBody("""{"res":"ERR"}""")
                        }

                        else -> {
                            MockResponse().setResponseCode(404)
                        }
                    }
                }
            }
        server.start()
    }

    @After
    fun stop() = server.shutdown()

    private val secure = InMemorySecureStore()
    private val state = InMemoryEasyViewState()
    private val left = CopyOnWriteArrayList<String>()

    private fun pump(left: suspend (String) -> Unit = { this.left += it }) =
        EasyViewPump(
            secure,
            EasyView(OkHttpClient(), "http", "127.0.0.1:${server.port}"),
            state,
            clock,
            Dispatchers.IO,
            left = left,
            wakes = wakes,
        ) { true }

    /** The pump the account reads now, as the hub collects it. */
    private suspend fun EasyViewPump.now() = withTimeout(10_000) { pumps.filterNotNull().first() }

    private val clock = FakeClock(Instant.ofEpochSecond(1752563600))

    /** The sleeping phone's alarm (ms from when it was set, null = none). */
    private val alarm = MutableStateFlow<Long?>(null)
    private val wakes = Wakes({ clock.now().toEpochMilli() }) { alarm.value = it }

    @Test
    fun aSleepingPhoneIsWokenEvery5MinutesForThePump() =
        runBlocking {
            val p = pump()
            p.signIn("ana@example.com", "right", "eu")
            val job = launch(Dispatchers.IO) { p.now().updates.collect {} }
            // the sign-in's own (whom it follows), and the first of the pump
            withTimeout(10_000) { while (cookiesSeen.size < 2) delay(10) }
            withTimeout(10_000) { alarm.first { it == 300_000L } }
            // another source's wake-up 2 min later asks it too: one radio, and from then on one wake-up for both
            clock.advance(Duration.ofMinutes(2))
            wakes.rang()
            assertEquals(3, cookiesSeen.size)
            assertEquals(300_000L, alarm.value)
            clock.advance(Duration.ofMinutes(1))
            wakes.rang()
            assertEquals("not due yet", 3, cookiesSeen.size)
            // signed out by EasyView: nothing is woken for what only the person can fix
            password = "new"
            cookie = "session=2"
            clock.advance(Duration.ofMinutes(4))
            wakes.rang()
            assertEquals(null, alarm.value)
            job.cancel()
        }

    @Test
    fun signsInAndReadsThePump() =
        runBlocking {
            val p = pump()
            assertEquals(EvSignIn.Done, p.signIn(" ana@example.com ", "right", "fr"))
            assertNotNull(p.pumps.value)
            val u = withTimeout(10_000) { p.now().updates.first() }
            assertEquals(1752563491L, u.status!!.t)
            assertEquals(0.5, u.status!!.iob!!.units, 0.0)
            // the form as calls.json says, the cookie sent back, EasyFollow's tag on every call
            assertEquals(
                mapOf(
                    "apptype" to "Follow",
                    "user_type" to "M",
                    "platform" to "google",
                    "user_name" to "ana@example.com",
                    "password" to "right",
                ),
                forms.single(),
            )
            // the sign-in asks whom the account follows (the question names them), then the hub reads the pump
            assertEquals(listOf("session=1", "session=1"), cookiesSeen)
            assertTrue(tags.all { it == EasyView.APP_TAG })
            // the one with a pump picked, named on the page
            assertEquals("70002", p.view.value.uid)
            assertEquals("Lucía", p.view.value.name)
            assertEquals(OnlineHealth.Live, p.view.value.health)
        }

    @Test
    fun aCookieNoLongerTakenSignsInOnceMore() =
        runBlocking {
            val p = pump()
            p.signIn("ana@example.com", "right", "eu")
            cookie = "session=2"
            val u = withTimeout(10_000) { p.now().updates.first() }
            assertEquals(1752563491L, u.status!!.t)
            assertEquals(2, logins.get())
            // the sign-in's own, the one refused, and the one after the new sign-in
            assertEquals(listOf("session=1", "session=1", "session=2"), cookiesSeen)
        }

    @Test
    fun aRefusedPasswordSignsOutAndIsNeverRetried() =
        runBlocking {
            val p = pump()
            p.signIn("ana@example.com", "right", "eu")
            // the password changed on EasyView's side and the session ended
            password = "new"
            cookie = "session=2"
            val job = launch(Dispatchers.IO) { p.now().updates.collect {} }
            withTimeout(10_000) { p.view.first { it.health == OnlineHealth.SignedOut } }
            job.cancel()
            assertNull(p.pumps.value)
            assertFalse(p.view.value.signedIn)
            assertEquals("ana@example.com", p.view.value.email)
            assertEquals(2, logins.get())
            // a new sign-in brings it back
            assertEquals(EvSignIn.Done, p.signIn("ana@example.com", "new", "eu"))
            assertNotNull(p.pumps.value)
        }

    @Test
    fun aRefusedSignInSavesNothing() =
        runBlocking {
            val p = pump()
            assertEquals(EvSignIn.Refused, p.signIn("ana@example.com", "wrong", "eu"))
            assertNull(p.pumps.value)
            assertEquals("", p.view.value.email)
        }

    @Test
    fun severalPumpsAskWhoseThenRead() =
        runBlocking {
            answer = body("two pump users, none picked")
            val p = pump()
            p.signIn("ana@example.com", "right", "eu")
            // named at the sign-in itself, before any pump is read
            assertTrue(p.view.value.pick)
            assertNull(p.view.value.uid)
            assertNull("nobody's pump until one is picked", p.pumps.value)
            p.choose("70003")
            val u = withTimeout(10_000) { p.now().updates.first() }
            assertEquals(1.25, u.status!!.iob!!.units, 0.0)
            assertEquals("Marc", p.view.value.name)
            // the first person read: nobody's rows to drop
            assertEquals(0, left.size)
        }

    /** The account follows another person from one answer to the next: their pump is another one, never said as the first's. */
    @Test
    fun aPersonWhoChangesByThemselvesIsAnotherPump() =
        runBlocking {
            val p = pump()
            p.signIn("ana@example.com", "right", "eu")
            val first = p.now()
            assertEquals(EasyViewPump.idOf("Ana@example.com ", "70002"), first.info.id)
            assertEquals("medtrum", first.info.id.substringBefore(':'))
            val said = CopyOnWriteArrayList<Double?>()
            val job = launch(Dispatchers.IO) { first.updates.collect { said += it.status?.iob?.units } }
            withTimeout(10_000) { while (said.isEmpty()) delay(10) }
            // the first one stopped sharing, Marc is the only one with a pump now
            answer =
                JsonObject(
                    body("two pump users, none picked").let { b ->
                        b + (
                            "monitorlist" to
                                JsonArray(
                                    b.getValue("monitorlist").jsonArray.filter {
                                        it.jsonObject
                                            .getValue("uid")
                                            .jsonPrimitive.content == "70003"
                                    },
                                )
                        )
                    },
                )
            p.retry()
            val next = withTimeout(10_000) { p.pumps.first { it != null && it.info.id != first.info.id } }!!
            assertEquals(EasyViewPump.idOf("ana@example.com", "70003"), next.info.id)
            // the account's view follows the pump a moment later, on another thread
            assertEquals("Marc", withTimeout(10_000) { p.view.first { it.name != "Lucía" } }.name)
            p.retry()
            delay(300)
            assertEquals("nothing of Marc's came as the first one's", listOf(0.5), said.distinct())
            job.cancel()
            assertEquals(
                1.25,
                withTimeout(10_000) { next.updates.first() }
                    .status!!
                    .iob!!
                    .units,
                0.0,
            )
            assertEquals(listOf(first.info.id), left.toList())
        }

    @Test
    fun anotherPersonsPumpDropsTheRowsOfTheOneBefore() =
        runBlocking {
            answer = body("two pump users, none picked")
            val p = pump()
            p.signIn("ana@example.com", "right", "eu")
            p.choose("70002")
            withTimeout(10_000) { p.now().updates.first() }
            assertEquals(0, left.size)
            p.choose("70003")
            val u = withTimeout(10_000) { p.now().updates.first() }
            assertEquals(1.25, u.status!!.iob!!.units, 0.0)
            assertEquals(1, left.size)
            // the same person again: nothing dropped
            withTimeout(10_000) { p.now().updates.first() }
            assertEquals(1, left.size)
        }

    @Test
    fun anotherPersonWithNoPumpDataYetDropsTheRowsOfTheOneBefore() =
        runBlocking {
            answer = body("two pump users, none picked")
            val p = pump()
            p.signIn("ana@example.com", "right", "eu")
            p.choose("70002")
            withTimeout(10_000) { p.now().updates.first() }
            // the CGM user picked: no pump in the answer, but the one before's rows don't stay as theirs
            answer = body("the CGM user picked")
            p.choose("70001")
            val reading = launch(Dispatchers.IO) { p.now().updates.collect {} }
            // kept last: the page says it, then the rows go, then whose pump it is now
            withTimeout(10_000) { state.data.first { it.pump == EasyViewPump.idOf("ana@example.com", "70001") } }
            reading.cancel()
            assertTrue(p.view.value.noPump)
            assertEquals(listOf(EasyViewPump.idOf("ana@example.com", "70002")), left.toList())
        }

    /** The app ends once the page names the next person, before the rows of the one before have gone: the next start drops them. */
    @Test
    fun anAppThatEndsBeforeTheRowsWentDropsThemAtItsNextStart() =
        runBlocking {
            answer = body("two pump users, none picked")
            val going = CompletableDeferred<String>()
            val ends =
                pump {
                    going.complete(it)
                    awaitCancellation()
                }
            ends.signIn("ana@example.com", "right", "eu")
            ends.choose("70002")
            withTimeout(10_000) { ends.now().updates.first() }
            answer = body("the CGM user picked")
            ends.choose("70001")
            val reading = launch(Dispatchers.IO) { ends.now().updates.collect {} }
            assertEquals(EasyViewPump.idOf("ana@example.com", "70002"), withTimeout(10_000) { going.await() })
            assertTrue("the page says it already", ends.view.value.noPump)
            reading.cancelAndJoin()
            assertEquals("still to go", EasyViewPump.idOf("ana@example.com", "70002"), state.data.first().pump)

            val next = pump()
            next.load()
            val again = launch(Dispatchers.IO) { next.now().updates.collect {} }
            withTimeout(10_000) { state.data.first { it.pump == EasyViewPump.idOf("ana@example.com", "70001") } }
            again.cancel()
            assertEquals(listOf(EasyViewPump.idOf("ana@example.com", "70002")), left.toList())
        }

    /** Until the next person's own answer comes, the page has nothing to say of their pump. */
    @Test
    fun whatTheOneBeforesPumpSaidIsNeverOnThePageAsTheNextPersons() =
        runBlocking {
            answer = body("two pump users, none picked")
            val p = pump()
            p.signIn("ana@example.com", "right", "eu")
            assertTrue(p.view.value.pick)
            p.choose("70002")
            assertFalse("picked: not asked for again", p.view.value.pick)
            withTimeout(10_000) { p.now().updates.first() }
            assertNotNull(p.view.value.newest)
            // Marc's pump hasn't said when it spoke last
            answer = body("two pump users, none picked").withoutUpdateTime("70003")
            p.choose("70003")
            assertEquals("Marc", p.view.value.name)
            assertNull(p.view.value.newest)
            assertEquals(OnlineHealth.Connecting, p.view.value.health)
            val reading = launch(Dispatchers.IO) { p.now().updates.collect {} }
            withTimeout(10_000) { p.view.first { it.health == OnlineHealth.Live } }
            withTimeout(10_000) { state.data.first { it.pump == EasyViewPump.idOf("ana@example.com", "70003") } }
            assertNull(p.view.value.newest)
            reading.cancelAndJoin()
            // someone without a pump, and back: nor that there is none
            answer = body("the CGM user picked")
            p.choose("70001")
            p.lookUp()
            assertTrue(p.view.value.noPump)
            p.choose("70003")
            assertFalse(p.view.value.noPump)
        }

    private fun JsonObject.withoutUpdateTime(uid: String) =
        JsonObject(
            this + (
                "monitorlist" to
                    JsonArray(
                        getValue("monitorlist").jsonArray.map { p ->
                            val person = p.jsonObject
                            if (person.getValue("uid").jsonPrimitive.content != uid) return@map p
                            JsonObject(person + ("pump_status" to JsonObject(person.getValue("pump_status").jsonObject - "updateTime")))
                        },
                    )
            ),
        )

    @Test
    fun signOutForgetsTheAccountAndSigningInAgainEndsAnOpenPause() =
        runBlocking {
            answer =
                JsonObject(
                    mapOf(
                        "res" to JsonPrimitive("OK"),
                        "monitorlist" to
                            JsonArray(
                                listOf(
                                    JsonObject(
                                        body("the trace").getValue("monitorlist").jsonArray[1].jsonObject +
                                            (
                                                "pump_status" to
                                                    JsonObject(
                                                        body("the trace")
                                                            .getValue("monitorlist")
                                                            .jsonArray[1]
                                                            .jsonObject
                                                            .getValue("pump_status")
                                                            .jsonObject + ("status" to JsonPrimitive(69)),
                                                    )
                                            ),
                                    ),
                                ),
                            ),
                    ),
                )
            val p = pump()
            p.signIn("ana@example.com", "right", "eu")
            val u = withTimeout(10_000) { p.now().updates.first() }
            assertEquals(ModeKind.Pause, u.modes.single().kind)
            assertTrue(
                state.data
                    .first()
                    .memory.modes
                    .isNotEmpty(),
            )
            p.signOut()
            assertNull(p.pumps.value)
            assertEquals("", p.view.value.email)
            // the pause open at sign-out is remembered: the next answer without it ends it (never stuck paused)
            assertTrue(
                state.data
                    .first()
                    .memory.modes
                    .isNotEmpty(),
            )
            answer = body("the trace")
            p.signIn("ana@example.com", "right", "eu")
            val again = withTimeout(10_000) { p.now().updates.first() }
            val pause = again.modes.single()
            assertEquals(ModeKind.Pause, pause.kind)
            assertEquals(again.status!!.t, pause.end)
            assertEquals(0, left.size)
        }
}

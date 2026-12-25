// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.dexcomshare

import app.mauri.sukrara.core.data.dexcomshare.DexcomRegion
import app.mauri.sukrara.core.data.dexcomshare.DexcomShare
import app.mauri.sukrara.core.model.LifeSettings
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.core.testing.SleepingPhone
import app.mauri.sukrara.integrations.nightscout.site.NetworkState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The Dexcom Share source over a fake Share inside the client (nothing leaves the test): what the person must be able to
 * count on (docs/56 "Rules worth a test of your own").
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DexcomShareSourceTest {
    /** Every line logged here could go in a report (#312): no name, no password, no id. */
    @get:Rule
    val sentLog = SentLog()

    /** Dexcom Share as the contract describes it: an account per name, a reading each 5 minutes, [lagS] late. */
    private class Share(val clock: FakeClock) : Interceptor {
        var login = "ok"
        var read = "ok"
        var glucose = true
        var stoppedS = Long.MAX_VALUE
        var lagS = 15L
        var password = "right"

        /** The sessions that work, to their account's name. */
        val sessions = HashMap<String, String>()
        val calls = CopyOnWriteArrayList<String>()

        /** The sessions an "odd" server knows no more. */
        val old = HashSet<String>()

        /** Runs inside a read, before its answer. */
        var during: () -> Unit = {}

        val signIns get() = calls.count { it == "authenticate" || it == "login" }
        val reads get() = calls.count { it == "read" }

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val sent = Buffer().also { request.body?.writeTo(it) }.readUtf8()
            val path = request.url.encodedPath
            val (code, body) =
                when {
                    path.endsWith("AuthenticatePublisherAccount") -> {
                        calls += "authenticate"
                        signIn(sent) { id(field(sent, "accountName")) }
                    }

                    path.endsWith("LoginPublisherAccountById") -> {
                        calls += "login"
                        signIn(sent) {
                            val name = field(sent, "accountId").trimStart('0', '-').ifEmpty { "0" }
                            id("s${sessions.size + 1}").also { sessions[it] = name }
                        }
                    }

                    else -> {
                        calls += "read"
                        during()
                        val session = request.url.queryParameter("sessionId").orEmpty()
                        when {
                            read == "down" -> throw IOException("down")

                            // a session that ended as no client has told of
                            read == "odd" && (session !in sessions || session in old) -> 401 to ""

                            session !in sessions -> 500 to """{"Code":"SessionIdNotFound"}"""

                            else -> 200 to readings(request.url.queryParameter("minutes")!!.toLong())
                        }
                    }
                }
            return Response
                .Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("-")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }

        private fun signIn(
            sent: String,
            answer: () -> String,
        ): Pair<Int, String> =
            when {
                login == "locked" || field(sent, "password") == "locked" -> 500 to """{"Code":"SSO_AuthenticateMaxAttemptsExceeded"}"""
                login == "down" -> throw IOException("down")
                field(sent, "password") != password -> 500 to """{"Code":"AccountPasswordInvalid"}"""
                else -> 200 to "\"${answer()}\""
            }

        private fun field(
            json: String,
            name: String,
        ) = Regex("\"$name\"\\s*:\\s*\"([^\"]*)\"").find(json)!!.groupValues[1]

        private fun readings(minutes: Long): String {
            val nowS = clock.now().epochSecond
            val there = minOf(nowS - lagS, stoppedS)
            val newest = there - Math.floorMod(there, 300L)
            if (!glucose) return "[]"
            return (0 until 288)
                .map { newest - it * 300L }
                .filter { it > nowS - minutes * 60 }
                .joinToString(",", "[", "]") { """{"WT":"Date(${it * 1000})","Value":${120 + it / 300 % 7},"Trend":"Flat"}""" }
        }

        companion object {
            /** An id made of [name], so the tests can say whose it is. */
            fun id(name: String): String {
                val hex = name.toByteArray().joinToString("") { "%02x".format(it) }.padStart(32, '0')
                return listOf(0..7, 8..11, 12..15, 16..19, 20..31).joinToString("-") { hex.substring(it) }
            }
        }
    }

    private class Config : DexcomShareConfig {
        val flow = MutableStateFlow("")
        val same = CopyOnWriteArrayList<Boolean>()
        override val account: Flow<String> = flow

        override suspend fun set(
            account: String,
            samePerson: Boolean,
        ) {
            flow.value = account
            same += samePerson
        }
    }

    private val clock = FakeClock(Instant.ofEpochSecond(1_797_940_800L))
    private val share = Share(clock)
    private val config = Config()
    private val secure = InMemorySecureStore()
    private val store = InMemoryStateStore(DexcomShareState())
    private val life = MutableStateFlow(LifeSettings(Person.Yours, 14_400))
    private val got = CopyOnWriteArrayList<Reading>()

    /** The app started: the account read from the disk. */
    private suspend fun source(
        io: CoroutineDispatcher,
        wakes: Wakes = Wakes.none { clock.now().toEpochMilli() },
        life: Flow<LifeSettings> = this.life,
    ): DexcomShareSource {
        val http = OkHttpClient.Builder().addInterceptor(share).build()
        val account = DexcomShareAccount(secure, DexcomShare(http), clock, SentLog::line)
        account.load()
        return DexcomShareSource(config, account, store, NetworkState.Always, clock, io, life, SentLog::line, wakes)
    }

    private suspend fun TestScope.source(phone: SleepingPhone) = source(StandardTestDispatcher(testScheduler), phone.wakes)

    private suspend fun DexcomShareSource.signIn(
        name: String = "ana",
        password: String = "right",
    ) = connect(DexcomRegion.Elsewhere, name, password)

    private fun TestScope.collect(s: DexcomShareSource) = backgroundScope.launch { s.readings.collect { got += it } }.also { runCurrent() }

    @Test
    fun `the last 24 hours come at once, then each reading soon after Share has it, awake or asleep`() =
        runTest {
            val phone = SleepingPhone(this, clock)
            val s = source(phone)
            assertEquals(DexcomConnectResult.Connected, s.signIn())
            collect(s)
            assertEquals(DAY, got.size)
            assertTrue(got.all { it.source == SourceId.DexcomShare })
            assertEquals(OnlineHealth.Live, s.view.first().health)
            assertEquals("ana", s.view.first().name)
            val came = HashMap<Instant, Instant>()
            var seen = got.size
            val note = {
                while (seen < got.size) came[got[seen++].t] = clock.now()
            }
            repeat(1_800) {
                phone.awake(1)
                note()
            }
            repeat(120) {
                phone.sleep(60)
                note()
            }
            assertEquals("each once", 24 + 6, came.size)
            for ((t, at) in came) assertTrue("${Duration.between(t, at)}", Duration.between(t, at) <= Duration.ofSeconds(100))
            assertEquals("one sign-in in all", 2, share.signIns)
            assertTrue("${share.reads}", share.reads <= 30 * 2)
        }

    /** A look at the status that began before Dexcom answered (the sensor's life has one, beside the calls) never takes the answer back. */
    @Test
    fun `a late look at the sensor's life never takes Dexcom's answer back`() =
        runTest {
            val phone = SleepingPhone(this, clock)
            source(phone).signIn()
            share.read = "down"
            val late = CompletableDeferred<Unit>()
            var looks = 0
            val waits =
                flow {
                    if (looks++ == 1) late.await()
                    emit(LifeSettings(Person.Yours, 14_400))
                }
            val s = source(StandardTestDispatcher(testScheduler), phone.wakes, waits)
            collect(s)
            assertEquals("asked meanwhile", 2, share.reads)
            late.complete(Unit)
            runCurrent()
            assertTrue("${s.status.value}", s.status.value is SourceStatus.Interrupted)
        }

    @Test
    fun `a restart goes on with the session, a session's end signs in once in the same round`() =
        runTest {
            val phone = SleepingPhone(this, clock)
            source(phone).signIn()
            val s = source(phone)
            collect(s)
            assertEquals(2, share.signIns)
            share.sessions.clear()
            phone.awake(330)
            assertEquals(3, share.signIns)
            assertEquals(OnlineHealth.Live, s.view.first().health)
        }

    @Test
    fun `a changed password is said at once, tried once more, and never again without the person`() =
        runTest {
            val phone = SleepingPhone(this, clock)
            val s = source(phone)
            s.signIn()
            val job = collect(s)
            share.password = "new"
            share.sessions.clear()
            phone.awake(330)
            val before = share.signIns
            assertEquals(OnlineHealth.SignedOut, s.view.first().health)
            assertEquals(SourceProblem.SignedOut, (s.status.value as SourceStatus.Interrupted).problem)
            // the network coming back, a tap: no try of their own
            repeat(5) {
                s.kick()
                phone.awake(20)
            }
            assertEquals(before, share.signIns)

            // neither does a restart, before its time
            job.cancel()
            runCurrent()
            val again = source(phone)
            collect(again)
            phone.awake(60)
            assertEquals(before, share.signIns)
            assertEquals(OnlineHealth.SignedOut, again.view.first().health)

            phone.sleep(3_600)
            assertEquals("the one more try", before + 1, share.signIns)
            assertTrue(again.view.first().signInAgain)
            phone.sleep(86_400)
            assertEquals(before + 1, share.signIns)
            // the form keeps the country and the name, never the password
            assertEquals("ana", again.view.first().name)
            assertEquals(DexcomRegion.Elsewhere, again.view.first().region)
            assertFalse(secure.read(DexcomShareAccount.NAME)!!.decodeToString().contains("right"))

            assertEquals(DexcomConnectResult.Connected, again.signIn(password = "new"))
            phone.awake(5)
            assertEquals(OnlineHealth.Live, again.view.first().health)
            assertEquals(0, again.view.first().refusals)
        }

    @Test
    fun `a lock said while the page is open shows its time at once`() =
        runTest {
            val s = source(SleepingPhone(this, clock))
            val shown = MutableStateFlow<Instant?>(null)
            val page = launch(Dispatchers.Unconfined) { s.view.collect { shown.value = it.locked?.second } }
            clock.advance(Duration.ofSeconds(20))
            share.login = "locked"
            assertEquals(DexcomConnectResult.Locked, s.signIn())
            runCurrent()
            assertEquals(clock.now().plusSeconds(900), shown.value)
            page.cancel()
        }

    @Test
    fun `refusals count until Dexcom takes one, and a locked account is left alone for 15 minutes, also after a restart`() =
        runTest {
            val phone = SleepingPhone(this, clock)
            val s = source(phone)
            assertEquals(DexcomConnectResult.Refused, s.signIn(password = "typo"))
            assertEquals(1, s.view.first().refusals)
            assertEquals(DexcomConnectResult.Refused, s.signIn(password = "typo"))
            assertEquals(2, s.view.first().refusals)
            assertEquals("", s.view.first().name)
            share.login = "locked"
            assertEquals(DexcomConnectResult.Locked, s.signIn())
            val calls = share.calls.size
            val again = source(phone)
            assertEquals(
                clock.now().plusSeconds(900),
                again.view
                    .first()
                    .locked
                    ?.second,
            )
            clock.advance(Duration.ofMinutes(14))
            assertEquals(DexcomConnectResult.Locked, again.signIn())
            assertEquals("no call", calls, share.calls.size)
            clock.advance(Duration.ofMinutes(1))
            share.login = "ok"
            assertNull(again.view.first().locked)
            assertEquals(DexcomConnectResult.Connected, again.signIn())
        }

    @Test
    fun `an account Dexcom locks while it is read waits its time, whatever kicks it`() =
        runTest {
            val phone = SleepingPhone(this, clock)
            val s = source(phone)
            s.signIn()
            collect(s)
            share.login = "locked"
            share.sessions.clear()
            phone.awake(330)
            val before = share.signIns
            assertEquals(OnlineHealth.RateLimited, s.view.first().health)
            repeat(10) {
                s.kick()
                phone.awake(60)
            }
            assertEquals(before, share.signIns)
            share.login = "ok"
            phone.sleep(1_800)
            assertEquals(OnlineHealth.Live, s.view.first().health)
        }

    /** The review's finding 2: each lock in between made the next refusal the first again, so the tries never ended. */
    @Test
    fun `refused, locked, refused - the password isn't tried a third time`() =
        runTest {
            val phone = SleepingPhone(this, clock)
            val s = source(phone)
            s.signIn()
            collect(s)
            share.password = "new"
            share.sessions.clear()
            phone.awake(330)
            val first = share.signIns
            share.login = "locked"
            phone.sleep(900)
            assertEquals("the one more try met the lock", first + 1, share.signIns)
            share.login = "ok"
            phone.sleep(1_800)
            assertEquals(first + 2, share.signIns)
            assertTrue(s.view.first().signInAgain)
            assertFalse(secure.read(DexcomShareAccount.NAME)!!.decodeToString().contains("right"))
            phone.sleep(86_400)
            assertEquals("never again by itself", first + 2, share.signIns)
        }

    @Test
    fun `a lock met in the form holds the source's own second try too`() =
        runTest {
            val phone = SleepingPhone(this, clock)
            val s = source(phone)
            s.signIn()
            collect(s)
            share.password = "new"
            share.sessions.clear()
            phone.awake(600)
            assertEquals(DexcomConnectResult.Locked, s.signIn(password = "locked"))
            val before = share.signIns
            phone.sleep(1_500)
            assertEquals("its own try was due 5 min later, inside the lock", before, share.signIns)
            phone.sleep(600)
            assertEquals(before + 1, share.signIns)
        }

    @Test
    fun `a session that ends while its account is locked signs in after the lock, not in it`() =
        runTest {
            val phone = SleepingPhone(this, clock)
            val s = source(phone)
            s.signIn()
            collect(s)
            assertEquals(DexcomConnectResult.Locked, s.signIn(password = "locked"))
            phone.awake(330)
            assertEquals("the session still reads", OnlineHealth.Live, s.view.first().health)
            val before = share.signIns
            share.sessions.clear()
            phone.awake(330)
            assertEquals(before, share.signIns)
            assertEquals(OnlineHealth.RateLimited, s.view.first().health)
            phone.sleep(1_800)
            assertEquals(before + 1, share.signIns)
            assertEquals(OnlineHealth.Live, s.view.first().health)
        }

    @Test
    fun `a lock is of its account alone, and its name is kept in the secure store only`() =
        runTest {
            val s = source(SleepingPhone(this, clock))
            assertEquals(DexcomConnectResult.Locked, s.signIn("mum", "locked"))
            assertFalse(
                store.data
                    .first()
                    .toString()
                    .contains("mum"),
            )
            assertEquals(DexcomConnectResult.Locked, s.signIn(" MUM "))
            assertEquals("no call", 1, share.calls.size)
            val again = source(SleepingPhone(this, clock))
            assertEquals(
                "mum",
                again.view
                    .first()
                    .locked
                    ?.first
                    ?.name,
            )
            assertEquals(DexcomConnectResult.Connected, again.signIn("leo"))
            assertEquals("another account's sign-in ends no lock", DexcomConnectResult.Locked, again.signIn("mum"))
            assertEquals("leo", again.view.first().name)
            // signed out: nothing of either name stays
            again.signOut()
            assertNull(secure.read(DexcomShareAccount.NAME))
        }

    @Test
    fun `odd answers ask for one new session, at most once an hour`() =
        runTest {
            val phone = SleepingPhone(this, clock)
            val s = source(phone)
            s.signIn()
            collect(s)
            share.read = "odd"
            share.old += share.sessions.keys
            phone.awake(240)
            assertEquals("not at the first", 2, share.signIns)
            phone.awake(900)
            assertEquals(3, share.signIns)
            assertEquals(OnlineHealth.Live, s.view.first().health)

            // the new one brings nothing better: an hour before the next
            share.old += share.sessions.keys
            phone.awake(2_400)
            assertEquals(3, share.signIns)
            phone.awake(3_600)
            assertEquals(4, share.signIns)
        }

    @Test
    fun `a server that is down never makes it sign in again`() =
        runTest {
            val phone = SleepingPhone(this, clock)
            val s = source(phone)
            s.signIn()
            collect(s)
            share.read = "down"
            phone.awake(7_200)
            assertEquals(2, share.signIns)
        }

    /** The hub arms *No data* on a source's start: signed out it isn't one, and the next account is a new start. */
    @Test
    fun `without an account it isn't started, and a sign-in starts it`() =
        runTest {
            val phone = SleepingPhone(this, clock)
            val s = source(phone)
            collect(s)
            phone.awake(60)
            assertEquals(SourceStatus.NotStarted, s.status.value)
            share.glucose = false
            s.signIn()
            s.useAnyway()
            phone.awake(5)
            assertEquals(SourceProblem.NoNewReadings, (s.status.value as SourceStatus.Interrupted).problem)

            // *Someone else*: the history goes, the account too, then the next one is taken
            s.signIn("leo")
            config.set("", false)
            s.leavePerson(stays = false)
            assertEquals(SourceStatus.NotStarted, s.status.value)
            s.useAnyway()
            phone.awake(5)
            assertTrue(s.status.value is SourceStatus.Interrupted)
            s.signOut()
            assertEquals(SourceStatus.NotStarted, s.status.value)
            phone.awake(60)
            assertEquals(SourceStatus.NotStarted, s.status.value)
        }

    @Test
    fun `an account without glucose waits, is asked again without a sign-in, and used only when the person wants it`() =
        runTest {
            val phone = SleepingPhone(this, clock)
            val s = source(phone)
            share.glucose = false
            assertEquals(DexcomConnectResult.NoGlucose, s.signIn())
            assertEquals("nothing changed yet", "", config.flow.value)
            assertNull(secure.read(DexcomShareAccount.NAME))
            assertEquals(DexcomConnectResult.NoGlucose, s.recheck())
            assertEquals(2, share.signIns)
            assertEquals(DexcomConnectResult.Connected, s.useAnyway())
            assertEquals("ous:${Share.id("ana")}", config.flow.value)
            collect(s)
            // the reason, not *Connecting*
            assertEquals(OnlineHealth.NoNewReadings, s.view.first().health)
            assertEquals(SourceProblem.NoNewReadings, (s.status.value as SourceStatus.Interrupted).problem)
            share.glucose = true
            phone.awake(330)
            assertEquals(OnlineHealth.Live, s.view.first().health)
        }

    @Test
    fun `Share without glucose that has some at the next look connects`() =
        runTest {
            val s = source(SleepingPhone(this, clock))
            share.glucose = false
            s.signIn()
            share.glucose = true
            assertEquals(DexcomConnectResult.Connected, s.recheck())
        }

    @Test
    fun `another account asks whose it is before anything changes, the same one signed in again doesn't`() =
        runTest {
            val phone = SleepingPhone(this, clock)
            val s = source(phone)
            s.signIn()
            collect(s)
            val ana = config.flow.value
            assertEquals(DexcomConnectResult.Connected, s.signIn())
            assertEquals(DexcomConnectResult.Whose, s.signIn("leo"))
            assertEquals(ana, config.flow.value)
            assertEquals("ana", s.view.first().name)
            s.discard()
            assertEquals(DexcomConnectResult.Unreachable, s.accept(samePerson = true))
            assertEquals(ana, config.flow.value)

            assertEquals(DexcomConnectResult.Whose, s.signIn("leo"))
            assertEquals(DexcomConnectResult.Connected, s.accept(samePerson = true))
            assertEquals("leo", s.view.first().name)
            assertEquals(listOf(false, true), config.same)

            // signed out, the readings stay, so another account still asks; their own doesn't
            phone.awake(5)
            s.signOut()
            assertNull(secure.read(DexcomShareAccount.NAME))
            assertEquals(DexcomConnectResult.Whose, s.signIn("ana"))
            s.discard()
            assertEquals(DexcomConnectResult.Connected, s.signIn("leo"))
            assertEquals("its own person's, said by the readings", true, config.same.last())
        }

    @Test
    fun `another person's account is read once the one before's is forgotten`() =
        runTest {
            val phone = SleepingPhone(this, clock)
            val s = source(phone)
            s.signIn()
            collect(s)
            s.signIn("leo")
            // *Someone else*: the history goes, then the account that waits is taken
            config.set("", false)
            s.leavePerson(stays = false)
            assertEquals(DexcomConnectResult.Connected, s.accept())
            got.clear()
            phone.awake(5)
            assertEquals("leo", s.view.first().name)
            assertEquals(DAY, got.size)
            assertEquals(config.flow.value, store.data.first().held)
        }

    @Test
    fun `an answer that comes after the account was left is dropped`() =
        runTest {
            val phone = SleepingPhone(this, clock)
            val s = source(phone)
            s.signIn()
            share.during = { runBlocking { s.signOut() } }
            collect(s)
            phone.awake(5)
            assertEquals(emptyList<Reading>(), got)
            assertNull("not written back", secure.read(DexcomShareAccount.NAME))
            assertEquals("", store.data.first().held)
        }

    @Test
    fun `a sign-in waits for the round under way, never two at once`() =
        runBlocking {
            val s = source(Dispatchers.IO)
            s.signIn()
            val reading = CountDownLatch(1)
            val go = CountDownLatch(1)
            share.during = {
                share.during = {}
                reading.countDown()
                go.await(10, TimeUnit.SECONDS)
            }
            val job = launch(Dispatchers.IO) { s.readings.collect {} }
            assertTrue(reading.await(10, TimeUnit.SECONDS))
            val before = share.signIns
            val second = async(Dispatchers.IO) { s.signIn() }
            Thread.sleep(200)
            assertEquals(before, share.signIns)
            go.countDown()
            assertEquals(DexcomConnectResult.Connected, second.await())
            assertEquals(before + 2, share.signIns)
            job.cancel()
        }

    @Test
    fun `a phone that stops uploading is said with its last reading, and what was missed comes at once`() =
        runTest {
            val phone = SleepingPhone(this, clock)
            val s = source(phone)
            s.signIn()
            collect(s)
            share.stoppedS = clock.now().epochSecond
            phone.sleep(1_500)
            assertEquals(OnlineHealth.NoNewReadings, s.view.first().health)
            val before = got.size
            share.stoppedS = Long.MAX_VALUE
            phone.sleep(330)
            assertTrue("${got.size - before}", got.size - before >= 5)
            assertEquals(OnlineHealth.Live, s.view.first().health)
        }

    @Test
    fun `no answer is said, and it is back by itself`() =
        runTest {
            val phone = SleepingPhone(this, clock)
            val s = source(phone)
            s.signIn()
            collect(s)
            share.read = "down"
            phone.awake(330)
            assertEquals(OnlineHealth.Unreachable, s.view.first().health)
            share.read = "ok"
            phone.sleep(660)
            assertEquals(OnlineHealth.Live, s.view.first().health)
        }

    @Test
    fun `the sensor is what the person says of it`() =
        runTest {
            val phone = SleepingPhone(this, clock)
            val s = source(phone)
            s.signIn()
            collect(s)
            assertNull(s.view.first().sensor)
            assertEquals(SensorState.Active(endsAt = null), s.sensor.value)
            val start = clock.now().minus(Duration.ofDays(2))
            life.value = LifeSettings(Person.Yours, 14_400, start.epochSecond)
            runCurrent()
            assertEquals(start.plus(Duration.ofDays(10)), s.sensorLife.first()!!.end)
        }

    /** #343, the false *Sensor ended*: a source that starts knows no reading yet, and Share never says that a sensor ended. */
    @Test
    fun `a sensor past its end is never said to have ended, the hub decides from the readings`() =
        runTest {
            val phone = SleepingPhone(this, clock)
            source(phone).signIn()
            val start = clock.now().minus(Duration.ofDays(11))
            life.value = LifeSettings(Person.Yours, 14_400, start.epochSecond)
            val s = source(phone)
            val said = CopyOnWriteArrayList<SensorState>()
            backgroundScope.launch { s.sensor.collect { said += it } }
            share.read = "down"
            collect(s)
            assertEquals(start.plus(Duration.ofDays(10)), (s.sensor.value as SensorState.PastEnd).endedAt)
            share.read = "ok"
            phone.awake(600)
            assertTrue(s.sensor.value is SensorState.PastEnd)
            assertTrue("$said", SensorState.Ended !in said)
        }

    private companion object {
        /** The readings of 24 hours, the newest a cadence old at the start of these tests. */
        const val DAY = 287
    }
}

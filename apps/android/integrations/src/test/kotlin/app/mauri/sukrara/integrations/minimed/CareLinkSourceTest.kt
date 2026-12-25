// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.data.carelink.CareLink
import app.mauri.sukrara.core.data.carelink.CareLinkRegion
import app.mauri.sukrara.core.data.carelink.CareLinkRole
import app.mauri.sukrara.core.data.carelink.CareLinkSensor
import app.mauri.sukrara.core.data.carelink.CareLinkSignIn
import app.mauri.sukrara.core.model.LifeSettings
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.integrations.nightscout.site.NetworkState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/** CareLink alone, as a PC or an iPhone has it: the source without a notification beside it and without Android. */
@OptIn(ExperimentalCoroutinesApi::class)
class CareLinkSourceTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val t0 = Instant.ofEpochSecond(1_797_120_000)
    private val clock = FakeClock(t0, ZoneOffset.UTC)
    private val store = InMemoryStateStore(CareLinkSourceState())
    private val health = MutableStateFlow<OnlineHealth?>(null)
    private val answers = MutableSharedFlow<List<Reading>>()
    private val said = MutableStateFlow<CareLinkSensor?>(null)
    private val old = MutableStateFlow(false)
    private val life = MutableStateFlow(LifeSettings(Person.Theirs))

    private fun CoroutineScope.source() =
        CareLinkSource(
            CareLinkFeed(health, answers, sensor = said, old = old),
            store,
            clock,
            life,
            log = { SentLog.line(it) },
        ).also { it.start(this) }

    private fun TestScope.heard(s: CareLinkSource): List<Reading> {
        val got = mutableListOf<Reading>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { s.readings.collect { got += it } }
        runCurrent()
        return got
    }

    private fun at(s: Long): Instant = t0.plusSeconds(s)

    private fun reading(
        s: Long,
        mgdl: Int,
    ) = Reading(at(s), mgdl, null, SourceId.CareLink)

    @Test
    fun `each state of CareLink is the source's, before the first reading and after it`() =
        runTest {
            val s = backgroundScope.source()
            val got = heard(s)
            for (newest in listOf(null, at(-60))) {
                if (newest != null) answers.emit(listOf(reading(-360, 118), reading(-60, 131)))
                for (h in OnlineHealth.entries + null) {
                    health.value = h
                    runCurrent()
                    val problem = h?.problem
                    val expected =
                        when {
                            problem != null -> SourceStatus.Interrupted(newest ?: t0, problem)
                            h == null || h == OnlineHealth.Connecting || newest == null -> SourceStatus.Connecting
                            else -> SourceStatus.Live(newest)
                        }
                    assertEquals("$h, newest $newest", expected, s.status.value)
                }
            }
            assertEquals(listOf(118, 131), got.map { it.mgdl })
        }

    @Test
    fun `the age of a problem without a reading is now, and time alone brings the next look`() =
        runTest {
            health.value = OnlineHealth.Offline
            val s = backgroundScope.source()
            runCurrent()
            assertEquals(SourceStatus.Interrupted(t0, SourceProblem.Offline), s.status.value)
            clock.advance(Duration.ofSeconds(30))
            testScheduler.advanceTimeBy(30_001)
            assertEquals(SourceStatus.Interrupted(at(30), SourceProblem.Offline), s.status.value)
        }

    @Test
    fun `the sensor's life is CareLink's end less the wear length`() =
        runTest {
            val s = backgroundScope.source()
            life.value = LifeSettings(Person.Theirs, wearMin = 7 * 24 * 60)
            said.value = CareLinkSensor("s1", at(86_400).epochSecond)
            runCurrent()
            assertEquals(SensorState.Active(at(86_400), "s1"), s.sensor.value)
            assertEquals(at(-6 * 86_400L), s.sensorLife.first()?.start)
            said.value = CareLinkSensor("s1", at(-60).epochSecond)
            runCurrent()
            assertEquals("whether it ended is the hub's to say", SensorState.PastEnd(at(-60), "s1"), s.sensor.value)
            said.value = null
            runCurrent()
            assertEquals(SensorState.Active(endsAt = null), s.sensor.value)
        }

    @Test
    fun `the newest reading is known again after a restart, also signed out`() =
        runTest {
            val process = CoroutineScope(backgroundScope.coroutineContext + Job(backgroundScope.coroutineContext[Job]))
            health.value = OnlineHealth.Live
            val before = process.source()
            runCurrent()
            answers.emit(listOf(reading(-60, 131)))
            runCurrent()
            assertEquals(SourceStatus.Live(at(-60)), before.status.value)
            process.cancel()
            assertEquals("""{"lastReadingS":1797119940}""", Json.encodeToString(CareLinkSourceState.serializer(), store.data.first()))
            health.value = OnlineHealth.SignedOut
            val s = backgroundScope.source()
            runCurrent()
            assertEquals(SourceStatus.Interrupted(at(-60), SourceProblem.SignedOut), s.status.value)
        }

    /** Beside the notification they are left out (#355); alone there is no other clock. */
    @Test
    fun `readings that wait go with the person, and an answer from before the clock was set back is read`() =
        runTest {
            old.value = true
            val s = backgroundScope.source()
            runCurrent()
            answers.emit(listOf(reading(0, 118)))
            runCurrent()
            s.leavePerson()
            answers.emit(listOf(reading(300, 131)))
            runCurrent()
            assertEquals(listOf(reading(300, 131)), heard(s))
        }

    private val display =
        Json
            .parseToJsonElement(Contracts.file("sources/carelink/display.json").readText())
            .jsonObject
            .getValue("cases")
            .jsonArray
            .map { it.jsonObject }
            .first { "an hour of readings" in it.getValue("name").jsonPrimitive.content }
            .getValue("payload")
            .toString()

    /** What another app writes to have CareLink as its source: the account, the channel, the source and the pump. */
    @Test
    fun `a saved sign-in is all it takes, against a fake CareLink on this machine`() =
        runBlocking {
            clock.instant = Instant.ofEpochSecond(1_797_106_584)
            val server = MockWebServer()
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest) =
                        if (request.path == "/connect/carepartner/v13/display/message") {
                            MockResponse().setBody(display).setHeader("Content-Type", "application/json")
                        } else {
                            MockResponse().setResponseCode(404)
                        }
                }
            server.start()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val api = CareLink(OkHttpClient(), "http" to "127.0.0.1:${server.port}")
                val account = CareLinkAccount(InMemorySecureStore(), api, clock)
                account.save(signedIn(clock.now().epochSecond + 10_800))
                val config =
                    object : CareLinkConfig {
                        override val data: Flow<CareLinkSettings?> = flowOf(CareLinkSettings("ES"))

                        override suspend fun setPatient(patient: String) = Unit
                    }
                val channel =
                    CareLinkChannel(account, config, InMemoryStateStore(CareLinkState()), NetworkState.Always, clock, Dispatchers.IO)
                val source = CareLinkSource(CareLinkFeed.of(channel), store, clock)
                val pump = MiniMedPumpSource(channel)
                channel.start(scope)
                source.start(scope)
                withTimeout(20_000) {
                    val got = source.readings.first()
                    assertEquals(12, got.size)
                    assertEquals(133, got.last().mgdl)
                    source.status.first { it == SourceStatus.Live(got.last().t) }
                    val end = Instant.ofEpochSecond(1_797_972_324)
                    source.sensor.first { it == SensorState.Active(end, "carelink-1797972324") }
                    val status = pump.updates.first().status
                    assertEquals(1.25, status?.iob?.units)
                }
                assertEquals("one question, nothing else", 1, server.requestCount)
            } finally {
                scope.cancel()
                server.shutdown()
            }
        }

    private fun signedIn(untilS: Long) =
        CareLinkAccount.Stored(
            country = "ES",
            region =
                CareLinkRegion(
                    region = "EU",
                    careLink = "https://carelink.minimed.eu/api/carepartner/v2",
                    cumulus = "https://clcloud.minimed.eu/connect/carepartner/v13",
                    sso = "https://clcloud.minimed.eu/connect/carepartner/v13/sso/auth0_sso_config_v1.json",
                ),
            signIn =
                CareLinkSignIn(
                    authorize = "https://carelink-login.minimed.eu/authorize",
                    token = "https://carelink-login.minimed.eu/oauth/token",
                    clientId = "SYNTHETIC-public-client-0001",
                    scope = "profile openid offline_access",
                    audience = "carepartner.patient.ous",
                    redirect = "com.medtronic.carepartner:/sso",
                ),
            username = "wearer_a",
            role = CareLinkRole.Patient.id,
            access = "SYNTHETIC.access.1",
            refresh = "SYNTHETIC-refresh-1",
            expiresAt = untilS,
        )
}

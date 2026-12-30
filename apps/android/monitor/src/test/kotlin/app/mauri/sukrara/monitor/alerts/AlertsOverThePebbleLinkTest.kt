// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.WristPost
import app.mauri.sukrara.core.model.WristRingsLater
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.integrations.garmin.WatchEntries
import app.mauri.sukrara.integrations.garmin.WatchPayloadSource
import app.mauri.sukrara.integrations.pebble.PebbleApp
import app.mauri.sukrara.integrations.pebble.PebbleDevice
import app.mauri.sukrara.integrations.pebble.PebbleLink
import app.mauri.sukrara.integrations.pebble.PebbleMemory
import app.mauri.sukrara.integrations.pebble.PebblePhoneApp
import app.mauri.sukrara.integrations.pebble.PebblePort
import app.mauri.sukrara.integrations.pebble.PebbleSent
import app.mauri.sukrara.integrations.pebble.PebbleSettings
import app.mauri.sukrara.integrations.pebble.PebbleTrust
import app.mauri.sukrara.monitor.notify.GlucoseAlert
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/**
 * docs/68 "One ring, one way" with both sides real: [AlertNotifier] posts, [PebbleLink] takes the ring or gives it back, and Gravel
 * ([PebbleWatch], its own source's rules) puts on the watch what it may. Each ring buzzes once, by the face or by the notification.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [ToldNotifications::class])
class AlertsOverThePebbleLinkTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val clock = FakeClock(Instant.parse("2026-11-16T10:09:36Z"))
    private val mirror = PebbleWatch()
    private val face = Face()
    private val level = AlertNotifier.idOf(AlertGroup.LEVEL)
    private val glucose =
        MutableStateFlow(
            GlucoseState(
                spec = SourceSpec.YourSensor,
                latest = Reading(clock.now(), 62, null, SourceId.Libre3),
                recent = listOf(Reading(clock.now(), 62, null, SourceId.Libre3)),
                sensor = SensorState.Active(clock.now() + Duration.ofDays(5)),
                source = SourceStatus.NotStarted,
                alerts = AlertUiState(),
                link = null,
                monitoringStartedAt = clock.now() - Duration.ofDays(1),
            ),
        )
    private lateinit var link: PebbleLink
    private val wrist = WristRingsLater()
    private val phone = FakeRingPhone()
    private val notifier: AlertNotifier = AlertNotifier(ctx, RingProof(phone, clock = { 0 }), locked = { true }, wrist = wrist)

    /** What the glucose notification was asked for, and when. */
    private val onGlucose = mutableListOf<Pair<GlucoseAlertSink.Post, Instant>>()
    private val sink =
        object : GlucoseAlertSink {
            override fun alert(
                alert: GlucoseAlert?,
                how: GlucoseAlertSink.Post,
            ) {
                onGlucose += how to clock.now()
            }

            override fun showing() = true
        }

    /** As `AlertsModule` makes it: the alerts are notifications of their own from when the link says that they go to a Pebble. */
    private val presenter =
        GlucoseAlertPresenter(
            notifier,
            sink,
            watch = { ::link.isInitialized && link.state.value.alerts },
            clock = { clock.now().toEpochMilli() },
            canFullScreen = { false },
            onPage = { false },
        )

    /** Gravel with one watch, where Sukrara's face is open. */
    private class Face : PebblePort {
        var answer = PebbleSent.Taken
        var takesMs = 300L
        var buzzes = 0
        var messages = 0

        override fun installed() = mapOf(PebblePhoneApp.Gravel to PebbleTrust.Known)

        override suspend fun watches(app: PebblePhoneApp) = listOf(PebbleDevice("w1", "Pebble Time 2", "emery", PebbleApp.Hills.id))

        override fun changes(app: PebblePhoneApp): Flow<Unit> = flow { awaitCancellation() }

        override fun receive(on: Boolean) = Unit

        override suspend fun send(
            app: PebblePhoneApp,
            uuid: String,
            watch: String,
            parts: Map<Int, ByteArray>,
        ): PebbleSent {
            delay(takesMs)
            if (answer == PebbleSent.Taken) messages++
            if (answer == PebbleSent.Taken && RING in parts) buzzes++
            return answer
        }

        override suspend fun open(
            app: PebblePhoneApp,
            uuid: String,
            watch: String,
        ) = true
    }

    @Before fun setUp() {
        ToldNotifications.reset()
        ToldNotifications.listeners += mirror
        readersOn(ctx, PebblePhoneApp.Gravel.pkg)
    }

    @After fun tearDown() = ToldNotifications.reset()

    private suspend fun TestScope.start(alerts: Boolean = true) {
        val d = StandardTestDispatcher(testScheduler)
        val settings = InMemorySettingsRepository()
        settings.set(PebbleSettings.On, true)
        settings.set(PebbleSettings.Alerts, alerts)
        link =
            PebbleLink(
                settings,
                { hasApp ->
                    WatchPayloadSource(
                        settings,
                        glucose,
                        InMemoryTreatmentsRepository(),
                        InMemoryReadingsRepository(),
                        clock,
                        d,
                        flowOf(null),
                        WatchEntries.None,
                        flowOf(emptyMap()),
                        flowOf(PumpState()),
                        { null },
                        hasApp,
                    )
                },
                face,
                clock,
                d,
                {},
                memory = InMemoryStateStore(PebbleMemory(heard = mapOf(PebbleApp.Hills.id to PACKED))),
                post =
                    object : WristPost {
                        override fun toWatch(kind: String) = presenter.toWatch(AlertKind.fromWire(kind)!!)

                        override fun quiet(kind: String) = notifier.quiet(AlertKind.fromWire(kind)!!, alarm = false)
                    },
            )
        // the app starts what it integrates by the side: the link can hear of a ring before it runs
        wrist.come(link)
        link.start(backgroundScope)
        wait(5)
    }

    /**
     * Android had ended Sukrara and the alarm for *No data* starts it: the phone rings on the glucose notification, before the link runs.
     * The service comes even later, so nobody shows the alert again when the link says that the alerts go to a Pebble.
     */
    private suspend fun TestScope.noDataStartsSukrara(link: suspend () -> Unit) {
        val rang = clock.now()
        presenter.show(
            firingOf(AlertKind.NO_DATA, 0, rang.epochSecond),
            AlertSettings(),
            silent = false,
            who = null,
            relaxedMin = 0,
            now = rang.epochSecond,
        )
        assertEquals("the phone rings at once", listOf(GlucoseAlertSink.Post.RING to rang), onGlucose)
        glucose.value = glucose.value.copy(alerts = AlertUiState(wristKinds = setOf("no_data")))
        link()
        wait(30)
        assertEquals("nor does it ring again", 1, onGlucose.count { it.first == GlucoseAlertSink.Post.RING })
        assertEquals("nothing cuts its sound", emptyList<Any>(), onGlucose.drop(1).filter { it.second < rang.plusSeconds(10) })
    }

    @Test fun `no data that starts Sukrara reaches the face, once`() =
        runTest {
            noDataStartsSukrara { start() }
            assertEquals(1, face.buzzes)
            assertEquals(emptyList<OnWatch>(), mirror.buzzes)
        }

    @Test fun `and with something else open there the notification, once`() =
        runTest {
            face.answer = PebbleSent.Closed
            noDataStartsSukrara { start() }
            assertEquals(0, face.buzzes)
            assertEquals(1, mirror.buzzes.size)
        }

    /** Do Not Disturb or its channel: nothing sounds or vibrates here. */
    private fun silenced(on: Boolean) {
        phone.chosen = { kind, alarm -> RingFacts(kind, alarm, sounds = !on, vibrates = !on) }
    }

    @Test fun `nor does no data that the phone kept silent vibrate there, also once the phone may ring again`() =
        runTest {
            silenced(true)
            noDataStartsSukrara {
                silenced(false)
                start()
            }
            assertEquals(0, face.buzzes)
            assertEquals(emptyList<OnWatch>(), mirror.buzzes)
        }

    @Test fun `with the alerts on the Pebble off it stays on the phone`() =
        runTest {
            noDataStartsSukrara { start(alerts = false) }
            assertEquals(0, face.buzzes)
            assertEquals(emptyList<OnWatch>(), mirror.buzzes)
        }

    private fun TestScope.wait(seconds: Int) {
        repeat(seconds) {
            clock.advance(Duration.ofSeconds(1))
            advanceTimeBy(1000)
        }
        runCurrent()
    }

    /** The phone rings for [mgdl], or [silent] shows it again, as the runtime does: the notification, then what is on the wrist. */
    private fun low(
        mgdl: Int,
        silent: Boolean = false,
    ) {
        val now = clock.now().epochSecond
        notifier.show(firingOf(AlertKind.LOW, mgdl, now), AlertSettings(), silent, null, 0, now)
        glucose.value = glucose.value.copy(alerts = AlertUiState(wristKinds = setOf("low")))
    }

    @Test fun `a ring the face takes is not mirrored`() =
        runTest {
            start()
            for (mgdl in listOf(62, 60, 60)) {
                low(mgdl)
                wait(60)
                low(mgdl - 1, silent = true)
                wait(240)
            }
            assertEquals("one for each ring", 3, face.buzzes)
            assertEquals(emptyList<OnWatch>(), mirror.buzzes)
        }

    @Test fun `one the phone keeps silent is on the face without a vibration, and nowhere twice`() =
        runTest {
            start()
            silenced(true)
            val before = face.messages
            low(62)
            wait(60)
            assertTrue("the face has the alert", face.messages > before)
            assertEquals(0, face.buzzes)
            assertEquals(emptyList<OnWatch>(), mirror.buzzes)
            silenced(false)
            wait(240)
            assertEquals("nor when Do Not Disturb ends", 0, face.buzzes)
            low(60)
            wait(30)
            assertEquals("the next ring does", 1, face.buzzes)
        }

    @Test fun `one that only silent mode keeps off this phone vibrates on the wrist, whatever is open there`() =
        runTest {
            phone.chosen = { kind, alarm -> RingFacts(kind, alarm, sounds = false, vibrates = false, silenced = false) }
            start()
            low(62)
            wait(60)
            assertEquals("Sukrara's face", 1 to 0, face.buzzes to mirror.buzzes.size)
            face.answer = PebbleSent.Closed
            wait(240)
            low(60)
            wait(30)
            assertEquals("another's: the notification", 1 to 1, face.buzzes to mirror.buzzes.size)
        }

    @Test fun `one it gives back is mirrored once`() =
        runTest {
            start()
            face.answer = PebbleSent.Closed
            low(62)
            wait(30)
            assertEquals(listOf("62 mg/dL"), mirror.buzzes.map { it.body.take(8) })
            for (mgdl in listOf(61, 60)) {
                low(mgdl, silent = true)
                wait(60)
            }
            assertEquals("the glucose that moves is no ring", 1, mirror.buzzes.size)
            assertEquals(0, face.buzzes)
        }

    @Test fun `the next ring is by the face again, and takes the last one off the watch`() =
        runTest {
            start()
            face.answer = PebbleSent.NoAnswer
            low(62)
            wait(30)
            assertEquals(1, mirror.shown[level]?.size)
            face.answer = PebbleSent.Taken
            wait(270)
            low(60)
            wait(30)
            assertEquals(1, face.buzzes)
            assertEquals(1, mirror.buzzes.size)
            assertEquals("no older low beside it", null, mirror.shown[level])
        }

    /** The watch is slow to say no, and the person mutes on the locked phone meanwhile: the note is no alert (docs/36 §15). */
    @Test fun `a mute while the ring is on its way buzzes nothing`() =
        runTest {
            start()
            face.answer = PebbleSent.NoAnswer
            face.takesMs = 10_000
            low(62)
            wait(3)
            val now = clock.now().epochSecond
            notifier.showMuted(AlertGroup.LEVEL, Side.LOW, AlertKind.LOW, now + 1800, AlertSettings(), now)
            wait(40)
            assertEquals(emptyList<OnWatch>(), mirror.buzzes)
        }

    private companion object {
        /** `PebblePlan`'s, which only :integrations sees: the packed form's version, and the message's key for a ring. */
        const val PACKED = 1
        const val RING = 4
    }
}

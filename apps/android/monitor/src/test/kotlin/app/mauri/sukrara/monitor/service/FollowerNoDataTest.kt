// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.service

import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSource
import app.mauri.sukrara.alerts.NightProfile
import app.mauri.sukrara.core.model.AlertNoteType
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.TestDispatchers
import app.mauri.sukrara.monitor.alerts.AlertRig
import app.mauri.sukrara.monitor.alerts.AlertRuntime
import app.mauri.sukrara.monitor.hub.GlucoseHubImpl
import app.mauri.sukrara.monitor.hub.MonitorRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant

/**
 * The phone of somebody who follows, and its own *No data* (SPEC §3): the real hub and the real alert runtime, as the service wires
 * them, on a clock moved by hand. Its alarm rings when a test says so, as on a phone that sleeps (#394).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FollowerNoDataTest {
    private class Stream : ReadingSource {
        val out = MutableSharedFlow<List<Reading>>()
        override val readings = out
        override val sensor = MutableStateFlow<SensorState>(SensorState.None)
        override val status = MutableStateFlow<SourceStatus>(SourceStatus.Connecting)

        override fun onBluetoothOn() = Unit

        override fun onBluetoothOff() = Unit
    }

    /** A phone that follows Ana, with her settings ([source] WEARER: *Their settings*) or its own rules. */
    private class Phone(
        private val test: TestScope,
        private val source: AlertSource,
        private val own: AlertSettings = AlertSettings(),
        private val hers: AlertSettings = AlertSettings(),
        clock: FakeClock = FakeClock(Instant.parse("2026-10-09T08:54:00Z")),
    ) {
        private val rig = AlertRig(clock).apply { elapsed = 5_000 }
        private val dispatchers = TestDispatchers(StandardTestDispatcher(test.testScheduler))
        private val readings = InMemoryReadingsRepository()
        private val record = InMemoryStateStore(MonitorRecord())
        private lateinit var process: CoroutineScope
        private lateinit var herSettings: MutableSharedFlow<AlertSettings?>
        private val events = MutableSharedFlow<AlertEvent>()
        private val stream = Stream()
        private lateinit var runtime: AlertRuntime
        private var sent = 0
        private var lastRead: Instant? = null
        val now: Instant get() = rig.clock.now()
        val alarmAt: Instant? get() = rig.alarm.at?.let(Instant::ofEpochSecond)

        /** The process starts, the service runs and follows her. [reads]: what she set is read at once, else when [readsHers] says. */
        suspend fun start(reads: Boolean = true) {
            rig.store.setSettings(own.copy(source = source))
            val outer = test.backgroundScope.coroutineContext
            process = CoroutineScope(outer + dispatchers.dispatcher + Job(outer[Job]))
            herSettings = MutableSharedFlow(replay = 1)
            if (reads) readsHers()
            val hub = GlucoseHubImpl(process, dispatchers, rig.clock, readings, record, flowOf(SourceSpec.TheirSukrara))
            hub.start()
            hub.setLink(LinkState("Ana", null, active = true))
            test.runCurrent()
            runtime = rig.runtime()
            runtime.observe(process, hub.state, herSettings, events)
            test.runCurrent()
            process.launch { hub.attach(stream) }
            test.runCurrent()
        }

        suspend fun readsHers() {
            herSettings.emit(hers.takeIf { source == AlertSource.WEARER })
            test.runCurrent()
        }

        /** Android ends the process. */
        fun ends() {
            process.cancel()
            test.runCurrent()
        }

        /** The alarm starts a process of its own, and Android refuses the service: the alerts run alone. */
        suspend fun alarmAlone() {
            if (rig.alarm.at.let { it == null || it > now.epochSecond }) return
            rig.alarm.at = null
            runtime = rig.runtime()
            runtime.tick()
            test.runCurrent()
        }

        suspend fun reading(mgdl: Int = 120) {
            lastRead = now
            stream.out.emit(listOf(Reading(now, mgdl, null, SourceId.Relay)))
            test.runCurrent()
        }

        /** Time goes by; an alarm that is due meanwhile comes late: [alarm]. */
        fun passes(time: Duration) {
            rig.clock.advance(time)
            rig.elapsed = rig.elapsed!! + time.seconds
            test.runCurrent()
        }

        /** Android brings the alarm, if it is due. [onItsWay]: it already was before the last input set another one. */
        suspend fun alarm(onItsWay: Boolean = false) {
            if (!onItsWay && rig.alarm.at.let { it == null || it > now.epochSecond }) return
            rig.alarm.at = null
            runtime.tick()
            test.runCurrent()
        }

        /** [n] minutes go by, each alarm on its time: after the last one that was set nothing wakes the phone any more. */
        suspend fun minutes(n: Int) =
            repeat(n) {
                passes(Duration.ofMinutes(1))
                alarm()
            }

        /** An alert of her phone comes in. */
        suspend fun hears(
            kind: AlertKind,
            state: AlertEvent.State = AlertEvent.State.FIRE,
        ) {
            val t = lastRead?.epochSecond
            events.emit(AlertEvent(id = "hers${sent++}", k = kind, state = state, at = now.epochSecond, t = t, sgv = 120, th = 20.0, n = 1))
            test.runCurrent()
        }

        /** What rang here, and how long after the last reading. */
        val rang: List<Pair<AlertKind, Duration>>
            get() =
                rig.presenter.posts
                    .filter { !it.silent }
                    .map { it.kind to Duration.between(lastRead, Instant.ofEpochSecond(it.now)) }

        /** Settings › Alerts › Lately: what alerted, and whether it says *from their phone*. */
        val lately: List<Pair<String?, Boolean>>
            get() =
                rig.published.lately
                    .filter { it.type == AlertNoteType.Fired }
                    .map { it.kind to it.remote }
    }

    private val due = Duration.ofMinutes(20)
    private val again = Duration.ofMinutes(80)

    private fun each(test: suspend Phone.(who: AlertSource) -> Unit) {
        for (who in AlertSource.entries) runTest { Phone(this, who).apply { start() }.test(who) }
    }

    /** Both phones count from the same reading, so hers says it in the very second it is due here. */
    @Test
    fun `her No data comes before this phone's own alarm - it rings, once`() =
        each { who ->
            reading()
            passes(due)
            hears(AlertKind.NO_DATA)
            assertEquals("$who", listOf(AlertKind.NO_DATA to due), rang)
            assertEquals("$who: this phone's own", listOf("no_data" to false), lately)
            assertEquals("$who: its repeat", now + Duration.ofMinutes(60), alarmAt)
            alarm(onItsWay = true)
            passes(Duration.ofSeconds(1))
            hears(AlertKind.NO_DATA)
            assertEquals("$who: once", 1, rang.size)
            // hers again, with this phone's alarm late again
            passes(Duration.ofMinutes(60) - Duration.ofSeconds(1))
            hears(AlertKind.NO_DATA)
            alarm()
            assertEquals("$who", listOf(AlertKind.NO_DATA to due, AlertKind.NO_DATA to again), rang)
        }

    @Test
    fun `this phone's alarm comes first - hers adds nothing`() =
        each { who ->
            reading()
            passes(due)
            alarm()
            hears(AlertKind.NO_DATA)
            assertEquals("$who", listOf(AlertKind.NO_DATA to due), rang)
        }

    @Test
    fun `her No data comes a second early - this phone's rings on its time`() =
        each { who ->
            reading()
            passes(due - Duration.ofSeconds(1))
            hears(AlertKind.NO_DATA)
            assertEquals("$who", emptyList<Pair<AlertKind, Duration>>(), rang)
            assertEquals("$who", now + Duration.ofSeconds(1), alarmAt)
            passes(Duration.ofSeconds(1))
            alarm()
            assertEquals("$who", listOf(AlertKind.NO_DATA to due), rang)
        }

    /** Whatever her phone says in that second, also what this one doesn't show. */
    @Test
    fun `any alert of hers in that second leaves this phone's No data`() {
        for (state in listOf(AlertEvent.State.CLEAR, AlertEvent.State.ANSWERED)) {
            each { who ->
                reading()
                passes(due)
                hears(AlertKind.LOW, state)
                alarm()
                assertEquals("$who, $state", listOf(AlertKind.NO_DATA to due), rang)
            }
        }
    }

    /** With its own rules a repeat is this phone's too. */
    @Test
    fun `an alert of hers never takes a repeat of this phone's own rules away`() =
        runTest {
            val phone = Phone(this, AlertSource.OWN)
            phone.start()
            phone.reading(60)
            phone.passes(Duration.ofMinutes(5))
            phone.hears(AlertKind.LOW)
            phone.alarm()
            assertEquals(listOf(AlertKind.LOW to Duration.ZERO, AlertKind.LOW to Duration.ofMinutes(5)), phone.rang)
        }

    /** She has set a night, from 22:00 to 7:00, and this phone has its No data on only then, or only by day. */
    private fun night(noDataAtNight: Boolean, from: String = "02:30", test: suspend Phone.() -> Unit) =
        runTest {
            val rule = AlertSettings.DEFAULT_RULES.getValue(AlertKind.NO_DATA)
            val own =
                AlertSettings(night = NightProfile().withRule(AlertKind.NO_DATA, rule.copy(on = noDataAtNight)))
                    .withRule(AlertKind.NO_DATA, rule.copy(on = !noDataAtNight))
            val hers = AlertSettings(night = NightProfile(on = true))
            Phone(this, AlertSource.WEARER, own, hers, FakeClock(Instant.parse("2026-10-09T$from:00Z"))).apply { start() }.test()
        }

    /** The readings have long stopped when this phone's No data comes on: with her night, and with its end. */
    @Test
    fun `a No data that comes on as her night starts or ends rings then`() {
        night(noDataAtNight = true, from = "21:00") {
            reading()
            minutes(70)
            assertEquals(listOf(AlertKind.NO_DATA to Duration.ofMinutes(60)), rang)
        }
        night(noDataAtNight = false) {
            reading()
            minutes(280)
            assertEquals(listOf(AlertKind.NO_DATA to Duration.ofMinutes(270)), rang)
        }
    }

    /** What she set comes only once the follow is read, after the rules have started (#390). */
    @Test
    fun `a restart in the night never rings a No data that is off for the night`() =
        night(noDataAtNight = false) {
            reading()
            for (minutes in listOf(30L, 1L, 45L)) {
                passes(Duration.ofMinutes(minutes))
                ends()
                start(reads = false)
                assertEquals("before her settings are read", emptyList<Pair<AlertKind, Duration>>(), rang)
                readsHers()
                alarm()
                assertEquals(emptyList<Pair<AlertKind, Duration>>(), rang)
            }
            // at 7:00 her night is over
            passes(Duration.between(now, Instant.parse("2026-10-09T07:00:00Z")))
            alarm()
            assertEquals(listOf(AlertKind.NO_DATA to Duration.ofMinutes(270)), rang)
        }

    /** The other way round: off by day and on in her night, which a process of its own knows only by what was saved. */
    @Test
    fun `the alarm alone rings a No data that is on only at night`() =
        night(noDataAtNight = true) {
            reading()
            passes(Duration.ofMinutes(5))
            ends()
            passes(Duration.ofMinutes(15))
            alarmAlone()
            assertEquals(listOf(AlertKind.NO_DATA to due), rang)
        }

    /** The readings came back: neither phone's old alarm rings on. */
    @Test
    fun `a reading before that second puts it off`() =
        each { who ->
            reading()
            passes(due - Duration.ofSeconds(1))
            reading()
            passes(Duration.ofSeconds(1))
            hears(AlertKind.NO_DATA)
            alarm()
            assertEquals("$who", emptyList<Pair<AlertKind, Duration>>(), rang)
            passes(due - Duration.ofSeconds(1))
            alarm()
            assertEquals("$who", listOf(AlertKind.NO_DATA to due), rang)
        }
}

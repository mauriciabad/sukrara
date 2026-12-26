// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.service

import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSource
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
import app.mauri.sukrara.monitor.alerts.FakePresenter
import app.mauri.sukrara.monitor.alerts.ReadPresenter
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
import java.time.Duration
import java.time.Instant

/**
 * A phone that follows Ana, with her settings ([source] WEARER: *Their settings*) or its own rules: the real hub and the real alert
 * runtime, as the service wires them, on a clock moved by hand. Its alarm rings when a test says so, as on a phone that sleeps.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class FollowingPhone(
    private val test: TestScope,
    private val source: AlertSource,
    private val own: AlertSettings = AlertSettings(),
    private val hers: AlertSettings = AlertSettings(),
    clock: FakeClock = FakeClock(Instant.parse("2026-10-09T08:54:00Z")),
) {
    private class Stream : ReadingSource {
        val out = MutableSharedFlow<List<Reading>>()
        override val readings = out
        override val sensor = MutableStateFlow<SensorState>(SensorState.None)
        override val status = MutableStateFlow<SourceStatus>(SourceStatus.Connecting)

        override fun onBluetoothOn() = Unit

        override fun onBluetoothOff() = Unit
    }

    private val rig = AlertRig(clock).apply { elapsed = 5_000 }
    private val shade = ReadPresenter(rig.presenter)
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
        runtime = rig.runtime(presenter = shade)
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

    suspend fun restarts() {
        ends()
        start()
    }

    /** The alarm starts a process of its own, and Android refuses the service: the alerts run alone. */
    suspend fun alarmAlone() {
        if (rig.alarm.at.let { it == null || it > now.epochSecond }) return
        rig.alarm.at = null
        runtime = rig.runtime(presenter = shade)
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

    /** An alert of her phone comes in, for a glucose of [mgdl] at [read]. */
    suspend fun hears(
        kind: AlertKind,
        state: AlertEvent.State = AlertEvent.State.FIRE,
        mgdl: Int = 120,
        id: String = "hers${sent++}",
        esc: Int? = null,
        read: Instant? = lastRead,
    ) {
        val t = read?.epochSecond
        events.emit(AlertEvent(id = id, k = kind, state = state, at = now.epochSecond, t = t, sgv = mgdl, th = 20.0, n = 1, esc = esc))
        test.runCurrent()
    }

    /** The person mutes the alerts of [kind]'s side here, or with null all of them. */
    suspend fun mutes(
        kind: AlertKind?,
        minutes: Int,
    ) {
        if (kind == null) runtime.muteAll(minutes) else runtime.mute(kind.wire, minutes)
        test.runCurrent()
    }

    /** The person swipes [kind]'s alert away, as the notification's delete intent says it. [alone]: that starts the process. */
    suspend fun swipes(
        kind: AlertKind,
        alone: Boolean = false,
    ) {
        val id = posts.last { it.kind.group == kind.group }.id
        rig.presenter.gone += kind.group
        if (alone) runtime = rig.runtime(presenter = shade)
        runtime.swiped(kind.wire, id)
        runtime.acknowledge(kind.wire, swipe = true)
        runtime.dismissed(kind.wire, id)
        test.runCurrent()
    }

    /** What the notification of the highs and lows says now ([ReadPresenter.says]); null: there is none. */
    val says: String? get() = shade.says(AlertGroup.LEVEL)

    /** Every post of an alert, in order. */
    val posts: List<FakePresenter.Post> get() = rig.presenter.posts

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

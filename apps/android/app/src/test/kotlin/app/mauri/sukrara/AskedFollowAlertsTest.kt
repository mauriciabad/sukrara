// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSource
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.core.testing.TestDispatchers
import app.mauri.sukrara.feature.sharing.FollowAnswer
import app.mauri.sukrara.feature.sharing.Followed
import app.mauri.sukrara.feature.sharing.HistoryAnswer
import app.mauri.sukrara.monitor.alerts.AlertAlarm
import app.mauri.sukrara.monitor.alerts.AlertEventSink
import app.mauri.sukrara.monitor.alerts.AlertPresenter
import app.mauri.sukrara.monitor.alerts.AlertRecord
import app.mauri.sukrara.monitor.alerts.AlertRuntime
import app.mauri.sukrara.monitor.alerts.AlertStateStore
import app.mauri.sukrara.monitor.hub.GlucoseHubImpl
import app.mauri.sukrara.monitor.hub.MonitorRecord
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.follow.FollowStatus
import app.mauri.sukrara.share.follower.AskedBeside
import app.mauri.sukrara.share.follower.FollowState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

/**
 * #392: the alerts around a follow asked for beside the source in use, with the real alert engine, hub, source store and
 * [AskedFollow]: the person's own low and *No data* ring while the request waits and once it is allowed, and the new person's right
 * after *Follow*.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AskedFollowAlertsTest {
    private class Source : ReadingSource {
        val out = MutableSharedFlow<List<Reading>>()
        override val status = MutableStateFlow<SourceStatus>(SourceStatus.Connecting)
        override val sensor = MutableStateFlow<SensorState>(SensorState.None)
        override val readings = out

        override fun onBluetoothOn() = Unit

        override fun onBluetoothOff() = Unit
    }

    private class Phone(
        private val test: TestScope,
    ) {
        val clock = FakeClock()
        private val dispatchers = TestDispatchers(StandardTestDispatcher(test.testScheduler))
        private val scope = CoroutineScope(test.backgroundScope.coroutineContext + dispatchers.dispatcher)
        private val store = SourceStore(InMemoryStateStore(SourceRecord()), InMemoryStateStore(SourceRecord()))
        private val spec = store.data.map { it.spec }
        private val readings = InMemoryReadingsRepository()
        private val hub = GlucoseHubImpl(scope, dispatchers, clock, readings, InMemoryStateStore(MonitorRecord()), spec)
        private val follow = MutableStateFlow<FollowState>(FollowState.NotFollowing)
        private val inUse = SourceKind.entries.associateWith { Source() }
        private var alarmAt: Long? = null

        /** What rang with sound, and the value it said. */
        val rang = mutableListOf<Pair<AlertKind, Int?>>()

        private val presenter =
            object : AlertPresenter {
                override fun show(
                    firing: Firing,
                    settings: AlertSettings,
                    silent: Boolean,
                    who: String?,
                    relaxedMin: Int,
                    now: Long,
                ) {
                    if (!silent) rang += firing.kind to firing.reading?.mgdl
                }

                override fun showPlain(
                    firing: Firing,
                    settings: AlertSettings,
                    silent: Boolean,
                    who: String?,
                ) = Unit

                override fun showProblem(
                    group: AlertGroup,
                    kind: AlertKind,
                    silent: Boolean,
                ) = Unit

                override fun showMuted(
                    group: AlertGroup,
                    side: Side,
                    kind: AlertKind,
                    until: Long,
                    settings: AlertSettings,
                    now: Long,
                ) = Unit

                override fun clear(group: AlertGroup) = Unit
            }

        private val alerts = AlertStateStore(InMemorySettingsRepository(), InMemoryStateStore(AlertRecord())) { "" }

        /** Her phone's `alert` events, as the follower engine hands them on. */
        private val hers = MutableSharedFlow<AlertEvent>()
        private val runtime =
            AlertRuntime(
                alerts,
                flowOf(emptyList()),
                presenter,
                AlertAlarm { alarmAt = it },
                AlertEventSink { },
                { },
                clock,
            )

        private val sources = AppSources(store, spec, readings, InMemoryTreatmentsRepository(), left = { reset() })

        private suspend fun reset() {
            runtime.reset()
            hub.resetMonitoring()
        }

        /** The service and the alerts run on [own], and a request waits beside it. */
        suspend fun asksBeside(
            own: SourceSpec,
            rules: AlertSource = AlertSource.WEARER,
        ) {
            alerts.updateSettings { it.copy(source = rules) }
            sources.set(own)
            hub.start()
            test.runCurrent()
            runtime.observe(scope, hub.state, flowOf(null), hers)
            scope.launch { spec.collectLatest { s -> s?.let { hub.attach(inUse.getValue(it.kind)) } } }
            scope.launch { asked.run() }
            answer(FollowStatus.Requested)
        }

        private val asked =
            AskedFollow(
                follow = follow,
                sources = sources,
                listen = { awaitCancellation() },
                upToDate = { true },
                take = { _, change ->
                    change(AskedBeside(Person.Theirs.id, "request")).also {
                        if (it) {
                            follow.value =
                                (follow.value as FollowState.Following).copy(beside = null)
                        }
                    }
                },
                resetMonitoring = ::reset,
                startMonitoring = { hub.expectReadings(spec.first()!!) },
            )

        /** *Follow* tapped, and that the history here goes. */
        suspend fun follows() {
            hub.setLink(LinkState("Ana", clock.now(), revoked = false, active = true))
            assertEquals(Followed.Done, asked.follow(FollowAnswer(Person.Theirs, HistoryAnswer.Delete, sources.shown())))
            test.runCurrent()
        }

        suspend fun answer(status: FollowStatus) {
            follow.value =
                FollowState.Following(
                    status,
                    Profile("Ana", null),
                    "0420",
                    false,
                    null,
                    emptyMap(),
                    beside = AskedBeside(Person.Theirs.id),
                )
            test.runCurrent()
        }

        suspend fun source() = spec.first()

        suspend fun reads(mgdl: Int) {
            val s = spec.first()!!
            inUse
                .getValue(s.kind)
                .out
                .emit(listOf(Reading(clock.now(), mgdl, null, s.kind.readings(s.person).first())))
            test.runCurrent()
        }

        /** Her phone says that a low of hers rings, by the 90 she set. */
        suspend fun herLow(mgdl: Int) {
            val at = clock.now().epochSecond
            hers.emit(AlertEvent(id = "hers", k = AlertKind.LOW, state = AlertEvent.State.FIRE, at = at, t = at, sgv = mgdl, th = 90.0))
            test.runCurrent()
        }

        suspend fun minutes(n: Int) =
            repeat(n) {
                clock.advance(Duration.ofMinutes(1))
                test.testScheduler.advanceTimeBy(60_000)
                test.runCurrent()
                if (alarmAt.let { it != null && it <= clock.now().epochSecond }) {
                    alarmAt = null
                    runtime.tick()
                    test.runCurrent()
                }
            }
    }

    private val own = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)

    @Test
    fun `your low rings once she allows it too, hers right after Follow by her rules`() =
        runTest {
            val phone = Phone(this)
            phone.asksBeside(own)
            phone.reads(110)
            phone.minutes(5)
            assertTrue("${phone.rang}", phone.rang.isEmpty())
            // she allows it: yours goes on, with its alerts, until *Follow*
            phone.answer(FollowStatus.Active)
            phone.minutes(5)
            phone.reads(66)
            assertEquals("your own low", listOf<Pair<AlertKind, Int?>>(AlertKind.LOW to 66), phone.rang)
            assertEquals(own, phone.source())

            phone.minutes(2)
            phone.rang.clear()
            phone.follows()
            assertEquals(SourceSpec.TheirSukrara, phone.source())
            assertTrue("the change itself rings nothing: ${phone.rang}", phone.rang.isEmpty())
            // *Settings from: Ana* (the default): a low by her 90, not by this phone's 70; the episode of yours doesn't silence it
            phone.reads(85)
            phone.herLow(85)
            assertEquals("her low", listOf<Pair<AlertKind, Int?>>(AlertKind.LOW to 85), phone.rang)
        }

    @Test
    fun `with this phone's own settings her low rings right after the change too`() =
        runTest {
            val phone = Phone(this)
            phone.asksBeside(own, rules = AlertSource.OWN)
            phone.reads(66)
            assertEquals("your own low", listOf<Pair<AlertKind, Int?>>(AlertKind.LOW to 66), phone.rang)
            phone.minutes(2)
            phone.rang.clear()
            phone.answer(FollowStatus.Active)
            phone.follows()
            assertTrue("the change itself rings nothing: ${phone.rang}", phone.rang.isEmpty())
            phone.reads(65)
            assertEquals("her low", listOf<Pair<AlertKind, Int?>>(AlertKind.LOW to 65), phone.rang)
        }

    @Test
    fun `no data rings while the request waits, and after Follow when nothing of hers comes`() =
        runTest {
            val phone = Phone(this)
            phone.asksBeside(own)
            phone.reads(110)
            phone.minutes(60)
            assertTrue("yours stopped: ${phone.rang}", phone.rang.any { it.first == AlertKind.NO_DATA })
            assertEquals(own, phone.source())

            phone.reads(110)
            phone.minutes(1)
            phone.rang.clear()
            phone.answer(FollowStatus.Active)
            phone.follows()
            phone.minutes(60)
            assertTrue("hers never came: ${phone.rang}", phone.rang.any { it.first == AlertKind.NO_DATA })
        }
}

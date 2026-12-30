// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.service

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.core.model.AlertNoteType
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.TestDispatchers
import app.mauri.sukrara.monitor.alerts.AlertRig
import app.mauri.sukrara.monitor.hub.GlucoseHubImpl
import app.mauri.sukrara.monitor.hub.MonitorRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

/**
 * #354: *No data* rings for every source that runs and should bring readings, whatever order the person's steps come in,
 * and never for what isn't read. The real hub, starter and alert runtime on a clock moved by hand: the alert's own alarm
 * rings when it is due, the health check every 15 minutes, and the steps are the app's (named beside each).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NoDataAfterChangeTest {
    /** A source as the online ones are: *Connecting* from the moment it is read, signed in or not. */
    private class Source(kind: SourceKind) : ReadingSource {
        val out = MutableSharedFlow<List<Reading>>()

        /** MiniMed's is *Connecting* even before it is read. */
        private val idle = if (kind == SourceKind.MiniMed) SourceStatus.Connecting else SourceStatus.NotStarted
        override val status = MutableStateFlow(idle)
        override val sensor = MutableStateFlow<SensorState>(SensorState.Active(null))
        override val readings =
            flow {
                status.value = SourceStatus.Connecting
                try {
                    emitAll(out)
                } finally {
                    status.value = idle
                }
            }

        override fun onBluetoothOn() = Unit

        override fun onBluetoothOff() = Unit
    }

    private object NoNotice : StoppedNotice {
        override fun show() = Unit

        override fun lost() = Unit

        override fun cancel() = Unit
    }

    /** A phone reading [first], with the service, the health check and the alert alarm running. */
    private class Phone(
        private val test: TestScope,
        first: SourceSpec?,
        var readiness: Readiness = Readiness.Ready,
    ) {
        private val rig = AlertRig()
        private val dispatchers = TestDispatchers(StandardTestDispatcher(test.testScheduler))
        private val scope = CoroutineScope(test.backgroundScope.coroutineContext + dispatchers.dispatcher)
        private var service: Job? = null
        private var minute = 0
        val clock = rig.clock
        val spec = MutableStateFlow(first)
        val readings = InMemoryReadingsRepository()
        val sources = SourceKind.entries.associateWith(::Source)
        val runtime = rig.runtime()
        val hub = GlucoseHubImpl(scope, dispatchers, clock, readings, InMemoryStateStore(MonitorRecord()), spec)
        val starter: MonitorStarter =
            MonitorStarter(
                hub,
                { readiness },
                {
                    if (service?.isActive != true) service = serve()
                    true
                },
                NoNotice,
                spec = { spec.value },
            )

        val source: Source get() = sources.getValue(spec.value!!.kind)

        init {
            hub.start()
            test.runCurrent()
            runtime.observe(scope, hub.state, flowOf(null), emptyFlow())
            test.runCurrent()
        }

        /** The monitoring service (`MonitoringService.follow`): the source of the moment; none left stops it. */
        private fun serve(): Job =
            scope.launch {
                hub.state.map { it.spec }.distinctUntilChanged().collectLatest { s ->
                    // an online source is there with no account too; a sensor or a follow only once there is one
                    val always = s != null && s.kind != SourceKind.Sensor && s.kind != SourceKind.Sukrara
                    if (s != null && (always || readiness == Readiness.Ready)) {
                        hub.attach(sources.getValue(s.kind))
                    } else {
                        starter.nothingToRead()
                        service?.cancel()
                    }
                }
            }

        suspend fun noDataAfter(min: Int) =
            rig.store.updateSettings { it.withRule(AlertKind.NO_DATA, it.rule(AlertKind.NO_DATA).copy(threshold = min.toDouble())) }

        suspend fun start(reason: StartReason = StartReason.App) {
            starter.start(reason)
            test.runCurrent()
        }

        suspend fun reads(ago: Duration = Duration.ZERO) {
            val s = spec.value!!
            source.out.emit(listOf(Reading(clock.now() - ago, 120, null, s.kind.readings(s.person).first())))
            test.runCurrent()
        }

        /** [n] minutes go by: the alert's exact alarm and the health check come when they are due. */
        suspend fun minutes(n: Int) =
            repeat(n) {
                clock.advance(Duration.ofMinutes(1))
                test.testScheduler.advanceTimeBy(60_000)
                test.runCurrent()
                if (rig.alarm.at.let { it != null && it <= clock.now().epochSecond }) {
                    rig.alarm.at = null
                    runtime.tick()
                }
                if (++minute % 15 == 0) starter.start(StartReason.HealthCheck)
                test.runCurrent()
            }

        /** A minute really goes by and the exact alarm set for its end comes, while the phone's clock is set back by [back]. */
        suspend fun minuteWithClockSetBack(back: Duration) {
            clock.advance(Duration.ofMinutes(1) - back)
            test.testScheduler.advanceTimeBy(60_000)
            test.runCurrent()
            assertTrue("an alarm is set", rig.alarm.at != null)
            rig.alarm.at = null
            runtime.tick()
            test.runCurrent()
        }

        /** When *No data* rang (with sound). */
        val rang: List<Instant>
            get() =
                rig.presenter.posts
                    .filter { it.kind == AlertKind.NO_DATA && !it.silent }
                    .map { Instant.ofEpochSecond(it.now) }

        /** What the alerts' recent history says, newest first. */
        val lately: List<AlertNoteType> get() = rig.published.lately.map { it.type }

        /** `AppGraph.resetMonitoring`. */
        suspend fun reset(fence: Boolean = false) {
            runtime.reset()
            hub.resetMonitoring(fence)
        }

        /**
         * Another person's glucose: `SetupViewModel.storeSource` (the alerts reset, the source stored, monitoring started)
         * around `AppSources.set` (the history deleted, `left`). [quick]: the service hasn't attached the new source yet
         * when the reset comes.
         */
        suspend fun changePerson(
            to: SourceSpec,
            ready: Readiness = Readiness.Ready,
            quick: Boolean = false,
        ) {
            runtime.reset()
            readiness = ready
            spec.value = to
            if (!quick) test.runCurrent()
            readings.deleteAll()
            if (!quick) test.runCurrent()
            reset()
            if (!quick) test.runCurrent()
            start()
        }

        /** [change] is made: nothing rings meanwhile, also not for a moment. */
        suspend fun quietly(
            what: String,
            change: suspend Phone.() -> Unit,
        ) {
            val before = rang
            change()
            test.runCurrent()
            assertEquals("$what: rang during the change", emptyList<Instant>(), rang.drop(before.size))
        }

        /** Two hours of a reading every 5 minutes, the last one now. */
        suspend fun readsOn(what: String) =
            quietly(what) {
                repeat(24) {
                    minutes(5)
                    reads()
                }
            }
    }

    private fun theirs(kind: SourceKind) = SourceSpec(Person.Theirs, kind)

    private fun yours(kind: SourceKind) = SourceSpec(Person.Yours, kind)

    /** A phone that reads [spec], with a reading a minute ago. */
    private suspend fun TestScope.reading(spec: SourceSpec): Phone =
        Phone(this, spec).apply {
            if (spec.stream) hub.setLink(ALLOWED)
            start()
            reads()
            minutes(1)
            assertEquals(emptyList<Instant>(), rang)
        }

    /** Nothing newer comes for three hours: it rings by [by] at the latest, and again every hour. */
    private suspend fun Phone.ringsBy(
        by: Instant,
        what: String,
    ) {
        val before = rang.size
        minutes(180)
        val now = rang.drop(before)
        assertTrue("$what: no data never rang", now.isNotEmpty())
        assertTrue("$what: rang at ${now.first()}, due by $by", now.first() <= by)
        assertTrue("$what: no repeat", now.size >= 2)
    }

    private suspend fun Phone.neverRings(
        what: String,
        minutes: Int = 180,
    ) {
        val before = rang.size
        minutes(minutes)
        assertEquals("$what: rang", emptyList<Instant>(), rang.drop(before))
    }

    /** It counts from now: silent for 19 minutes, then it rings. */
    private suspend fun Phone.ringsFromNow(what: String) {
        val now = clock.now()
        neverRings("$what, the first 19 min", 19)
        ringsBy(now + Duration.ofMinutes(21), what)
    }

    // region whose glucose changes and the source brings nothing (#354, ways 1 to 5)

    @Test
    fun `way 1, another person from any source to any`() =
        runTest {
            val changes =
                listOf(
                    yours(SourceKind.Sensor) to theirs(SourceKind.LibreLinkUp),
                    yours(SourceKind.Sensor) to theirs(SourceKind.Nightscout),
                    yours(SourceKind.MiniMed) to theirs(SourceKind.MiniMed),
                    yours(SourceKind.Sensor) to theirs(SourceKind.PhoneApp),
                    theirs(SourceKind.LibreLinkUp) to yours(SourceKind.Sensor), // paired, out of range
                )
            val wrong =
                changes.flatMap { (from, to) ->
                    listOf(false, true).mapNotNull { quick ->
                        val phone = reading(from)
                        try {
                            phone.quietly("$from to $to") { changePerson(to, quick = quick) }
                            phone.ringsFromNow("$from to $to, quick=$quick")
                            null
                        } catch (e: AssertionError) {
                            e.message
                        }
                    }
                }
            assertEquals(emptyList<String>(), wrong)
        }

    @Test
    fun `way 1, a Sukrara link kept while its person changes`() =
        runTest {
            val phone = reading(theirs(SourceKind.Sukrara))
            phone.quietly("the change") { changePerson(yours(SourceKind.Sukrara)) }
            phone.ringsFromNow("the link kept")
        }

    @Test
    fun `way 2, another person's site in the source already read`() =
        runTest {
            val phone = reading(theirs(SourceKind.Nightscout))
            // SetupViewModel.answerSite: the alerts reset, AppSources.leavePerson, then monitoring started
            phone.runtime.reset()
            phone.readings.deleteAll()
            phone.reset()
            phone.start()
            phone.ringsFromNow("another site")
        }

    @Test
    fun `way 2, another person of the account, found by the source after monitoring started`() =
        runTest {
            for (kind in listOf(SourceKind.LibreLinkUp, SourceKind.MiniMed)) {
                val phone = reading(theirs(kind))
                phone.start() // SetupViewModel.chooseLlu
                // the source's next call: AppGraph.anotherPersonRead, and nothing starts monitoring after it
                phone.readings.deleteAll()
                phone.reset()
                runCurrent()
                phone.ringsFromNow("another person in $kind")
            }
        }

    /**
     * The worst one: a parent sets up the child's LibreLinkUp while the child's phone is off. In every order: the source
     * read before or after the reset, a quick sign-in or one with a health check before it, old readings or none.
     */
    @Test
    fun `way 3, a sign-in after the source is stored, and nothing new comes`() =
        runTest {
            val silent = mutableListOf<String>()
            for (kind in listOf(SourceKind.LibreLinkUp, SourceKind.Nightscout, SourceKind.MiniMed)) {
                for (quick in listOf(false, true)) {
                    for (wait in listOf(2, 17)) {
                        for (old in listOf(false, true)) {
                            val phone = reading(yours(SourceKind.Sensor))
                            phone.changePerson(theirs(kind), Readiness.Nothing, quick)
                            phone.neverRings("before the sign-in", wait)
                            phone.readiness = Readiness.Ready
                            phone.start()
                            val signedIn = phone.clock.now()
                            if (old) for (h in 12 downTo 2) phone.reads(Duration.ofHours(h.toLong()))
                            phone.minutes(180)
                            if (phone.rang.none { it <= signedIn + Duration.ofMinutes(21) }) {
                                silent += "$kind quick=$quick, signed in after $wait min, old readings=$old: ${phone.rang}"
                            }
                        }
                    }
                }
            }
            assertEquals("", silent.joinToString("\n"))
        }

    @Test
    fun `way 3, signed out and in again with the health check in between`() =
        runTest {
            val phone = reading(theirs(SourceKind.LibreLinkUp))
            phone.readiness = Readiness.Nothing
            phone.neverRings("signed out", 17)
            phone.readiness = Readiness.Ready
            phone.start()
            val signedIn = phone.clock.now()
            for (h in 12 downTo 2) phone.reads(Duration.ofHours(h.toLong()))
            phone.ringsBy(signedIn + Duration.ofMinutes(21), "signed in again")
        }

    @Test
    fun `way 4, keep following on a follow found behind another source`() =
        runTest {
            val phone = Phone(this, theirs(SourceKind.Nightscout))
            phone.hub.setLink(ALLOWED)
            phone.start()
            phone.reads()
            phone.minutes(1)
            // AppGraph.keepFollowingBehind: the same person, so nothing is deleted
            phone.spec.value = theirs(SourceKind.Sukrara)
            runCurrent()
            phone.reset()
            phone.start()
            phone.ringsFromNow("keep following")
        }

    /** The alerts are reset first; then the change fails (storage full) or setup is closed, and the source stays. */
    @Test
    fun `way 5, a change that fails half way leaves the old source's alerts on`() =
        runTest {
            val phone = reading(yours(SourceKind.Sensor))
            phone.runtime.reset()
            phone.ringsBy(phone.clock.now() + Duration.ofMinutes(21), "a failed change")
        }

    @Test
    fun `a phone left silent by an earlier version rings after its health check`() =
        runTest {
            val phone = reading(theirs(SourceKind.LibreLinkUp))
            phone.reset(fence = true)
            runCurrent()
            phone.ringsBy(phone.clock.now() + Duration.ofMinutes(15 + 21), "healed")
        }

    // endregion

    // region the sensor is scanned again (#416, SPEC §1 "The same source started anew by hand")

    /** [NfcPairing][app.mauri.sukrara.sensor.pairing.NfcPairing]: the scan is noted, then the source starts over with the new pairing. */
    private suspend fun Phone.scans() {
        hub.sensorScanned()
        runtime.tick() // whatever looks in between
        sources.getValue(SourceKind.Sensor).run {
            status.value = SourceStatus.NotStarted
            sensor.value = SensorState.Active(clock.now() + Duration.ofDays(10))
            status.value = SourceStatus.Connecting
        }
    }

    /** Silent for less than it takes, just after it rang, late in its hour, and for a day: it counts from the scan. */
    @Test
    fun `scanned again it counts from the scan, whatever rang before`() =
        runTest {
            for (silent in listOf(3, 19, 25, 70, 1440)) {
                val phone = reading(yours(SourceKind.Sensor))
                phone.minutes(silent - 1)
                assertEquals("silent for $silent min", silent >= 20, phone.rang.isNotEmpty())
                phone.quietly("the scan after $silent min") {
                    scans()
                    start()
                }
                phone.ringsFromNow("scanned after $silent min")
            }
        }

    @Test
    fun `scanned again and again, each scan counts, and the first reading ends it`() =
        runTest {
            val phone = reading(yours(SourceKind.Sensor))
            phone.minutes(30)
            repeat(3) {
                phone.quietly("scan $it") { scans() }
                phone.neverRings("after scan $it", 15)
            }
            phone.quietly("a reading") { reads() }
            phone.ringsFromNow("the reading")
        }

    /** The one before had ended, so nothing rang since; the next one runs already, started by another app. */
    @Test
    fun `a running sensor scanned after one that ended never rings at the scan`() =
        runTest {
            val phone = reading(yours(SourceKind.Sensor))
            phone.source.sensor.value = SensorState.Ended
            phone.neverRings("ended", 300)
            phone.quietly("the scan") {
                scans()
                start()
            }
            phone.ringsFromNow("the next sensor")
        }

    @Test
    fun `scanned with another source in use, or after it was forgotten, the rhythm of before is over too`() =
        runTest {
            // from another Sukrara the rules begin anew with the sensor: they look at the old reading before they hear of the scan
            for (kind in listOf(SourceKind.LibreLinkUp, SourceKind.Sukrara)) {
                val other = reading(yours(kind))
                other.minutes(30)
                assertEquals("$kind", 1, other.rang.size)
                other.quietly("the scan after $kind") {
                    scans()
                    spec.value = yours(SourceKind.Sensor) // SensorUiModule.onPaired
                    runCurrent()
                    start()
                }
                // Settings › Alerts › Lately, newest first: it goes, and no other one came
                assertEquals("$kind", listOf(AlertNoteType.Cleared, AlertNoteType.Fired), other.lately)
                other.ringsFromNow("the sensor in the place of $kind")
            }

            val phone = reading(yours(SourceKind.Sensor))
            phone.minutes(30)
            phone.readiness = Readiness.Nothing
            phone.source.status.value = SourceStatus.NotStarted
            phone.source.sensor.value = SensorState.None
            runCurrent()
            phone.hub.resetMonitoring(fence = true) // SensorSettingsBridge.forget
            runCurrent()
            phone.neverRings("forgotten", 5)
            phone.readiness = Readiness.Ready
            phone.quietly("the scan") {
                scans()
                start()
            }
            phone.ringsFromNow("scanned after it was forgotten")
        }

    // endregion

    // region it must not ring

    @Test
    fun `nothing set up never rings`() =
        runTest {
            Phone(this, null).apply { start() }.neverRings("no source")
            Phone(this, yours(SourceKind.Sensor), Readiness.Nothing).apply { start() }.neverRings("no sensor paired")
            // whose glucose changed and the sign-in never came, with *No data* sooner than the first health check
            for (quick in listOf(false, true)) {
                val phone = reading(yours(SourceKind.Sensor))
                phone.noDataAfter(5)
                phone.changePerson(theirs(SourceKind.LibreLinkUp), Readiness.Nothing, quick)
                phone.neverRings("no account, quick=$quick")
            }
        }

    @Test
    fun `a forgotten sensor never rings, nor does the pairing of the next one until it is paired`() =
        runTest {
            val phone = reading(yours(SourceKind.Sensor))
            // SensorSettingsBridge.forget: the pairing goes, the source stops, then the reset (the hub's alone)
            phone.readiness = Readiness.Nothing
            phone.source.status.value = SourceStatus.NotStarted
            phone.source.sensor.value = SensorState.None
            runCurrent()
            phone.hub.resetMonitoring(fence = true)
            runCurrent()
            phone.neverRings("forgotten")
            phone.start() // the app opened, the pairing in progress
            phone.neverRings("pairing", 60)

            phone.readiness = Readiness.Ready
            phone.source.sensor.value = SensorState.Active(null)
            phone.source.status.value = SourceStatus.Connecting
            phone.start()
            phone.ringsFromNow("paired and silent")
        }

    @Test
    fun `a follow not allowed yet never rings, an allowed one counts from then`() =
        runTest {
            val phone = reading(yours(SourceKind.Sensor))
            phone.changePerson(theirs(SourceKind.Sukrara), Readiness.Nothing)
            // AppFollowerSharing.started: joined, waiting for the wearer
            phone.hub.setLink(LinkState("Ana", null, active = false))
            phone.readiness = Readiness.Ready
            phone.reset()
            phone.start()
            phone.neverRings("waiting for the wearer")

            phone.hub.setLink(ALLOWED)
            runCurrent()
            phone.ringsFromNow("allowed")
        }

    @Test
    fun `a follow that ended never rings`() =
        runTest {
            val phone = reading(theirs(SourceKind.Sukrara))
            // the wearer stopped sharing: the record stays until the person closes it, so it still reads as ready
            phone.hub.setLink(LinkState("Ana", phone.clock.now(), revoked = true, active = false))
            phone.reset(fence = true)
            runCurrent()
            phone.neverRings("ended")
        }

    @Test
    fun `a new person's sensor that has ended or warms up stays quiet`() =
        runTest {
            val phone = reading(theirs(SourceKind.LibreLinkUp))
            val sensor = phone.sources.getValue(SourceKind.Sensor).sensor
            sensor.value = SensorState.Ended
            phone.changePerson(yours(SourceKind.Sensor))
            phone.neverRings("ended")
            sensor.value = SensorState.WarmingUp(phone.clock.now() + Duration.ofMinutes(60))
            runCurrent()
            phone.neverRings("warming up", 74)
            phone.minutes(5)
            assertEquals("15 min after a warm-up that brought nothing", 1, phone.rang.size)
        }

    @Test
    fun `monitoring that doesn't run arms nothing`() =
        runTest {
            val phone = Phone(this, theirs(SourceKind.LibreLinkUp))
            phone.neverRings("the service never started", 14)
            assertNull(phone.hub.state.value.monitoringStartedAt)
        }

    /** SPEC §1 "The source's start": a new source never alerts at once because of an older source's last reading. */
    @Test
    fun `another source of the same person counts from its own start`() =
        runTest {
            val phone = reading(yours(SourceKind.Sensor))
            phone.minutes(17)
            phone.spec.value = yours(SourceKind.LibreLinkUp) // the history stays, nothing is reset
            runCurrent()
            phone.start()
            phone.ringsFromNow("the new source")
        }

    /** The same when the alerts were reset with the change and what the older source left is stored still. */
    @Test
    fun `what the older source left is no reading of the new one`() =
        runTest {
            val phone = reading(theirs(SourceKind.Nightscout))
            phone.minutes(30)
            val before = phone.rang.size
            phone.spec.value = theirs(SourceKind.LibreLinkUp)
            runCurrent()
            phone.reset()
            phone.start()
            phone.minutes(19)
            assertEquals("the first 19 min", before, phone.rang.size)
            phone.minutes(2)
            assertEquals("20 min after the change", before + 1, phone.rang.size)
        }

    /**
     * The alerts start again in a change, with a source started hours ago: its start without its readings or its sensor
     * must not ring for a moment, neither between the change's own steps nor after one that failed.
     */
    @Test
    fun `a change with a source that has run for hours never rings by itself`() =
        runTest {
            for (quick in listOf(false, true)) {
                for (silentFor in listOf(0, 50)) {
                    val what = "quick=$quick, no reading for $silentFor min"
                    val phone = reading(yours(SourceKind.Sensor))
                    phone.readsOn(what)
                    phone.minutes(silentFor)
                    phone.quietly("another person, $what") { changePerson(theirs(SourceKind.LibreLinkUp), quick = quick) }
                    phone.readsOn("their readings, $what")

                    phone.minutes(silentFor)
                    phone.quietly("another person's account, $what") {
                        runtime.reset()
                        if (!quick) runCurrent()
                        readings.deleteAll()
                        if (!quick) runCurrent()
                        reset()
                        if (!quick) runCurrent()
                        start()
                    }
                    phone.readsOn("the other account's readings, $what")
                    phone.ringsFromNow("then nothing, $what")
                }
            }
        }

    @Test
    fun `a change that fails with a source that has run for hours goes on with its alerts, without a ring`() =
        runTest {
            val phone = reading(yours(SourceKind.Sensor))
            phone.readsOn("before")
            phone.quietly("the reset") { runtime.reset() }
            phone.readsOn("after a failed change")
            // the phone asleep: no reading, only the alarms
            phone.quietly("the reset again") { runtime.reset() }
            phone.neverRings("after a failed change, asleep", 19)
            phone.ringsBy(phone.clock.now() + Duration.ofMinutes(2), "the last reading 20 min ago")
        }

    /** The alarm that looks again counts the time that passes, the wait the phone's clock: early, it is set again. */
    @Test
    fun `a change that fails while the phone's clock is set back still rings`() =
        runTest {
            val phone = reading(yours(SourceKind.Sensor))
            phone.quietly("the reset") { runtime.reset() }
            phone.minuteWithClockSetBack(Duration.ofSeconds(10))
            phone.ringsBy(phone.clock.now() + Duration.ofMinutes(20), "the clock set back")
        }

    @Test
    fun `another start in the same second is the change a reset waits for`() =
        runTest {
            val rig = AlertRig()
            val runtime = rig.runtime()
            val second = rig.clock.now()

            fun startedAt(ms: Long) = rig.wearerState(null).copy(monitoringStartedAt = second.plusMillis(ms))
            runtime.onState(startedAt(100))
            val noData = rig.alarm.at
            runtime.reset()
            assertEquals("waits for the change", second.epochSecond + 60, rig.alarm.at)
            runtime.onState(startedAt(100))
            assertEquals("the old start is no change", second.epochSecond + 60, rig.alarm.at)
            runtime.onState(startedAt(500))
            assertEquals("no data counts at once", noData, rig.alarm.at)
        }

    @Test
    fun `a change that fails with a sensor that has ended or warms up never rings`() =
        runTest {
            val phone = reading(yours(SourceKind.Sensor))
            phone.readsOn("before")
            phone.source.sensor.value = SensorState.Ended
            runCurrent()
            phone.neverRings("ended")
            phone.quietly("the reset") { runtime.reset() }
            phone.neverRings("ended, after a failed change")

            phone.source.sensor.value = SensorState.WarmingUp(phone.clock.now() + Duration.ofMinutes(60))
            runCurrent()
            phone.quietly("the reset again") { runtime.reset() }
            phone.neverRings("warming up, after a failed change", 74)
            phone.minutes(5)
            assertEquals("15 min after a warm-up that brought nothing", 1, phone.rang.size)
        }

    @Test
    fun `starts and health checks never move the count`() =
        runTest {
            val phone = Phone(this, theirs(SourceKind.LibreLinkUp))
            phone.start()
            val started = phone.clock.now()
            repeat(19) {
                phone.minutes(1)
                phone.start(StartReason.Resume)
            }
            assertEquals(emptyList<Instant>(), phone.rang)
            phone.ringsBy(started + Duration.ofMinutes(21), "a source that never brought anything")
        }

    // endregion

    private companion object {
        val ALLOWED = LinkState("Ana", null, active = true)
    }
}

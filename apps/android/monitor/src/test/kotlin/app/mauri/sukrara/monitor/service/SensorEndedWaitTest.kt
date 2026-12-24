// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.service

import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SensorEndConfig
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Undated
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.core.model.at
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.TestDispatchers
import app.mauri.sukrara.monitor.alerts.AlertRig
import app.mauri.sukrara.monitor.alerts.AlertRuntime
import app.mauri.sukrara.monitor.alerts.UndatedFeed
import app.mauri.sukrara.monitor.hub.GlucoseHubImpl
import app.mauri.sukrara.monitor.hub.MonitorRecord
import app.mauri.sukrara.monitor.sensorend.ReminderText
import app.mauri.sukrara.monitor.sensorend.SensorEndMemory
import app.mauri.sukrara.monitor.sensorend.SensorEndNotifier
import app.mauri.sukrara.monitor.sensorend.SensorEndPresenter
import app.mauri.sukrara.monitor.sensorend.SensorEndSettings
import app.mauri.sukrara.monitor.sensorend.SensorNotice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant

/**
 * *Sensor ended* past an end somebody typed in, while the Dexcom app still shows the last number (contracts/alerts SPEC §10, docs/56):
 * when it rings at the latest, however the word of that number stops. The wearer's phone with the real hub, rules and notice, and a
 * follower's rules; minutes from the end, where the last reading is too.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SensorEndedWaitTest {
    private class Source : ReadingSource {
        override val readings = MutableSharedFlow<List<Reading>>()
        override val sensor = MutableStateFlow<SensorState>(SensorState.Active(null))
        override val status = MutableStateFlow<SourceStatus>(SourceStatus.Connecting)
        override val undated = MutableStateFlow<Undated?>(null)

        override fun onBluetoothOn() = Unit

        override fun onBluetoothOff() = Unit
    }

    private class Wearer(
        private val test: TestScope,
        private val steady: Boolean = true,
    ) {
        private val rig = AlertRig(FakeClock(Instant.parse("2026-01-15T00:00:00Z").minusSeconds(3600)))
        private val clock = rig.clock
        val end: Instant = clock.now().plusSeconds(3600)
        private val dispatchers = TestDispatchers(StandardTestDispatcher(test.testScheduler))
        private var scope =
            CoroutineScope(test.backgroundScope.coroutineContext + dispatchers.dispatcher + Job(test.backgroundScope.coroutineContext[Job]))
        private var source = Source()
        private val stored = InMemoryReadingsRepository()
        private val record = InMemoryStateStore(MonitorRecord())
        private val saved = InMemoryStateStore(SensorEndMemory())
        private var runtime = rig.runtime()
        private var readAt = end
        private var hub = newHub()

        private fun newHub() =
            GlucoseHubImpl(
                scope,
                dispatchers,
                clock,
                stored,
                record,
                MutableStateFlow<SourceSpec?>(SourceSpec(Person.Yours, SourceKind.DexcomApp)),
            )

        private var alarm: Long? = null
        private var notifier = notifier()

        /** The phone is off: no alarm either. */
        var asleep = false

        /** The app runs and hears its source (else only its alarms wake it, from what was saved). */
        private var runs = true

        /** The minutes *Sensor ended* came at, and those at which the screens say it. */
        val rang = mutableListOf<Int>()
        val said = mutableListOf<Int>()

        /** The arrow over the number is flat, else slanted. */
        var flat = steady
        private var minute = -60

        private val settings = SensorEndSettings(SensorEndConfig(), countdownHours = 8, chip = true)

        private fun notifier() = SensorEndNotifier(saved, presenter, { event, _ -> alarm = event }, clock) { settings }

        private val presenter
            get() =
                object : SensorEndPresenter {
                    override fun remind(end: Long, now: Long, text: ReminderText) = Unit

                    override fun countdown(end: Long, hours: Int, now: Long, promote: Boolean) = Unit

                    override fun pastEnd(end: Long, now: Long, promote: Boolean) = Unit

                    override fun warmup(start: Long, warmupEnd: Long, now: Long, waiting: Boolean) = Unit

                    override fun ready() = Unit

                    override fun ended() {
                        rang += minute
                    }

                    override fun cancel(notice: SensorNotice) = Unit
                }

        init {
            starts()
        }

        private fun starts() {
            hub.start()
            test.runCurrent()
            source.sensor.value = SensorState.Active(end)
            scope.launch { hub.attach(source) }
            test.runCurrent()
        }

        suspend fun settings(s: AlertSettings) = rig.store.setSettings(s)

        /** The app's process ends; its alarms start it again. */
        fun killed() {
            runs = false
            scope.cancel()
            runtime = rig.runtime()
            notifier = notifier()
        }

        /**
         * Android brings the process back and its source reads again: until the app is heard it knows only what was saved. [atOnce]: the
         * app's notification is handed over before the rules have heard of the source.
         */
        suspend fun back(atOnce: Boolean = false) {
            scope =
                CoroutineScope(
                    test.backgroundScope.coroutineContext + dispatchers.dispatcher + Job(test.backgroundScope.coroutineContext[Job]),
                )
            val source0 = source.undated.value ?: Undated(readingAt = readAt)
            source = Source()
            source.undated.value = if (atOnce) stillShown() else source0.copy(heard = false)
            hub = newHub()
            starts()
            runs = true
            if (atOnce) {
                UndatedFeed.of(hub.state.value)?.let { runtime.onUndated(it) }
                shows()
            }
            hears()
        }

        /** The app posts the last number again. */
        private fun stillShown(): Undated {
            val until = clock.now().plusSeconds(WearerSource.SAME_FOR_S)
            return Undated(readAt, sameUntil = until.takeIf { flat }, stillUntil = until, heard = true)
        }

        /** To minute [to]: [reads] = a new number then, [posts] = the app still posts the last one. */
        suspend fun until(
            to: Int,
            mgdl: Int = 112,
            reads: (Int) -> Boolean = { it <= 0 && it % 5 == 0 },
            posts: (Int) -> Boolean = { true },
        ) {
            while (minute < to) {
                minute++
                clock.advance(Duration.ofMinutes(1))
                test.advanceTimeBy(60_000)
                if (runs) {
                    if (reads(minute)) {
                        readAt = clock.now()
                        source.undated.value = Undated(readingAt = readAt, heard = true)
                        source.readings.emit(listOf(Reading(readAt, mgdl + (minute and 1), 0.0, SourceId.DexcomApp)))
                        test.runCurrent()
                    } else if (posts(minute) && Duration.between(readAt, clock.now()) >= Duration.ofMinutes(6)) {
                        source.undated.value = stillShown()
                    }
                    test.runCurrent()
                    hears()
                }
                if (asleep) continue
                if (rig.alarm.at.let { it != null && it <= clock.now().epochSecond }) runtime.tick()
                if (alarm.let { it != null && it <= clock.now().epochSecond }) notifier.check()
                if (runs) hears()
            }
        }

        /** The app says why it shows no number, or that the sensor ended. */
        suspend fun says(sensor: SensorState = SensorState.Active(end)) {
            source.undated.value = Undated(readingAt = readAt, heard = true)
            source.sensor.value = sensor
            test.runCurrent()
            hears()
        }

        private suspend fun hears() {
            runtime.onState(hub.state.value)
            shows()
        }

        /** What the rules said reaches the screens and the notice. */
        private suspend fun shows() {
            hub.setAlerts(rig.published)
            test.runCurrent()
            val s = hub.state.value
            notifier.update(true, s.sensor, s.latest?.t?.epochSecond, settings, s.alerts.shownUntil?.epochSecond)
            if (s.sensor == SensorState.Ended && minute !in said) said += minute
        }
    }

    @Test
    fun `a new number every 20 min never rings`() =
        runTest {
            val phone = Wearer(this)
            phone.until(300, reads = { if (it <= 0) it % 5 == 0 else it % 20 == 0 })
            assertEquals(emptyList<Int>(), phone.rang)
            assertEquals("nor does a screen say it", emptyList<Int>(), phone.said)
        }

    @Test
    fun `a frozen number that never stops rings once, 46 min after the last reading, and every screen with it`() =
        runTest {
            val phone = Wearer(this)
            phone.until(300)
            assertEquals(listOf(46), phone.rang)
            assertEquals((46..300).toList(), phone.said)
        }

    @Test
    fun `the posts stop - 12 min after the last one`() =
        runTest {
            val phone = Wearer(this)
            phone.until(120, posts = { it <= 20 })
            assertEquals(listOf(32), phone.rang)
        }

    @Test
    fun `the process ends in between, and the phone sleeps - its alarm rings from what was saved`() =
        runTest {
            val phone = Wearer(this)
            phone.until(20)
            phone.killed()
            phone.until(120)
            assertEquals(listOf(32), phone.rang)
        }

    /** The review: the word came back after the ring, took *Sensor ended* off every screen, and the real end then made no sound. */
    @Test
    fun `once it is told, the number that shows again takes it off no screen, and only a new reading does`() =
        runTest {
            val phone = Wearer(this)
            phone.until(20)
            phone.says()
            assertEquals(listOf(20), phone.rang)
            phone.until(24, posts = { false })
            phone.until(60)
            assertEquals("no second ring for this reading", listOf(20), phone.rang)
            assertEquals("said all along", (20..60).toList(), phone.said)
            phone.until(70, reads = { it == 65 })
            assertEquals("a new number ends it", (20..64).toList(), phone.said)
            phone.until(180)
            assertEquals("and has its own stop", listOf(20, 65 + 46), phone.rang)
        }

    @Test
    fun `a slanted arrow that turns flat after it was told changes nothing`() =
        runTest {
            val phone = Wearer(this, steady = false)
            phone.until(17)
            assertEquals(listOf(16), phone.rang)
            phone.flat = true
            phone.until(60)
            assertEquals(listOf(16), phone.rang)
            assertEquals((16..60).toList(), phone.said)
        }

    /** Android ended the app and brings it back: heard with the same number still up, its start gives the readings no more time. */
    @Test
    fun `a restart with the number still up keeps the limit`() =
        runTest {
            for (at in listOf(25, 40, 45)) {
                val phone = Wearer(this)
                phone.until(at - 5)
                phone.killed()
                phone.until(at)
                phone.back()
                phone.until(120)
                assertEquals("back at $at", listOf(46), phone.rang)
            }
            // the word was over when it came back, and nothing had told so
            val late = Wearer(this)
            late.until(44)
            late.killed()
            late.until(45)
            late.asleep = true
            late.until(50)
            late.asleep = false
            late.back()
            late.until(120)
            assertEquals("heard at 51", listOf(51), late.rang)
        }

    /** The word of before the restart was over at 32: it never passes for what the app shows now, whoever is heard first. */
    @Test
    fun `a restart whose first word comes before the rules know the source keeps the limit`() =
        runTest {
            val phone = Wearer(this)
            phone.until(20)
            phone.killed()
            phone.asleep = true
            phone.until(40)
            phone.asleep = false
            phone.back(atOnce = true)
            phone.until(120)
            assertEquals(listOf(46), phone.rang)
        }

    /** `---` at 20 and told, the app ends at 22 and is back at 24 with the same number up: every screen says it from its first word on. */
    @Test
    fun `a restart keeps that it was told`() =
        runTest {
            val phone = Wearer(this)
            phone.until(20)
            phone.says()
            phone.until(22, posts = { false })
            phone.killed()
            phone.until(24)
            phone.back()
            phone.until(60)
            assertEquals(listOf(20), phone.rang)
            assertEquals((20..22) + (25..60), phone.said)
        }

    /** Nobody has heard the app since the start: its readings may be on their way back. */
    @Test
    fun `a restart without a word keeps its 15 minutes`() =
        runTest {
            val phone = Wearer(this)
            phone.until(5)
            phone.killed()
            phone.asleep = true
            phone.until(20)
            phone.asleep = false
            phone.back()
            phone.until(90, posts = { false })
            assertEquals(listOf(36), phone.rang)
        }

    @Test
    fun `the app shows no number any more, or says that the sensor ended - at once`() =
        runTest {
            for (sensor in listOf(SensorState.Active(null), SensorState.Ended)) {
                val phone = Wearer(this)
                phone.until(30)
                if (sensor == SensorState.Ended) phone.says(sensor) else phone.says()
                assertEquals("$sensor", listOf(30), phone.rang)
                phone.until(90, posts = { false })
                assertEquals("$sensor", listOf(30), phone.rang)
            }
        }

    @Test
    fun `it says so early - 15 min after the last reading, as ever`() =
        runTest {
            val phone = Wearer(this)
            phone.until(10)
            phone.says()
            phone.until(90, posts = { false })
            assertEquals(listOf(16), phone.rang)
        }

    @Test
    fun `a number that can't be steady doesn't wait, a low does`() =
        runTest {
            val slanted = Wearer(this, steady = false)
            slanted.until(120)
            assertEquals(listOf(16), slanted.rang)
            val low = Wearer(this, steady = false)
            low.until(120, mgdl = 50)
            assertEquals(listOf(46), low.rang)
        }

    @Test
    fun `with the wait off only the minute for the next number`() =
        runTest {
            val phone = Wearer(this)
            phone.settings(AlertSettings(waitForSameNumber = false))
            phone.until(120)
            assertEquals(listOf(16), phone.rang)
        }

    /**
     * The rules of a follower's phone: [says] = the minutes its wearer's status says that the number still shows. Its process ends at
     * [killedAt] and starts again with its next alarm, which brings the hub back too.
     */
    private suspend fun follower(
        says: (Int) -> Boolean,
        settings: AlertSettings = AlertSettings(),
        killedAt: Int? = null,
        ends: Int? = null,
        noneAt: Int? = null,
        words: MutableList<Int> = mutableListOf(),
    ): List<Int> {
        val rig = AlertRig(FakeClock(Instant.parse("2026-01-15T00:00:00Z")))
        rig.store.setSettings(settings)
        val end = rig.clock.now()
        val reading = rig.reading(112, end)
        var runtime: AlertRuntime = rig.runtime()
        var said = WearerSource("dexcomApp", "live", at = end)
        var runs = true
        var started: Instant? = null
        val rang = mutableListOf<Int>()
        for (m in 0..180) {
            val now = end.plusSeconds(m * 60L)
            rig.clock.instant = now
            if (m == killedAt) runs = false
            val before = rig.presenter.endedLog.size
            val due = rig.alarm.at.let { it != null && it <= now.epochSecond }
            if (due && !runs) {
                runtime = rig.runtime()
                runtime.tick()
                runs = true
                started = now
            }
            if (says(m)) said = WearerSource("dexcomApp", WearerSource.SAME_NUMBER, at = now)
            if (m == noneAt) said = WearerSource("dexcomApp", "noNewReadings", at = now)
            if (ends != null && m >= ends) said = WearerSource("dexcomApp", "ended", at = now)
            if (runs) {
                val link = LinkState("Ana", now, active = true, source = said)
                val state = rig.followerState(reading).copy(monitoringStartedAt = end.minusSeconds(86_400), link = link)
                val shown = rig.published.shownUntil?.epochSecond
                val hub = SensorState.Active(end).at(end.epochSecond, now.epochSecond, started?.epochSecond, shown)
                val sensor = if (said.st == "ended") SensorState.Ended else hub
                if (sensor == SensorState.Ended) words += m
                runtime.onState(state.copy(sensor = sensor))
                if (due) runtime.tick()
            }
            rig.presenter.endedLog
                .drop(before)
                .forEach { if (it.startsWith("ring")) rang += m }
        }
        return rang
    }

    @Test
    fun `a follower's phone has the same limits`() =
        runTest {
            val every5 = { m: Int -> m >= 6 && m % 5 == 1 }
            assertEquals("frozen for ever", listOf(46), follower(every5))
            assertEquals("its last word at 21", listOf(33), follower({ every5(it) && it <= 21 }))
            // its alarm at the end of the word brings it back, and the readings get their 15 min, as after any start (#343)
            val word = { m: Int -> every5(m) && m <= 21 }
            assertEquals("its process ended at 22", listOf(33 + 16), follower(word, killedAt = 22))
            assertEquals("also while its phone goes on saying it", listOf(33 + 16), follower(every5, killedAt = 22))
            val screens = mutableListOf<Int>()
            val again = { m: Int -> every5(m) && m !in 19..25 }
            assertEquals("told at 20, the word at 26 changes nothing", listOf(20), follower(again, noneAt = 20, words = screens))
            // (the hub here has the rules' answer a minute later)
            assertEquals((21..180).toList(), screens)
            assertEquals("as without any word", listOf(16 + 16), follower({ false }, killedAt = 5))
            assertEquals("the phone says ended at 30", listOf(30), follower({ every5(it) && it < 30 }, ends = 30))
            assertEquals("no word of a repeat", listOf(16), follower({ false }))
            assertEquals("the wait off here", listOf(16), follower(every5, AlertSettings(waitForSameNumber = false)))
        }
}

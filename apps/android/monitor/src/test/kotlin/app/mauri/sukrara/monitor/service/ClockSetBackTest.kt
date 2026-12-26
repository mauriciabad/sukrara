// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.service

import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSource
import app.mauri.sukrara.alerts.Doses
import app.mauri.sukrara.core.data.readings.ClockedReadings
import app.mauri.sukrara.core.data.readings.EarlierClock
import app.mauri.sukrara.core.data.readings.EarlierReadings
import app.mauri.sukrara.core.data.readings.TrendReadings
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.HeardClock
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.TrendSetting
import app.mauri.sukrara.core.model.TrendUse
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.TestDispatchers
import app.mauri.sukrara.monitor.alerts.AlertRig
import app.mauri.sukrara.monitor.alerts.treatmentsOf
import app.mauri.sukrara.monitor.hub.GlucoseHubImpl
import app.mauri.sukrara.monitor.hub.MonitorRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * #355: after the phone's clock is set back, a new reading reaches the alert rules and the card at once, and nothing rings
 * twice or late for it. The real hub, readings and alert runtime, on a clock moved by hand beside the time that passes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ClockSetBackTest {
    private class Source : ReadingSource {
        override val readings = MutableSharedFlow<List<Reading>>()
        override val sensor = MutableStateFlow<SensorState>(SensorState.Active(null))
        override val status = MutableStateFlow<SourceStatus>(SourceStatus.Connecting)

        override fun onBluetoothOn() = Unit

        override fun onBluetoothOff() = Unit
    }

    /** A phone reading [spec], whose own readings are [own]. */
    private class Phone(
        private val test: TestScope,
        spec: SourceSpec = SourceSpec.YourSensor,
        private val own: SourceId = SourceId.Libre3,
        /** The readings of [own] come with a time of their own, which the app takes for right (#396). */
        heard: Boolean = false,
    ) {
        val clock = FakeClock(Instant.parse("2026-01-15T09:00:00Z"))
        private var up = 5_000L

        /** What the app takes for the time. */
        val time: Clock = if (heard) HeardClock(clock) { up * 1000 } else clock
        private val rig = AlertRig(clock, time = time).apply { elapsed = up }
        private val dispatchers = TestDispatchers(StandardTestDispatcher(test.testScheduler))
        private val scope = CoroutineScope(test.backgroundScope.coroutineContext + dispatchers.dispatcher)
        private val source = Source()
        val stored = InMemoryReadingsRepository()
        val runtime = rig.runtime()
        val hub: GlucoseHubImpl

        private var log = Doses()

        /** Minutes that really went by. */
        var minute = 0
            private set

        /** The minutes a low rang at, with sound. */
        val lows = mutableListOf<Int>()

        /** The minutes a high rang at, with sound. */
        val highs = mutableListOf<Int>()

        /** The minutes *No data* rang at. */
        val noData = mutableListOf<Int>()

        init {
            val earlier = EarlierClock(InMemoryStateStore(EarlierReadings()), time, { up * 1000 })
            stored.earlier = earlier::leavesOut
            val readings = TrendReadings(ClockedReadings(stored, earlier, time), flowOf(TrendUse(TrendSetting.DEFAULT)))
            hub =
                GlucoseHubImpl(
                    scope,
                    dispatchers,
                    time,
                    readings,
                    InMemoryStateStore(MonitorRecord()),
                    MutableStateFlow<SourceSpec?>(spec),
                )
            hub.start()
            test.runCurrent()
            runtime.observe(scope, hub.state, flowOf(null), emptyFlow())
            scope.launch { hub.attach(source) }
            test.runCurrent()
        }

        /** What [block] made ring, at this minute. */
        private suspend fun noting(block: suspend () -> Unit) {
            val from = rig.presenter.posts.size
            block()
            test.runCurrent()
            for (p in rig.presenter.posts.drop(from)) {
                if (p.silent) continue
                if (p.kind == AlertKind.LOW || p.kind == AlertKind.VERY_LOW) lows += minute
                if (p.kind == AlertKind.HIGH) highs += minute
                if (p.kind == AlertKind.NO_DATA) noData += minute
            }
        }

        /** Following somebody, this phone's own rules ring, not only the wearer's alerts. */
        suspend fun ringsByItself() = rig.store.setSettings(AlertSettings(source = AlertSource.OWN))

        /** A minute goes by, then a reading of [mgdl] comes (null: none) and the alert alarm is looked at. */
        suspend fun minute(mgdl: Int?) =
            noting {
                minute++
                clock.advance(Duration.ofMinutes(1))
                up += 60
                rig.elapsed = up
                if (mgdl != null) {
                    source.readings.emit(listOf(Reading(clock.now(), mgdl, null, own)))
                    test.runCurrent()
                }
                runtime.tick()
            }

        /** Carbs and rapid insulin are logged now. */
        suspend fun logs(
            carbs: Boolean = false,
            insulin: Boolean = false,
        ) = noting {
            val now = listOf(clock.now().epochSecond)
            log = Doses(if (carbs) log.carbs + now else log.carbs, if (insulin) log.rapid + now else log.rapid)
            rig.treatments.value = treatmentsOf(log)
        }

        /** [r] comes now, whenever it was taken. */
        suspend fun brings(r: Reading) = noting { source.readings.emit(listOf(r)) }

        suspend fun minutes(
            n: Int,
            mgdl: Int?,
        ) = repeat(n) { minute(mgdl) }

        /** The person (or the network) sets the clock [by]; [told]: Android says so (`ACTION_TIME_CHANGED`). */
        suspend fun setClock(
            by: Duration,
            told: Boolean = true,
        ) = noting {
            clock.advance(by)
            if (told) {
                runtime.tick()
                hub.onClockChanged()
            }
        }

        /**
         * A minute goes by, and the wearer's phone, whose clock is [ahead] of the right one, sends a reading of now over the relays or
         * Bluetooth, as the follower engine takes it in: refused when dated over 5 minutes after now.
         */
        suspend fun hears(
            mgdl: Int,
            ahead: Duration = Duration.ZERO,
        ) = noting {
            minute++
            clock.advance(Duration.ofMinutes(1))
            up += 60
            rig.elapsed = up
            val at = clock.now() + ahead
            val before = time.takenBack
            time.heard(at, live = true)
            if (time.takenBack != before) hub.onClockChanged()
            if (at <= time.now() + Duration.ofMinutes(5)) source.readings.emit(listOf(Reading(at, mgdl, null, own)))
            test.runCurrent()
            runtime.tick()
        }

        /** The person moves to another time zone. */
        suspend fun travel(zone: String) =
            noting {
                clock.zone = ZoneId.of(zone)
                runtime.tick()
                hub.onClockChanged()
            }

        val shown: Int? get() =
            hub.state.value.latest
                ?.mgdl

        /** The value the low alert up shows now, null without one. */
        val alertSays: Int?
            get() =
                rig.presenter.posts
                    .lastOrNull { it.kind.group == AlertGroup.LEVEL }
                    ?.mgdl
                    ?.takeIf { AlertGroup.LEVEL in rig.presenter.slots }
    }

    private val hour: Duration = Duration.ofHours(1)

    /** The study's table: 110 at 10:00, the clock back an hour, 62 at 9:06. */
    @Test
    fun `a low six minutes after the clock is set back an hour rings at once`() =
        runTest {
            for (told in listOf(true, false)) {
                val phone = Phone(this)
                phone.minutes(59, null)
                phone.minute(110) // 10:00
                phone.minute(null)
                phone.setClock(hour.negated(), told) // 10:01 → 9:01
                phone.minutes(4, null)
                phone.minute(62) // 9:06
                assertEquals("told=$told", listOf(66), phone.lows)
                assertEquals("told=$told: the card", 62, phone.shown)
                assertEquals(
                    listOf(62),
                    phone.hub.state.value.recent
                        .map { it.mgdl },
                )
            }
        }

    /** A reading a minute, with a low in the hour that comes again: it is over, and never rings again. */
    @Test
    fun `the hour that comes again shows and rings by its new readings alone`() =
        runTest {
            val phone = Phone(this)
            phone.minutes(5, 110)
            phone.minutes(5, 60) // 9:06 to 9:10
            val before = phone.lows.toList()
            assertEquals(6, before.first())
            phone.minutes(50, 110)
            assertEquals(before, phone.lows)
            phone.setClock(hour.negated())
            for (m in 1..130) {
                val v = if (m in 20..22) 62 else 111
                phone.minute(v)
                assertEquals("$m min after", v, phone.shown)
            }
            assertEquals("the new low, once", before + 80, phone.lows)
            assertTrue("no data never rang", phone.noData.isEmpty())
            assertTrue(
                "never two readings of one minute",
                phone.hub.state.value.recent
                    .zipWithNext()
                    .all { (a, b) -> a.t < b.t },
            )
        }

    @Test
    fun `a low that goes on rings at its repeats, and says the new values`() =
        runTest {
            val phone = Phone(this)
            phone.minutes(30, 110)
            phone.minutes(3, 65)
            assertEquals(listOf(31), phone.lows)
            phone.setClock(hour.negated())
            assertEquals("the change itself rings nothing", listOf(31), phone.lows)
            phone.minutes(10, 58)
            assertEquals("every 5 minutes, on real time", listOf(31, 36, 41), phone.lows)
            assertEquals(58, phone.alertSays)
        }

    /** #359: the insulin of minute 5 quiets the highs for its hour, on real time. */
    @Test
    fun `insulin from before the change quiets the highs for the rest of its hour`() =
        runTest {
            for (told in listOf(true, false)) {
                val phone = Phone(this)
                phone.minutes(5, 110)
                phone.logs(insulin = true)
                phone.minutes(10, 200)
                phone.setClock(hour.negated(), told)
                phone.minutes(49, 200)
                assertEquals("told=$told", emptyList<Int>(), phone.highs)
                phone.minute(200)
                assertEquals("told=$told", listOf(65), phone.highs)
            }
        }

    /** #359: the carbs of minute 5 quiet no low an hour later, when their time comes again. */
    @Test
    fun `carbs from before the change quiet no low when their time comes again`() =
        runTest {
            for (told in listOf(true, false)) {
                val phone = Phone(this)
                phone.minutes(5, 80)
                phone.logs(carbs = true)
                phone.minutes(5, 80)
                phone.setClock(hour.negated(), told)
                phone.minutes(56, 80)
                phone.minute(65)
                assertEquals("told=$told", listOf(67), phone.lows)
            }
        }

    /** #359: the network's time an hour ahead for 5 minutes: nothing says that the insulin of minute 5 is an hour old. */
    @Test
    fun `insulin just taken goes on counting while the clock is ahead and once it is right`() =
        runTest {
            for (told in listOf(true, false)) {
                val phone = Phone(this)
                phone.minutes(5, 110)
                phone.logs(insulin = true)
                phone.minutes(5, 200)
                phone.setClock(hour, told)
                phone.minutes(5, 200)
                phone.setClock(hour.negated(), told)
                phone.minutes(49, 200)
                assertEquals("told=$told", emptyList<Int>(), phone.highs)
                phone.minute(200)
                assertEquals("told=$told", listOf(65), phone.highs)
            }
        }

    /** #359: the alerts start afresh with another source; the log is the same, and the carbs of minute 5 are an hour old. */
    @Test
    fun `another source after the change, the carbs from before pass for no new ones`() =
        runTest {
            val phone = Phone(this)
            phone.minutes(5, 80)
            phone.logs(carbs = true)
            phone.minutes(50, 80)
            phone.setClock(hour.negated())
            phone.minutes(8, 80)
            phone.runtime.reset()
            phone.minutes(3, 80)
            phone.minute(65)
            assertEquals(listOf(67), phone.lows)
        }

    @Test
    fun `a Mute keeps its length`() =
        runTest {
            val phone = Phone(this)
            phone.minutes(30, 110)
            phone.minute(65)
            phone.runtime.mute("low", 30)
            phone.minutes(10, 65)
            phone.setClock(hour.negated())
            phone.minutes(19, 65)
            assertEquals(listOf(31), phone.lows)
            phone.minutes(2, 65)
            assertEquals("30 min after it was muted", listOf(31, 61), phone.lows)
        }

    @Test
    fun `the sensor silent since before the change, No data rings on time`() =
        runTest {
            val phone = Phone(this)
            phone.minutes(60, 110)
            phone.setClock(hour.negated())
            phone.minutes(21, null)
            assertEquals(listOf(80), phone.noData)
        }

    /** Set back by mistake for 10 minutes, then right again. */
    @Test
    fun `put forward again, a new reading counts at once too`() =
        runTest {
            val phone = Phone(this)
            phone.minutes(60, 110)
            phone.setClock(hour.negated())
            phone.minutes(10, 112)
            phone.setClock(hour)
            phone.minute(62)
            assertEquals(62, phone.shown)
            assertEquals(listOf(71), phone.lows)
        }

    private val miniMed = SourceSpec(Person.Yours, SourceKind.MiniMed)

    /**
     * MiniMed Mobile's notification every 5 minutes, and CareLink's 62 in its gap at 9:40, come at 9:46 when it was over: in
     * the hour that comes again it is never the newest, so it neither rings nor holds the new readings back.
     */
    @Test
    fun `CareLink's low of an hour ago never rings beside the notification`() =
        runTest {
            for (told in listOf(true, false)) {
                val phone = Phone(this, miniMed, SourceId.MiniMed)
                val start = phone.clock.now()
                for (m in 1..60) {
                    phone.minute(if (m % 5 == 0 && m != 40) 110 else null)
                    if (m == 46) phone.brings(Reading(start + Duration.ofMinutes(40), 62, null, SourceId.CareLink))
                }
                assertEquals("CareLink's is stored", 1, phone.stored.all.count { it.mgdl == 62 })
                phone.setClock(hour.negated(), told)
                for (m in 1..100) {
                    phone.minute(if (m % 5 == 0) 120 else null)
                    if (m >= 5) assertEquals("told=$told, $m min after", 120, phone.shown)
                }
                assertEquals("told=$told", emptyList<Int>(), phone.lows)
                assertEquals("told=$told", emptyList<Int>(), phone.noData)
                phone.minutes(4, null)
                phone.minute(62)
                assertEquals("told=$told: a new low rings", listOf(165), phone.lows)
            }
        }

    @Test
    fun `MiniMed's low rings at the time and with the value of one an hour ago`() =
        runTest {
            val phone = Phone(this, miniMed, SourceId.MiniMed)
            for (m in 1..60) {
                phone.minute(
                    if (m % 5 != 0) {
                        null
                    } else if (m in 5..10) {
                        62
                    } else {
                        110
                    },
                )
            }
            assertEquals(listOf(5, 10), phone.lows)
            phone.setClock(hour.negated())
            for (m in 1..20) {
                phone.minute(if (m % 5 == 0) 62 else null)
                if (m >= 5) assertEquals("$m min after", 62, phone.shown)
            }
            assertEquals(listOf(5, 10, 65, 70, 75, 80), phone.lows)
            assertEquals(emptyList<Int>(), phone.noData)
        }

    /**
     * The wearer's phone 12 minutes ahead of this one, which is right, and then put right (#396). A relay says the time: nothing moves,
     * those readings are refused, as ever. Over Bluetooth nobody does, so they are taken in with their times: once the wearer's phone is
     * right they go, the new ones count and nothing is doubled.
     */
    @Test
    fun `a low rings in its minute after the wearer's phone was ahead and is right again`() =
        runTest {
            for (relay in listOf(true, false)) {
                for (rights in 0..2) {
                    val phone = Phone(this, SourceSpec.of(Person.Theirs, SourceKind.Sukrara)!!, SourceId.Relay, heard = true)
                    phone.ringsByItself()
                    repeat(3) { phone.hears(120) }
                    if (relay) phone.time.served(phone.clock.now())
                    repeat(10) { phone.hears(118, Duration.ofMinutes(12)) }
                    assertEquals("relay=$relay: the time", relay, phone.time.now() == phone.clock.now())
                    repeat(rights) { phone.hears(120) }
                    val from = phone.minute
                    phone.hears(62)
                    val at = from + 1
                    val what = "relay=$relay, $rights right ones before"
                    assertEquals(what, 62, phone.shown)
                    assertEquals(what, listOf(at), phone.lows)
                    val recent = phone.hub.state.value.recent
                    assertEquals("$what: none of later", true, recent.all { it.t <= phone.clock.now() })
                    // the hour goes on: one low, and nothing of the hour before comes back
                    repeat(30) { phone.hears(110) }
                    assertEquals(what, 110, phone.shown)
                    assertEquals(what, listOf(at), phone.lows)
                    assertEquals(what, emptyList<Int>(), phone.noData)
                    assertEquals(
                        what,
                        false,
                        phone.hub.state.value.recent
                            .any { it.mgdl == 118 },
                    )
                }
            }
        }

    @Test
    fun `travelling and daylight saving change nothing`() =
        runTest {
            val phone = Phone(this)
            phone.clock.zone = ZoneId.of("Europe/Madrid")
            phone.minutes(60, 110)
            val before = phone.hub.state.value.recent
            phone.travel("America/New_York")
            phone.travel("Asia/Tokyo")
            assertEquals(before, phone.hub.state.value.recent)
            phone.minute(62)
            assertEquals(listOf(61), phone.lows)
            assertEquals(61, phone.hub.state.value.recent.size)
        }
}

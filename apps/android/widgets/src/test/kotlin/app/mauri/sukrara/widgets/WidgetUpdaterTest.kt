// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.widgets

import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentQuiet
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.Freshness
import app.mauri.sukrara.graph.GraphConfig
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalCoroutinesApi::class)
class WidgetUpdaterTest {
    private val t0 = Instant.parse("2026-10-27T08:00:00Z")
    private val clock = FakeClock(t0)
    private val glucose = MutableStateFlow(state(reading(t0, 112)))
    private val treatments = MutableStateFlow(emptyList<Treatment>())
    private val config = MutableStateFlow(GraphConfig())
    private val placements = MutableStateFlow(WidgetPlacements())
    private val pump = MutableStateFlow(PumpState.None)
    private val ticks = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val screen = MutableStateFlow(true)
    private var dark = false
    private var car = false
    private var redraws = 0
    private var nextRedraw: Instant? = null

    private fun reading(
        at: Instant,
        mgdl: Int,
    ) = Reading(at, mgdl, 0.2, SourceId("test"))

    private fun state(latest: Reading) =
        GlucoseState.Initial.copy(
            spec = SourceSpec.YourSensor,
            latest = latest,
            recent = listOf(latest),
            source = SourceStatus.Live(latest.t),
        )

    private fun TestScope.updater() =
        WidgetUpdater(
            backgroundScope,
            clock,
            glucose,
            treatments,
            config,
            placements,
            flowOf(emptyList()),
            ticks,
            screen,
            { dark },
            { redraws++ },
            { nextRedraw = it },
            pump = pump,
            car = { car },
        ).also {
            it.start()
            runCurrent()
        }

    @Test
    fun `draws once at start and again only for a new reading`() =
        runTest {
            val u = updater()
            assertEquals(1, redraws)
            glucose.value = glucose.value.copy(source = SourceStatus.Live(t0.plusSeconds(5)))
            runCurrent()
            assertEquals("a change the picture doesn't show draws nothing", 1, redraws)
            clock.advance(Duration.ofMinutes(1))
            glucose.value = state(reading(clock.now(), 118))
            runCurrent()
            assertEquals(2, redraws)
            assertEquals(
                118,
                u.frame.value
                    ?.glucose
                    ?.latest
                    ?.mgdl,
            )
        }

    @Test
    fun `a freshness tick redraws only when the step changed`() =
        runTest {
            updater()
            clock.advance(Duration.ofSeconds(30))
            ticks.emit(Unit)
            runCurrent()
            assertEquals("same step (fresh)", 1, redraws)
            clock.advance(Duration.ofMinutes(5))
            ticks.emit(Unit)
            runCurrent()
            assertEquals("struck through at 5 min", 2, redraws)
            clock.advance(Duration.ofMinutes(15))
            ticks.emit(Unit)
            runCurrent()
            assertEquals("hidden at 20 min", 3, redraws)
        }

    /** #98: every picture asks for its own next freshness step, so a widget never stays "fresh" with the app gone. */
    @Test
    fun `each picture schedules its own next step`() =
        runTest {
            updater()
            assertEquals(Instant.ofEpochSecond(Freshness.nextChangeAt(t0.epochSecond, t0.epochSecond)!!), nextRedraw)
            clock.advance(Duration.ofMinutes(1))
            glucose.value = state(reading(clock.now(), 118))
            runCurrent()
            assertEquals(Instant.ofEpochSecond(Freshness.nextChangeAt(clock.now().epochSecond, clock.now().epochSecond)!!), nextRedraw)
        }

    /** A pump's status heard at [t] (a 5-minute source, 1 min late: old from 7 min, lost from 1 h). */
    private fun pumpAt(t: Instant) =
        PumpState(
            source =
                PumpSourceInfo(
                    "test",
                    null,
                    PumpAlgorithm.Pump,
                    PumpCaps(false, false, sendsIob = true, sendsMinus = false, sendsMax = false, liveBolus = false),
                    PumpRank.Online,
                    everyS = 300,
                    delayS = 60,
                ),
            status = PumpStatus(t.epochSecond, iob = PumpIob(2.4, IobCounts.Bolus, t.epochSecond)),
        )

    /**
     * docs/54 G7: the widgets draw a pump card from the pump hub, redraw when it changes, and strike old pump data by
     * the picture's own age: the pump's steps join the one redraw step the glucose plans (none of their own).
     */
    @Test
    fun `a pump card redraws with the pump and strikes old pump data by its own age`() =
        runTest {
            val u = updater()
            assertEquals(null, u.frame.value?.pumpCard)
            pump.value = pumpAt(t0)
            runCurrent()
            assertEquals("the pump's data redraws", 2, redraws)
            assertEquals(
                t0.epochSecond,
                u.frame.value
                    ?.pumpCard
                    ?.t,
            )
            // glucose keeps coming, the pump went quiet: each picture judges the pump data's age at its own time
            clock.advance(Duration.ofMinutes(8))
            glucose.value = state(reading(clock.now(), 120))
            runCurrent()
            val card = u.frame.value!!.pumpCard!!
            assertEquals(420L, card.stale)
            assertEquals("old at the picture's own time", true, clock.now().epochSecond - card.t >= card.stale)
            // with the glucose gone quiet too, the next redraw is the sooner of the glucose's step and the pump's (lost)
            assertEquals(
                listOf(Freshness.nextChangeAt(clock.now().epochSecond, clock.now().epochSecond)!!, t0.epochSecond + 3600).min(),
                nextRedraw?.epochSecond,
            )
            // a fresh pump, old glucose (3 h+: its next step hours away): the pump's own old step comes first
            glucose.value = state(reading(clock.now().minus(Duration.ofHours(4)), 120))
            pump.value = pumpAt(clock.now())
            runCurrent()
            assertEquals(clock.now().plusSeconds(420), nextRedraw)
        }

    /** #98: the widgets' alarm redraws at the step, also with the screen off (the process may be gone by screen-on). */
    @Test
    fun `the redraw alarm draws the struck picture, also with the screen off`() =
        runTest {
            val u = updater()
            screen.value = false
            runCurrent()
            clock.advance(Duration.ofMinutes(5).plusSeconds(1))
            u.tick()
            assertEquals(2, redraws)
            assertEquals(clock.now(), u.frame.value?.now)
            assertEquals(Freshness.STALE, Freshness.of(Duration.between(t0, u.frame.value!!.now).seconds))
            // the next step (no reading since, at 20 min) is planned in turn
            assertEquals(
                Instant.ofEpochSecond(Freshness.nextChangeAt(t0.epochSecond, clock.now().epochSecond)!!),
                nextRedraw,
            )
            u.tick()
            assertEquals("same step: nothing new", 2, redraws)
        }

    /** #148: no widget keeps `08:59` beside the notification's `8:59 AM` after Settings' 12/24-hour or zone change. */
    @Test
    fun `the key changes with the 24-hour setting, the zone and the language`() {
        val inputs = WidgetInputs(glucose.value, emptyList(), GraphConfig(), WidgetPlacements())
        val zone = TimeZone.getDefault()
        val locale = Locale.getDefault()
        val source = ClockText.hour24Source
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Madrid"))
            ClockText.hour24Source = { true }
            val h24 = WidgetUpdater.DrawKey.of(inputs, t0, false)
            assertEquals(h24, WidgetUpdater.DrawKey.of(inputs, t0, false))
            ClockText.hour24Source = { false }
            val h12 = WidgetUpdater.DrawKey.of(inputs, t0, false)
            assertNotEquals("12/24-hour", h24, h12)
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
            assertNotEquals("time zone", h12, WidgetUpdater.DrawKey.of(inputs, t0, false))
            val ny = WidgetUpdater.DrawKey.of(inputs, t0, false)
            Locale.setDefault(Locale.forLanguageTag(if (locale.language == "es") "en-US" else "es-ES"))
            assertNotEquals("language", ny, WidgetUpdater.DrawKey.of(inputs, t0, false))
        } finally {
            TimeZone.setDefault(zone)
            Locale.setDefault(locale)
            ClockText.hour24Source = source
        }
    }

    @Test
    fun `a tick after a 12-24-hour change redraws at once`() =
        runTest {
            val source = ClockText.hour24Source
            try {
                ClockText.hour24Source = { true }
                updater()
                ticks.emit(Unit)
                runCurrent()
                assertEquals("nothing changed", 1, redraws)
                ClockText.hour24Source = { false }
                ticks.emit(Unit)
                runCurrent()
                assertEquals(2, redraws)
            } finally {
                ClockText.hour24Source = source
            }
        }

    @Test
    fun `nothing is drawn while the screen is off and one redraw catches up when it comes on`() =
        runTest {
            updater()
            screen.value = false
            runCurrent()
            repeat(3) {
                clock.advance(Duration.ofMinutes(1))
                glucose.value = state(reading(clock.now(), 120 + it))
                runCurrent()
            }
            assertEquals(1, redraws)
            screen.value = true
            runCurrent()
            assertEquals(2, redraws)
            screen.value = false
            runCurrent()
            screen.value = true
            runCurrent()
            assertEquals("screen on without a change draws nothing", 2, redraws)
        }

    /** #366: a car's screen stays on while the phone's is off, so its widget follows every reading there, and only there. */
    @Test
    fun `in a car each reading is drawn with the phone's screen off`() =
        runTest {
            val u = updater()

            fun reads(mgdl: Int) {
                clock.advance(Duration.ofMinutes(1))
                glucose.value = state(reading(clock.now(), mgdl))
                runCurrent()
            }
            screen.value = false
            reads(120)
            assertEquals("the phone sleeps, nobody looks", 1, redraws)
            car = true
            ticks.emit(Unit)
            runCurrent()
            assertEquals("connecting draws what it missed", 2, redraws)
            assertEquals(true, u.frame.value?.car)
            reads(121)
            reads(122)
            assertEquals(4, redraws)
            car = false
            ticks.emit(Unit)
            reads(123)
            assertEquals("out of the car nothing is drawn again", 4, redraws)
            screen.value = true
            runCurrent()
            assertEquals(5, redraws)
            assertEquals(false, u.frame.value?.car)
            car = true
            ticks.emit(Unit)
            runCurrent()
            assertEquals("the car's look, although no reading came", 6, redraws)
        }

    @Test
    fun `settings, theme and the follower name redraw but the link heartbeat does not`() =
        runTest {
            updater()
            placements.value = WidgetPlacements(mapOf(7 to WidgetOverrides(hours = 3)))
            runCurrent()
            assertEquals(2, redraws)
            config.value = GraphConfig(appHours = 6)
            runCurrent()
            assertEquals(3, redraws)
            dark = true
            ticks.emit(Unit)
            runCurrent()
            assertEquals(4, redraws)
            glucose.value = glucose.value.copy(spec = SourceSpec.TheirSukrara, link = LinkState("Ana", t0), name = "Ana")
            runCurrent()
            assertEquals(5, redraws)
            glucose.value = glucose.value.copy(link = LinkState("Ana", t0.plusSeconds(30)))
            runCurrent()
            assertEquals(5, redraws)
        }

    @Test
    fun `a change to the alert engine's quiet windows redraws (mute lines, last-treatment ring)`() =
        runTest {
            val u = updater()
            val quiet = TreatmentQuiet(rapidS = 3600, carbsS = 900)
            glucose.value = glucose.value.copy(alerts = AlertUiState(treatmentQuiet = quiet))
            runCurrent()
            assertEquals(2, redraws)
            assertEquals(
                quiet,
                u.frame.value
                    ?.glucose
                    ?.alerts
                    ?.treatmentQuiet,
            )
            glucose.value = glucose.value.copy(alerts = AlertUiState(treatmentQuiet = quiet.copy(rapidS = null)))
            runCurrent()
            assertEquals("insulin's quiet turned off", 3, redraws)
        }

    @Test
    fun `current gives a frame before anything was drawn (screen off at start)`() =
        runTest {
            screen.value = false
            val u = updater()
            assertEquals(0, redraws)
            assertNotNull(u.current())
        }

    /**
     * #226: a new sensor warming up has no readings, so no input changes for an hour; the widget said "1h" for 40 min
     * (LibreLinkUp, but every source is the same). Each whole minute of its figure redraws, then *Almost ready*.
     */
    @Test
    fun `a warm-up without readings redraws each minute and at Almost ready`() =
        runTest {
            val readyAt = t0.plusSeconds(42 * 60 + 30)
            // the old sensor's last reading, 5 h before: its freshness has no step left before 12 h
            val old = reading(t0.minus(Duration.ofHours(5)), 120)
            glucose.value = state(old).copy(sensor = SensorState.WarmingUp(readyAt))
            val u = updater()
            assertEquals("the figure drops from 43m to 42m 30 s later", t0.plusSeconds(30), nextRedraw)
            val first = redraws
            clock.instant = nextRedraw!!
            u.tick()
            assertEquals(first + 1, redraws)
            assertEquals(t0.plusSeconds(90), nextRedraw)
            // the same minute: nothing new
            clock.advance(Duration.ofSeconds(10))
            u.tick()
            assertEquals(first + 1, redraws)
            // the last minute, then Almost ready at the warm-up's end, then the give-up 15 min later
            clock.instant = readyAt.minusSeconds(30)
            u.tick()
            assertEquals(readyAt, nextRedraw)
            val last = redraws
            clock.instant = readyAt
            u.tick()
            assertEquals("Almost ready", last + 1, redraws)
            assertEquals(readyAt.plus(Duration.ofMinutes(15)), nextRedraw)
        }
}

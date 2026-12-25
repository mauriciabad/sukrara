// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.widgets

import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.LockLook
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingHistory
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.nextCardChangeAt
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.graph.stats.MetricsCache
import app.mauri.sukrara.graph.stats.toPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.util.Locale

/** Everything a widget's picture is drawn from, at [now]; [dark] = the night palette. */
data class WidgetFrame(
    val glucose: GlucoseState,
    val treatments: List<Treatment>,
    val config: GraphConfig,
    val placements: WidgetPlacements,
    val now: Instant,
    val dark: Boolean,
    /** The stored days before the live window (the multi-day slots count them). */
    val stored: List<Reading> = emptyList(),
    /** The lock-screen widget's look (Settings › Lock screen). */
    val lock: LockLook = LockLook(),
    /** The stored days before [stored] (up to 90): a metric set over more than 31 days counts them. */
    val older: List<GlucosePoint> = emptyList(),
    /** The pump hub's state (docs/54 G7): a pump card's shape, slots, band and badges; none = no pump. */
    val pump: PumpState = PumpState.None,
    /** The phone is connected to Android Auto: a widget may be on the car's screen ([WidgetScreen]). */
    val car: Boolean = false,
) {
    /** The slots' numbers over the stored days and the live window: counted once per frame, for every widget and size. */
    val slots: MetricsCache by lazy {
        MetricsCache(ReadingHistory.join(stored, glucose.recent).map { it.toPoint() }, now.epochSecond, older)
    }

    /** The card's pump input at this frame's own [now] (old pump data struck by its own age); null = no pump. */
    val pumpCard: PumpCard? by lazy { PumpCard.forCard(pump, now.epochSecond, treatments, config.pumpParams()) }
}

/** The inputs of a frame, before the clock and the theme are read. */
data class WidgetInputs(
    val glucose: GlucoseState,
    val treatments: List<Treatment>,
    val config: GraphConfig,
    val placements: WidgetPlacements,
    val stored: List<Reading> = emptyList(),
    val lock: LockLook = LockLook(),
    val older: List<GlucosePoint> = emptyList(),
    val pump: PumpState = PumpState.None,
)

/**
 * Redraws the widgets only when what they show changes: the latest reading, its freshness step (monitor's
 * FreshnessTicker alarm sends [freshnessTicks]), the sensor and its own steps (the warm-up's minutes, the end),
 * *Mute all*, the treatments, the settings, the theme, or how a time is written (12/24-hour, time zone, language: the
 * monitor sends a tick on each of those changes). While the screen is off nothing is drawn (no launcher shows it);
 * when it comes back on, one redraw catches up if anything changed. In a [car] every change is drawn also then: the widget
 * may be on the car's screen while the phone sleeps in a pocket (#366). No polling: it reacts only to its inputs.
 *
 * A widget is a picture the launcher keeps after the app's process dies, and the monitor's alarm is armed only while
 * its service posts. So every picture asks [nextRedraw] for its own next step (a time shown at 90 s, struck through at
 * 5 min, …, each minute of a warm-up, the sensor's end: `nextCardChangeAt`; null = it never changes): the widgets'
 * alarm, which starts the process when needed and calls [tick]. No widget ever shows a value as current while nothing
 * will redraw it (#98), nor a warm-up's minutes left (#226).
 */
class WidgetUpdater(
    private val scope: CoroutineScope,
    private val clock: Clock,
    private val glucose: Flow<GlucoseState>,
    private val treatments: Flow<List<Treatment>>,
    private val config: Flow<GraphConfig>,
    private val placements: Flow<WidgetPlacements>,
    private val stored: Flow<List<Reading>>,
    private val freshnessTicks: Flow<Unit>,
    private val screenOn: Flow<Boolean>,
    private val dark: () -> Boolean,
    private val redraw: suspend () -> Unit,
    private val nextRedraw: (Instant?) -> Unit = {},
    private val lockLook: Flow<LockLook> = flowOf(LockLook()),
    private val older: Flow<List<GlucosePoint>> = flowOf(emptyList()),
    private val pump: Flow<PumpState> = flowOf(PumpState.None),
    /** Whether the phone is connected to Android Auto; a change of it comes with a [freshnessTicks]. */
    private val car: () -> Boolean = { false },
) {
    private val latestInputs = MutableStateFlow<WidgetInputs?>(null)
    private val drawnFrame = MutableStateFlow<WidgetFrame?>(null)
    private var drawnKey: DrawKey? = null
    private val drawing = Mutex()

    /** The frame the widgets show; set just before every redraw. */
    val frame: StateFlow<WidgetFrame?> = drawnFrame.asStateFlow()

    private var job: Job? = null

    fun start() {
        if (job != null) return
        job =
            scope.keep("widgets") {
                val inputs =
                    combine(glucose, treatments, config, placements, combine(stored, lockLook, older, pump, ::Quad)) { g, t, c, p, q ->
                        WidgetInputs(g, t, c, p, q.a, q.b, q.c, q.d)
                    }
                combine(inputs, freshnessTicks.onStart { emit(Unit) }, screenOn) { i, _, on -> i to on }
                    .collect { (i, on) -> onChange(i, on) }
            }
    }

    /**
     * The widgets' redraw alarm came: redraws now if the step changed, before it returns (the receiver waits), also
     * with the screen off: the process may be gone again by the time it comes on, and nothing else would draw.
     */
    suspend fun tick() {
        val inputs = latestInputs.filterNotNull().first()
        onChange(inputs, screenOn = true)
    }

    private suspend fun onChange(
        inputs: WidgetInputs,
        screenOn: Boolean,
    ) = drawing.withLock {
        latestInputs.value = inputs
        val now = clock.now()
        val night = dark()
        val key = DrawKey.of(inputs, now, night)
        val inCar = car()
        val same = key == drawnKey && drawnFrame.value?.car == inCar
        if (same || !(screenOn || inCar)) return@withLock
        drawnKey = key
        drawnFrame.value =
            WidgetFrame(
                inputs.glucose,
                inputs.treatments,
                inputs.config,
                inputs.placements,
                now,
                night,
                inputs.stored,
                inputs.lock,
                inputs.older,
                inputs.pump,
                inCar,
            )
        try {
            redraw()
        } catch (e: Throwable) {
            // not on screen: the next change, or the kept work starting over, draws it again
            drawnKey = null
            throw e
        }
        // the picture's own next step (freshness, the warm-up's minutes, the sensor's end, the pump data's own steps),
        // whoever else is alive by then: the one alarm the glucose already sets, never one of its own
        nextRedraw(DrawKey.nextStep(inputs, now)?.let(Instant::ofEpochSecond))
    }

    /**
     * The frame to compose now, also when nothing was drawn yet in this process (a system update after a restart,
     * possibly with the screen off): built from the latest inputs.
     */
    suspend fun current(): WidgetFrame {
        drawnFrame.value?.let { return it }
        val i = latestInputs.filterNotNull().first()
        return WidgetFrame(i.glucose, i.treatments, i.config, i.placements, clock.now(), dark(), i.stored, i.lock, i.older, i.pump, car())
    }

    /**
     * What a picture depends on: equal keys draw the same picture. [clock] = [ClockText.signature] (12/24-hour, zone)
     * and [locale] the language every time and word is written in.
     */
    internal data class DrawKey(
        val inputs: WidgetInputs,
        val step: Long?,
        val dark: Boolean,
        val clock: String,
        val locale: Locale,
    ) {
        companion object {
            fun of(
                inputs: WidgetInputs,
                now: Instant,
                dark: Boolean,
                clock: String = ClockText.signature(),
                locale: Locale = Locale.getDefault(),
            ): DrawKey {
                // the next change's time is constant within one step, so it identifies the step the picture is in: the
                // reading's freshness and the sensor's (#226: the warm-up's minutes left, Almost ready, the end), and the
                // pump data's (old, lost, a state's end)
                val step = nextStep(inputs, now)
                return DrawKey(inputs.copy(glucose = inputs.glucose.drawn()), step, dark, clock, locale)
            }

            /** The picture's next change by itself: the glucose card's ([nextCardChangeAt]) or the pump's ([PumpCard.nextChangeAt]). */
            fun nextStep(
                inputs: WidgetInputs,
                now: Instant,
            ): Long? {
                val n = now.epochSecond
                val pump = PumpCard.nextChangeAt(PumpCard.forCard(inputs.pump, n, inputs.treatments, inputs.config.pumpParams()), n)
                return listOfNotNull(inputs.glucose.nextCardChangeAt(n), pump).minOrNull()
            }

            /** Only what the picture, its description and its tap use (not the link's heartbeat or the service). */
            private fun GlucoseState.drawn() =
                GlucoseState(
                    spec = spec,
                    latest = latest,
                    recent = recent,
                    sensor = sensor,
                    source = SourceStatus.NotStarted,
                    alerts =
                        AlertUiState(
                            firingKinds = alerts.firingKinds,
                            status = alerts.status,
                            treatmentQuiet = alerts.treatmentQuiet,
                            mutedUntil = alerts.mutedUntil,
                        ),
                    link = link?.let { LinkState(it.wearerName, lastHeardAt = null, revoked = it.revoked) },
                    name = name,
                )
        }
    }
}

/** Four flows' values at once (the widgets' inputs beyond [combine]'s five). */
private data class Quad<A, B, C, D>(
    val a: A,
    val b: B,
    val c: C,
    val d: D,
)

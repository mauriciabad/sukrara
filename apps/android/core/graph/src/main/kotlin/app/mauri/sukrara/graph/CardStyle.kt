// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpScale
import app.mauri.sukrara.graph.stats.Band
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.TirRange
import app.mauri.sukrara.settings.SettingsSpec

/** Colours of every graph surface; [dark] picks the set. Range colours are the same hue family in both. */
data class GraphPalette(
    val dark: Boolean,
    val bg: Int,
    val ink: Int,
    val inkSoft: Int,
    val grid: Int,
    val veryLow: Int,
    val low: Int,
    val tight: Int,
    val target: Int,
    val high: Int,
    val veryHigh: Int,
    val extremelyHigh: Int,
) {
    /** The colour of a glucose value: its band's, or [extremelyHigh] from [Bands.extremelyHigh] up. */
    fun at(
        b: Bands,
        mgdl: Double,
    ) = if (mgdl >= b.extremelyHigh) extremelyHigh else of(b.of(mgdl))

    fun at(
        b: Bands,
        mgdl: Int,
    ) = at(b, mgdl.toDouble())

    fun of(b: Band) =
        when (b) {
            Band.VERY_LOW -> veryLow
            Band.LOW -> low
            Band.TIGHT -> tight
            Band.TARGET -> target
            Band.HIGH -> high
            Band.VERY_HIGH -> veryHigh
        }

    companion object {
        val DARK =
            GraphPalette(
                true,
                bg = 0xFF1C1C1E.toInt(),
                ink = 0xFFF2F2F2.toInt(),
                inkSoft = 0xFFA3A3A8.toInt(),
                grid = 0xFF3A3A3E.toInt(),
                veryLow = 0xFFC2413B.toInt(),
                low = 0xFFF0524F.toInt(),
                tight = 0xFF3DD47A.toInt(),
                target = 0xFF8CC63F.toInt(),
                high = 0xFFF5A524.toInt(),
                veryHigh = 0xFFFF7A45.toInt(),
                extremelyHigh = 0xFFE35BD0.toInt(),
            )
        val LIGHT =
            GraphPalette(
                false,
                bg = 0xFFFFFFFF.toInt(),
                ink = 0xFF1C1C1E.toInt(),
                inkSoft = 0xFF6B6B70.toInt(),
                grid = 0xFFDADADF.toInt(),
                veryLow = 0xFFB3261E.toInt(),
                low = 0xFFD92D2A.toInt(),
                tight = 0xFF17A34A.toInt(),
                target = 0xFF6E9E1E.toInt(),
                high = 0xFFD97706.toInt(),
                veryHigh = 0xFFC2410C.toInt(),
                extremelyHigh = 0xFFA3238F.toInt(),
            )

        fun of(dark: Boolean) = if (dark) DARK else LIGHT
    }
}

/** What one placement of the chart shows. [windowS] = the time span (and the window of the distribution). */
data class GraphStyle(
    val windowS: Long = 12 * 3600L,
    val bands: Bands = Bands(),
    /** The left overlay: the distribution and the % column. */
    val side: Boolean = true,
    val axisLabels: Boolean = true,
    val treatments: Boolean = true,
    /** Extra dashed lines, mg/dL ([GraphConfig.lines]). */
    val lines: List<Int> = GraphConfig.DEFAULT_LINES,
    /** Hours between the vertical lines, at least ([GraphConfig.gridHours]); 0 = none (the time labels stay). */
    val gridHours: Int = 1,
    /** The crown over a perfect 100 in the % column ([GraphConfig.columnCrown]). */
    val crown: Boolean = true,
    /** Which parts of each treatment kind show ([GraphConfig.marks]). */
    val marks: MarkShow = MarkShow.DEFAULT,
    /** The unit the range labels on the right are written in ([GraphConfig.unit]; the lines stay at mg/dL). */
    val unit: GlucoseUnit = GlucoseUnit.MGDL,
    /** A pump card's active insulin graph under the plot (`graph.iob`). */
    val pumpArea: Boolean = true,
    /** The statuses on its pump status line (`pump.line`, `pump.lineKinds`); empty = no line. */
    val pumpLine: Set<FloorKind> = PumpLook.LINE,
    /** Those that also shade the plot, while they are on the line (`pump.bands`). The Mac's `GraphStyle.pumpBands`. */
    val pumpBands: Set<FloorKind> = PumpBands.DEFAULTS,
    /** The parts whose time left stands beside the graph (`graph.setTime`, `graph.reservoir`, `graph.battery`). */
    val pumpParts: Set<PartKind> = PartKind.entries.toSet(),
    /** What the reservoir's and the battery's say (`pump.reservoirFormat`, `pump.batteryFormat`). */
    val pumpReservoir: BadgeFormat = BadgeFormat.BOTH,
    val pumpBattery: BadgeFormat = BadgeFormat.BOTH,
)

/**
 * A chart scrolled through time (the app panel; the other surfaces can't scroll): the window ends at [endS] (epoch s,
 * at most now); [y] = the y range to draw while the surface animates it ([GlucoseCard.yRange]; null = the window's
 * own); [now] = the "Now" pill's visibility 0..1; [plotInset] = the plot's bottom as px above the chart's bottom while
 * the surface eases it (null = where the layout puts it); [spanS] = the window's length while zoomed
 * ([MIN_SPAN_S]..[MAX_SPAN_S]; null = [GraphStyle.windowS]).
 */
data class ChartView(
    val endS: Long,
    val y: Pair<Float, Float>? = null,
    val now: Float = 0f,
    val plotInset: Float? = null,
    val spanS: Long? = null,
) {
    companion object {
        const val MIN_SPAN_S = 2 * 3600L
        const val MAX_SPAN_S = 31 * 86_400L
    }
}

/**
 * What a metric beside the glucose shows: a pump's active insulin ([IOB]: always now, [RingSpec.windowS] 0), a
 * time-in-range ring or one of the report's numbers.
 */
enum class SlotKind { IOB, TIR, GMI, AVERAGE, CV }

/**
 * How long the last treatment shows after its time (`graph.lastRapidHours`, `graph.lastCarbsHours`), seconds: [rapidS],
 * and [carbsS] at most (a small amount shows for less, [LastTreatment.keepS]).
 */
data class LastShown(
    val rapidS: Long = (SettingsSpec.RAPID_HOURS.default * 3600).toLong(),
    val carbsS: Long = (SettingsSpec.CARBS_HOURS.default * 3600).toLong(),
)

/**
 * One metric beside the glucose (Settings › Metrics): its [kind], window and, for a ring, which range its centre number
 * counts. [faded] = dimmed wherever it isn't the main one; [order] = the ring's segments clockwise from 12 o'clock;
 * [marks] = it wears its [TirMark].
 */
data class RingSpec(
    val windowS: Long,
    val range: TirRange = TirRange.IN_RANGE,
    val kind: SlotKind = SlotKind.TIR,
    val faded: Boolean = true,
    val order: List<Band> = DEFAULT_RING_ORDER,
    val marks: Boolean = true,
) {
    companion object {
        /** In range from the top (very good first), the lows, then the highs, very high last. */
        val DEFAULT_RING_ORDER = listOf(Band.TIGHT, Band.TARGET, Band.LOW, Band.VERY_LOW, Band.HIGH, Band.VERY_HIGH)

        /** Active insulin as a metric: always now, never dimmed (after the ring order, which it is made with). */
        val INSULIN = RingSpec(0, kind = SlotKind.IOB, faded = false)
    }
}

/**
 * What a whole card shows: value header and/or chart, the metrics beside the glucose (main first) with the temporary ones
 * ([MetricPlaces]) and the status badge under the value ([badge]). A surface builds it from its place's settings only; [sensorTime], [bands] and [unit] have no default so every place passes its own.
 */
data class CardStyle(
    val graph: GraphStyle? = GraphStyle(),
    /** The person's metrics by rank, at most three; with [byPump] the ones for a card without active insulin. */
    val rings: List<RingSpec> = listOf(RingSpec(86_400), RingSpec(7 * 86_400L)),
    /** The person chose no metrics: with a pump that sends active insulin it goes first ([metrics]). */
    val byPump: Boolean = false,
    val value: Boolean = true,
    /** How long the last treatment shows beside the glucose; null = never (`graph.last` off). */
    val last: LastShown? = null,
    /** *Metrics shown*: at most this many beside the glucose, temporary ones included; room decides the rest. */
    val maxSlots: Int = Slots.MAX,
    /** *Make them smaller* when they don't fit (`graph.metricsFit`, [MetricRoom]); false = fewer. */
    val smaller: Boolean = false,
    /** *Main metric* on the left, beside the glucose, the others to its right (`graph.metricsSide`). */
    val mainLeft: Boolean = false,
    /** *Temporary metrics* before the main one (`graph.temporaryPlace`). */
    val temporaryBefore: Boolean = false,
    /** The pump's statuses that show beside the glucose (`pump.statusMetrics`); insulin stopped always does. */
    val pumpStatuses: Set<app.mauri.sukrara.core.model.pump.OverrideKind> = PumpLook.STATUSES.toSet(),
    /** The metrics' share of the row beside the glucose (the settings' pictures give them more, [MetricRoom.SHARE]). */
    val slotShare: Float = MetricRoom.SHARE,
    val badge: Boolean = true,
    /** The sensor's time left on this card; warm-up and ended show regardless. */
    val sensorTime: Boolean,
    /** The sensor's last hours, when its countdown ring goes around the first metric (`sensor.countdownHours`). */
    val countdownHours: Int = SensorLife.DEFAULT_COUNTDOWN_HOURS,
    /** Slots drawn as discs of this colour (on a coloured surface: the notification); null = none. */
    val slotDisc: Int? = null,
    /** The value in this colour instead of its range colour (a surface whose own colour already says the range). */
    val valueInk: Int? = null,
    /**
     * The colour the card is drawn on when its surface paints it itself (the colourised glucose notification: its range
     * colour, or the stale grey); null = the palette's own surface. Every pill keeps its contrast there ([PillContrast]).
     */
    val ground: Int? = null,
    /**
     * The place around the card already says the value's range in words (the notification's title names the level
     * alert: "Low"): no range word under the value (#26 is met by the title), the status pill stays.
     */
    val rangeSaid: Boolean = false,
    /**
     * The ranges the value's colour and the slots count in: the user's ([GraphConfig.bands]), also on a card without a
     * chart. No default, like [sensorTime]: a value-only card once fell back to the built-in ranges (#83).
     */
    val bands: Bands,
    /**
     * The unit every number of the card is written in ([GraphConfig.unit]): the value, the chart's range labels, the
     * spoken sentence (contracts/settings/units.json). Also on a card without a chart; no default either.
     */
    val unit: GlucoseUnit,
    /** How the trend arrow is drawn ([GraphConfig.arrows], `graph.arrowStyle`). */
    val arrows: ArrowStyle = ArrowStyle.TURNING,
    /** A pump card's shape body (`pump.shape`, Settings › Pump › Shape). */
    val pumpShape: PumpShapeKind = PumpShapeKind.DROP,
    /** *Scale*: what the shape's darkest colour and longest tip mean (`pump.scaleAuto`). */
    val pumpScale: PumpScale = PumpScale(),
    /** Her names for the modes (`pump.modeNames`): a slot shows hers instead of her system's word. */
    val pumpModeNames: Map<app.mauri.sukrara.core.model.pump.OverrideKind, String> = emptyMap(),
    /** Reserve the right end of the value and metrics row in canvas pixels. The plot keeps its full width. */
    val headerRightPaddingPx: Float = 0f,
) {
    /** The card's metrics by rank for its [pump]: the person's, or the defaults by the pump ([byPump]). */
    fun metrics(pump: PumpCard?): List<RingSpec> =
        (if (byPump && pump?.sendsIob == true) listOf(RingSpec.INSULIN) + rings else rings).take(Slots.METRICS)
}

/**
 * Which part of a card one [GlucoseCard.draw] call paints. A surface that puts parts in boxes of its own draws each
 * with the SAME whole-card [CardStyle], so every whole-card decision (sensor badge spot, slots) is still made once.
 */
enum class CardPart { ALL, HEADER, VALUE, SLOTS, GRAPH }

/** Where the sensor's time left goes on a card ([GlucoseCard.sensorSpot]). */
enum class SensorSpot {
    /** In the chart's hour-label row, at its left edge. */
    GRAPH,
    NONE,
}

/**
 * The app panel's value animation (paint only, never layout): the previous text [prev] rolling into the new one as
 * [roll] goes 0 → 1 ([up] = a rising value), the arrow at [arrowDeg] (the stacked arrows at [stack]) and the value in
 * [color] while they ease. Null
 * (or reduced motion) = drawn still.
 */
data class CardMotion(
    val prev: String?,
    val roll: Float,
    val up: Boolean,
    val arrowDeg: Float?,
    val color: Int?,
    /** The stacked arrows' signed count while it changes ([TrendAngle.stack], easing between bands); null = still. */
    val stack: Float? = null,
    /** A pump card's motion: the active insulin counting, the slots coming, going and morphing ([PumpMotion]). */
    val pump: PumpMotion? = null,
)

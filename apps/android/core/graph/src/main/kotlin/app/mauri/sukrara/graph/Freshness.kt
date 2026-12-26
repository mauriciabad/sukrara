// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.GlucoseRange
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.ReadingCadence
import app.mauri.sukrara.graph.stats.GlucosePoint
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/**
 * How old the latest reading is decides what every surface shows (contracts/graph/freshness, docs/FEATURES.md
 * "Freshness"). A fresh value carries no "time ago"; the older it gets, the less is shown:
 *
 * | | age | value | time of the reading | graph |
 * |---|---|---|---|---|
 * | [FRESH] | ≤ 90 s | ✓ | – | ✓ |
 * | [LATE] | ≤ 5 min (its stale age) | ✓ | ✓ | ✓ |
 * | [STALE] | ≤ 20 min | struck through, grey | ✓ | ✓ |
 * | [OLD] | ≤ 3 h | – ("no readings") | ✓ | ✓ |
 * | [GONE] | older / none | – | ✓ | – |
 *
 * 90 s, not 60: readings come every minute, so one a few seconds over a minute old is still on time. Struck once the
 * next reading is overdue, never before 5 min ([staleAfterS]: a MiniMed pump's readings come every 5 min and reach the
 * phone a minute later, #216). 20 min is when the "no data" alarm fires. Times are epoch seconds (the renderer's unit
 * throughout).
 */
enum class Freshness(
    val showValue: Boolean,
    val showTime: Boolean,
    val strike: Boolean,
    val showGraph: Boolean,
) {
    FRESH(true, false, false, true),
    LATE(true, true, false, true),
    STALE(true, true, true, true),
    OLD(false, true, false, true),
    GONE(false, true, false, false),
    ;

    /**
     * What a card WITHOUT a value (graph-only: the graph widget) shows of its data's age, so it never looks current
     * when it isn't (contracts/graph/freshness `graph_only`; Freshness.swift `AgeMark`): the reading's time at every
     * age, fresh too (a widget the launcher stops redrawing still says when its data is from), then the value's steps.
     */
    enum class AgeMark(
        /** The contract's name. */
        val key: String,
    ) {
        /** No label: only a card WITH a value (its own time and strike say the age). */
        NONE("none"),

        /** The reading's time on a pill over the chart (from the first reading). */
        TIME("time"),

        /** The time pill and the chart at [DIM_ALPHA]. */
        DIMMED("dimmed"),

        /** Dimmed, and the "no readings" icon before the time. */
        NO_READINGS("no_readings"),

        /** No chart: the value's face takes its place. */
        FACE("face"),
        ;

        val dims: Boolean get() = this == DIMMED || this == NO_READINGS

        companion object {
            /** The chart's opacity while dimmed. */
            const val DIM_ALPHA = 0.4f
        }
    }

    val ageMark: AgeMark
        get() =
            when (this) {
                FRESH, LATE -> AgeMark.TIME
                STALE -> AgeMark.DIMMED
                OLD -> AgeMark.NO_READINGS
                GONE -> AgeMark.FACE
            }

    companion object {
        const val LATE_S = 90L

        /** The earliest a value turns old (struck through): a 1-minute source's, whatever its delay. */
        const val STALE_S = 5 * 60L

        /** How long past its usual time the next reading may arrive before the value turns old (docs/49 timings). */
        const val STALE_MARGIN_S = 60L
        const val OLD_S = 20 * 60L
        const val GONE_S = 3 * 3600L

        /** From this age [timeText] names the day too: a bare clock time could be today's or yesterday's. */
        const val DAY_S = 12 * 3600L

        /** From this age [timeText] says the date instead: a weekday could be this week's or last week's. */
        const val DATE_S = 6 * 86400L

        /**
         * The age (s) from which a reading is old (contracts/graph/freshness `stale`, #216): once the next one is overdue
         * — its source's cadence [everyS] ([ReadingCadence], null = not known: a minute) plus how late it reaches this
         * device [delayS] plus [STALE_MARGIN_S] — and never before [STALE_S]. A 1-minute source stays at 5 min.
         */
        fun staleAfterS(
            everyS: Long?,
            delayS: Long,
        ): Long = maxOf(STALE_S, (everyS ?: ReadingCadence.MIN_S) + delayS + STALE_MARGIN_S).coerceAtMost(OLD_S)

        /** The age a reading turns old at, given [staleS] ([GlucosePoint.staleS], null = 5 min): within 5–20 min. */
        private fun staleOf(staleS: Long?) = (staleS ?: STALE_S).coerceIn(STALE_S, OLD_S)

        /**
         * When (epoch s) the reading [p] turns old: the first second in which it is struck through. A place that counts the
         * time by itself is told it (the watch, contracts/watchface/payload `g.old`; the car), so the rule stays here alone.
         */
        fun oldAt(p: GlucosePoint): Long = p.t + staleOf(p.staleS) + 1

        /** Every age at which the picture of a reading old from [staleS] changes: the steps, then the time's day and date. */
        private fun steps(staleS: Long?) = listOf(LATE_S, staleOf(staleS), OLD_S, GONE_S, DAY_S, DATE_S)

        /** The step of a reading [ageS] old that turns old at [staleS] ([GlucosePoint.staleS], null = 5 min). */
        fun of(
            ageS: Long?,
            staleS: Long? = null,
        ): Freshness =
            when {
                ageS == null -> GONE
                ageS <= LATE_S -> FRESH
                ageS <= staleOf(staleS) -> LATE
                ageS <= OLD_S -> STALE
                ageS <= GONE_S -> OLD
                else -> GONE
            }

        /** The step of the newest reading [p] at [nowS] (null = none yet). */
        fun of(
            p: GlucosePoint?,
            nowS: Long,
        ): Freshness = of(p?.let { nowS - it.t }, p?.staleS)

        /**
         * The next age (s) at which [of] or [timeText] changes, so a surface knows when to redraw without a new reading
         * (else a widget last drawn at 3 h still says *No reading since 7:14* the next morning).
         */
        fun nextChangeS(
            ageS: Long,
            staleS: Long? = null,
        ): Long? = steps(staleS).firstOrNull { it >= ageS }?.plus(1)

        /**
         * When (epoch s) what a reading taken at [t], old from [staleS], looks like changes next, seen at [nowS]; null =
         * never again / none.
         */
        fun nextChangeAt(
            t: Long?,
            nowS: Long,
            staleS: Long? = null,
        ): Long? = t?.let { r -> nextChangeS(nowS - r, staleS)?.let { r + it } }

        /** [nextChangeAt] for the newest reading [p]. */
        fun nextChangeAt(
            p: GlucosePoint?,
            nowS: Long,
        ): Long? = nextChangeAt(p?.t, nowS, p?.staleS)

        /**
         * THE look of the latest reading ([sgv] at [t], its trend's [rate] mg/dL/min and text [band]) at [nowS], behind every card and glyph
         * surface (the Mac's `Freshness.look` is the same rule; both run contracts/graph/freshness). [warmup] = a new
         * sensor's warm-up time left ("42m"; "" = not known): its own state, before any value. [pastEnd] = the sensor is past
         * its end and its readings still come (#343): the value as always, with the [GlucoseLook.pastEnd] flag, since whether a
         * reading is valid is the sensor's own call and the alerts act on it (#3). [ended] = it has ended: its last value while
         * it is neither struck nor gone, with the [GlucoseLook.ended] flag, then the ended state. The value is written in
         * [unit] with [locale]'s decimal separator; [staleS] = the age it turns old
         * at ([GlucosePoint.staleS], null = 5 min). Surfaces ask `GlucoseCard.face`.
         */
        fun look(
            sgv: Int?,
            t: Long?,
            rate: Double?,
            nowS: Long,
            band: Int? = rate?.let(TrendAngle::step),
            ended: Boolean = false,
            pastEnd: Boolean = false,
            warmup: String? = null,
            unit: GlucoseUnit = GlucoseUnit.MGDL,
            locale: Locale = Locale.getDefault(),
            staleS: Long? = null,
        ): GlucoseLook {
            val fr = of(t?.let { nowS - it }, staleS)
            return when {
                warmup != null -> {
                    GlucoseLook(GlucoseLook.State.WARMING_UP, fr, null, false, null, warmup.ifEmpty { null })
                }

                ended && (sgv == null || t == null || !fr.showValue || fr.strike) -> {
                    GlucoseLook(GlucoseLook.State.ENDED, fr, null, false, null)
                }

                sgv == null || t == null -> {
                    GlucoseLook(GlucoseLook.State.NONE, fr, null, false, null)
                }

                !fr.showValue -> {
                    GlucoseLook(GlucoseLook.State.NO_READINGS, fr, null, false, null)
                }

                else -> {
                    GlucoseLook(
                        GlucoseLook.State.VALUE,
                        fr,
                        valueText(sgv, unit, locale),
                        fr.strike,
                        if (rate != null && !fr.strike) TrendMark.ARROW else TrendMark.NONE,
                        rate = rate,
                        band = band,
                        ended = ended,
                        pastEnd = pastEnd && !ended,
                    )
                }
            }
        }

        /** The value as text: the number in [unit] ("112", "6.2"), or LO / HI outside the sensor's 40–400 mg/dL. */
        fun valueText(
            sgv: Int,
            unit: GlucoseUnit = GlucoseUnit.MGDL,
            locale: Locale = Locale.getDefault(),
        ): String =
            when {
                GlucoseRange.isLo(sgv) -> "LO"
                GlucoseRange.isHi(sgv) -> "HI"
                else -> unit.text(sgv, locale)
            }

        /**
         * "14:05" today and under 12 h old, "Tue 14:05" from 12 h or on another day, "12 Oct" from 6 days ([timeKind]);
         * the clock time in the phone's 12/24-hour setting.
         */
        fun timeText(
            t: Long,
            nowS: Long,
            locale: Locale = Locale.getDefault(),
            zone: ZoneId = ZoneId.systemDefault(),
        ): String {
            val at = Instant.ofEpochSecond(t).atZone(zone)
            val time = ClockText.time(t, locale = locale, zone = zone)
            return when (timeKind(t, nowS, zone)) {
                TimeKind.TIME -> time
                TimeKind.DAY -> at.dayOfWeek.getDisplayName(TextStyle.SHORT, locale) + " " + time
                TimeKind.DATE -> "${at.dayOfMonth} ${at.month.getDisplayName(TextStyle.SHORT, locale)}"
            }
        }

        /**
         * Which form [timeText] writes for [t] seen at [nowS] (contracts/graph/freshness `times`): the clock time alone
         * while it is today's and at most [DAY_S] old, the day with it from then or on another day, the date after
         * [DATE_S]. A future time (a sensor's *Ready at*) is a clock time unless it falls on another day.
         */
        fun timeKind(
            t: Long,
            nowS: Long,
            zone: ZoneId = ZoneId.systemDefault(),
        ): TimeKind {
            val day = Instant.ofEpochSecond(t).atZone(zone).toLocalDate()
            val today = Instant.ofEpochSecond(nowS).atZone(zone).toLocalDate()
            val age = nowS - t
            return when {
                day == today && age <= DAY_S -> TimeKind.TIME
                age <= DATE_S -> TimeKind.DAY
                else -> TimeKind.DATE
            }
        }
    }

    /** [timeText]'s three forms ("14:05", "Tue 14:05", "12 Oct"), by their contract names. */
    enum class TimeKind(
        val key: String,
    ) {
        TIME("time"),
        DAY("day"),
        DATE("date"),
    }
}

/**
 * The trend beside a value: the arrow, or [NONE] = no trend to show (no rate, or the value is struck through) — a
 * hollow ring of the arrow's size, which has no direction so it can't be read as steady. Text places write [RING].
 */
enum class TrendMark {
    ARROW,
    NONE,
    ;

    companion object {
        const val RING = "○"

        /** The ring in an arrow's square box of [size]: radius and stroke. */
        fun ringRadius(size: Float) = size * 0.24f

        fun ringStroke(size: Float) = size * 0.11f
    }
}

/**
 * [Freshness.look]'s answer: the [state]; for a value its [text] (number or LO / HI), whether it's [strike]n through
 * and grey, its [trend] (null without a value) and whether the sensor is past its end and still sending
 * ([pastEnd]: the "Replace sensor" pill) or has just [ended] (the "Ended · Replace sensor" pill); [fresh] for the time and the chart.
 */
data class GlucoseLook(
    val state: State,
    val fresh: Freshness,
    val text: String?,
    val strike: Boolean,
    val trend: TrendMark?,
    val warmup: String? = null,
    val rate: Double? = null,
    val ended: Boolean = false,
    /** Where a new sensor is started ([SensorInfo.renew]): the ended sensor's pill names it. */
    val renew: SensorRenew = SensorRenew.HERE,
    /** The trend's text band (contracts/trend): the text arrow, the words, doubled at ±3; null without a trend. */
    val band: Int? = rate?.let(TrendAngle::step),
    val pastEnd: Boolean = false,
) {
    /** A value whose sensor's end is behind it: the card's sensor pill ([StatusBadge.sensor]) stands beside it. */
    val sensorOver: Boolean get() = ended || pastEnd

    enum class State {
        /** A value to show (fresh, late or struck through). */
        VALUE,

        /** Nothing for 20 min: no value, the "no readings" icon and since when. */
        NO_READINGS,

        /** No reading at all yet. */
        NONE,

        /** The sensor has ended and its last reading is old (struck or gone): until then it shows as a [VALUE]. */
        ENDED,

        /** A new sensor warming up: its time left ([warmup], null = not known) where the number goes. */
        WARMING_UP,
    }

    val shown: Boolean get() = state == State.VALUE

    /**
     * The trend as text for places that can only write text (notification titles): the arrow of [band]
     * ([TrendAngle.symbol]) when the card draws one, the ring when it draws the "no trend" ring, null without a value.
     */
    val arrowText: String?
        get() =
            when (trend) {
                TrendMark.ARROW -> TrendAngle.text(band)
                TrendMark.NONE -> TrendMark.RING
                null -> null
            }

    /** [text] for places that can't draw a line through it (the Live Update chip): every character struck (U+0336). */
    val plain: String? get() = text?.let { t -> if (strike) t.map { "$it\u0336" }.joinToString("") else t }
}

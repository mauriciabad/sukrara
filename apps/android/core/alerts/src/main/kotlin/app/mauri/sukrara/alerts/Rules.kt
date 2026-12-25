// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import app.mauri.sukrara.core.model.SensorTiming
import app.mauri.sukrara.core.model.TrendPoint
import app.mauri.sukrara.core.model.TrendRate
import kotlinx.serialization.Serializable
import kotlin.math.ceil

/**
 * A glucose reading as the rules see it: [t] epoch seconds, [mgdl], [rate] THE trend's rate in mg/dL/min (contracts/trend;
 * null = no trend: a LO / HI), [held] what the fast alerts judge (the trend held for 5 min, SPEC §2 "Fast alerts read the
 * trend"; null = not held yet: no rate alert), [band] the trend's text band (the arrow its text shows). All from
 * `TrendRate.annotate`, never the sensor's own rate. Double on purpose: the numbers must match the Mac and the
 * scenarios exactly.
 */
@Serializable
data class AlertReading(
    override val t: Long,
    override val mgdl: Int,
    val rate: Double? = null,
    val held: Double? = null,
    val band: Int? = null,
) : TrendPoint {
    /** The text band its arrow shows: the trend's, or a bare rate's plain band (an alert event's reading has only `r`). */
    val arrowBand: Int? get() = band ?: rate?.let(TrendRate::plainBand)

    /** This reading, dated no later than [now]. */
    fun notAfter(now: Long): AlertReading = if (t > now) copy(t = now) else this

    /** This reading, as old as it was on a clock set back by [delta] s. */
    fun shiftedBack(delta: Long): AlertReading = copy(t = t - delta)

    /** The sensor's LO (below what it measures): below every low threshold (SPEC §1). */
    val isLo: Boolean get() = mgdl < FLOOR

    /** The sensor's HI (above what it measures): above every high threshold. */
    val isHi: Boolean get() = mgdl > CEILING

    companion object {
        /** The shown range (`:core:model` GlucoseRange, the Mac's GlucoseRange): outside it a value is LO / HI. */
        const val FLOOR = 40
        const val CEILING = 400
    }
}

/** Times (epoch s) of the logged, not deleted, carbs and rapid insulin: the treatment quiet rules (SPEC §2). */
data class Doses(val carbs: List<Long> = emptyList(), val rapid: List<Long> = emptyList()) {
    fun of(kind: TreatmentKind): List<Long> = if (kind == TreatmentKind.CARBS) carbs else rapid
}

/**
 * The current sensor's life (epoch s), so no `no_data` alerts while no reading is expected: the sensor has ended or
 * is warming up (SPEC §1 `no_data`). A warm-up counts until [WARMUP_GRACE_S] past its end, or until a reading of this
 * sensor arrives: the one rule the card's badge uses too ([SensorTiming], contracts/sensor/life.json; parity with the
 * Mac: contracts/alerts scenarios `sensor ended|started`). [endEpoch] is only one somebody gave, else [Rules.NEVER], or 1
 * when it has ended and nobody said when. [disproved]: another sensor is on, so that end quiets nothing any more
 * ([SensorEndedNotice.disproves]).
 */
data class SensorWindow(
    val startEpoch: Long,
    val endEpoch: Long,
    val warmupEndEpoch: Long,
    val disproved: Boolean = false,
    /**
     * What stands behind the end (SPEC §1 "A source that must be asked"). null: whoever reads the sensor says so, nothing more is
     * expected of it. Else the source has to be asked, and last answered then (epoch s, 0 = not yet): only that it still knows no
     * other sensor keeps no data quiet, so its silence never passes for "no sensor".
     */
    val saidAt: Long? = null,
) {
    fun ended(now: Long): Boolean = !disproved && now >= endEpoch

    /** Its end has passed, and that is the source's to confirm. */
    fun mustAsk(now: Long): Boolean = saidAt != null && ended(now)

    /** When the source last said that it has ended (null: not since its end). */
    val saidEnded: Long? get() = saidAt?.takeIf { it > 0 && it >= endEpoch }

    /** The end somebody gave (null = none). */
    val knownEnd: Long? get() = endEpoch.takeIf { it > 1 && it != Rules.NEVER }

    /** This window with the newest reading at [latestT]: one more than a day past the end is another sensor's (SPEC §1). */
    fun with(latestT: Long?): SensorWindow =
        if (!disproved && knownEnd?.let { SensorEndedNotice.outlived(it, latestT) } == true) copy(disproved = true) else this

    fun warming(latestT: Long?, now: Long): Boolean = SensorTiming.warming(startEpoch, warmupEndEpoch, latestT, now)

    /** No reading is expected at [now]. */
    fun silent(latestT: Long?, now: Long): Boolean = (ended(now) && saidAt == null) || warming(latestT, now)

    /**
     * This window once its sensor runs, at [now]: a warm-up that was only [said] is over with the message, so quiet is left
     * just for the first reading's way here ([SAID_OVER_S]). Every other one stays, and ends at its first reading.
     */
    fun running(now: Long): SensorWindow {
        if (warmupEndEpoch - startEpoch != SAID_WARMUP_S) return this
        return copy(warmupEndEpoch = minOf(warmupEndEpoch, now + SAID_OVER_S - WARMUP_GRACE_S))
    }

    companion object {
        const val WARMUP_GRACE_S = SensorTiming.WARMUP_GRACE_S
        const val DEFAULT_WARMUP_MIN = SensorTiming.DEFAULT_WARMUP_MIN

        /** A sensor started at [startEpoch] lasting [wearMin] minutes with a [warmupMin] warm-up. */
        fun started(startEpoch: Long, wearMin: Int, warmupMin: Int = DEFAULT_WARMUP_MIN) =
            SensorWindow(startEpoch, startEpoch + wearMin * 60L, startEpoch + warmupMin * 60L)

        /** How long a first reading may take to get here once a [said] warm-up is over (s). */
        const val SAID_OVER_S = 60L
        private const val SAID_WARMUP_S = SensorTiming.SAID_WARMUP_MIN * 60L

        /**
         * A sensor whose source says at [saidAt] that it warms up, not until when (MiniMed's message, #344): the longest
         * warm-up from there, so quiet for 2 h 15 min with the grace. The readings before it are the last sensor's. Nobody
         * said when it ends, so it never does ([Rules.NEVER]).
         */
        fun said(saidAt: Long) = SensorWindow(saidAt, Rules.NEVER, saidAt + SAID_WARMUP_S)
    }
}

/** This time moved back by [delta] (a clock set back); 0 = none and [Rules.NEVER] stay. */
internal fun Long.shiftedBack(delta: Long): Long = if (this <= 0 || this == Long.MAX_VALUE) this else this - delta

/** The pure predicates shared by [AlertEngine], [WearerMirror] and [AlertStatus]. */
object Rules {
    /** Readings older than this never alert (backfill, a late chunk). */
    const val FRESH_S = 15 * 60L

    /** An episode lasts until nothing of its side matched for its repeat interval, but at least this long. */
    const val MIN_HOLD_MIN = 5

    /** A *Mute all* without an end: until the user turns alerts back on. */
    const val NEVER = Long.MAX_VALUE

    /** A backward clock jump smaller than this (NTP corrections) is ignored. */
    const val CLOCK_BACK_TOLERANCE_S = 60L

    fun fresh(r: AlertReading?, now: Long): Boolean = r != null && now - r.t <= FRESH_S

    /**
     * The level kind [r] is in at [now] (the most severe that matches), or null: stale, in range, alerts off. A LO
     * matches every low kind and a HI every high kind, whatever the thresholds: its real value is beyond them all.
     */
    fun levelOf(r: AlertReading?, s: AlertSettings, now: Long): AlertKind? {
        if (r == null || !s.on || !fresh(r, now)) return null
        return AlertKind.LEVELS_BY_SEVERITY.firstOrNull { k ->
            val rule = s.rule(k)
            rule.on && ((if (k.isLowSide) r.isLo else r.isHi) || k.reaches(r.mgdl.toDouble(), rule.threshold))
        }
    }

    /** The rate kind [r]'s held trend matches at [now], or null (stale, not held, rate alerts off; SPEC §2). */
    fun rateOf(r: AlertReading?, s: AlertSettings, now: Long): AlertKind? {
        val rate = r?.held
        if (!fresh(r, now) || rate == null) return null
        val falling = s.rule(AlertKind.FALLING_FAST)
        val rising = s.rule(AlertKind.RISING_FAST)
        return when {
            falling.on && rate <= -falling.threshold -> AlertKind.FALLING_FAST
            rising.on && rate >= rising.threshold -> AlertKind.RISING_FAST
            else -> null
        }
    }

    /**
     * [kind] is a high that the readings' clear fall ([TrendRate.clear], never the sensor's lagging rate) brings below the high
     * threshold within the falling-high window: `newest + slope × min < high` (SPEC §2 `muteFallingHigh`). [recent]:
     * this engine's readings, ascending.
     */
    fun fallingBackIntoRange(
        kind: AlertKind,
        recent: List<AlertReading>,
        s: AlertSettings,
        now: Long,
    ): Boolean {
        if (!s.fallingHigh.on || kind !in AlertKind.FALLING_MUTABLE) return false
        val slope = TrendRate.clear(recent, now, up = false) ?: return false
        return recent.last().mgdl + slope * s.fallingHigh.min < s.rule(AlertKind.HIGH).threshold
    }

    /**
     * Until when the pill says a high is paused while its fall keeps it quiet ([fallingBackIntoRange], SPEC §2 "The pill under the
     * value"): the newest reading's time and the whole minutes it still needs to the high threshold; null = no such quiet.
     * It counts from the reading, not from [now], so it changes only with the readings.
     */
    fun fallingBackUntil(
        kind: AlertKind,
        recent: List<AlertReading>,
        s: AlertSettings,
        now: Long,
    ): Long? {
        if (!fallingBackIntoRange(kind, recent, s, now)) return null
        val slope = TrendRate.clear(recent, now, up = false) ?: return null
        val newest = recent.last()
        val minutes = ceil((s.rule(AlertKind.HIGH).threshold - newest.mgdl) / slope).toLong()
        return newest.t + minutes.coerceAtLeast(1) * 60
    }

    /**
     * [kind] is a low that the readings' clear rise brings back into range within the rising-low window (SPEC §2
     * `muteRisingLow`, #193): `newest + slope × min` matches no enabled low kind (at least the low threshold, or above
     * very low's when low is off). Low on every device that runs the rules; very low only on the wearer's own phone,
     * and only its repeats ([AlertEngine] keeps its first alert and the escalation to it).
     */
    fun risingBackIntoRange(
        kind: AlertKind,
        recent: List<AlertReading>,
        s: AlertSettings,
        now: Long,
    ): Boolean {
        if (!s.risingLow.on || !(kind == AlertKind.LOW || (kind == AlertKind.VERY_LOW && s.wearersOwn))) return false
        val slope = TrendRate.clear(recent, now, up = true) ?: return false
        val predicted = recent.last().mgdl + slope * s.risingLow.min
        return AlertKind.entries
            .filter { it.side == Side.LOW && s.rule(it).on }
            .none { it.reaches(predicted, s.rule(it).threshold) }
    }

    /**
     * [r] is back in range by the margin for [side] (SPEC §2 "Scope and end"): [r] moved `backMgdl` further out still
     * matches no enabled kind of the side, so lows at least the margin above the low threshold (70 + 10: back from 80)
     * and more than it above very low's when low is off (55 + 10: back from 66), highs below the high threshold minus
     * it (180 − 10: back from 169); a rate side when [r]'s held trend doesn't match it. No data is judged by the caller
     * (readings coming). Null = [r] can't tell: a rate side and a reading without a held trend (a LO / HI has none, the
     * first 5 min after one or a gap aren't held yet) is no sign the fast change stopped (SPEC §1). [margin]: the notification actions' by default; a level
     * episode's own end uses `persistence.marginMgdl` ([outOfRange]).
     */
    fun backBy(side: Side, r: AlertReading, s: AlertSettings, margin: Int = s.actions.backMgdl): Boolean? =
        when (side) {
            // a LO / HI is beyond every threshold: never back in range, whatever the margin's edge
            Side.LOW -> {
                !r.isLo &&
                    AlertKind.entries
                        .filter { it.side == Side.LOW && s.rule(it).on }
                        .none { it.reaches((r.mgdl - margin).toDouble(), s.rule(it).threshold) }
            }

            Side.HIGH -> {
                !r.isHi &&
                    AlertKind.entries
                        .filter { it.side == Side.HIGH && s.rule(it).on }
                        .none { it.reaches((r.mgdl + margin).toDouble(), s.rule(it).threshold) }
            }

            Side.FALLING_FAST -> {
                s.rule(AlertKind.FALLING_FAST).let { if (!it.on) true else r.held?.let { v -> v > -it.threshold } }
            }

            Side.RISING_FAST -> {
                s.rule(AlertKind.RISING_FAST).let { if (!it.on) true else r.held?.let { v -> v < it.threshold } }
            }

            Side.NO_DATA -> {
                true
            }
        }

    /**
     * What the wearer's phone said with [f] still holds at [r], a newer reading: its side is out of range by the rules here ([s], in
     * force) or by the threshold it rang at (0 = its event didn't say), as the wearer's settings may have changed on their way here
     * (SPEC §4). Null = [r] can't tell: a fast change without a held trend.
     */
    fun lasts(f: Firing, r: AlertReading, s: AlertSettings): Boolean? {
        val side = f.kind.side
        val byRules = backBy(side, r, s, margin = 0) == false
        val th = f.threshold.takeIf { it > 0 }
        return when (side) {
            Side.LOW, Side.HIGH -> byRules || (th != null && f.kind.reaches(r.mgdl.toDouble(), th))
            Side.FALLING_FAST -> r.held?.let { byRules || (th != null && it <= -th) }
            Side.RISING_FAST -> r.held?.let { byRules || (th != null && it >= th) }
            Side.NO_DATA -> null
        }
    }

    /**
     * A treatment logged after [since] quiets [kind] at [now] (SPEC §2: a treatment quiets the followers alike), or did until a minute
     * ago: the wearer's phone rings when that is over, and its ring is on its way, so it doesn't come second.
     */
    fun treated(kind: AlertKind, s: AlertSettings, d: Doses, since: Long, now: Long): Boolean {
        val by = s.mutedBy(kind) ?: return false
        return d.of(by).any { it in since + 1..now && now - it < s.quietSeconds(by) + WearerMirror.ON_ITS_WAY_S }
    }

    /**
     * [r] keeps a level episode of [side] out of range (SPEC §1 "Back by the margin", #37): fresh, and not yet
     * `persistence.marginMgdl` inside the side's threshold. No margin (0, the default): never, today's behaviour.
     */
    fun outOfRange(side: Side, r: AlertReading?, s: AlertSettings, now: Long): Boolean =
        s.persistence.marginMgdl > 0 && r != null && s.on && fresh(r, now) && backBy(side, r, s, s.persistence.marginMgdl) == false

    /** The doses of [kind] that quiet it at [now] (`now − min < t ≤ now`), logged after [after]: the newest, or null. */
    fun coveringDose(kind: AlertKind, s: AlertSettings, d: Doses, now: Long, after: Long = 0): Long? {
        val by = s.mutedBy(kind) ?: return null
        return d.of(by).filter { t -> t <= now && now - t < s.quietSeconds(by) && t > after }.maxOrNull()
    }
}

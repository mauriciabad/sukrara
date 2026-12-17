// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.graph.R
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpAmount
import app.mauri.sukrara.core.model.pump.PumpFlow
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The pump in the places that can only write text (docs/50 "Live Update, the chip, Android 16, the Mac menu bar"; the
 * Mac's `PumpGlance`): Android 17's Live Update metrics (active insulin labelled with its rate, slot 2's state as a live
 * timer), Android 16's line, and active insulin beside the glucose in the chip and the status bar. Decided from the
 * card's pump input ([PumpCard]) with the card's own freshness ([GlucoseCard.pumpGlance]); no place formats it itself.
 *
 * [fresh]: the pump data's age, as the shape's ([PumpFace]); [iob] = "2.4u" ("--" with no data; null = the source sends
 * no active insulin, iLet); [label] = what the insulin metric is labelled with (the rate, a bolus's count, "22m ago",
 * *No pump data*); [bolus] = a bolus going in, "4.0 of 6.5u"; [state] = the most important state with its own time
 * (slot 2's, never a bolus: the insulin's label says that); [spoken] = active insulin as TalkBack says it.
 */
data class PumpGlance(
    val fresh: Fresh,
    val t: Long,
    val iob: String?,
    val label: String,
    val bolus: String?,
    val state: State?,
    val spoken: String,
    /** Every state with its own time, most important first; [state] = the first. */
    val states: List<State> = listOfNotNull(state),
    /** Active insulin in units, as it came. */
    val units: Double? = null,
) {
    /** The state of [kind] as a live timer; null = it has none (a bolus: active insulin's label counts it). */
    fun state(kind: OverrideKind): State? = states.firstOrNull { it.kind == kind }

    enum class Fresh { LIVE, OLD, NONE }

    /** The metric's semantic style (Android's, not Sukrara's palette): a stop is danger, sport info, more insulin caution. */
    enum class Tone { PLAIN, DANGER, CAUTION, INFO }

    /**
     * A state with its own time (docs/50's slot rule as a metric): [end] = a state that ends, counted down live; else
     * [since] = one with no end, counted up; neither known = [word] as it is. [label] = the phrase over its timer
     * ("Resumes in", "Suspended", "Exercise ends in"), every one written to fit a third of the card ([Slots.fits]);
     * [word] = the state in short ("Paused", "Exercise"), for the title when the label can't name it ([named] false: the
     * bare "Ends in") or its metric gave way; [line] = the state in full for Android 16's second line ("Pump stopped",
     * "Temp Target 150", "Extended bolus +1.6u").
     */
    data class State(
        val kind: OverrideKind,
        val end: Long?,
        val since: Long?,
        val label: String,
        val word: String,
        val line: String,
        val tone: Tone,
        val named: Boolean = true,
    ) {
        /** Its timer's moment: the end of one that ends, else its start; null = no time known. */
        val at: Long? get() = end ?: since

        /** Counted down (a state that ends) or up. */
        val countdown: Boolean get() = end != null

        /**
         * Whether its timer shows as Android's chronometer ("1:12:03") at [now]: from an hour on (the adaptive "1h 12m"
         * is cut in a third of the card; the owner, 2026-12-14).
         */
        fun long(now: Long): Boolean = at?.let { abs(it - now) >= LONG_S } ?: false

        /**
         * The next moment after [now] its timer turns long (a count-up passing an hour): the post that switches the
         * format; a countdown passing under an hour keeps the chronometer ("0:59:59") until the next post.
         */
        fun longAt(now: Long): Long? = since?.takeIf { end == null }?.let { it + LONG_S }?.takeIf { it > now }
    }

    /** Active insulin beside the glucose (the chip, the status bar, the Mac menu bar): none with no data or none sent. */
    val beside: String? get() = iob.takeIf { fresh != Fresh.NONE }

    /** Active insulin for the status bar's words and icon ([BarParts]); null = the source sends none. */
    val insulin: BarInsulin? get() = iob?.let { BarInsulin(units.takeIf { fresh != Fresh.NONE }, old = fresh == Fresh.OLD) }

    /** Beside the glucose but old: struck where the place can strike, else left out (the chip). */
    val struck: Boolean get() = fresh == Fresh.OLD

    companion object {
        /** From an hour, a state's timer is Android's chronometer. */
        const val LONG_S = 3_600L

        /** The pump data's age at [now], as the shape judges it ([PumpFace.of]). */
        fun fresh(
            p: PumpCard,
            now: Long,
        ): Fresh {
            val age = now - p.numberT
            return when {
                p.iob == null || age >= p.lost -> Fresh.NONE
                age >= p.stale -> Fresh.OLD
                else -> Fresh.LIVE
            }
        }

        /** Active insulin with its unit as every place writes it ("2.4u", "−0.3u"). */
        fun units(
            iob: Double,
            locale: Locale,
        ): String = PumpAmount.units(iob, locale)

        internal fun of(
            p: PumpCard,
            now: Long,
            w: CardWords,
            unit: GlucoseUnit,
            names: Map<OverrideKind, String>,
        ): PumpGlance {
            val locale = w.locale
            val fresh = fresh(p, now)
            // the bolus, the rate and the states are as old as the pump's status, not as its newest number
            val live = fresh == Fresh.LIVE && now - p.t < p.stale
            val iob =
                if (!p.sendsIob) {
                    null
                } else if (fresh == Fresh.NONE) {
                    "--"
                } else {
                    units(p.iob ?: 0.0, locale)
                }
            val bolus =
                p.bolus?.takeIf { live }?.let { b ->
                    // only its share said (AAPS)
                    b.percent?.let { return@let w.pumpPercent(it.roundToInt()) }
                    val sep = DecimalFormatSymbols.getInstance(locale).decimalSeparator
                    val count = "%.1f".format(Locale.ROOT, b.delivered).replace('.', sep)
                    val of = w.pumpOf(PumpAmount.units(b.programmed, locale))
                    // "4.0 of 6.5u"; a dose too long for a third of the card keeps what is coming
                    "$count $of".takeIf(Slots::fits) ?: of
                }
            val label =
                when {
                    fresh == Fresh.NONE -> w.string(R.string.live_no_pump_data)
                    fresh == Fresh.OLD -> w.pumpAgo(now - p.numberT)
                    bolus != null -> bolus
                    !live -> w.string(R.string.live_active_insulin)
                    p.flow != PumpFlow.Flowing -> PumpAmount.rate(0.0, locale)
                    else -> p.rate?.let { PumpAmount.rate(it, locale) } ?: w.string(R.string.live_active_insulin)
                }
            val states = if (live) p.states.mapNotNull { state(it, p, now, w, unit, names) } else emptyList()
            val spoken =
                when (fresh) {
                    Fresh.NONE -> {
                        w.string(R.string.a11y_pump_no_data)
                    }

                    else -> {
                        val n = PumpAmount.of(p.iob ?: 0.0, locale).replace('−', '-')
                        val head = w.string(R.string.a11y_pump_active, w.plural(R.plurals.a11y_units, if (n == "1") 1 else 2, n))
                        if (fresh == Fresh.OLD) head + ", " + w.string(R.string.a11y_pump_old) else head
                    }
                }
            return PumpGlance(fresh, p.numberT, iob, label, bolus, states.firstOrNull(), spoken, states, p.iob)
        }

        private fun cap(
            s: String,
            locale: Locale,
        ) = s.replaceFirstChar { it.titlecase(locale) }

        private fun state(
            s: PumpCard.State,
            p: PumpCard,
            now: Long,
            w: CardWords,
            unit: GlucoseUnit,
            names: Map<OverrideKind, String>,
        ): State? {
            val l = w.locale
            val end = s.end?.takeIf { it > now }
            val since = s.since?.takeIf { end == null }?.let { min(it, now) }

            // the timer's phrase naming the state ("Boost ends in", "Exercise for"), else bare ("Ends in", "On for": the
            // title then names it), never another mode's word
            fun phrase(word: String): Pair<String, Boolean> {
                val named = w.string(if (end != null) R.string.live_ends_in else R.string.live_for, word)
                return if (Slots.fits(named)) {
                    named to true
                } else {
                    w.string(if (end != null) R.string.live_ends else R.string.live_on_for) to
                        false
                }
            }

            fun mode(
                tone: Tone,
                value: String?,
            ): State {
                val word = names[s.kind]?.takeIf { it.isNotBlank() } ?: w.pumpMode(s.name, s.kind)
                val (label, named) = phrase(word)
                return State(s.kind, end, since, label, word, listOfNotNull(word, value).joinToString(" "), tone, named)
            }
            return when (s.kind) {
                OverrideKind.Stopped, OverrideKind.PauseOver -> {
                    State(
                        s.kind,
                        null,
                        s.since?.let { min(it, now) },
                        if (s.since != null) w.string(R.string.live_stopped_for) else w.string(R.string.live_pump),
                        w.pillStoppedShort,
                        if (s.kind == OverrideKind.Stopped) w.string(R.string.live_line_stopped) else w.pillInsulinStopped,
                        Tone.DANGER,
                    )
                }

                OverrideKind.Paused -> {
                    State(
                        s.kind,
                        end,
                        since,
                        when {
                            end != null -> w.string(R.string.live_resumes_in)
                            since != null -> w.string(R.string.live_paused_for)
                            else -> w.string(R.string.live_pump)
                        },
                        cap(w.pumpPaused, l),
                        cap(w.pumpPaused, l),
                        Tone.PLAIN,
                    )
                }

                // the insulin's label counts a bolus ("4.0 of 6.5u")
                OverrideKind.Bolus, OverrideKind.Treatment -> {
                    null
                }

                OverrideKind.Extended -> {
                    val e = p.extended ?: return null
                    val left = max(0L, e.end - now)
                    val toCome = e.units?.let { it * min(1.0, left.toDouble() / max(e.length, 60L)) }
                    val word = cap(w.pumpExtended, l)
                    val named = w.string(R.string.live_ends_in, word)
                    State(
                        s.kind,
                        e.end.takeIf { it > now },
                        null,
                        if (Slots.fits(named)) named else w.string(R.string.live_ends),
                        word,
                        listOfNotNull(
                            w.string(R.string.a11y_pump_extended),
                            toCome?.let { "+" + PumpAmount.units(it, l) },
                        ).joinToString(" "),
                        Tone.PLAIN,
                        Slots.fits(named),
                    )
                }

                OverrideKind.Limited -> {
                    val (label, named) = phrase(w.pillLimitedShort)
                    State(s.kind, end, since, label, w.pillLimitedShort, w.pillLimited, Tone.PLAIN, named)
                }

                OverrideKind.Manual -> {
                    val pct = s.percent?.let { "${it.roundToInt()}%" }
                    val word = cap(w.pumpManual, l)
                    val named = w.string(R.string.live_for, word)
                    State(
                        s.kind,
                        null,
                        s.since?.let { min(it, now) },
                        if (Slots.fits(named)) named else w.string(R.string.live_on_for),
                        word,
                        listOfNotNull(w.string(R.string.a11y_pump_manual), pct).joinToString(" "),
                        Tone.PLAIN,
                        Slots.fits(named),
                    )
                }

                OverrideKind.More -> {
                    val value =
                        s.percent?.takeIf { it.roundToInt() != 100 }?.let {
                            val d = (it - 100).roundToInt()
                            "${if (d > 0) "+" else "−"}${abs(d)}%"
                        } ?: s.target?.let { unit.text(it.roundToInt(), l) }
                    mode(Tone.CAUTION, value)
                }

                OverrideKind.Less -> {
                    mode(Tone.INFO, s.target?.let { unit.text(it.roundToInt(), l) } ?: s.percent?.let { "${it.roundToInt()}%" })
                }

                OverrideKind.Sleep -> {
                    mode(Tone.PLAIN, null)
                }
            }
        }
    }
}

/**
 * One metric of the Live Update's MetricStyle (Android 17), decided by the renderer ([GlucoseCard.liveMetrics]): a
 * fixed [text], or a live timer to [timer] (counted down when [countdown], else up: Android ticks it itself), with its
 * [label] (a phrase TalkBack reads as written) and its [tone]; [state] = it is the pump's state (slot 2).
 */
data class LiveMetric(
    val text: String?,
    val label: String,
    val timer: Long? = null,
    val countdown: Boolean = false,
    val tone: PumpGlance.Tone = PumpGlance.Tone.PLAIN,
    val state: Boolean = false,
)

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.systemui

import app.mauri.sukrara.graph.ArrowStyle
import app.mauri.sukrara.graph.BarInsulin
import app.mauri.sukrara.graph.BarParts
import app.mauri.sukrara.graph.BarText
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.Freshness
import app.mauri.sukrara.graph.GlucoseCard
import app.mauri.sukrara.graph.GlucoseLook
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.PumpGlance
import app.mauri.sukrara.graph.RangeState
import app.mauri.sukrara.graph.SensorBadge
import app.mauri.sukrara.graph.StatusInk
import app.mauri.sukrara.graph.TrendMark
import app.mauri.sukrara.graph.stats.Bands
import java.util.Locale

/**
 * What the System UI module shows for the state the app sent ([HookState]): the card's decision
 * ([GlucoseCard.face] for [CardSurface.STATUS_HOOK]) turned into the text beside the clock and the range colour of
 * our system icons. Plain Kotlin, so the JVM tests run it without the Xposed API. TalkBack hears the app's sentence
 * for the face shown ([spoken], in the person's language); [Render.desc] is a short English line for a face the app
 * sent no sentence for (it runs in System UI, which can't load the app's translations).
 */
object HookText {
    /**
     * The glucose's [color] on the bar, its words for TalkBack ([desc]) and the trend its arrow turns by; what stands
     * where is [parts] ([BarParts]: the chip and the settings' picture say the same).
     */
    data class Render(
        val parts: BarParts,
        val color: Int,
        val desc: String,
        val rate: Double? = null,
        val band: Int? = null,
    )

    /** The card's decision for [s] at [nowS]: the sensor's end or warm-up first, then the freshness steps. */
    fun face(
        s: HookState,
        nowS: Long,
    ): GlucoseLook = GlucoseCard.face(s.latest(), nowS, sensorLook(s, nowS), CardSurface.STATUS_HOOK, s.unit)

    /** The sensor states the face decides on (ended; warming up with its ready time, when known, where the number goes). */
    fun sensorLook(
        s: HookState,
        nowS: Long,
    ): SensorBadge.Look? =
        when {
            s.sensorEnded -> {
                SensorBadge.Look(label = "", life = 0f, ended = true)
            }

            s.warming -> {
                val ready = s.readyAtS.takeIf { it > 0 }
                SensorBadge.Look(
                    label = "",
                    life = 0f,
                    ended = false,
                    warmup = ready?.let { Freshness.timeText(it, nowS) }.orEmpty(),
                    readyAt = ready,
                )
            }

            else -> {
                null
            }
        }

    /**
     * The text for [look] with active [insulin] as [shows] orders them: the value in its range colour (when [colorOn] and
     * out of range) or [base] with its arrow / the "no trend" ring; struck through from 5 min; from 20 min no value, only
     * the "no readings" icon; the flag once the sensor has ended; a warming-up sensor's time left (the "no
     * readings" icon when its source doesn't say it) where the number goes.
     * [range] = the value's range ([HookText.range]), said to TalkBack.
     */
    fun of(
        look: GlucoseLook,
        colorOn: Boolean,
        rangeColor: Int?,
        base: Int,
        range: RangeState? = null,
        insulin: BarInsulin? = null,
        shows: BarText = BarText.GLUCOSE,
        arrows: ArrowStyle = ArrowStyle.TURNING,
    ): Render {
        val parts = BarParts.of(look, insulin, shows, arrows)
        return when (look.state) {
            GlucoseLook.State.WARMING_UP -> {
                Render(parts, base, listOfNotNull("Sensor warming up", look.warmup).joinToString(", "))
            }

            GlucoseLook.State.ENDED -> {
                Render(parts, base, "Sensor ended")
            }

            GlucoseLook.State.NO_READINGS, GlucoseLook.State.NONE -> {
                Render(parts, base, "No glucose readings")
            }

            GlucoseLook.State.VALUE -> {
                Render(
                    parts,
                    if (look.strike || !colorOn) base else rangeColor ?: base,
                    // the range in words for TalkBack, as the colour shows it (#26: never by colour alone)
                    "Glucose ${look.text}" + if (look.strike) " (old)" else range?.let { ", " + it.key.replace('_', ' ') }.orEmpty(),
                    look.rate.takeIf { look.trend == TrendMark.ARROW },
                    look.band.takeIf { look.trend == TrendMark.ARROW },
                )
            }
        }
    }

    /** Active insulin for the text at [nowS]: struck while old, a dash with no data; null = not chosen, or none sent. */
    fun insulin(
        s: HookState,
        nowS: Long,
    ): BarInsulin? {
        if (!s.shows.insulin) return null
        val iob = s.iob ?: return BarInsulin(null)
        return when (PumpGlance.fresh(PumpCard(t = s.pumpAtS, iob = iob, rate = null, stale = s.pumpStaleS, lost = s.pumpLostS), nowS)) {
            PumpGlance.Fresh.NONE -> BarInsulin(null)
            PumpGlance.Fresh.OLD -> BarInsulin(iob, old = true)
            PumpGlance.Fresh.LIVE -> BarInsulin(iob)
        }
    }

    /** What TalkBack says of [insulin]: the app's sentence, fresh, old or with no data; null = none sent. */
    fun pumpSpoken(
        s: HookState,
        insulin: BarInsulin,
    ): String? =
        s.spoken[
            when {
                insulin.units == null -> SPOKEN_PUMP_NONE
                insulin.old -> SPOKEN_PUMP_OLD
                else -> SPOKEN_PUMP
            },
        ]

    /** The keys of active insulin's sentences in [HookState.spoken]. */
    const val SPOKEN_PUMP = "pump"
    const val SPOKEN_PUMP_OLD = "pump:old"
    const val SPOKEN_PUMP_NONE = "pump:none"

    /** The range of the state's value, for the words (null in range or without a value). */
    fun range(s: HookState): RangeState? = s.mgdl.takeIf { it > 0 }?.let { RangeState.of(it, s.bands) }

    /**
     * Which sentence TalkBack says for [look], the face of [s] at [nowS]: the same key on both sides of the link, made
     * of the face and numbers only (the app's and System UI's languages and clock formats may differ). The words change
     * at these keys: the value, struck (no trend), no reading since a time (its form: the time, the day, the date),
     * the minutes a warm-up has left, ended, no reading at all.
     */
    fun spokenKey(
        s: HookState,
        look: GlucoseLook,
        nowS: Long,
    ): String =
        when (look.state) {
            GlucoseLook.State.VALUE -> if (look.strike) "old" else "value"
            GlucoseLook.State.NO_READINGS -> "since:" + Freshness.timeKind(s.atS, nowS).key
            GlucoseLook.State.WARMING_UP -> if (s.readyAtS == 0L) "warmup" else "warmup:" + ((s.readyAtS - nowS).coerceAtLeast(0) + 59) / 60
            GlucoseLook.State.ENDED -> "ended"
            GlucoseLook.State.NONE -> "none"
        }

    /** What TalkBack says for [look] at [nowS]: the app's sentence for it, or null (none sent: [Render.desc]). */
    fun spoken(
        s: HookState,
        look: GlucoseLook,
        nowS: Long,
    ): String? = s.spoken[spokenKey(s, look, nowS)]

    /** The mark before the text's sentence, as on our icons: "Sukrara: " before a value, "Sukrara. " before the rest. */
    fun mark(look: GlucoseLook): String = if (look.state == GlucoseLook.State.VALUE) SlotIcons.VALUE else SlotIcons.SINGLE

    /**
     * The range colour of [mgdl] on a status bar whose own ink is [base]: null in range (the clock's colour, like the
     * other icons), else the range's tone that reads where that ink reads ([StatusInk], #284: by the ink System UI
     * chose for this bar, never by the theme).
     */
    fun rangeColor(
        mgdl: Int,
        bands: Bands,
        base: Int,
    ): Int? = StatusInk.of(mgdl, bands, base)

    /** The colour for our system icons now, or null to keep System UI's tint (off, in range, struck, no value). */
    fun iconColor(
        s: HookState,
        nowS: Long,
        base: Int,
    ): Int? {
        if (!s.enabled || !s.color || !s.systemIcons || s.mgdl <= 0) return null
        val look = face(s, nowS)
        if (look.state != GlucoseLook.State.VALUE || look.strike) return null
        return rangeColor(s.mgdl, s.bands, base)
    }
}

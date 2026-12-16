// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpAmount
import app.mauri.sukrara.core.model.pump.PumpFlow
import app.mauri.sukrara.core.model.pump.PumpPeak
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * An opaque sRGB colour in 0…1 doubles: the shape's colours are worked out unrounded (the same arithmetic as the Mac's
 * `PumpRgb`) and every one is opaque, pre-blended over the card (no double opacity).
 */
internal data class PumpRgb(
    val r: Double,
    val g: Double,
    val b: Double,
) {
    /** The ARGB colour, opaque. */
    val argb: Int get() = (0xFF shl 24) or (q(r) shl 16) or (q(g) shl 8) or q(b)

    /** "#RRGGBB". */
    val hex: String get() = "#%02X%02X%02X".format(Locale.ROOT, q(r), q(g), q(b))

    private fun q(v: Double) = floor(v.coerceIn(0.0, 1.0) * 255 + 0.5).toInt()

    companion object {
        val BLACK = PumpRgb(0.0, 0.0, 0.0)
        val WHITE = PumpRgb(1.0, 1.0, 1.0)

        /** [c]'s colour (its alpha ignored). */
        fun of(c: Int) = PumpRgb((c shr 16 and 0xFF) / 255.0, (c shr 8 and 0xFF) / 255.0, (c and 0xFF) / 255.0)
    }
}

/**
 * The shape's colour arithmetic (docs/50 "The active-insulin shape"; contracts/graph/pump/shape.json; the Mac's
 * `PumpTone` the same): the log fill, the border fade, WCAG and APCA contrast, the text colour.
 */
internal object PumpTone {
    /** The insulin blue the fill runs to: the light theme's saturated one on both themes (white keeps 5:1 on it). */
    val BASE = PumpRgb.of(0xFF1A62D6.toInt())

    /** The number never shrinks under this × the text radius while the rate line shows: then the rate goes. */
    const val MIN_NUMBER = 0.42

    /** [c] at [a] laid over the opaque [g]. */
    fun over(
        c: PumpRgb,
        a: Double,
        g: PumpRgb,
    ) = PumpRgb(g.r + (c.r - g.r) * a, g.g + (c.g - g.g) * a, g.b + (c.b - g.b) * a)

    /** [a] → [b] by [t]. */
    fun mix(
        a: PumpRgb,
        b: PumpRgb,
        t: Double,
    ) = over(b, t, a)

    private fun lin(v: Double) = if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)

    fun lum(c: PumpRgb) = 0.2126 * lin(c.r) + 0.7152 * lin(c.g) + 0.0722 * lin(c.b)

    /** The WCAG contrast ratio. */
    fun contrast(
        a: PumpRgb,
        b: PumpRgb,
    ): Double {
        val la = lum(a)
        val lb = lum(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /** CIE L* (D65). */
    fun lightness(c: PumpRgb): Double {
        val y = lum(c)
        return 116 * (if (y > 0.008856) y.pow(1.0 / 3) else 7.787 * y + 16.0 / 116) - 16
    }

    /** APCA 0.0.98G-4g lightness contrast Lc of [txt] on [bg] (positive: dark on light). */
    fun apca(
        txt: PumpRgb,
        bg: PumpRgb,
    ): Double {
        fun y(c: PumpRgb): Double {
            val v = 0.2126729 * c.r.pow(2.4) + 0.7151522 * c.g.pow(2.4) + 0.0721750 * c.b.pow(2.4)
            return if (v < 0.022) v + (0.022 - v).pow(1.414) else v
        }
        val yt = y(txt)
        val yb = y(bg)
        if (abs(yb - yt) < 0.0005) return 0.0
        if (yb > yt) {
            val s = (yb.pow(0.56) - yt.pow(0.57)) * 1.14
            return if (s < 0.1) 0.0 else (s - 0.027) * 100
        }
        val s = (yb.pow(0.65) - yt.pow(0.62)) * 1.14
        return if (s > -0.1) 0.0 else (s + 0.027) * 100
    }

    /** 0…1 on the log curve: ln(1 + v/a) ÷ ln(1 + top/a), a = her typical peak ÷ 10, top = 2.5 × it (peak ≥ 2u). */
    fun strength(
        v: Double,
        peak: Double,
    ): Double {
        val p = max(PumpPeak.AT_LEAST, peak)
        val a = p / 10
        val top = p * 2.5
        return (ln(1 + max(0.0, v) / a) / ln(1 + top / a)).coerceIn(0.0, 1.0)
    }

    /** The low fill's border: 1 at 0u, gone from 0.45u, 1 − smoothstep between. */
    fun borderWeight(v: Double): Double {
        val x = (v / 0.45).coerceIn(0.0, 1.0)
        return 1 - x * x * (3 - 2 * x)
    }

    /** [start] faded towards [fill] as far as [kMax] while it keeps [keep]:1. */
    fun faded(
        start: PumpRgb,
        fill: PumpRgb,
        kMax: Double,
        keep: Double,
    ): PumpRgb {
        var k = kMax
        var c = mix(start, fill, k)
        while (k > 0 && contrast(c, fill) < keep) {
            k -= 0.025
            c = mix(start, fill, max(0.0, k))
        }
        return c
    }

    /** [start] faded towards [fill] as far as [kMax] while it keeps [wcag]:1, or APCA |Lc| [lc] where even [start] can't. */
    fun floorFade(
        start: PumpRgb,
        fill: PumpRgb,
        kMax: Double,
        wcag: Double,
        lc: Double,
    ): PumpRgb {
        val useW = contrast(start, fill) >= wcag

        fun ok(c: PumpRgb) = if (useW) contrast(c, fill) >= wcag else abs(apca(c, fill)) >= lc
        var k = kMax
        var c = mix(start, fill, k)
        while (k > 0 && !ok(c)) {
            k -= 0.025
            c = mix(start, fill, max(0.0, k))
        }
        return if (k > 0) c else start
    }

    /** The rate's digits (≥ 4.5:1, else Lc 60) and its unit a step quieter (≥ 2.5:1, else Lc 45), from [ink] on [fill]. */
    fun rateInks(
        ink: PumpRgb,
        fill: PumpRgb,
    ) = floorFade(ink, fill, 0.35, 4.5, 60.0) to floorFade(ink, fill, 0.8, 2.5, 45.0)

    /** The fill and its text for one active insulin: [strength] on the log curve, [white] = white text (else navy). */
    data class Tone(
        val strength: Double,
        val fill: PumpRgb,
        val ink: PumpRgb,
        val white: Boolean,
        val rate: PumpRgb,
        val unit: PumpRgb,
    )

    /**
     * Active insulin [v]'s fill: the insulin blue at the log strength over [g]; the text the near-black navy or white,
     * whichever has the higher APCA |Lc|; where white wins but misses 3:1 the fill deepens until it reaches it.
     */
    fun tone(
        v: Double,
        peak: Double,
        g: PumpRgb,
    ): Tone {
        val t0 = strength(v, peak)
        var t = t0
        var fill = over(BASE, t, g)
        val deep = mix(BASE, PumpRgb.BLACK, 0.94)
        val whiteWins = abs(apca(PumpRgb.WHITE, fill)) > abs(apca(deep, fill))
        if (whiteWins) {
            while (t < 1 && contrast(PumpRgb.WHITE, fill) < 3) {
                t = min(1.0, t + 0.005)
                fill = over(BASE, t, g)
            }
        }
        val ink = if (whiteWins) PumpRgb.WHITE else deep
        val (rate, unit) = rateInks(ink, fill)
        return Tone(t0, fill, ink, whiteWins, rate, unit)
    }

    /** The number's size, × the text radius, by its length (1 character 0.98 … 5 and more 0.52). */
    fun size(text: String): Double =
        when (text.length) {
            0, 1 -> 0.98
            2 -> 0.86
            3 -> 0.74
            4 -> 0.62
            else -> 0.52
        }
}

/**
 * What the shape shows for a card's pump at a moment (docs/50 "States"; contracts/graph/pump/shape.json `faces`; the
 * Mac's `PumpFace` the same): the outline, the body, the border, the words, the icon.
 */
internal data class PumpFace(
    val outline: Outline,
    /** The point / ruffle, 0 (round) … 1 (full). */
    val level: Double,
    val body: Body,
    val border: Border,
    /** The outside ring's share (a bolus: delivered of programmed; an extended bolus: the time left). */
    val ring: Double?,
    val main: String,
    val under: String?,
    val underKind: Under,
    /** A state's icon on the shape alone. */
    val icon: OverrideKind?,
    val strike: Boolean,
    /** The active insulin the fill is toned for (0 for every body but the insulin fill). */
    val v: Double,
    /** What the outside ring shows ([ring]): a bolus going in or an extended bolus's slow part; null = no ring. */
    val ringKind: OverrideKind? = null,
) {
    enum class Outline(
        val id: String,
    ) {
        DROP("drop"),
        COOKIE("cookie"),
        OCTAGON("octagon"),
    }

    /** What fills the body: the insulin fill, the card's ground (0u, a minus), the paused / stopped octagon alone, grey. */
    enum class Body(
        val id: String,
    ) {
        INSULIN("insulin"),
        GROUND("ground"),
        PAUSED("paused"),
        STOPPED("stopped"),
        OLD("old"),
        MISSING("missing"),
    }

    /** The edge: none, the band (0u, a minus), the low fill's fading band, the dashed ring, a bolus's outside ring. */
    enum class Border(
        val id: String,
    ) {
        NONE("none"),
        BAND("band"),
        FADE("fade"),
        DASHED("dashed"),
        RING("ring"),
    }

    enum class Under(
        val id: String,
    ) {
        NONE("none"),
        RATE("rate"),
        WORD("word"),
    }

    /** Whether the body is drawn smaller than the outline (a band inside it, or the outside ring). */
    val banded: Boolean get() = border != Border.NONE

    /** The layout report's words: outline, body, border, the number, the line under it, the icon. */
    val describe: String
        get() =
            (listOf(outline.id, body.id, border.id, main) + listOfNotNull(under, icon?.id) + if (strike) listOf("struck") else emptyList())
                .joinToString(" ")

    companion object {
        /** The kinds whose icon the shape wears alone. */
        val ICON_KINDS =
            listOf(OverrideKind.Paused, OverrideKind.Limited, OverrideKind.Manual, OverrideKind.More, OverrideKind.Less, OverrideKind.Sleep)

        /**
         * [shown] = the pump states a slot beside the shape shows (G2): a state shown there isn't repeated on the shape.
         * [full] = *Full at* (u/h): the point is full there; null = no scale (the neutral form). null = no shape (iLet).
         */
        fun of(
            p: PumpCard,
            kind: PumpShapeKind,
            now: Long,
            full: Double?,
            shown: Set<OverrideKind>,
            w: CardWords,
        ): PumpFace? {
            val locale = w.locale
            if (!p.sendsIob) return null
            // the number by its own time, what the pump is doing by the rest's
            val age = now - p.numberT
            val missing = p.iob == null || age >= p.lost
            val stale = !missing && age >= p.stale
            val live = !stale && !missing && now - p.t < p.stale
            val iob = if (missing) 0.0 else p.iob ?: 0.0
            val paused = live && p.flow == PumpFlow.Paused
            val stopped = live && (p.flow == PumpFlow.Stopped || p.flow == PumpFlow.PauseOver)
            val holding = live && p.flow == PumpFlow.Holding
            val still = p.flow != PumpFlow.Flowing
            // a fresh number over an older status: the neutral form, as a source that sends no rate
            val alongside = !missing && !stale && !live
            val bolusHere = live && p.bolus != null && OverrideKind.Bolus !in shown
            val extHere = live && !bolusHere && p.extended != null && OverrideKind.Extended !in shown
            val ringed = bolusHere || extHere
            val pctBolus = p.bolus?.percent
            // the state shows in its own slot; only when no slot beside shows a pump state is the shape alone
            val alone = (shown - OverrideKind.Treatment).isEmpty()
            val stateFill = (paused || stopped) && alone
            val hollow = live && !ringed && !stateFill && iob < 0.005
            val rate = p.rate
            val level =
                when {
                    missing || alongside -> 0.5
                    still -> 0.0
                    rate != null && full != null -> (rate / max(full, 0.001)).coerceIn(0.0, 1.0)
                    else -> 0.5
                }
            val outline =
                when {
                    live && (paused || stopped) -> Outline.OCTAGON
                    kind == PumpShapeKind.DROP -> Outline.DROP
                    else -> Outline.COOKIE
                }
            val body =
                when {
                    missing -> Body.MISSING
                    stale -> Body.OLD
                    stateFill -> if (stopped) Body.STOPPED else Body.PAUSED
                    hollow -> Body.GROUND
                    else -> Body.INSULIN
                }
            val lowFade = body == Body.INSULIN && !ringed && PumpTone.borderWeight(max(0.0, iob)) > 0.002
            val border =
                when {
                    missing -> Border.DASHED
                    ringed -> Border.RING
                    hollow -> Border.BAND
                    lowFade -> Border.FADE
                    else -> Border.NONE
                }
            val ring =
                when {
                    bolusHere -> p.bolus?.share
                    extHere -> p.extended?.let { max(0L, it.end - now).toDouble() / max(it.length, 60L) }
                    else -> null
                }
            val sep = DecimalFormatSymbols.getInstance(locale).decimalSeparator
            val main =
                when {
                    missing -> "--"

                    // only its share said (AAPS): the share, nothing under it
                    bolusHere && pctBolus != null -> w.pumpPercent(pctBolus.roundToInt())

                    bolusHere -> "%.1f".format(Locale.ROOT, p.bolus?.delivered ?: 0.0).replace('.', sep)

                    else -> PumpAmount.of(iob, locale)
                }
            val word =
                when {
                    bolusHere && pctBolus != null -> null
                    bolusHere -> p.bolus?.let { w.pumpOf(PumpAmount.units(it.programmed, locale)) }
                    stale -> w.pumpAgo(age)
                    missing -> w.pumpNoData
                    stopped && alone -> w.pumpStopped
                    else -> null
                }
            var under =
                when {
                    word != null || !live || (bolusHere && pctBolus != null) -> null
                    holding || paused || stopped -> PumpAmount.rate(0.0, locale)
                    else -> rate?.let { PumpAmount.rate(it, locale) }
                }
            // alone, the state slot 2 would show wears its icon, in the rate's place
            val top = if (live && alone && !stopped) p.overrides.firstOrNull() else null
            val icon = top?.takeIf { it in ICON_KINDS }
            if (icon != null) under = null
            return PumpFace(
                outline = outline,
                level = level,
                body = body,
                border = border,
                ring = ring,
                main = main,
                under = word ?: under,
                underKind =
                    when {
                        word != null -> Under.WORD
                        under != null -> Under.RATE
                        else -> Under.NONE
                    },
                icon = icon,
                strike = stale,
                v = if (body == Body.INSULIN) max(0.0, iob) else 0.0,
                ringKind =
                    when {
                        bolusHere -> OverrideKind.Bolus
                        extHere -> OverrideKind.Extended
                        else -> null
                    },
            )
        }
    }
}

/** The shape's colours for a face, all opaque over the card's ground. */
internal data class PumpInks(
    val fill: PumpRgb,
    val ink: PumpRgb,
    /** The line under the number: its digits and its unit a step quieter. */
    val under: PumpRgb,
    val unit: PumpRgb,
    /** The band (0u, a minus, the low fill's border), the dashes, the ring's track. */
    val band: PumpRgb,
    /** The no-data gaps between the dashes. */
    val gap: PumpRgb,
    val progress: PumpRgb,
    /** The icon on the shape alone. */
    val icon: PumpRgb,
) {
    companion object {
        fun of(
            f: PumpFace,
            peak: Double,
            g: PumpRgb,
            pal: GraphPalette,
        ): PumpInks {
            val dark = pal.dark
            val ink = PumpRgb.of(pal.ink)
            val soft = PumpRgb.of(pal.inkSoft)
            val low = PumpRgb.of(pal.low)
            val accent = PumpRgb.of(TreatmentMarks.tonalInk("rapid", dark))
            val t = PumpTone.tone(f.v, peak, g)
            var fill = t.fill
            var text = t.ink
            var rate = t.rate
            var unit = t.unit
            var word: PumpRgb? = null
            var icon = t.ink
            when (f.body) {
                PumpFace.Body.INSULIN -> {}

                PumpFace.Body.GROUND -> {
                    fill = g
                    text = ink
                }

                PumpFace.Body.PAUSED -> {
                    fill = PumpTone.over(soft, if (dark) 0.24 else 0.16, g)
                    text = ink
                    PumpTone.rateInks(text, fill).let { (a, b) ->
                        rate = a
                        unit = b
                    }
                    icon = PumpTone.over(ink, 0.8, g)
                }

                PumpFace.Body.STOPPED -> {
                    fill = PumpTone.over(low, if (dark) 0.26 else 0.14, g)
                    text = ink
                    PumpTone.rateInks(text, fill).let { (a, b) ->
                        rate = a
                        unit = b
                    }
                    word = low
                }

                PumpFace.Body.OLD, PumpFace.Body.MISSING -> {
                    fill = PumpTone.over(soft, if (dark) 0.16 else 0.10, g)
                    text = soft
                    PumpTone.rateInks(text, fill).let { (a, b) ->
                        rate = a
                        unit = b
                    }
                    word = soft
                }
            }
            if (f.body == PumpFace.Body.GROUND) {
                // the rate on the card's own ground, in the insulin tone
                rate = PumpTone.faded(accent, g, 0.35, 4.5)
                unit = PumpTone.faded(accent, g, 0.8, 2.5)
            }
            // a word ("22m ago", "no data", "stopped") in its state's ink, its unit a step quieter; a bolus's "of 6.5u"
            // and the rate in the rate's inks
            var under = rate
            var underUnit = unit
            if (f.underKind == PumpFace.Under.WORD && f.border != PumpFace.Border.RING && word != null) {
                under = word
                underUnit = PumpTone.faded(word, fill, 0.8, 2.5)
            }
            val band =
                when (f.border) {
                    PumpFace.Border.BAND -> PumpTone.over(accent, 0.5, g)
                    PumpFace.Border.FADE -> PumpTone.mix(fill, PumpTone.over(accent, 0.5, g), PumpTone.borderWeight(f.v))
                    PumpFace.Border.DASHED -> PumpTone.over(soft, 0.6, g)
                    PumpFace.Border.RING -> PumpRgb.of(pal.grid)
                    PumpFace.Border.NONE -> fill
                }
            return PumpInks(
                fill = fill,
                ink = text,
                under = under,
                unit = underUnit,
                band = band,
                gap = PumpTone.over(soft, if (dark) 0.22 else 0.155, g),
                progress = PumpRgb.of(TreatmentMarks.color(TreatmentMarks.palette(dark), "rapid")),
                icon = icon,
            )
        }
    }
}

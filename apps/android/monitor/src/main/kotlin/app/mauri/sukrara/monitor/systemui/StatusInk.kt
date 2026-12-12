// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.systemui

import app.mauri.sukrara.graph.stats.Band
import app.mauri.sukrara.graph.stats.Bands

/**
 * The range colours of the root status-bar value (#284), chosen by the status bar's own ink, not by the theme: System
 * UI draws white icons over anything it judges dark enough (a green wallpaper, a coloured app bar), so the colour can't
 * count on a dark ground the way the card's [app.mauri.sukrara.graph.GraphPalette.DARK] does (its very low red,
 * `#C2413B`, was 1.1:1 on the owner's green wallpaper where white was 4.7:1).
 *
 * The rule: a colour is within [MAX_TO_INK] of the ink's luminance (WCAG contrast), so it keeps about half the contrast
 * the ink itself has on whatever ground System UI put that ink on. On a light ink the colours are light tints of the
 * range's hue; on a dark ink, deep shades. The hues keep the range's meaning (red low, amber high, orange very high,
 * magenta extremely high); very low and low share one red here (at the same luminance two reds can't be told apart),
 * and the value's words for TalkBack still name the range.
 */
object StatusInk {
    /** Light ink (white text: the bar is darker): light tints. */
    val ON_LIGHT_INK =
        Tones(low = 0xFFFF9C96.toInt(), high = 0xFFFFB23F.toInt(), veryHigh = 0xFFFFA15A.toInt(), extremelyHigh = 0xFFF59AF0.toInt())

    /** Dark ink (black text: the bar is lighter): deep shades. */
    val ON_DARK_INK =
        Tones(low = 0xFFA0140F.toInt(), high = 0xFF7A4400.toInt(), veryHigh = 0xFF92310B.toInt(), extremelyHigh = 0xFF8C1C80.toInt())

    /** At most this WCAG contrast to the ink (2.1:1: the colour keeps ≥ 48 % of the ink's contrast on its ground). */
    const val MAX_TO_INK = 2.1

    data class Tones(
        val low: Int,
        val high: Int,
        val veryHigh: Int,
        val extremelyHigh: Int,
    )

    /** The tones that read where [ink] reads. */
    fun tonesFor(ink: Int): Tones = if (luminance(ink) > 0.5) ON_LIGHT_INK else ON_DARK_INK

    /** The colour of [mgdl] on a bar whose ink is [ink]; null in range (the ink itself, like the other icons). */
    fun of(
        mgdl: Int,
        bands: Bands,
        ink: Int,
    ): Int? {
        val t = tonesFor(ink)
        if (mgdl >= bands.extremelyHigh) return t.extremelyHigh
        return when (bands.of(mgdl)) {
            Band.VERY_LOW, Band.LOW -> t.low
            Band.HIGH -> t.high
            Band.VERY_HIGH -> t.veryHigh
            Band.TIGHT, Band.TARGET -> null
        }
    }

    /** WCAG relative luminance (sRGB, alpha ignored). */
    fun luminance(c: Int): Double {
        fun lin(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.04045) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * lin(c shr 16 and 0xFF) + 0.7152 * lin(c shr 8 and 0xFF) + 0.0722 * lin(c and 0xFF)
    }

    /** WCAG contrast ratio of [a] and [b] (1..21). */
    fun contrast(
        a: Int,
        b: Int,
    ): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }
}

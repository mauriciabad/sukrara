// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.TrendRate
import kotlin.math.abs

/**
 * THE trend arrow (contracts/trend `bands.json`, #204): the drawn arrow turns with the trend's rate, continuously
 * ([deg]: flat at 0, vertical from ±3 mg/dL/min), so 0.4 and 0.9 look different; its text band (`ReadingTrend.band`:
 * Nightscout's ±1 / 2 / 3 with hysteresis, doubled only once held) decides the text arrow, the words, the Nightscout
 * direction and whether the drawn arrow is doubled. The drawn arrow stays within 30° of the text arrow beside it.
 * Places that can't rotate (system icons) draw the band ([bandDeg]). No place maps a rate to an arrow itself.
 */
object TrendAngle {
    /** mg/dL/min from which the arrow is vertical and can double (⇈ / ⇊). */
    const val FULL_SCALE = TrendRate.FULL_SCALE

    /** The plain band of a rate with nothing before it (no hysteresis, no hold): -3 (⇊) … 0 (→) … 3 (⇈). */
    fun step(rate: Double): Int = TrendRate.plainBand(rate)

    /** The drawn arrow's rotation in degrees, y-down (negative = up): linear in the rate, ±90 from ±3. */
    fun deg(rate: Double): Float = TrendRate.deg(rate).toFloat()

    /**
     * The band's own angle (0, ±45, ±90; contracts/trend `bands.json` `step`), for places that can only draw pre-made
     * arrows and for [ArrowStyle.STEPPED].
     */
    fun bandDeg(band: Int): Float = DEGREES[band.coerceIn(-3, 3) + 3]

    /**
     * The drawn arrow's angle in [style]: [ArrowStyle.STEPPED] its [band]'s ([bandDeg]), else the [rate]'s ([deg]); the
     * angle a turning mark animates to.
     */
    fun markDeg(
        rate: Double,
        band: Int,
        style: ArrowStyle,
    ): Float = if (style == ArrowStyle.STEPPED) bandDeg(band) else deg(rate)

    fun isDouble(band: Int) = abs(band) == 3

    /**
     * The stacked arrows of a band ([ArrowStyle.STACKED], contracts/trend `bands.json` `stack`): how many (0–3), signed
     * up (+) or down (−).
     */
    fun stack(band: Int): Int = band.coerceIn(-3, 3)

    /**
     * What the layout report writes for the drawn mark of [band] in [style] ("arrow single", "stacked 2 up", "stepped
     * -45", "stepped 90 double").
     */
    fun layoutInfo(
        band: Int,
        style: ArrowStyle,
    ): String =
        when (style) {
            ArrowStyle.TURNING -> {
                if (isDouble(band)) "arrow double" else "arrow single"
            }

            ArrowStyle.STACKED -> {
                val n = stack(band)
                if (n == 0) "stacked 0" else "stacked ${abs(n)} ${if (n > 0) "up" else "down"}"
            }

            ArrowStyle.STEPPED -> {
                "stepped ${bandDeg(band).toInt()}" + if (isDouble(band)) " double" else ""
            }
        }

    /**
     * THE text arrow for a band, for places that can only write text (notification title, alert text), as the Mac menu
     * bar writes them.
     */
    fun symbol(band: Int): String = SYMBOLS[band.coerceIn(-3, 3) + 3]

    /** [symbol] for a band that may be missing: no trend = the "no trend" ring ([TrendMark.RING]), as the card draws it. */
    fun text(band: Int?): String = band?.let(::symbol) ?: TrendMark.RING

    /**
     * The band's Nightscout direction ("FortyFiveUp"; "NONE" without a trend), for the Nightscout upload and the local
     * Nightscout / xDrip web endpoints. The xDrip+ broadcast keeps xDrip+'s own rule (BroadcastPayloads.trendName).
     */
    fun nightscout(band: Int?): String = band?.let { NIGHTSCOUT[it.coerceIn(-3, 3) + 3] } ?: "NONE"

    /** The band's Nightscout trend number (1 = DoubleUp … 4 = Flat … 7 = DoubleDown; 0 without a trend). */
    fun nightscoutTrend(band: Int?): Int = band?.let { 4 - it.coerceIn(-3, 3) } ?: 0

    private val DEGREES = listOf(90f, 90f, 45f, 0f, -45f, -90f, -90f)
    private val SYMBOLS = listOf("⇊", "↓", "↘", "→", "↗", "↑", "⇈")
    private val NIGHTSCOUT = listOf("DoubleDown", "SingleDown", "FortyFiveDown", "Flat", "FortyFiveUp", "SingleUp", "DoubleUp")
}

/**
 * How the drawn trend arrow looks (schema `graph.arrowStyle`, #295): only the look, on every surface that draws the
 * arrow ([ValueGlyphs.trend]); the trend, its band, the words and the text arrows ([TrendAngle.symbol]) are the same.
 * While *Same as your pump* / *Same as your sensor's app* is on, every surface draws [same] ([GraphSettings.arrows]).
 */
enum class ArrowStyle(
    val key: String,
) {
    /** *Precise angle* (the default): one arrow turning with the rate ([TrendAngle.deg]), doubled at ±3. */
    TURNING("turning"),

    /**
     * *45° steps* (FreeStyle Libre's look): the arrow at its band's angle ([TrendAngle.bandDeg]: flat, ±45°, ±90°),
     * doubled at ±3 like the turning arrow (the Libre has no such level; it keeps "very fast" in the picture).
     */
    STEPPED("stepped"),

    /**
     * *Number of arrows* (MiniMed's look): as many straight arrows as the band ([TrendAngle.stack]: 0–3), up when rising,
     * down when falling, nothing when steady.
     */
    STACKED("stacked"),
    ;

    companion object {
        /** A stored value; anything else reads as the default. */
        fun of(key: String?): ArrowStyle = entries.firstOrNull { it.key == key } ?: TURNING

        /** The look of the trend's own device: a [pump]'s arrows (MiniMed's), else a sensor's app's (FreeStyle Libre's). */
        fun same(pump: Boolean): ArrowStyle = if (pump) STACKED else STEPPED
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

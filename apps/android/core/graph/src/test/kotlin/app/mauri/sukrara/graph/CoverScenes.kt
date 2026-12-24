// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpFlow
import app.mauri.sukrara.graph.stats.GlucoseMetrics
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.graph.stats.TimeInRange
import kotlin.math.roundToInt

/** Made-up moments and made-up covers for the tests of [GlucoseCover]. */
internal object CoverScenes {
    class Moment(
        val name: String,
        val model: CardModel,
        val config: GraphConfig = GraphConfig(),
        /** Its value is still current: in colour, with an arrow. */
        val current: Boolean = true,
    )

    private const val MIN = 60L
    private const val HOUR = 3600L

    private val week = TimeInRange(0.004, 0.026, 0.52, 0.22, 0.18, 0.05, coverage = 0.97)
    private val month = TimeInRange(0.006, 0.034, 0.48, 0.20, 0.21, 0.07, coverage = 0.95)

    /** Minutes ago → mg/dL, by straight lines between [knots], a reading every 5 minutes, the newest [ageS] old. */
    private fun readings(
        knots: List<Pair<Int, Int>>,
        rate: Double?,
        ageS: Long,
    ): List<GlucosePoint> =
        (0..knots.first().first step 5).reversed().map { ago ->
            val i = knots.indices.last { knots[it].first >= ago }
            val (t0, v0) = knots[i]
            val (t1, v1) = knots.getOrElse(i + 1) { knots[i] }
            val f = if (t0 == t1) 0f else (t0 - ago).toFloat() / (t0 - t1)
            GlucosePoint(Scenes.NOW - ageS - ago * MIN, (v0 + (v1 - v0) * f).roundToInt(), if (ago == 0) rate else null)
        }

    private val morning = listOf(780 to 118, 640 to 104, 545 to 190, 400 to 108, 300 to 102)
    private val meal = morning + listOf(240 to 112, 160 to 118, 120 to 172, 90 to 186, 60 to 158, 30 to 126, 15 to 115, 0 to 124)
    private val climb = morning + listOf(240 to 110, 130 to 112, 85 to 142, 45 to 182, 20 to 204, 0 to 214)
    private val fast = morning + listOf(240 to 112, 110 to 118, 65 to 160, 35 to 222, 15 to 263, 0 to 288)
    private val dip = morning + listOf(240 to 122, 140 to 168, 55 to 105)
    private val fall = morning + listOf(240 to 122, 130 to 232, 85 to 262, 50 to 240, 25 to 192, 0 to 118)

    val PUMP = PumpCard(Scenes.NOW - MIN, 1.2, rate = 0.85, usual = 0.8, peak = 6.0)

    private fun ending(
        value: Int,
        rate: Double?,
        knots: List<Pair<Int, Int>> = dip,
    ) = readings(knots.dropLastWhile { it.first == 0 } + (0 to value), rate, 30)

    fun model(
        readings: List<GlucosePoint>,
        words: CardWords,
        pump: PumpCard? = PUMP,
        sensor: SensorInfo? = SensorInfo(Scenes.NOW - 48 * HOUR, Scenes.NOW + 300 * HOUR),
    ) = Scenes.model(readings, words, sensor = sensor).copy(
        pump = pump,
        metricsOf = { spec, _ ->
            GlucoseMetrics(if (spec.windowS > 10 * 24 * HOUR) month else week, mean = 141.0, sd = 45.0, readings = 9000)
        },
    )

    /** Every state a cover can be in. */
    fun moments(words: CardWords): List<Moment> {
        fun m(r: List<GlucosePoint>) = model(r, words)
        return listOf(
            Moment("very-low", m(ending(48, -0.7))),
            Moment("low", m(ending(62, -0.8))),
            Moment("in-range", m(readings(meal, 0.9, 30))),
            Moment("high", m(readings(climb, 0.5, 30))),
            Moment("very-high", m(readings(fast, 3.2, 30))),
            Moment("lo", m(ending(39, -1.2))),
            Moment("hi", m(ending(401, 1.6, fast))),
            Moment("three-digits-double", m(readings(fall, -3.3, 30))),
            Moment("mmol", m(ending(187, 0.5, climb)), GraphConfig(unit = GlucoseUnit.MMOL)),
            Moment("stacked", m(readings(fast, 3.2, 30)), GraphConfig(arrows = ArrowStyle.STACKED)),
            Moment("no-trend", m(readings(meal, null, 30))),
            Moment("no-pump", model(readings(meal, 0.9, 30), words, pump = null)),
            Moment(
                "insulin-stopped",
                model(
                    readings(climb, 0.5, 30),
                    words,
                    PUMP.copy(
                        rate = 0.0,
                        flow = PumpFlow.Stopped,
                        states = listOf(PumpCard.State(OverrideKind.Stopped, since = Scenes.NOW - 15 * MIN)),
                    ),
                ),
            ),
            Moment("late", m(readings(meal, 0.9, 3 * MIN))),
            Moment("old", m(readings(meal, 0.9, 11 * MIN)), current = false),
            Moment("no-readings", m(readings(meal, 0.9, 34 * MIN)), current = false),
            Moment("gone", m(readings(meal, 0.9, 5 * HOUR)), current = false),
            Moment("none", m(emptyList()), current = false),
            Moment(
                "warm-up",
                model(
                    readings(meal, 0.9, 95 * MIN),
                    words,
                    sensor = SensorInfo(Scenes.NOW - 20 * MIN, Scenes.NOW + 336 * HOUR, Scenes.NOW + 40 * MIN),
                ),
                current = false,
            ),
            Moment(
                "sensor-ended",
                model(readings(meal, 0.9, 25 * MIN), words, sensor = SensorInfo(Scenes.NOW - 336 * HOUR, Scenes.NOW - 20 * MIN)),
                current = false,
            ),
        )
    }

    /** A current value in every range, from very low to extremely high. */
    fun ranges(words: CardWords): List<Moment> {
        fun m(
            name: String,
            value: Int,
            rate: Double,
            knots: List<Pair<Int, Int>>,
        ) = Moment(name, model(ending(value, rate, knots), words))
        return listOf(
            m("very-low", 48, -0.7, dip),
            m("low", 62, -0.8, dip),
            m("in-range", 124, 0.9, meal),
            m("in-range-upper", 165, 0.5, climb),
            m("high", 214, 0.5, climb),
            m("very-high", 288, 3.2, fast),
            m("extremely-high", 340, 1.6, fast),
        )
    }

    /** A made-up cover, [px] square: shapes in strong colours on a light ground. */
    fun busy(px: Int = 600): Bitmap =
        picture(px, 0xFFF6EFE2.toInt()) { cv, p, s ->
            val inks = intArrayOf(0xFFFF3B6B.toInt(), 0xFFFFD23F.toInt(), 0xFF3BCEAC.toInt(), 0xFF540D6E.toInt(), 0xFF1F75FE.toInt())
            for (i in 0 until 64) {
                val x = (i % 8) * s / 8
                val y = (i / 8) * s / 8
                p.color = inks[(i * 7 + i / 8) % inks.size]
                if (i % 3 == 0) {
                    cv.drawCircle(x + s / 16, y + s / 16, s / 18, p)
                } else {
                    cv.drawRect(x, y, x + s / 8, y + s / (8 + i % 5 * 4), p)
                }
            }
        }

    /** A night with a bright moon where the number stands. */
    fun night(px: Int = 600): Bitmap =
        picture(px, 0xFF0B1020.toInt()) { cv, p, s ->
            p.color = 0xFFE8E4D0.toInt()
            cv.drawCircle(s * 0.68f, s * 0.24f, s * 0.13f, p)
            p.color = 0xFF4A6FA5.toInt()
            p.strokeWidth = s * 0.01f
            for (i in 0 until 9) cv.drawLine(0f, s * (0.56f + 0.05f * i), s, s * (0.54f + 0.05f * i), p)
        }

    fun plain(
        color: Int,
        w: Int = 300,
        h: Int = 300,
    ): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    val WHITE: Bitmap get() = plain(Color.WHITE)

    private fun picture(
        px: Int,
        ground: Int,
        draw: (Canvas, Paint, Float) -> Unit,
    ) = plain(ground, px, px).also { draw(Canvas(it), Paint(Paint.ANTI_ALIAS_FLAG), px.toFloat()) }
}

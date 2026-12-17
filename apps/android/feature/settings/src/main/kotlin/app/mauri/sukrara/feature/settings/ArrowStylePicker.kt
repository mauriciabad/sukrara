// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.annotation.StringRes
import android.graphics.Paint
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.TrendRate
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.RadioRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.graph.ArrowStyle
import app.mauri.sukrara.graph.TrendAngle
import app.mauri.sukrara.graph.ValueGlyphs
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.floor
import kotlin.math.sin

/**
 * THE trend mark of [rate] and [band] in [arrows]' style as the card draws it ([ValueGlyphs.mark]), [size] square, in
 * the text's colour: Sukrara's arrow turns to the new angle with a short spring (in steps: to the band's angle), the
 * stacked arrows grow in and shrink away one by one; the "no trend" ring when [rate] or [band] is null. Reduced motion: drawn still. Decorative.
 */
@Composable
internal fun TrendMarkPicture(
    rate: Double?,
    band: Int?,
    arrows: ArrowStyle,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val reduced = LocalReducedMotion.current
    val target = rate?.let { r -> band?.let { TrendAngle.markDeg(r, it, arrows) } ?: TrendAngle.deg(r) }
    val deg by animateFloatAsState(target ?: 0f, Motion.arrowTurn(reduced), label = "mark-turn")
    val stack by animateFloatAsState(band?.let(TrendAngle::stack)?.toFloat() ?: 0f, Motion.arrowTurn(reduced), label = "mark-stack")
    val ink = MaterialTheme.colorScheme.onSurface.toArgb()
    Canvas(modifier.size(size)) {
        val box = this.size.minDimension
        drawIntoCanvas {
            val cv = it.nativeCanvas
            cv.save()
            cv.translate(this.size.width / 2, this.size.height / 2)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
            ValueGlyphs.mark(cv, rate, band, arrows, box, p, length = box * 1.02f, deg = deg, stack = stack)
            cv.restore()
        }
    }
}

/**
 * The style previews' sweep: one rate moving continuously, `PEAK · sin(2π · phase)` over [PERIOD_MS] (a sine, so it
 * eases into each turn): steady → rising very fast → steady → falling very fast → steady. Its band is what the card would
 * show for it ([TrendRate.bands]: the 0.2 hysteresis and the 2-min hold for ±3) at [READINGS] readings [READING_S]
 * apart per sweep (it stands for 96 min of readings), so *45° steps* and *Number of arrows* change exactly where the
 * card would while Sukrara's arrow turns smoothly. Reduced motion: still at [STILL] (rising fast, between the steps' ↗
 * and ↑). The Mac's `ArrowSweep`.
 */
internal object ArrowSweep {
    const val PERIOD_MS = 8000
    const val PEAK = 3.6
    const val STILL = 2.4
    const val READINGS = 240
    const val READING_S = 24L

    /** Where the sweep starts on opening: at [STILL] rising, the picture reduced motion keeps. */
    val START: Float = (asin(STILL / PEAK) / (2 * PI)).toFloat()

    /** The rate at [phase] (cycles; only its fraction counts), mg/dL/min. */
    fun rate(phase: Double): Double = PEAK * sin(2 * PI * phase)

    /** The card's band at each reading of one sweep (the second of two, so the hysteresis carries over its start). */
    private val bands: List<Int> by lazy {
        val n = 2 * READINGS
        TrendRate
            .bands(List(n) { it * READING_S }, List(n) { rate(it.toDouble() / READINGS) })
            .drop(READINGS)
            .map { it ?: 0 }
    }

    /** The band at [phase]: the newest reading's. */
    fun band(phase: Double): Int = bands[((phase - floor(phase)) * READINGS).toInt().coerceIn(0, READINGS - 1)]
}

/**
 * The [ArrowSweep] in [arrows]' style as the card draws it ([ValueGlyphs.mark]), [size] square, in the text's colour: the
 * rate is read at draw time ([phase], cycles), so only the canvas redraws each frame; the band's changes turn the arrow
 * in steps and grow / shrink the stacked arrows with the card's spring. Decorative.
 */
@Composable
private fun SweepMarkPicture(
    phase: () -> Float,
    arrows: ArrowStyle,
    size: Dp,
) {
    val band by remember { derivedStateOf { ArrowSweep.band(phase().toDouble()) } }
    val stepped by animateFloatAsState(TrendAngle.bandDeg(band), Motion.arrowTurn(), label = "sweep-step")
    val stack by animateFloatAsState(TrendAngle.stack(band).toFloat(), Motion.arrowTurn(), label = "sweep-stack")
    val ink = MaterialTheme.colorScheme.onSurface.toArgb()
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    Canvas(Modifier.size(size)) {
        val box = this.size.minDimension
        val rate = ArrowSweep.rate(phase().toDouble())
        val deg = if (arrows == ArrowStyle.STEPPED) stepped else TrendAngle.deg(rate)
        paint.color = ink
        drawIntoCanvas {
            val cv = it.nativeCanvas
            cv.save()
            cv.translate(this.size.width / 2, this.size.height / 2)
            ValueGlyphs.mark(cv, rate, band, arrows, box, paint, length = box * 1.02f, deg = deg, stack = stack)
            cv.restore()
        }
    }
}

/**
 * *How the arrow looks* on Readings › Trend arrow (schema `graph.arrowStyle`, #295): the arrow turning with the trend's
 * rate, in 45° steps (the band's angle, the Libre's look) or as many arrows as the band (0–3, none when steady, MiniMed's
 * look). Every choice shows its live preview, the renderer's mark following one rate that sweeps continuously through a
 * rise and a fall, in step with the others ([ArrowSweep]; reduced motion and [greyed]: still, rising fast). [arrows] =
 * the look in use. [greyed]: the parent above, or a follower mirroring the wearer's.
 */
@Composable
internal fun ArrowStyleGroup(
    arrows: ArrowStyle,
    onChoose: (ArrowStyle) -> Unit,
    greyed: Greyed?,
) {
    val still = LocalReducedMotion.current || greyed != null
    val phase: (() -> Float)? =
        if (still) {
            null
        } else {
            val sweep =
                rememberInfiniteTransition(label = "arrow-style").animateFloat(
                    ArrowSweep.START,
                    ArrowSweep.START + 1f,
                    infiniteRepeatable(tween(ArrowSweep.PERIOD_MS, easing = LinearEasing)),
                    label = "arrow-style-sweep",
                )
            remember(sweep) { { sweep.value } }
        }
    SettingsGroup(Modifier.selectableGroup(), title = stringResource(R.string.st_arrow_style), greyedAbove = greyed) {
        for (a in ArrowStyle.entries) {
            val summary =
                when (a) {
                    ArrowStyle.TURNING -> R.string.st_arrow_style_turning_summary
                    ArrowStyle.STEPPED -> R.string.st_arrow_style_stepped_summary
                    ArrowStyle.STACKED -> R.string.st_arrow_style_stacked_summary
                }
            RadioRow(
                stringResource(arrowStyleName(a)),
                a == arrows,
                { onChoose(a) },
                summary = stringResource(summary),
                mark = if (a == ArrowStyle.TURNING) stringResource(R.string.st_recommended) else null,
                leading = {
                    if (phase != null) {
                        SweepMarkPicture(phase, a, 28.dp)
                    } else {
                        TrendMarkPicture(ArrowSweep.STILL, TrendRate.plainBand(ArrowSweep.STILL), a, 28.dp)
                    }
                },
            )
        }
    }
}

/** *How the arrow looks*' choices by name. */
@StringRes
internal fun arrowStyleName(a: ArrowStyle): Int =
    when (a) {
        ArrowStyle.TURNING -> R.string.st_arrow_style_turning
        ArrowStyle.STEPPED -> R.string.st_arrow_style_stepped
        ArrowStyle.STACKED -> R.string.st_arrow_style_stacked
    }

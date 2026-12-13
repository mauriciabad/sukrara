// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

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
import androidx.compose.runtime.getValue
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
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.RadioRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.graph.ArrowStyle
import app.mauri.sukrara.graph.TrendAngle
import app.mauri.sukrara.graph.ValueGlyphs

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
 * The rates the style previews step through (mg/dL/min), one every [PREVIEW_STEP_MS]: rising fast first, each band up
 * and down (steady, which stacked arrows draw as nothing, is left out so every preview always shows its arrows; 1.1 and
 * 2.4 sit between the steps, so the turning arrow and the one in steps differ). The Mac's ArrowStylePreview.rates.
 */
private val PREVIEW_RATES = doubleArrayOf(2.4, 3.4, 2.4, 1.1, -1.1, -2.4, -3.4, -2.4, -1.1, 1.1)
private const val PREVIEW_STEP_MS = 1200

/**
 * *Arrow style* on Settings › Readings (schema `graph.arrowStyle`, #295): Sukrara's arrow turning with the trend's
 * rate, stacked arrows (0–3 by the band, none when steady, MiniMed's look) or the arrow in 45° steps (the band's
 * angle, the Libre's look). Every choice shows its live preview, the
 * renderer's mark stepping through a rise and a fall in step with the others (reduced motion: still, rising fast);
 * [readOnly] = a follower mirroring the wearer's (the page's note says where to change it).
 */
@Composable
internal fun ArrowStyleGroup(
    arrows: ArrowStyle,
    onChoose: (ArrowStyle) -> Unit,
    readOnly: Boolean,
) {
    val reduced = LocalReducedMotion.current
    val steps =
        rememberInfiniteTransition(label = "arrow-style").animateFloat(
            0f,
            PREVIEW_RATES.size.toFloat(),
            infiniteRepeatable(tween(PREVIEW_RATES.size * PREVIEW_STEP_MS, easing = LinearEasing)),
            label = "arrow-style-step",
        )
    val rate = if (reduced) PREVIEW_RATES[0] else PREVIEW_RATES[steps.value.toInt().coerceIn(0, PREVIEW_RATES.size - 1)]
    val band = TrendRate.plainBand(rate)
    SettingsGroup(Modifier.selectableGroup(), title = stringResource(R.string.st_arrow_style)) {
        for (a in ArrowStyle.entries) {
            val (title, summary) =
                when (a) {
                    ArrowStyle.TURNING -> R.string.st_arrow_style_turning to R.string.st_arrow_style_turning_summary
                    ArrowStyle.STACKED -> R.string.st_arrow_style_stacked to R.string.st_arrow_style_stacked_summary
                    ArrowStyle.STEPPED -> R.string.st_arrow_style_stepped to R.string.st_arrow_style_stepped_summary
                }
            RadioRow(
                stringResource(title),
                a == arrows,
                { onChoose(a) },
                summary = stringResource(summary),
                enabled = !readOnly,
                leading = { TrendMarkPicture(rate, band, a, 28.dp) },
            )
        }
    }
    FooterText(stringResource(R.string.st_arrow_style_footer))
}

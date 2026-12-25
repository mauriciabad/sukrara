// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.lock

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withClip
import app.mauri.sukrara.core.model.LockBackground
import app.mauri.sukrara.core.model.LockLook
import app.mauri.sukrara.feature.settings.LocalExampleQuiet
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.LockWidgetArt
import app.mauri.sukrara.graph.SystemColors
import kotlin.math.roundToInt
import app.mauri.sukrara.core.designsystem.R as DsR

/** The picture's part of the screen, dp: a phone's width, from above the lock icon to below the widget. */
private const val SCREEN_W = 411f
private const val SCREEN_H = 248f
private const val ABOVE = 24f

/** The lock icon: 76 dp, in the middle of the widget's first row (`LockHole.centred`). */
private const val ICON = 76f

/**
 * The lock screen's lower part with the widget in [look], as a phone draws it: the example's day by the widget's own
 * drawing ([ExampleCard.lockWidget]) over what System UI's module puts behind it ([LockWidgetArt]), on a wallpaper of two
 * colours, around the fingerprint icon. [pump]: with a pump's active insulin. Decorative: the choice's name says it.
 */
@Composable
internal fun LockLookPicture(
    look: LockLook,
    config: GraphConfig,
    pump: Boolean,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    val words = remember(resources) { CardWords.of(resources) }
    val quiet = LocalExampleQuiet.current
    val night = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val dark = look.appearance.dark(night)
    val fingerprint = painterResource(DsR.drawable.ds_ic_fingerprint)
    val surface = SystemColors.surfaceContainerHigh(LocalContext.current, dark = true)
    Spacer(
        modifier
            .fillMaxWidth()
            .aspectRatio(SCREEN_W / SCREEN_H)
            .clip(RoundedCornerShape(12.dp))
            .drawWithCache {
                val d = size.width / SCREEN_W
                val behind =
                    behind(
                        size.width.roundToInt().coerceAtLeast(1),
                        size.height.roundToInt().coerceAtLeast(1),
                        d,
                        look.background,
                        dark,
                        surface,
                    )
                val widget = ExampleCard.lockWidget(d, pump, look, dark, config, words, CardSurface.SETTINGS_EXAMPLE, quiet)
                val icon = Offset(size.width / 2, (ABOVE + ICON / 2) * d)
                onDrawBehind {
                    drawImage(behind.asImageBitmap())
                    drawImage(widget.asImageBitmap(), Offset((size.width - widget.width) / 2, ABOVE * d))
                    // the fingerprint icon is System UI's own, over the widget: it follows the phone's theme, not the look
                    drawCircle(if (night) Color(surface) else Color(LockWidgetArt.LIGHT), ICON / 2 * d, icon)
                    val glyph = ICON * 0.5f * d
                    translate(icon.x - glyph / 2, icon.y - glyph / 2) {
                        with(
                            fingerprint,
                        ) { draw(Size(glyph, glyph), colorFilter = ColorFilter.tint(if (night) Color.White else Color.Black)) }
                    }
                }
            },
    )
}

/** The wallpaper with what [background] puts behind the widget, [w] × [h] px. */
private fun behind(
    w: Int,
    h: Int,
    d: Float,
    background: LockBackground,
    dark: Boolean,
    darkSurface: Int,
): Bitmap {
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val cv = Canvas(bmp)
    wallpaper(cv, w.toFloat(), h.toFloat())
    val side = (SCREEN_W - ExampleCard.LOCK_W) / 2 * d
    val box = RectF(side, ABOVE * d, w - side, (ABOVE + ExampleCard.LOCK_H) * d)
    val radius = LockWidgetArt.RADIUS_DP * d
    when (background) {
        LockBackground.NONE, LockBackground.SHADOW -> {
            Unit
        }

        LockBackground.DIM -> {
            // it starts above the picture and ends at the bottom of the screen, below the shortcuts
            val top = (ABOVE - LockWidgetArt.DIM_ABOVE_DP) * d
            cv.translate(0f, top)
            val height = (LockWidgetArt.DIM_ABOVE_DP + ExampleCard.LOCK_H + BELOW_DP) * d
            cv.drawRect(0f, 0f, w.toFloat(), height, Paint().apply { shader = LockWidgetArt.dim(dark, height) })
            cv.translate(0f, -top)
        }

        LockBackground.CARD -> {
            cv.drawRoundRect(box, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = LockWidgetArt.card(dark, darkSurface) })
        }

        LockBackground.FROSTED -> {
            // the blur: the wallpaper drawn tiny and stretched back
            val step = LockWidgetArt.BLUR_DP * d
            val small =
                Bitmap.createBitmap(
                    (w / step).roundToInt().coerceAtLeast(2),
                    (h / step).roundToInt().coerceAtLeast(2),
                    Bitmap.Config.ARGB_8888,
                )
            wallpaper(Canvas(small), small.width.toFloat(), small.height.toFloat())
            cv.withClip(Path().apply { addRoundRect(box, radius, radius, Path.Direction.CW) }) {
                drawBitmap(small, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                drawColor(LockWidgetArt.frost(dark))
            }
            small.recycle()
        }
    }
    return bmp
}

/** From the widget to the bottom of the screen: the shortcuts and their margins. */
private const val BELOW_DP = 88f

/** A plain wallpaper: a sky over two hills, light and dark parts under the widget, as a photo has. */
private fun wallpaper(
    cv: Canvas,
    w: Float,
    h: Float,
) {
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.shader = LinearGradient(0f, 0f, 0f, h, 0xFF7FA3BF.toInt(), 0xFFE3C9A8.toInt(), Shader.TileMode.CLAMP)
    cv.drawRect(0f, 0f, w, h, p)
    p.shader = null

    fun hill(
        color: Int,
        left: Float,
        top: Float,
        right: Float,
    ) {
        p.color = color
        cv.drawPath(
            Path().apply {
                moveTo(0f, h * left)
                quadTo(w * 0.5f, h * top, w, h * right)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            },
            p,
        )
    }
    hill(0xFF7E9A86.toInt(), 0.45f, 0.2f, 0.85f)
    hill(0xFF3E5F5B.toInt(), 1.05f, 0.75f, 0.5f)
}

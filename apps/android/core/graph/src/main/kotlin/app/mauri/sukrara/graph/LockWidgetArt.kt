// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import app.mauri.sukrara.core.model.LockBackground
import app.mauri.sukrara.core.model.LockLook

/**
 * THE drawing of the lock-screen widget (#66, docs/17), for the widget itself (`:widgets`), what System UI's module puts
 * behind it (`:monitor`) and the pictures of its looks on Settings › Lock screen: the card's pieces around the lock icon
 * ([image]) and the colours of each [LockBackground].
 */
object LockWidgetArt {
    /** The corners of the card and the frosted glass, where System UI doesn't say the notifications'. */
    const val RADIUS_DP = 28f

    /** The frosted glass's blur. */
    const val BLUR_DP = 24f

    /** The dim starts this far above the widget. */
    const val DIM_ABOVE_DP = 64f

    /** The home widgets' light background (the light look's card and tint). */
    val LIGHT: Int = GraphPalette.of(false).bg

    /** The card behind it, a little see-through: the phone's dark surface ([darkSurface]), or the light background. */
    fun card(
        dark: Boolean,
        darkSurface: Int,
    ): Int = ColorUtils.setAlphaComponent(if (dark) darkSurface else LIGHT, 0xE0)

    /** The tint over the blurred wallpaper. Dark: black 35 %; light: the home widgets' background 60 %. */
    fun frost(dark: Boolean): Int = if (dark) 0x59000000 else ColorUtils.setAlphaComponent(LIGHT, 0x99)

    /**
     * The dim over [height] px, to the bottom of the screen: Material's gradient scrim (dark end 60 %, its middle 3/10
     * towards the dark end, fading to 0); white on the light look.
     */
    fun dim(
        dark: Boolean,
        height: Float,
    ): Shader {
        val rgb = if (dark) 0 else 0xFFFFFF
        return LinearGradient(
            0f,
            0f,
            0f,
            height,
            intArrayOf(rgb, 0x4D000000 or rgb, 0x99000000.toInt() or rgb),
            floatArrayOf(0f, 0.35f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    /**
     * The widget's own picture, [w] × [h] px at [d] px per dp: [model]'s card around the lock icon [hole], in the palette
     * of [look]'s appearance ([dark]) on a transparent background, with the shadow when that's its background.
     */
    fun image(
        w: Int,
        h: Int,
        d: Float,
        hole: LockHole,
        model: CardModel,
        style: CardStyle,
        look: LockLook,
        dark: Boolean,
        surface: CardSurface,
        fontScale: Float = 1f,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        // transparent: the halo of the chart's end dot takes the background colour
        val palette = GraphPalette.of(dark).copy(bg = 0)
        for ((part, box) in lockWidgetBoxes(w.toFloat(), h.toFloat(), hole, d, look.background.boxed)) {
            canvas.save()
            canvas.translate(box.left, box.top)
            canvas.clipRect(0f, 0f, box.width(), box.height())
            try {
                GlucoseCard.draw(canvas, box.width(), box.height(), model, style, palette, d, surface, part, fontScale = fontScale)
            } finally {
                canvas.restore()
            }
        }
        return if (look.background == LockBackground.SHADOW) withShadow(bmp, d, dark) else bmp
    }

    /**
     * Text protection without a box: a soft shadow around everything drawn (the content's alpha, blurred), like the one
     * System UI puts under the lock screen's clock. Dark behind light content, a white glow behind dark content.
     */
    private fun withShadow(
        src: Bitmap,
        d: Float,
        dark: Boolean,
    ): Bitmap {
        val offset = IntArray(2)
        val mask = src.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(5 * d, BlurMaskFilter.Blur.NORMAL) }, offset)
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out)
        val paint = Paint().apply { color = if (dark) 0x99000000.toInt() else 0xB3FFFFFF.toInt() }
        // twice: the blur spreads the alpha thin, one pass is too faint behind thin lines
        repeat(2) { cv.drawBitmap(mask, offset[0].toFloat(), offset[1].toFloat() + 0.5f * d, paint) }
        cv.drawBitmap(src, 0f, 0f, null)
        mask.recycle()
        src.recycle()
        return out
    }
}

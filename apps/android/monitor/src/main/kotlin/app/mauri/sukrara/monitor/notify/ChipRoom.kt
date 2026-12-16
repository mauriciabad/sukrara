// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.notify

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import android.hardware.display.DisplayManager
import android.text.TextPaint
import android.util.TypedValue
import android.view.Display
import app.mauri.sukrara.graph.ArrowStyle
import app.mauri.sukrara.graph.GlucoseLook
import app.mauri.sukrara.graph.ValueGlyphs
import app.mauri.sukrara.monitor.systemui.SystemUi
import kotlin.math.min

/**
 * What fits in the Live Update's chip (docs/05 "Live Update chip"). System UI doesn't cut a chip's text: one wider than
 * its limit, or than what the clock leaves of the bar's start side, isn't drawn at all (`ChipContent`,
 * `hideTextIfDoesNotFit`), and the trend arrow stays alone, without the glucose. So the text is measured here as System UI
 * measures it, and a shorter one goes out when it wouldn't fit ([pick]). Widths in dp, checked on Android 17's emulator
 * at every text size.
 */
internal object ChipRoom {
    /** System UI's limit on a phone (`ongoing_activity_chip_max_text_width`, Android 16 and 17); a tablet's is wider. */
    const val MAX = 74f

    /** Kept free: rounding, a font or a bar a little different. */
    const val SLACK = 4f

    /** The chip around its text: the icon, the sides, the text's end. */
    private const val CHIP = 32f

    /** From the bar's edge to the clock and from the clock to the chip, together, without rounded corners. */
    private const val CLOCK_GAPS = 28f

    /** What rounded corners add before the clock (`rounded_corner_content_padding`), where System UI's isn't known. */
    private const val CORNER = 20f

    /** The bar's halves aren't quite even: how much before the middle the clock's one may end. */
    private const val MIDDLE = 12f

    /** The widest clock (the bar's has no AM / PM). */
    private const val CLOCK = "20:08"

    /** [icon]'s size and the part of it that is never cut. */
    const val ICON_PX = 144
    const val ICON_SEEN = 0.65f

    /** The chip's and the clock's text size. */
    private const val TEXT_SP = 14f

    /** The first of [forms] (what the chip should say, down to the least it may say) no wider than [room]; null = none. */
    fun pick(
        forms: List<String>,
        room: Float,
        measure: (String) -> Float,
    ): String? = forms.firstOrNull { measure(it) <= room }

    /**
     * The widest text drawn beside a clock [clock] wide on a screen [screen] wide with rounded corners' padding [corner],
     * its camera (if any) from [camera].first to [camera].second, where System UI's limit is [limit].
     */
    fun room(
        screen: Float,
        clock: Float,
        corner: Float = CORNER,
        camera: Pair<Float, Float>? = null,
        limit: Float = MAX,
    ): Float {
        // a camera in the corner pushes the bar's content past it; one further on ends the clock's side
        val inCorner = camera?.takeIf { it.first < screen / 4 }?.second
        val start = inCorner ?: corner
        val end = min((screen + (inCorner ?: 0f)) / 2 - MIDDLE, camera?.first?.takeIf { inCorner == null } ?: screen)
        return min(min(MAX, limit), end - start - CLOCK_GAPS - clock - CHIP) - SLACK
    }

    /** [pick] on this phone with its text size, display size and font now; the shortest form if it can't be measured. */
    fun fit(
        context: Context,
        forms: List<String>,
    ): String? = runCatching { measured(context, forms) }.getOrElse { forms.last() }

    private fun measured(
        context: Context,
        forms: List<String>,
    ): String? {
        val dm = context.resources.displayMetrics
        val paints = paints(context)
        val measure = { s: String -> paints.maxOf { it.measureText(s) } / dm.density }
        val camera =
            runCatching { context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) }
                .getOrNull()
                ?.cutout
                ?.boundingRectTop
                ?.takeUnless { it.isEmpty }
        val room =
            room(
                // the narrower side: the phone held upright
                screen = min(dm.widthPixels, dm.heightPixels) / dm.density,
                clock = measure(CLOCK),
                corner = systemUi(context, "rounded_corner_content_padding") ?: CORNER,
                camera = camera?.let { it.left / dm.density to it.right / dm.density },
                limit = systemUi(context, "ongoing_activity_chip_max_text_width") ?: MAX,
            )
        return pick(forms, room, measure)
    }

    /**
     * The chip's icon when no text fits: the number with its arrow ([ValueGlyphs.icon]) in the middle [ICON_SEEN] of the
     * square. System UI enlarges an icon with the text size but not the box that cuts it, and keeps the box of the old
     * display size for a while after a change: a digit at the edge would go.
     */
    fun icon(
        look: GlucoseLook,
        arrows: ArrowStyle,
    ): Bitmap {
        val number = ValueGlyphs.icon(look, arrows, (ICON_PX * ICON_SEEN).toInt())
        val margin = (ICON_PX - number.width) / 2f
        return Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ALPHA_8).also { Canvas(it).drawBitmap(number, margin, margin, null) }
    }

    /** One of System UI's own sizes on this phone (dp); null when it has none by that name. */
    @SuppressLint("DiscouragedApi")
    private fun systemUi(
        context: Context,
        name: String,
    ): Float? =
        runCatching {
            val res = context.packageManager.getResourcesForApplication(SystemUi.PACKAGE)
            res.getDimension(res.getIdentifier(name, "dimen", SystemUi.PACKAGE)) / res.displayMetrics.density
        }.getOrNull()

    /**
     * The chip's text style (`labelLargeEmphasized` of System UI's theme): its family (the system's font where a phone
     * has none by that name) in its own weight (Android 16) and semi-bold (Android 17), heavier with *Bold text*. The
     * wider one counts.
     */
    private fun paints(context: Context): List<TextPaint> {
        val res = context.resources
        val family = Typeface.create("variable-label-large-emphasized", Typeface.NORMAL)
        val bolder = res.configuration.fontWeightAdjustment.takeIf { it in 1..400 } ?: 0
        return listOf(family, Typeface.create(family, 600 + bolder, false)).map {
            TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
                typeface = it
                textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, TEXT_SP, res.displayMetrics)
            }
        }
    }
}

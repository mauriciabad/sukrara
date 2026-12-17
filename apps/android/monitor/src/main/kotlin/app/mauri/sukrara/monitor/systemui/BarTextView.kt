// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.systemui

import android.graphics.drawable.Drawable
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.DynamicDrawableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.ImageSpan
import android.text.style.StrikethroughSpan
import android.view.Gravity
import android.widget.TextView
import app.mauri.sukrara.graph.BarParts
import kotlin.math.ceil

/**
 * The status bar's text as one text view (#315): the parts stand as close as in plain text, and the view is as wide as
 * the widest text a reading brings, so the clock and the icons beside it never move. The spare room is at the end that
 * faces the middle of the screen: after the clock the text starts right after it; before the clock or beside the icons
 * it ends right before them.
 */
object BarTextView {
    /**
     * Digits all as wide ("98" as "95"), one line, no room above or below. Not `singleLine`: that lays the text out in an
     * endless line and scrolls to its end only when it draws.
     */
    fun prepare(view: TextView) {
        view.maxLines = 1
        view.setHorizontallyScrolling(false)
        view.includeFontPadding = false
        view.fontFeatureSettings = "tnum"
    }

    /**
     * Writes [parts] in [view]: the glucose and its sign in [glucose], active insulin in [ink] (the bar's own), a struck
     * number at half strength. [widest] = the widest text ([BarParts.widest]), [end] = what it stands beside is at its
     * end. [sign]: what draws a mark, in the colour given.
     */
    fun write(
        view: TextView,
        parts: BarParts,
        widest: BarParts,
        glucose: Int,
        ink: Int,
        end: Boolean,
        sign: (BarParts.Mark, Int) -> Drawable?,
    ) {
        val struck = parts.parts.any { it is BarParts.Word && !it.insulin && it.struck }
        val room = ceil(Layout.getDesiredWidth(spans(widest, view, ink, ink, struck = false, sign), view.paint)).toInt()
        view.minWidth = room + view.paddingLeft + view.paddingRight
        view.gravity = Gravity.CENTER_VERTICAL or if (end) Gravity.END else Gravity.START
        view.text = spans(parts, view, glucose, ink, struck, sign)
    }

    private fun spans(
        parts: BarParts,
        view: TextView,
        glucose: Int,
        ink: Int,
        struck: Boolean,
        sign: (BarParts.Mark, Int) -> Drawable?,
    ): CharSequence =
        SpannableStringBuilder().apply {
            for (piece in parts.pieces()) {
                val at = length
                append(piece.text)

                fun span(what: Any) = setSpan(what, at, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                when (val p = piece.part) {
                    is BarParts.Word -> {
                        if (p.struck) span(StrikethroughSpan())
                        val color = if (p.insulin) ink else glucose
                        span(ForegroundColorSpan(if (p.struck) half(color) else color))
                    }

                    is BarParts.Sign -> {
                        sign(p.mark, if (struck) half(glucose) else glucose)?.let { d ->
                            val size = (view.textSize * if (p.mark in IN_LINE) 0.95f else 1.05f).toInt()
                            d.setBounds(0, 0, size, size)
                            span(ImageSpan(d, DynamicDrawableSpan.ALIGN_CENTER))
                        }
                    }

                    null -> {}
                }
            }
        }

    private val IN_LINE = setOf(BarParts.Mark.ARROW, BarParts.Mark.RING)

    /** [color] at half strength. */
    private fun half(color: Int) = (color and 0xFFFFFF) or (((color ushr 24) / 2) shl 24)
}

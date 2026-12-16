// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * *Arrow style › Number of arrows* ([ArrowStyle.STACKED]): up to three straight arrows side by side, each Sukrara's own
 * arrow ([ValueGlyphs.arrow]) at its size, always as close as their tips touch (the owner's pick, #315). The geometry is
 * contracts/trend `bands.json` `stack`, in units of the arrow's size (the Mac's `ArrowStack` the same).
 */
internal object ArrowStack {
    const val LENGTH = 0.88f
    const val HEAD_WIDTH = 0.60f
    const val HEAD_LENGTH = 0.40f
    const val NOTCH = 0.75f
    const val SHAFT = 0.14f

    /** From arrow to arrow, as a share of the head's width. */
    const val PITCH = 0.76f

    /** What the head's length and the shaft lose as the heads narrow in a tight room. */
    const val NARROW_LENGTH = 0.11f
    const val NARROW_SHAFT = 0.04f

    /** One group's measures, in the size's unit. */
    data class Plan(
        val head: Float,
        val pitch: Float,
        val headLength: Float,
        val shaft: Float,
        val width: Float,
    )

    /**
     * [n] arrows (a fraction while the count changes) of [size] in [room]: at their full size, or where the group is
     * wider than the room with narrower heads that fill it, never shorter.
     */
    fun plan(
        n: Float,
        size: Float,
        room: Float,
    ): Plan {
        val full = HEAD_WIDTH * size
        val k = 1 + (max(n, 1f) - 1) * PITCH
        val head = min(full, max(0f, room) / k)
        val lost = 1 - head / max(full, 0.0001f)
        return Plan(head, PITCH * head, (HEAD_LENGTH - NARROW_LENGTH * lost) * size, (SHAFT - NARROW_SHAFT * lost) * size, head * k)
    }

    /**
     * [n] arrows' one outline, the first one's axis at 0, pointing up (y-down): neighbouring heads meet at the middle
     * between them, so nothing overlaps.
     */
    private fun path(
        n: Int,
        p: Plan,
        size: Float,
    ): Path {
        val hw = p.head / 2
        val sw = p.shaft / 2
        val half = p.pitch / 2
        val tip = -LENGTH * size / 2
        val barb = tip + p.headLength
        val inner = tip + p.headLength * NOTCH

        // the head's upper edge and its lower one at [dx] from its axis
        fun upper(dx: Float) = tip + (barb - tip) * dx / hw

        fun lower(dx: Float) = inner + (barb - inner) * dx / hw
        return Path().apply {
            moveTo(-hw, barb)
            for (i in 0 until n) {
                val x = i * p.pitch
                if (i > 0) lineTo(x - half, upper(half))
                lineTo(x, tip)
            }
            lineTo((n - 1) * p.pitch + hw, barb)
            for (i in n - 1 downTo 0) {
                val x = i * p.pitch
                lineTo(x + sw, lower(sw))
                lineTo(x + sw, -tip)
                lineTo(x - sw, -tip)
                lineTo(x - sw, lower(sw))
                if (i > 0) lineTo(x - half, lower(half))
            }
            close()
        }
    }

    /**
     * Draws [count] arrows (signed: + up, − down; none at 0) centred at the origin (y-down); a fraction grows the last one
     * in its place (the count while it changes).
     */
    fun draw(
        cv: Canvas,
        count: Float,
        size: Float,
        room: Float,
        paint: Paint,
    ) {
        val n = min(3f, abs(count))
        if (n <= 0.01f || size <= 0f) return
        val p = plan(n, size, room)
        val whole = (n + 0.001f).toInt()
        val part = n - whole
        val fill = Paint(paint).apply { style = Paint.Style.FILL }
        cv.save()
        if (count < 0) cv.scale(1f, -1f)
        cv.translate(-(max(n, 1f) - 1) * p.pitch / 2, 0f)
        if (whole > 0) cv.drawPath(path(whole, p, size), fill)
        if (part > 0.01f) {
            cv.translate(whole * p.pitch, 0f)
            cv.scale(part, part)
            cv.drawPath(path(1, p, size), fill)
        }
        cv.restore()
    }
}

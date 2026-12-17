// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.systemui

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.graph.BarInsulin
import app.mauri.sukrara.graph.BarParts
import app.mauri.sukrara.graph.BarText
import app.mauri.sukrara.graph.GlucoseLook
import app.mauri.sukrara.graph.stats.Bands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * The status bar's text as System UI lays it out (#315; the owner: no gaps, nothing beside it moves): one width for every
 * reading, the text always as far from what it stands beside.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rUS-w411dp-h891dp-420dpi")
class BarTextViewTest {
    private val now = 1_800_000_000L

    private fun look(
        mgdl: Int,
        ageS: Long = 30,
        unit: GlucoseUnit,
    ): GlucoseLook = HookText.face(HookState(true, "", true, true, Bands(), mgdl, now - ageS, 1.2, 1, unit = unit), now)

    /** The view with [parts] in it, measured as the clock's neighbour is: its width, and the text's two ends in it. */
    private fun laid(
        parts: BarParts,
        widest: BarParts,
        end: Boolean,
    ): Triple<Int, Float, Float> {
        val ctx = RuntimeEnvironment.getApplication()
        val v = TextView(ctx)
        v.textSize = 14f
        BarTextView.prepare(v)
        if (end) v.setPadding(0, 0, PAD, 0) else v.setPadding(PAD, 0, 0, 0)
        BarTextView.write(v, parts, widest, Color.WHITE, Color.WHITE, end) { _, c -> ColorDrawable(c) }
        FrameLayout(ctx).addView(v, FrameLayout.LayoutParams.WRAP_CONTENT, 100)
        val any = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        v.measure(any, View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, v.measuredWidth, 100)
        return Triple(v.width, v.totalPaddingLeft + v.layout.getLineLeft(0), v.totalPaddingLeft + v.layout.getLineRight(0))
    }

    @Test fun `every reading has one width, and the text keeps its distance to what it stands beside`() {
        for (unit in GlucoseUnit.entries) {
            for (shows in listOf(BarText.WITH_INSULIN, BarText.INSULIN_FIRST)) {
                for (end in listOf(false, true)) {
                    val states =
                        listOf(98, 101, 188, 388).flatMap { g ->
                            listOf(0.4, 12.5, 2.4).map { look(g, unit = unit) to BarInsulin(it) }
                        } +
                            listOf(
                                look(101, unit = unit) to BarInsulin(null),
                                look(101, ageS = 25 * 60, unit = unit) to BarInsulin(2.4),
                                look(101, ageS = 6 * 60, unit = unit) to BarInsulin(2.4, old = true),
                            )
                    val widths = mutableSetOf<Int>()
                    val distances = mutableListOf<Float>()
                    for ((l, insulin) in states) {
                        val (w, left, right) = laid(BarParts.of(l, insulin, shows), BarParts.widest(unit, insulin, shows), end)
                        widths += w
                        distances += if (end) w - right else left
                        assertTrue("$unit $shows $end: the text is inside", left >= 0 && right <= w + 1)
                    }
                    assertEquals("$unit $shows $end: $widths", 1, widths.size)
                    assertTrue("$unit $shows $end: $distances", distances.all { abs(it - distances.first()) < 1.5f })
                }
            }
        }
    }

    @Test fun `it stands on the side it is attached to`() {
        val v = TextView(RuntimeEnvironment.getApplication())
        val parts = BarParts(listOf(BarParts.Word("98")))
        BarTextView.write(v, parts, parts, Color.WHITE, Color.WHITE, end = true) { _, _ -> null }
        assertEquals(Gravity.END or Gravity.CENTER_VERTICAL, v.gravity)
        BarTextView.write(v, parts, parts, Color.WHITE, Color.WHITE, end = false) { _, _ -> null }
        assertEquals(Gravity.START or Gravity.CENTER_VERTICAL, v.gravity)
    }

    private companion object {
        const val PAD = 10
    }
}

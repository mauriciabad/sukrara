// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import androidx.annotation.DrawableRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import app.mauri.sukrara.core.graph.R
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpSets

/** Our own drawings of the sets (contracts/pump/sets.json `looks`, drawn by tools/looks). */
object SetLook {
    private val DRAWABLES: Map<String, Int> =
        mapOf(
            "angled" to R.drawable.pump_look_angled,
            "angled-window" to R.drawable.pump_look_angled_window,
            "bell-blue" to R.drawable.pump_look_bell_blue,
            "bell-clear" to R.drawable.pump_look_bell_clear,
            "clip" to R.drawable.pump_look_clip,
            "grip" to R.drawable.pump_look_grip,
            "patch-button" to R.drawable.pump_look_patch_button,
            "patch-cartridge" to R.drawable.pump_look_patch_cartridge,
            "patch-ribs" to R.drawable.pump_look_patch_ribs,
            "patch-small" to R.drawable.pump_look_patch_small,
            "patch-smooth" to R.drawable.pump_look_patch_smooth,
            "patch-tube" to R.drawable.pump_look_patch_tube,
            "patch-window" to R.drawable.pump_look_patch_window,
            "pod" to R.drawable.pump_look_pod,
            "round" to R.drawable.pump_look_round,
            "short-tube" to R.drawable.pump_look_short_tube,
            "spin" to R.drawable.pump_look_spin,
            "steel" to R.drawable.pump_look_steel,
            "steel-tail" to R.drawable.pump_look_steel_tail,
            "tower" to R.drawable.pump_look_tower,
            "wings" to R.drawable.pump_look_wings,
        )

    /** The drawing called [look]; null = none by that name. */
    @DrawableRes
    fun drawable(look: String?): Int? = DRAWABLES[look]

    /** A set's drawing by its [id], a custom one's from [mine]. */
    fun of(
        id: String?,
        mine: List<MySet>,
    ): String? = PumpSets.set(id)?.look ?: mine.firstOrNull { it.id == id }?.look
}

/** The set [id]'s picture: its drawing (a custom one's from [mine]), or the card's own set mark for one this phone can't name. */
@Composable
fun setPainter(
    id: String?,
    mine: List<MySet>,
): Painter = SetLook.drawable(SetLook.of(id, mine))?.let { painterResource(it) } ?: rememberSetMark()

@Composable
private fun rememberSetMark(): Painter {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return remember(dark) { SetMark(TreatmentMarks.color(TreatmentMarks.palette(dark), "site")) }
}

/** The card's set mark with room around it, where a drawing would stand. */
private class SetMark(
    private val color: Int,
) : Painter() {
    override val intrinsicSize: Size = Size.Unspecified

    override fun DrawScope.onDraw() =
        drawIntoCanvas {
            PumpBadges.siteMark(it.nativeCanvas, size.width / 2, size.height / 2, size.minDimension * MARK_IN_PICTURE / 2, color, false)
        }
}

private const val MARK_IN_PICTURE = 0.6f

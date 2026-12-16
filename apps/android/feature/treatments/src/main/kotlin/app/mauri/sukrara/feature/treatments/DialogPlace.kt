// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Where the floating dialog's top edge is (#315), in px of the room it has: in the middle, until something opens that
 * needs no keyboard (the *Set* side, the time: [hold]). From then on it stays where it was and the dialog grows down,
 * going up only where it would pass the end of the room or a taller keyboard comes.
 */
@Stable
internal class DialogPlace {
    /** The edge at [top] while [below] px of the screen's end were the keyboard's or the system bar's. */
    private class Held(
        val top: Int,
        val below: Int,
    )

    private var held by mutableStateOf<Held?>(null)
    private var top = 0

    /** The top edge of a dialog [height] tall in [room], over a keyboard (or the system bar) [below] tall. */
    fun y(
        room: Int,
        height: Int,
        below: Int,
    ): Int {
        val h = held
        // half of what a taller keyboard takes: where the middle goes
        val y = if (h == null) (room - height) / 2 else h.top - maxOf(0, below - h.below) / 2
        top = y.coerceIn(0, maxOf(0, room - height))
        return top
    }

    /** The edge stays where it is now, over a keyboard [below] tall; without it again, where it was with it. */
    fun hold(below: Int) {
        if (below >= (held?.below ?: 0)) held = Held(top, below)
    }
}

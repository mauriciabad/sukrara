// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import org.junit.Assert.assertEquals
import org.junit.Test

/** The floating dialog's top edge, in dp of a 411 × 891 phone: 811 to stand in, 511 over the number pad. */
class DialogPlaceTest {
    private val place = DialogPlace()

    private fun withPad(
        height: Int,
        pad: Int = 324,
    ) = place.y(room = 811 - (pad - 24), height = height, below = pad)

    private fun withoutPad(height: Int) = place.y(room = 811, height = height, below = 24)

    @Test fun inTheMiddleUntilSomethingOpens() {
        assertEquals(101, withPad(308))
        // the number pad put away by hand
        assertEquals(251, withoutPad(308))
    }

    @Test fun theTimeGrowsItDownAndTheNumberPadComesBack() {
        assertEquals(101, withPad(308))
        place.hold(324)
        assertEquals("the pad halfway out", 101, place.y(room = 661, height = 360, below = 174))
        assertEquals(101, withoutPad(428))
        assertEquals("a clock time", 101, withoutPad(524))
        assertEquals("the calendar", 101, withoutPad(624))
        assertEquals("folded, the pad back", 101, withPad(308))
        // the note's keyboard is taller
        assertEquals(81, withPad(308, pad = 364))
    }

    @Test fun neverPastTheScreen() {
        withPad(308)
        place.hold(324)
        assertEquals(31, withoutPad(780))
        assertEquals(0, withoutPad(811))
        assertEquals(101, withoutPad(428))
        // typing a long form's time over the pad
        assertEquals(51, withPad(460))
    }

    /** The *Set* side first, then its time: the edge is the one the number pad gave. */
    @Test fun heldOnceMore() {
        withPad(308)
        place.hold(324)
        assertEquals(101, withoutPad(308))
        place.hold(24)
        assertEquals(101, withoutPad(524))
        assertEquals(101, withPad(308))
    }

    /** Opened on *Set*, without a keyboard: from the middle down, and to the new middle once the keyboard comes. */
    @Test fun openedWithoutAKeyboard() {
        assertEquals(251, withoutPad(308))
        place.hold(24)
        assertEquals(251, withoutPad(428))
        assertEquals(187, withoutPad(624))
        assertEquals(101, withPad(308))
    }
}

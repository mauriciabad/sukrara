// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem

import app.mauri.sukrara.designsystem.rows.scrollInto
import org.junit.Assert.assertEquals
import org.junit.Test

/** A settings page scrolls what is written or searched for into the room below its bar and above the keyboard. */
class ScrollIntoTest {
    @Test
    fun `what shows stays, what is behind the bar or the keyboard comes out by the shorter way`() {
        assertEquals(0f, scrollInto(10f, 40f, 500f))
        // the line above, behind the bar
        assertEquals(-30f, scrollInto(-30f, 40f, 500f))
        // the line below, behind the keyboard
        assertEquals(20f, scrollInto(480f, 40f, 500f))
        // taller than the room: where the person is
        assertEquals(0f, scrollInto(-50f, 900f, 500f))
    }
}

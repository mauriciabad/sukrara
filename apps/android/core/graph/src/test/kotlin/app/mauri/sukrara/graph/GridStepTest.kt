// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import org.junit.Assert.assertEquals
import org.junit.Test

/** *Vertical lines* is a least: "Further apart when they don't fit" (Settings › Graph, #342). */
class GridStepTest {
    @Test
    fun `every hour where an hour has room, else the next step that has`() {
        assertEquals(1, GlucoseGraph.gridStep(pxPerHour = 44f, gridHours = 1, d = 1f))
        assertEquals(2, GlucoseGraph.gridStep(pxPerHour = 30f, gridHours = 1, d = 1f))
        assertEquals(4, GlucoseGraph.gridStep(pxPerHour = 12f, gridHours = 1, d = 1f))
        assertEquals(6, GlucoseGraph.gridStep(pxPerHour = 44f, gridHours = 6, d = 1f))
    }
}

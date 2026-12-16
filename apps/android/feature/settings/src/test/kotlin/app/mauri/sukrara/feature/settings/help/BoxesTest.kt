// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.help

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class BoxesTest {
    private val empty = Boxes(100f, 200f)

    private fun Boxes.drag(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
    ) = down(x1, y1, REACH).move((x1 + x2) / 2, (y1 + y2) / 2).move(x2, y2).up(LEAST)

    @Test
    fun `a drag in any direction draws one box, inside the picture`() {
        assertEquals(listOf(CoverBox(10f, 20f, 50f, 60f)), empty.drag(10f, 20f, 50f, 60f).all)
        assertEquals(listOf(CoverBox(10f, 20f, 50f, 60f)), empty.drag(50f, 60f, 10f, 20f).all)
        assertEquals(listOf(CoverBox(50f, 60f, 100f, 200f)), empty.drag(50f, 60f, 400f, 900f).all)
    }

    @Test
    fun `a tap draws nothing and leaves nothing to undo`() {
        val b = empty.down(10f, 10f, REACH).up(LEAST)
        assertEquals(emptyList<CoverBox>(), b.all)
        assertFalse(b.canUndo)
        assertFalse(empty.drag(10f, 10f, 11f, 11f).canUndo)
    }

    @Test
    fun `a box moves whole and stops at the edge`() {
        val b = empty.drag(10f, 10f, 40f, 40f)
        // its middle: out of reach of every corner
        assertEquals(listOf(CoverBox(20f, 30f, 50f, 60f)), b.drag(25f, 25f, 35f, 45f).all)
        assertEquals(listOf(CoverBox(0f, 0f, 30f, 30f)), b.drag(25f, 25f, -90f, -90f).all)
    }

    @Test
    fun `a corner of the chosen box resizes it, past its opposite too`() {
        val b = empty.drag(10f, 10f, 40f, 40f)
        assertEquals(listOf(CoverBox(10f, 10f, 80f, 90f)), b.drag(41f, 41f, 80f, 90f).all)
        assertEquals(
            listOf(CoverBox(5f, 5f, 10f, 10f)),
            b.drag(40f, 40f, 5f, 5f).all.map { CoverBox(it.left, it.top, it.right, it.bottom) },
        )
    }

    @Test
    fun `each change is undone on its own, deleting included`() {
        val one = empty.drag(10f, 10f, 40f, 40f)
        val two = one.drag(60f, 60f, 90f, 90f)
        val gone = two.deleteChosen()
        assertEquals(one.all, gone.all)
        assertNull(gone.chosen)
        assertEquals(two.all, gone.undo().all)
        assertEquals(one.all, gone.undo().undo().all)
        assertEquals(
            empty.all,
            gone
                .undo()
                .undo()
                .undo()
                .all,
        )
        assertFalse(
            gone
                .undo()
                .undo()
                .undo()
                .canUndo,
        )
    }

    private companion object {
        const val REACH = 5f
        const val LEAST = 3f
    }
}

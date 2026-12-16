// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.minimed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A picture of the notification as facts (#315), over made-up pictures. */
class MiniMedPictureTest {
    /** A 40 × 40 picture: [ground] with a square of [mark] over its lower right quarter. */
    private fun px(
        ground: Long,
        mark: Long = ground,
    ) = IntArray(1600) { i -> (if (i / 40 >= 20 && i % 40 >= 20) mark else ground).toInt() }

    private fun of(
        ground: Long,
        mark: Long = ground,
    ) = MiniMedPicture.of(px(ground, mark), 40, 40)!!

    @Test
    fun `the same picture gives the same sign, a mark on it another`() {
        assertEquals(of(0xFF2A62D6), of(0xFF2A62D6))
        assertNotEquals(of(0xFF2A62D6).sign, of(0xFF2A62D6, 0xFFDF0552).sign)
        assertNotEquals(of(0xFF2A62D6, 0xFF02FF00).sign, of(0xFF2A62D6, 0xFFDF0552).sign)
    }

    @Test
    fun `its line says the size and the colours, most first`() {
        val p = of(0xFF2A62D6, 0xFFDF0552)
        assertEquals(listOf(0x2A62D6 to 75, 0xDF0552 to 25), p.colours)
        assertEquals("40x40 ${p.sign} #2a62d6 75% #df0552 25%", p.line)
    }

    @Test
    fun `an empty picture is none`() {
        assertNull(of0())
        assertNull(MiniMedPicture.of(IntArray(3), 2, 2))
    }

    private fun of0() = MiniMedPicture.of(IntArray(1600), 40, 40)
}

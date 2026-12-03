// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.buildlogic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import kotlin.random.Random

class GoldenFingerprintTest {
    /** A screen-like picture: a page, a title, a row with an icon and a divider, a coloured pill. */
    private fun screen(
        titleX: Int = 24,
        icon: Color = Color(0x1a73e8),
        dividerY: Int = 120,
        pill: Boolean = true,
    ): BufferedImage {
        val img = BufferedImage(360, 240, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(0xfdfbff)
        g.fillRect(0, 0, 360, 240)
        g.color = Color(0x1b1b1f)
        g.font = g.font.deriveFont(22f)
        g.drawString("Insulin pens", titleX, 48)
        g.color = icon
        g.fillOval(24, 80, 24, 24)
        g.color = Color(0x44474f)
        g.font = g.font.deriveFont(14f)
        g.drawString("NovoPen 6 · 4 u", 64, 97)
        g.color = Color(0xc4c6d0)
        g.fillRect(16, dividerY, 328, 1)
        if (pill) {
            g.color = Color(0xb3261e)
            g.fillRoundRect(24, 150, 96, 28, 14, 14)
        }
        g.dispose()
        return img
    }

    private fun changedCells(
        a: BufferedImage,
        b: BufferedImage,
    ) = GoldenFingerprint.changed(GoldenFingerprint.cells(a), GoldenFingerprint.cells(b))!!

    @Test
    fun `the same picture is the same golden, to the pixel`() {
        val a = GoldenFingerprint.of(screen())
        val b = GoldenFingerprint.of(screen())
        assertEquals(a.hash, b.hash)
        assertEquals(emptyList<Pair<Int, Int>>(), GoldenFingerprint.changed(a.cells, b.cells))
    }

    @Test
    fun `another machine's antialiasing noise changes the hash, never a cell`() {
        val a = screen()
        val b = screen()
        val rnd = Random(1)
        // ±2 levels on a third of the pixels, every channel: more than Robolectric's macOS / Linux difference (±1)
        for (y in 0 until b.height) {
            for (x in 0 until b.width) {
                if (rnd.nextInt(3) != 0) continue
                val p = b.getRGB(x, y)
                fun ch(shift: Int) = ((p shr shift and 0xff) + rnd.nextInt(-2, 3)).coerceIn(0, 255)
                b.setRGB(x, y, (p and 0xff000000.toInt()) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0))
            }
        }
        assertNotEquals(GoldenFingerprint.hash(a), GoldenFingerprint.hash(b))
        assertEquals(emptyList<Pair<Int, Int>>(), changedCells(a, b))
    }

    @Test
    fun `a title moved by one pixel changes cells`() {
        assertTrue(changedCells(screen(), screen(titleX = 25)).isNotEmpty())
    }

    @Test
    fun `a divider moved by one pixel into the next cell changes cells`() {
        assertTrue(changedCells(screen(dividerY = 127), screen(dividerY = 128)).isNotEmpty())
    }

    @Test
    fun `a one pixel line moved inside its cell keeps the cells, only the recording machine's hash sees it`() {
        assertEquals(emptyList<Pair<Int, Int>>(), changedCells(screen(dividerY = 120), screen(dividerY = 121)))
        assertNotEquals(GoldenFingerprint.hash(screen(dividerY = 120)), GoldenFingerprint.hash(screen(dividerY = 121)))
    }

    @Test
    fun `a recoloured icon or a missing pill changes cells`() {
        assertTrue(changedCells(screen(), screen(icon = Color(0x0b57d0))).isNotEmpty())
        assertTrue(changedCells(screen(), screen(pill = false)).isNotEmpty())
    }

    @Test
    fun `another size is another golden`() {
        val small = BufferedImage(359, 240, BufferedImage.TYPE_INT_ARGB)
        assertNull(GoldenFingerprint.changed(GoldenFingerprint.cells(screen()), GoldenFingerprint.cells(small)))
    }

    @Test
    fun `the text form reads back`() {
        val fp = GoldenFingerprint.of(screen(), machine = "linux-amd64")
        val back = GoldenFingerprint.parse(fp.text())
        assertEquals("linux-amd64", back.machine)
        assertEquals(fp.hash, back.hash)
        assertEquals(360, back.cells.width)
        assertEquals(emptyList<Pair<Int, Int>>(), GoldenFingerprint.changed(fp.cells, back.cells))
        assertTrue("small: ${fp.text().length} chars", fp.text().length < 2_000)
    }
}

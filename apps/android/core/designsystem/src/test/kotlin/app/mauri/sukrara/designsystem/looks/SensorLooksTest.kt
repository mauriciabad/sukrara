// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.looks

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.content.ContextCompat
import app.mauri.sukrara.core.model.SensorLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every drawing inflates, fills its square and leaves the corners clear (it stands on any row, light or dark). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class SensorLooksTest {
    private fun draw(look: SensorLook): Bitmap {
        val d = checkNotNull(ContextCompat.getDrawable(RuntimeEnvironment.getApplication(), look.drawable))
        val b = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, SIDE, SIDE)
        d.draw(Canvas(b))
        return b
    }

    @Test
    fun `every look is drawn on a clear ground`() {
        for (look in SensorLook.entries) {
            val b = draw(look)
            assertEquals("$look: the middle is empty", 255, Color.alpha(b.getPixel(SIDE / 2, SIDE / 2)))
            for (x in listOf(0, SIDE - 1)) for (y in listOf(0, SIDE - 1)) assertEquals("$look: a corner", 0, Color.alpha(b.getPixel(x, y)))
        }
    }

    @Test
    fun `no two looks are the same picture`() {
        val pictures = SensorLook.entries.map { draw(it) }
        for (i in pictures.indices) for (j in 0 until i) assertTrue("$i and $j", !pictures[i].sameAs(pictures[j]))
    }

    private companion object {
        const val SIDE = 96
    }
}

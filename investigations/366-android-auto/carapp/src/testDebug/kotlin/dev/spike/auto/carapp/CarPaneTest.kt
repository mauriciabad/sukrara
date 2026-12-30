// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.carapp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import app.mauri.sukrara.graph.CarPane
import app.mauri.sukrara.graph.CardLayout
import app.mauri.sukrara.graph.CardModel
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.PaneLook
import app.mauri.sukrara.graph.RoundedFont
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/** Every layout at every size a car gives, and at every age of the reading. `-Dpictures=<folder>` keeps them. */
@RunWith(RobolectricTestRunner::class)
class CarPaneTest {
    private val app = RuntimeEnvironment.getApplication()

    /** [mm]: how wide a pixel is in the owner's car; 0 = another car's screen. */
    private enum class Size(
        val w: Int,
        val h: Int,
        val free: Rect,
        val button: Int,
        val mm: Float,
    ) {
        LARGE(1170, 984, Rect(0, 0, 1170, 984), 130, 197f / 1170),
        WHOLE(1800, 984, Rect(0, 0, 1800, 984), 130, 197f / 1170),
        SIDE(615, 984, Rect(0, 0, 615, 984), 130, 197f / 1170),
        WHEEL(1287, 720, Rect(241, 140, 1046, 620), 0, 153f / 805),
        OLD_CAR(500, 440, Rect(0, 0, 500, 440), 80, 0f),
        LOW_AND_WIDE(1100, 400, Rect(0, 0, 1100, 400), 80, 0f),
    }

    private enum class State(
        val demo: Demo,
    ) {
        IN_RANGE(Demo(124, 0.7, live = false, madeS = NOW - 20)),
        LOW(Demo(64, -1.4, live = false, madeS = NOW - 20)),
        HIGH(Demo(288, 1.6, live = false, madeS = NOW - 20)),
        OLD(Demo(124, 0.7, ageMin = 7, live = false, madeS = NOW)),
        NONE(Demo(124, 0.7, ageMin = 23, live = false, madeS = NOW)),
    }

    @Before fun font() = RoundedFont.init(app)

    private fun drawn(
        size: Size,
        look: PaneLook,
        state: State,
        dark: Boolean,
    ): CardLayout {
        val b = Bitmap.createBitmap(size.w, size.h, Bitmap.Config.ARGB_8888)
        val model = CardModel(state.demo.at(NOW), emptyList(), NOW, CardWords.of(app.resources))
        val ground = if (size == Size.WHEEL && dark) Color.BLACK else null
        val laid =
            CarPane.draw(
                Canvas(b),
                size.w.toFloat(),
                size.h.toFloat(),
                RectF(size.free),
                size.button.toFloat(),
                model,
                GraphConfig(),
                look,
                dark,
                ground,
                "demo",
            )
        System.getProperty("pictures")?.let { folder ->
            val name = listOf(size, look, state, if (dark) "night" else "day").joinToString("-").lowercase()
            File(folder).mkdirs()
            File(folder, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        b.recycle()
        return laid
    }

    private fun each(check: (Size, PaneLook, State, CardLayout, String) -> Unit) {
        for (size in Size.entries) {
            for (look in PaneLook.entries) {
                for (state in State.entries) {
                    for (dark in listOf(
                        false,
                        true,
                    )) {
                        check(size, look, state, drawn(size, look, state, dark), "$size $look $state ${if (dark) "night" else "day"}")
                    }
                }
            }
        }
    }

    @Test fun `every layout, at every size and age`() =
        each { size, look, state, laid, where ->
            val said = laid.elements.joinToString(" | ") { "${it.name}: ${it.info}" }
            // nothing to read under the car's dials, its edge or its button
            for (e in laid.elements.filter { it.name.startsWith("value.") || it.name == "time.text" || it.name == "mini.dot" }) {
                val box = e.box ?: continue
                assertTrue("$where: ${e.name} $box", RectF(size.free).apply { inset(-2f, -2f) }.contains(box))
                assertTrue("$where: ${e.name} $box is under the button", box.right <= size.w - size.button || box.top >= size.button - 2)
            }
            val number = laid.first("value.number")
            when (state) {
                State.IN_RANGE, State.LOW, State.HIGH -> {
                    assertEquals("$where: $said", state.demo.mgdl.toString(), number!!.info)
                    if (size.mm > 0) assertTrue("$where: ${number.box!!.height() * size.mm} mm", number.box!!.height() * size.mm >= 9f)
                    assertTrue("$where: the time, $said", laid.all("time.text").any { ":" in it.info })
                }

                State.OLD -> {
                    assertEquals("$where: $said", "124 struck", number!!.info)
                    assertEquals("$where: $said", "ring", laid.first("value.trend")!!.info)
                    assertTrue("$where: the time, $said", laid.all("time.text").any { ":" in it.info })
                }

                State.NONE -> {
                    assertNull("$where: $said", number)
                    assertEquals("$where: $said", "NO_READINGS", laid.first("value.none")!!.info)
                }
            }
            assertTrue("$where: demo", laid.all("time.text").any { "demo" in it.info })
        }

    @Test fun `what is out of range is said in words, not only by colour`() =
        each { _, _, state, laid, where ->
            val word = laid.first("value.range")?.info
            when (state) {
                State.LOW -> assertTrue("$where: $word", word!!.contains("low", ignoreCase = true))
                State.HIGH -> assertTrue("$where: $word", word!!.contains("high", ignoreCase = true))
                else -> assertNull(where, word)
            }
        }

    private companion object {
        const val NOW = 1_766_745_000L
    }
}

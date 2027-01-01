// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.TreatmentQuiet
import app.mauri.sukrara.graph.stats.Bands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale

/** The actual full-area renderer, including Android Auto's visible rectangle in surface coordinates. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rGB")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CarPaneTest {
    private val words by lazy { Scenes.words() }
    private val live by lazy { CoverScenes.model(Scenes.day(118, rate = 0.4), words, pump = null) }
    private val centre = Rect(0, 130, 1170, 984)

    @Before fun init() = RoundedFont.init(RuntimeEnvironment.getApplication())

    private fun draw(
        large: Boolean,
        model: CardModel = live,
        config: GraphConfig = GraphConfig(),
        visible: Rect = centre,
        dark: Boolean = false,
        inspect: (Bitmap, CardLayout) -> Unit,
    ) {
        var layout: CardLayout? = null
        val previous = GlucoseCard.observer
        GlucoseCard.observer = { layout = it }
        try {
            val picture = CarChoices(large = large).fullAreaImage(model, config, visible.right + 8, visible.bottom + 5, dark, visible)
            try {
                val result = checkNotNull(layout)
                assertEquals(CardSurface.ANDROID_AUTO, result.surface)
                val bounds = RectF(visible)
                for (e in result.elements) {
                    if (e.name.startsWith("value.") || e.name in listOf("time.text", "mini.dot", "chart.plot")) {
                        e.box?.let { assertTrue("${e.name} $it outside $visible", bounds.contains(it)) }
                    }
                }
                inspect(picture, result)
            } finally {
                picture.recycle()
            }
        } finally {
            GlucoseCard.observer = previous
        }
    }

    @Test fun carTextAndEveryReadingColourHaveContrastInBothThemes() {
        for (dark in listOf(false, true)) {
            val p = carPanePalette(dark)
            val band = ColorUtils.compositeColors(ColorUtils.setAlphaComponent(p.tight, 0x2A), p.bg)
            val inks = listOf(p.ink, p.inkSoft, p.veryLow, p.low, p.tight, p.target, p.high, p.veryHigh, p.extremelyHigh)
            for (colour in inks) {
                val label = "dark=$dark colour=" + colour.toUInt().toString(16)
                assertTrue(label, StatusInk.contrast(colour, p.bg) >= 6.0)
                assertTrue(label, StatusInk.contrast(colour, band) >= 4.5)
            }
        }
    }

    @Test fun fullAreaKeepsEveryMetricAtFullContrastWithoutChangingThePhone() {
        val config = GraphConfig()
        val phone = config.appPanelStyle().rings
        val car = config.carPaneStyle().rings
        assertTrue(phone.isNotEmpty())
        assertEquals(phone.map { it.copy(faded = false) }, car)
        assertEquals(phone, config.appPanelStyle().rings)
    }

    @Test fun centreUsesThePaneInBothThemes() {
        for (large in listOf(false, true)) {
            for (dark in listOf(false, true)) {
                draw(large, dark = dark) { image, layout ->
                    val palette = carPanePalette(dark)
                    val number = checkNotNull(layout.first("value.number"))
                    assertEquals("118", number.info)
                    val height = checkNotNull(number.box).height()
                    assertTrue("digit height $height", height >= centre.bottom * if (large) 0.24f else 0.13f)
                    val plot = checkNotNull(layout.first(if (large) "mini" else "chart.plot")?.box)
                    assertTrue("plot $plot", plot.width() >= centre.width() * 0.6f)
                    assertNotNull(layout.first("value.trend"))
                    assertEquals("mg/dL", layout.first("value.unit")?.info)
                    assertEquals(Freshness.timeText(checkNotNull(live.latest).t, live.nowS, words.locale), layout.first("time.text")?.info)
                    assertEquals(palette.bg, image.getPixel(0, 0))
                    val pixels = IntArray(image.width * image.height)
                    image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
                    val hue = palette.at(Bands(), 118)
                    assertTrue(pixels.any { it == hue })
                    assertFalse(pixels.indices.any { pixels[it] != palette.bg && !centre.contains(it % image.width, it / image.width) })
                    val name = if (large) "large" else "card"
                    val mode = if (dark) "night" else "day"
                    val out = File("build/outputs/auto-full/$name-$mode.png")
                    checkNotNull(out.parentFile).mkdirs()
                    out.outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                }
            }
        }
    }

    private fun measure(
        choices: CarChoices,
        inset: Rect,
        width: Int = inset.right,
        height: Int = inset.bottom,
    ): CardLayout {
        var layout: CardLayout? = null
        val config = GraphConfig(slots = listOf(RingSpec(3600), RingSpec(7200), RingSpec(14400)))
        val old = GlucoseCard.observer
        GlucoseCard.observer = { layout = it }
        try {
            val picture = choices.fullAreaImage(live, config, width, height, false, inset)
            picture.recycle()
            return checkNotNull(layout)
        } finally {
            GlucoseCard.observer = old
        }
    }

    @Test fun cornerPaddingReclaimsTheStripButLeavesThePlotWide() {
        for (inset in listOf(Rect(0, 130, 1155, 954), Rect(0, 130, 615, 984), Rect(0, 156, 1690, 910), Rect(0, 80, 1100, 400))) {
            for (large in listOf(false, true)) {
                val choices = CarChoices(large = large)
                val before = measure(choices.copy(useHeaderSpace = false), inset)
                val after = measure(choices, inset)
                val button = RectF((inset.right - inset.top).toFloat(), 0f, inset.right.toFloat(), inset.top.toFloat())

                fun CardLayout.box(id: String) = checkNotNull(first(id)?.box)
                assertTrue(before.box("time.text").top >= inset.top)
                assertTrue("unclaimed header $inset large=$large", after.box("time.text").top < inset.top)
                for (id in listOf("time.text", "value.number", "value.trend", "slot", "mini", "chart.plot")) {
                    for (e in after.all(id)) {
                        val box = checkNotNull(e.box)
                        assertFalse("$id $box overlaps $button", RectF.intersects(box, button))
                    }
                }
                val plot = if (large) "mini" else "chart.plot"
                assertTrue("$inset $plot", after.box(plot).width() >= before.box(plot).width() - 1f)
                if (!large) {
                    assertEquals("$inset metrics", before.all("slot").size, after.all("slot").size)
                    if (inset.right == 1690) assertEquals(3, after.all("slot").size)
                    if (after.first("slots") != null) {
                        assertTrue(after.box("slots").right <= button.left)
                        assertTrue(after.box("chart.plot").right > after.box("slots").right)
                    }
                }
            }
        }
    }

    @Test fun theDesktopHostKeepsItsOuterMarginAndOnlyReservesOneCorner() {
        val visible = Rect(18, 132, 1137, 936)
        val keepClear = RectF(1023f, 18f, 1137f, 132f)
        for (large in listOf(false, true)) {
            val choices = CarChoices(large = large)
            val layout = measure(choices, visible, 1155, 954)
            assertEquals(114f, layout.style.headerRightPaddingPx, 0f)
            assertTrue(checkNotNull(layout.first("time.text")?.box).top in 18f..100f)
            for (id in listOf("time.text", "value.number", "value.trend", "slot", "mini", "chart.plot")) {
                for (e in layout.all(id)) {
                    val box = checkNotNull(e.box)
                    assertTrue(RectF(18f, 18f, 1137f, 936f).contains(box))
                    assertFalse("$id obscured by the action", RectF.intersects(box, keepClear))
                }
            }
            val old = measure(choices.copy(useHeaderSpace = false), visible, 1155, 954)
            assertTrue(checkNotNull(old.first("time.text")?.box).top >= visible.top)
        }
    }

    @Test fun neverExtendIntoSideBottomOrDeepHostOverlays() {
        val choices = CarChoices()
        for (inset in listOf(Rect(16, 130, 1155, 954), Rect(0, 130, 1135, 954), Rect(0, 130, 1155, 920), Rect(0, 390, 1155, 954))) {
            val after = measure(choices, inset, 1155, 954)
            assertEquals(0f, after.style.headerRightPaddingPx, 0f)
            assertTrue(checkNotNull(after.first("time.text")?.box).top >= inset.top)
        }
    }

    @Test fun theNumberSurvivesNarrowWideAndOffsetPanes() {
        val sizes = listOf(Rect(0, 130, 615, 984), Rect(0, 80, 1100, 400), Rect(91, 47, 591, 487))
        val values = mapOf("very-low" to "48", "stacked" to "288", "mmol" to "10.4", "lo" to "LO", "hi" to "HI")
        for (scene in CoverScenes.moments(words).filter { it.name in values }) {
            for (size in sizes) {
                for (large in listOf(false, true)) {
                    draw(large, scene.model, scene.config, size) { _, layout ->
                        val n = checkNotNull(layout.first("value.number"))
                        assertEquals(values.getValue(scene.name), n.info)
                        assertTrue(checkNotNull(n.box).height() >= minOf(size.width(), size.height()) * 0.09f)
                        if (scene.name in listOf("very-low", "stacked")) assertNotNull(layout.first("value.range")?.box)
                    }
                }
            }
        }
    }

    @Test fun freshnessFollowsTheReadingAndItsCadence() {
        val moments = CoverScenes.moments(words)
        val reading = checkNotNull(live.latest).copy(staleS = 425)
        val late = live.copy(readings = listOf(reading), nowS = reading.t + 425)
        val future = late.copy(nowS = reading.t - 1)
        val old = late.copy(nowS = reading.t + 426)
        for (large in listOf(false, true)) {
            draw(large, late) { _, layout ->
                assertEquals("118", layout.first("value.number")?.info)
                assertEquals(Freshness.timeText(reading.t, late.nowS, words.locale), layout.first("time.text")?.info)
                assertNull(layout.first("value.time"))
            }
            for (model in moments.filterNot { it.current }.map { it.model } + listOf(future, old)) {
                draw(large, model) { _, layout ->
                    assertNotNull(layout.first("value.none"))
                    for (piece in listOf("value.number", "value.trend", "slots", "chart", "mini")) {
                        assertNull(piece, layout.first(piece))
                    }
                }
            }
        }
    }

    @Test fun usesThePersonsMetricsHoursRangesAndUnits() {
        val spanish = Scenes.words(Locale.forLanguageTag("es-ES"))
        val config = GraphConfig(appHours = 6, bands = Bands(high = 115, tight = 100), unit = GlucoseUnit.MMOL)
        draw(false, live.copy(words = spanish), config) { _, layout ->
            assertEquals("6,5", layout.first("value.number")?.info)
            assertEquals("mmol/L", layout.first("value.unit")?.info)
            assertEquals("6h", layout.first("chart")?.info)
            assertNotNull(layout.first("value.range"))
            assertNotNull(layout.first("slots"))
        }
        draw(false, config = config.copy(appMetrics = 0)) { _, layout -> assertNull(layout.first("slots")) }
        val example = ExampleCard.carModel(true, words, TreatmentQuiet())
        draw(false, example) { _, layout ->
            assertNotNull(layout.first("slot.pump"))
            assertNull(layout.first("slot.last"))
            assertNull(layout.first("chart.markers"))
        }
        draw(true, example) { _, layout ->
            assertEquals("3h", layout.first("mini")?.info)
            assertNull(layout.first("slots"))
        }
    }

    @Test fun disabledOrHiddenSurfaceContainsOnlyTheBackground() {
        for (area in listOf(Rect(), Rect(-100, 0, -2, 100), Rect(5, 5, 9, 100), null)) {
            val choices = CarChoices(screen = area != null)
            val image = choices.fullAreaImage(live, GraphConfig(), 230, 160, dark = true, inset = area)
            val pixels = IntArray(image.width * image.height)
            image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
            assertTrue(pixels.all { it == GraphPalette.DARK.bg })
            image.recycle()
        }
    }
}

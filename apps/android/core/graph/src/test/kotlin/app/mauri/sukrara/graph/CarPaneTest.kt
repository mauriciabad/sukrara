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
import app.mauri.sukrara.core.model.TreatmentKind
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

    @Test fun theCaptionSharesTheButtonRowAndTheEntireBodyClearsIt() {
        for ((width, height, margin, top) in listOf(
            listOf(1155, 954, 18, 132), // Desktop head unit, measured
            listOf(1690, 910, 16, 156), // Three metrics
            listOf(615, 984, 18, 132), // Narrow pane
            listOf(1100, 400, 0, 80), // Side by side
            listOf(800, 440, 12, 88),
            listOf(840, 600, 0, 180),
        )) {
            val inset = Rect(margin, top, width - margin, height - margin)
            for (large in listOf(false, true)) {
                val layout = measure(CarChoices(large = large), inset, width, height)
                val label = "$inset large=$large"
                val time = checkNotNull(layout.first("time.text")?.box)
                assertTrue("$label $time", time.top >= margin && time.top < top && time.right <= width - top)
                val safe = RectF(inset)
                for (id in listOf("value.number", "value.trend", "slot", "mini", "chart.plot")) {
                    for (element in layout.all(id)) {
                        val box = checkNotNull(element.box)
                        assertTrue("$label $id $box outside the safe body", safe.contains(box))
                    }
                }
                assertNotNull(layout.first("value.number"))
                assertNotNull(layout.first("value.trend"))
                if (!large) {
                    val slots = checkNotNull(layout.first("slots")?.box)
                    val plot = checkNotNull(layout.first("chart.plot")?.box)
                    // Moving the entire row left wastes a button-width even when nothing overlaps.
                    assertEquals("$label slot alignment", (width - margin) - 4 * layout.d, slots.right, 0.1f)
                    assertTrue("$label narrow plot", plot.width() > width * 0.6f)
                    if (width == 1690) assertEquals(3, layout.all("slot").size)
                } else {
                    assertNotNull(layout.first("mini"))
                }
            }
        }
    }

    @Test fun neverExtendIntoSideBottomOrDeepHostOverlays() {
        for (inset in listOf(Rect(16, 130, 1155, 954), Rect(0, 130, 1135, 954), Rect(0, 130, 1155, 920), Rect(0, 390, 1155, 954))) {
            for (large in listOf(false, true)) {
                val layout = measure(CarChoices(large = large), inset, 1155, 954)
                assertTrue(checkNotNull(layout.first("time.text")?.box).top >= inset.top)
            }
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

    @Test fun recentInsulinReplacesTheSameRangeMetricOnEveryCard() {
        val dose = Scenes.treatment("dose", TreatmentKind.RapidInsulin, 4.0, agoS = 600)
        val model = live.copy(treatments = listOf(dose))
        val config = GraphConfig(appMetrics = 2, slots = listOf(RingSpec(7 * 86400L), RingSpec(3 * 86400L)))
        val options = CarChoices().autoCover(config).options
        val widget = widgetCardStyle(CardSurface.WIDGET_COMBINED, config)
        val expected = GlucoseCard.slotTexts(model, widget, 2)
        assertEquals(2, expected.size)
        assertEquals("10m" to "Rapid 4u", expected.last())
        for (style in listOf(notificationCardStyle(config), config.carPaneStyle(), GlucoseCover.style(config, options))) {
            assertEquals(expected, GlucoseCard.slotTexts(model, style, 2))
        }
        draw(false, model, config) { _, layout ->
            assertNotNull(layout.first("slot.last.amount"))
            assertNull(layout.first("chart.markers"))
        }
        for (other in listOf(config.copy(lastOn = false), config.copy(lastShown = LastShown(rapidS = 600)), config.copy(appMetrics = 1))) {
            draw(false, model, other) { _, layout -> assertNull(layout.first("slot.last")) }
        }
    }

    @Test fun compactImageAndMusicCoverDrawTheRecentTreatment() {
        val model = live.copy(treatments = listOf(Scenes.treatment("dose", TreatmentKind.RapidInsulin, 4.0, agoS = 600)))
        val config = GraphConfig(appMetrics = 2, temporaryBefore = true)
        val before = GlucoseCard.observer
        val layouts = mutableListOf<CardLayout>()
        try {
            GlucoseCard.observer = { layouts.add(it) }
            CarChoices().autoImage(model, config).recycle()
            GlucoseCover
                .image(
                    null,
                    model,
                    config,
                    CoverOptions(CoverLook.MINI, 2),
                    CoverShape.WHOLE,
                    surface = CardSurface.MUSIC_COVER,
                ).recycle()
        } finally {
            GlucoseCard.observer = before
        }
        for (surface in listOf(CardSurface.ANDROID_AUTO, CardSurface.MUSIC_COVER)) {
            val layout = layouts.last { it.surface == surface && it.part == CardPart.ALL }
            assertNotNull(surface.name, layout.first("slot.last.amount"))
            assertEquals(listOf("LAST", "TIR"), layout.all("slot").map { it.info.substringBefore(' ') })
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

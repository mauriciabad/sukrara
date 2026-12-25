// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.CoverSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.Locale
import java.util.TimeZone

/** The person's choices for the car as the cover is drawn (#366): what doesn't fit waits, and never shows half. */
class CarCoverTest {
    private val config = GraphConfig()

    private fun look(
        look: CoverLook,
        size: CoverSize,
    ) = CarChoices(look = look.key, size = size).cover(config).options.look

    @Test fun `the defaults are the mini graph with the app's metrics, two at most, where any car shows it`() {
        assertEquals(CarCover(CoverOptions(CoverLook.MINI, 2, false), CoverShape.CROPPED), CarChoices().cover(config))
        assertEquals(1, CarChoices().cover(config.copy(appMetrics = 1)).options.metrics)
        assertEquals("the app shows none", 0, CarChoices().cover(config.copy(appMetrics = 0)).options.metrics)
    }

    @Test fun `the stored look is the shown one on the whole cover`() {
        for (l in CoverLook.entries) assertEquals(l, look(l, CoverSize.WHOLE))
    }

    @Test fun `on any car the lower half and the corner show as the default`() {
        assertEquals(CoverLook.NUMBER, look(CoverLook.NUMBER, CoverSize.ANY))
        assertEquals(CoverLook.GRAPH, look(CoverLook.GRAPH, CoverSize.ANY))
        assertEquals(CoverLook.MINI, look(CoverLook.HALF, CoverSize.ANY))
        assertEquals(CoverLook.MINI, look(CoverLook.CORNER, CoverSize.ANY))
        val corner = CarChoices(look = CoverLook.CORNER.key).cover(config)
        assertEquals("with the metrics the default has room for", 2, corner.options.metrics)
    }

    @Test fun `the cover's own metrics, never more than the look has room for`() {
        assertEquals(0, CarChoices(metrics = 0).cover(config).options.metrics)
        assertEquals(2, CarChoices(metrics = 2).cover(config.copy(appMetrics = 0)).options.metrics)
        assertEquals(1, CarChoices(look = CoverLook.HALF.key, size = CoverSize.WHOLE, metrics = 2).cover(config).options.metrics)
        assertEquals(0, CarChoices(look = CoverLook.CORNER.key, size = CoverSize.WHOLE, metrics = 2).cover(config).options.metrics)
    }

    @Test fun `axis labels only on the whole cover, on the mini graph look`() {
        assertEquals(false, CarChoices(axisLabels = true).cover(config).options.labels)
        assertEquals(CoverShape.WHOLE, CarChoices(size = CoverSize.WHOLE).cover(config).shape)
        assertEquals(true, CarChoices(axisLabels = true, size = CoverSize.WHOLE).cover(config).options.labels)
        // the page greys the switch on the other looks: a stored "on" draws nothing there
        for (look in CoverLook.entries - CoverLook.MINI) {
            assertEquals(
                "$look",
                false,
                CarChoices(axisLabels = true, look = look.key, size = CoverSize.WHOLE).cover(config).options.labels,
            )
        }
    }

    @Test fun `the default look is one of the renderer's`() = assertEquals(CoverLook.MINI.key, CarChoices.LOOK)

    /** Every minute of a year in each clock and language: a car that keeps one picture for each title gets no title twice (docs/58). */
    @Test fun `no two minutes have the same title behind the wheel`() {
        val zone = TimeZone.getDefault()
        val locale = Locale.getDefault()
        try {
            // without a summer time: its second hour is WheelRule's to keep
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            for ((language, hour24) in listOf(Locale.UK to true, Locale.US to false, Locale.forLanguageTag("es-ES") to true)) {
                Locale.setDefault(language)
                ClockText.hour24Source = { hour24 }
                val from = Instant.parse("2026-02-27T00:00:00Z").epochSecond
                val days = listOf(0L, 1, 28, 365, 366)
                val stamps = days.flatMap { d -> (0L until 1_440).map { WheelTitle.stamp(from + d * 86_400 + it * 60) } }
                assertEquals("$language", stamps.size, stamps.toSet().size)
            }
        } finally {
            ClockText.hour24Source = null
            TimeZone.setDefault(zone)
            Locale.setDefault(locale)
        }
    }

    @Test fun `a title behind the wheel keeps its time and date whole, and cuts a long name at a letter`() {
        val stamp = "16:45 · 25 Dec 2026"
        assertEquals("Van Gogh · 16:45 · 25 Dec 2026", WheelTitle.of("Van Gogh", stamp))
        for (name in listOf("The Dark Side of the Moon (2011 Remastered Version)", "夜に駆ける".repeat(5), "🎵".repeat(20), "a".repeat(400))) {
            val title = WheelTitle.of(name, stamp)
            assertTrue(title, title.endsWith("… · $stamp") && title.toByteArray().size <= WheelTitle.MOST_BYTES)
            assertTrue(title, name.startsWith(title.substringBefore("…")) && !title.contains('\uFFFD'))
            assertEquals("no half letter", title, String(title.toByteArray()))
        }
    }
}

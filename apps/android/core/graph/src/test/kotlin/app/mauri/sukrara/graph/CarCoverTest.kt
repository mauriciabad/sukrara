// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.CoverSize
import org.junit.Assert.assertEquals
import org.junit.Test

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
}

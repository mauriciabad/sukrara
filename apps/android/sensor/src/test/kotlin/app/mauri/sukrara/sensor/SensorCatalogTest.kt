// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor

import app.mauri.sukrara.core.model.SensorCatalog
import app.mauri.sukrara.core.model.SensorLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sensors' catalogue (contracts/sensor/sensors.json) against what the sensor code knows: every family Sukrara reads has
 * a drawing, and the catalogue says nothing else about its days or its names.
 */
class SensorCatalogTest {
    private fun members(p: SensorProfile) = SensorCatalog.SENSORS.filter { it.profile == p.id }

    @Test
    fun `every family a phone can pair has one drawing of its own`() {
        for (p in SensorProfile.pairable) {
            assertEquals("$p", 1, members(p).map { it.look }.toSet().size)
            assertTrue("$p has the plain drawing", SensorCatalog.lookOf(p.id) != SensorLook.Other)
        }
        assertEquals(SensorLook.Libre3, SensorCatalog.lookOf(SensorProfile.Libre3.id))
    }

    @Test
    fun `Juggluco says no family, so it gets the plain drawing`() {
        assertEquals(emptyList<Any>(), members(SensorProfile.Juggluco))
        assertEquals(SensorLook.Other, SensorCatalog.lookOf(SensorProfile.Juggluco.id))
        assertEquals(SensorLook.Other, SensorCatalog.lookOf(null))
    }

    @Test
    fun `every family the catalogue names exists`() {
        val known = SensorProfile.entries.map { it.id }.toSet()
        assertEquals(emptyList<String?>(), SensorCatalog.SENSORS.mapNotNull { it.profile }.filter { it !in known })
    }

    /** The family's nominal wear is its longest-lasting sensor's; only a Libre 3 says another (14 days, in its NFC answer). */
    @Test
    fun `the days are the code's`() {
        for (p in SensorProfile.pairable) {
            val days = members(p).associate { it.id to it.days }
            val shorter = if (p == SensorProfile.Libre3) mapOf("libre-3" to 14) else emptyMap()
            assertEquals("$p", days.keys.associateWith { shorter[it] ?: (p.wearMin / (24 * 60)) }, days)
        }
    }

    /** "Dexcom G7 / ONE+": each part is in the name of a sensor of the family, and no sensor is left out of the label. */
    @Test
    fun `the names are the code's`() {
        for (p in SensorProfile.pairable) {
            val parts = p.label.split(" / ")
            for (part in parts) assertTrue("$p: no $part", members(p).any { part in it.name })
            for (s in members(p)) assertTrue("${p.label} doesn't say ${s.name}", parts.any { it in s.name })
        }
    }
}

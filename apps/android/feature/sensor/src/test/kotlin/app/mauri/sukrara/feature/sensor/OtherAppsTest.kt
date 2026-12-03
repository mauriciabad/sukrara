// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sensor

import app.mauri.sukrara.sensor.SensorProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OtherAppsTest {
    @Test
    fun `every official app has a queries entry (Android 11+ hides packages without one)`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val queried = Regex("""<package android:name="([^"]+)"""").findAll(manifest).map { it.groupValues[1] }.toList()
        assertEquals(OtherApps.OFFICIAL.sorted(), queried.sorted())
    }

    private val libre = OtherApp("com.freestylelibre3.app.es", "FreeStyle Libre 3", official = true, stopped = false)
    private val juggluco = OtherApp("tk.glucodata", "Juggluco", official = false, stopped = true)

    @Test
    fun `a Libre 3 fights every reader, a scanned family only the DIY ones, a sensor read along none`() {
        val both = listOf(libre, juggluco)
        assertEquals(both, both.fightingFor(SensorProfile.Libre3))
        assertEquals(listOf(juggluco), both.fightingFor(SensorProfile.DexcomG6))
        assertEquals(emptyList<OtherApp>(), both.fightingFor(SensorProfile.DexcomG7))
    }

    @Test
    fun `the check is done once every app can't run`() {
        assertTrue(listOf(libre, juggluco).anyRunning)
        assertFalse(listOf(libre.copy(stopped = true), juggluco).anyRunning)
        assertFalse(emptyList<OtherApp>().anyRunning)
    }
}

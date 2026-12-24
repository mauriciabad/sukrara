// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import app.mauri.sukrara.core.data.settings.ChipHide
import app.mauri.sukrara.core.data.settings.NotificationStyleSettings
import app.mauri.sukrara.core.model.ChipBeside
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #345, #281: *Hide the chip* while other apps show a Live Update. */
class ChipHideTest {
    private val settings = InMemorySettingsRepository()
    private val showing = MutableStateFlow(emptySet<String>())

    private suspend fun beside() = ChipHide.flow(settings, showing).first()

    @Test fun `the chip never hides until the person turns it on, and only while something shows`() =
        runTest {
            showing.value = setOf(MAPS)
            assertEquals(ChipBeside.ALONE, beside())
            assertFalse(ChipHide.wanted(settings).first())
            settings.set(ChipHide.On, true)
            assertTrue(ChipHide.wanted(settings).first())
            assertEquals(ChipBeside.HIDES, beside())
            showing.value = emptySet()
            assertEquals(ChipBeside.ALONE, beside())
        }

    @Test fun `it hides for every app but the ones turned off, one of them is enough`() =
        runTest {
            settings.set(ChipHide.On, true)
            ChipHide.set(settings, MAPS, hides = false)
            showing.value = setOf(MAPS)
            assertEquals(ChipBeside.SHARES, beside())
            showing.value = setOf(MAPS, PHONE)
            assertEquals(ChipBeside.HIDES, beside())
            ChipHide.set(settings, PHONE, hides = false)
            assertEquals(ChipBeside.SHARES, beside())
            assertEquals(setOf(MAPS, PHONE), ChipHide.stays(settings).first())
            ChipHide.set(settings, MAPS, hides = true)
            assertEquals(setOf(PHONE), ChipHide.stays(settings).first())
            assertEquals(ChipBeside.HIDES, beside())
        }

    @Test fun `only the chip has something to hide`() =
        runTest {
            settings.set(ChipHide.On, true)
            showing.value = setOf(MAPS)
            for (style in NotificationStyle.entries) {
                NotificationStyleSettings.set(settings, style)
                assertEquals(style == NotificationStyle.Chip, ChipHide.wanted(settings).first())
                assertEquals(if (style == NotificationStyle.Chip) ChipBeside.HIDES else ChipBeside.ALONE, beside())
            }
        }

    private companion object {
        const val MAPS = "com.example.maps"
        const val PHONE = "com.example.phone"
    }
}

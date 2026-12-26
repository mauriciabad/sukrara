// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.Locale

/** An upload or a call under a minute ago reads *just now*, never "0 minutes ago" (docs/44 Appendix G finding 18). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AgoTextTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-11-18T12:00:00Z")

    @Test
    fun `under a minute is just now`() {
        compose.setContent { Text(agoText(now.minusSeconds(20), now)) }
        compose.onNodeWithText("just now").assertExists()
    }

    @Test
    fun `from a minute on, minutes ago`() {
        compose.setContent { Text(agoText(now.minusSeconds(5 * 60), now)) }
        compose.onNodeWithText("5 minutes ago").assertExists()
    }

    /** The second walk read *su última lectura fue Hace 1 hora*. */
    @Test
    fun `inside a Spanish sentence it has no capital`() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("es-ES"))
        try {
            assertEquals("hace 5 minutos", relativeTime(now.minusSeconds(5 * 60 + 20), now))
            assertEquals("hace 1 hora", relativeTime(now.minusSeconds(119 * 60), now))
            assertEquals("hace 3 días", relativeTime(now.minusSeconds(3 * 86_400L + 60), now))
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun `from a week on it is the date`() {
        assertEquals("Nov 4", relativeTime(now.minusSeconds(14 * 86_400L), now).take(5))
    }
}

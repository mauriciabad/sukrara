// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home.pump

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetConfig
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneOffset

/**
 * *Sets I use* on a page that opened before the pump was known (#315): the list then goes from every type to the
 * maker's, and each tap must still tick the type it lands on, beside the ones ticked before.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h1500dp")
class SetsTapTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-01-15T19:00:00Z")

    private fun state(pump: PumpState) =
        PumpPageState(
            now = now,
            pump = pump,
            treatments = emptyList(),
            params = PumpParams(zone = ZoneOffset.UTC, sets = SetConfig(chosen = listOf("set3"))),
            choice = SetChoice(listOf("set3"), "set3", 3),
            reminders = null,
            pendingRefill = null,
        )

    @Test
    fun eachTapTicksItsOwnSet() {
        var page by mutableStateOf(state(PumpState()))
        compose.setContent {
            SukraraTheme(dynamic = false) {
                PumpPage(
                    page,
                    logged = null,
                    callbacks = PumpCallbacks(onConfig = { page = page.copy(params = page.params.copy(sets = it)) }),
                    zone = ZoneOffset.UTC,
                )
            }
        }
        compose.waitForIdle()
        page = page.copy(pump = PumpState(status = PumpStatus(t = now.epochSecond - 60, model = "minimed_780g")))
        compose.waitForIdle()
        tap("Extended")
        assertEquals(listOf("set3", "extended"), page.params.sets.chosen)
        tap("2-day set")
        assertEquals(
            setOf("set3", "extended", "set2"),
            page.params.sets.chosen
                .toSet(),
        )
        tap("Your own")
        assertEquals(
            setOf("set3", "extended", "set2", "own"),
            page.params.sets.chosen
                .toSet(),
        )
        tap("Extended")
        assertEquals(
            setOf("set3", "set2", "own"),
            page.params.sets.chosen
                .toSet(),
        )
    }

    private fun tap(set: String) {
        compose.onNode(hasText(set) and isToggleable() and hasClickAction()).performScrollTo().performTouchInput { click() }
        compose.waitForIdle()
    }
}

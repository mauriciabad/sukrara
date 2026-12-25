// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The night as its pages set and say it (SPEC §1 "The first night", #405): what is pressed is what is stored. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class NightOfAnAlertTest {
    @get:Rule val compose = createComposeRule()

    private val day = AlertSettings()

    private fun AlertSettings.day(kind: AlertKind, alarm: Boolean) = withRule(kind, rule(kind).copy(alarm = alarm))

    private lateinit var store: FakeAlertSettingsStore

    /** Shows [page] over a store that keeps what is pressed. [inTheirNight]: a follower's, in the wearer's night. */
    private fun show(
        stored: AlertSettings,
        inTheirNight: Boolean = false,
        page: @Composable (AlertsUi, ((AlertSettings) -> AlertSettings) -> Unit) -> Unit,
    ) {
        store = FakeAlertSettingsStore(stored)

        fun ui() =
            store.state.value.let { own ->
                val used = if (inTheirNight) own.copy(night = own.nightOrDay.copy(on = true, set = true)) else own
                AlertsUi(used, AlertUiState(), mirrored = inTheirNight, follower = inTheirNight, nightSetHere = own.night.isSet)
            }
        var ui by mutableStateOf(ui())
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                page(ui) { change ->
                    runBlocking { store.update(change) }
                    ui = ui()
                }
            }
        }
    }

    private fun press(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    private fun says(text: String) = compose.onNodeWithText(text).performScrollTo().assertExists()

    @Test
    fun `Use night alerts, pressed for the first time - the day's levels are the night's`() {
        val copied = "Starts as a copy of your alerts by day. Change what should be different at night."
        show(
            day.withRule(AlertKind.LOW, day.rule(AlertKind.LOW).copy(threshold = 80.0)),
        ) { ui, edit -> NightAlertsContent(ui, edit, {}) {} }
        says(copied)
        press("Use night alerts")
        val night = store.state.value.night
        assertTrue(night.on)
        assertEquals(80.0, night.rule(AlertKind.LOW).threshold, 0.0)
        says(copied)
        // off and on again it is the same night, whatever the day is by then
        runBlocking { store.update { it.withRule(AlertKind.LOW, it.rule(AlertKind.LOW).copy(threshold = 65.0)) } }
        press("Use night alerts")
        press("Use night alerts")
        assertEquals(night, store.state.value.night)
        compose.onNodeWithText(copied).assertDoesNotExist()
    }

    @Test
    fun `the alarm taken off a very low by day, without a night of one's own - it says so for the night`() {
        val opened = mutableListOf<AlertKind>()
        show(day, inTheirNight = true) { ui, edit ->
            AlertKindContent(AlertKind.VERY_LOW, ui, FakeClock(), AlertKindActions(edit, openNight = { opened += it })) {}
        }
        says("At night too")
        press("Like an alarm")
        compose.onNodeWithText("Turn off").performClick()
        assertEquals(
            false,
            store.state.value
                .rule(AlertKind.VERY_LOW)
                .alarm,
        )
        press("At night too: a notification")
        assertEquals(listOf(AlertKind.VERY_LOW), opened)
    }

    @Test
    fun `Low like an alarm by day, with a night of one's own - it says the night has a notification`() {
        show(day.turnNight(true)) { ui, edit -> AlertKindContent(AlertKind.LOW, ui, FakeClock(), AlertKindActions(edit)) {} }
        press("Like an alarm")
        assertEquals(
            true,
            store.state.value
                .rule(AlertKind.LOW)
                .alarm,
        )
        says("At night: a notification")
        compose.onNodeWithText("At night too").assertDoesNotExist()
    }

    /** What an update keeps for a follower (`settleNight`) is said where the day's alarm is chosen. */
    @Test
    fun `a follower whose night an update kept - each alert says how it comes at night`() {
        val before = day.day(AlertKind.EXTREMELY_HIGH, alarm = false).let { it.copy(night = it.night.copy(set = null)) }
        var kind by mutableStateOf(AlertKind.LOW)
        show(before.settleNight(inTheirs = true), inTheirNight = true) { ui, edit ->
            AlertKindContent(kind, ui, FakeClock(), AlertKindActions(edit)) {}
        }
        press("Like an alarm")
        says("At night: a notification")
        kind = AlertKind.EXTREMELY_HIGH
        says("At night: like an alarm")
    }

    @Test
    fun `an alert off by day says the night's, and leads to it`() {
        val opened = mutableListOf<AlertKind>()
        val off = day.turnNight(true).let { it.withRule(AlertKind.HIGH, it.rule(AlertKind.HIGH).copy(on = false)) }
        show(off) { ui, edit -> AlertKindContent(AlertKind.HIGH, ui, FakeClock(), AlertKindActions(edit, openNight = { opened += it })) {} }
        press("At night: a notification")
        assertEquals(listOf(AlertKind.HIGH), opened)
    }

    @Test
    fun `night alerts off - nothing is said of the night`() {
        show(day) { ui, edit -> AlertKindContent(AlertKind.VERY_LOW, ui, FakeClock(), AlertKindActions(edit)) {} }
        for (line in listOf(
            "At night too",
            "At night too: a notification",
            "At night: like an alarm",
            "At night: a notification",
            "At night: off",
        )) {
            compose.onNodeWithText(line).assertDoesNotExist()
        }
    }
}

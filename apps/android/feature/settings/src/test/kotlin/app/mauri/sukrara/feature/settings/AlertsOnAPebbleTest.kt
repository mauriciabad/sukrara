// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.statusbar.StatusBarViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * While a Pebble gets the alerts they are notifications of their own whatever *Separate alert notifications* says (docs/68 "One
 * ring, one way"): both doors of that setting show it on, greyed with why, and the person's own choice stays stored.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AlertsOnAPebbleTest {
    @get:Rule val compose = createComposeRule()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private val set = mutableListOf<Boolean>()
    private val title = "Separate alert notifications"
    private val why = "On by itself while your Pebble gets the alerts"

    private fun show(ui: AlertsUi) =
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                AlertsSettingsContent(
                    ui,
                    null,
                    FakeClock(Instant.parse("2026-12-26T14:00:00Z")),
                    AlertsActions(setSeparate = { set += it }),
                ) {}
            }
        }

    private fun switch() = compose.onNode(hasText(title) and isToggleable())

    @Test
    fun itIsOnByItselfAndSaysWhy() {
        show(AlertsUi(AlertSettings(), AlertUiState(), separate = true, onPebble = true))
        compose.onNodeWithText(title).performScrollTo().performClick()
        switch().assertIsOn()
        // drawn once, in the row
        compose.onNode(hasText(title) and hasText(why)).assertExists()
        assertEquals(emptyList<Boolean>(), set)
    }

    @Test
    fun withoutAPebbleItIsThePersons() {
        show(AlertsUi(AlertSettings(), AlertUiState()))
        switch().assertIsOff()
        compose.onNodeWithText(why).assertDoesNotExist()
        compose.onNodeWithText(title).performScrollTo().performClick()
        assertEquals(listOf(true), set)
    }

    /** Settings › Status bar words the same setting the other way round. */
    @Test
    fun theStatusBarPageSaysTheSame() =
        runTest {
            val settings = InMemorySettingsRepository()
            val access = NoSystemAccess
            val on = StatusBarViewModel(settings, access, alertsOnPebble = flowOf(true)).prefs.filterNotNull().first()
            assertFalse(on.alertsInside)
            assertTrue(on.alertsOnPebble)
            assertTrue(
                StatusBarViewModel(settings, access)
                    .prefs
                    .filterNotNull()
                    .first()
                    .alertsInside,
            )
            assertFalse("the person's own choice", settings.flow(SurfaceSettings.SeparateAlerts).first())
        }
}

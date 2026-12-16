// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.AppBuild
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.pump.PumpScenes
import app.mauri.sukrara.feature.settings.source.SourceScenes
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneOffset

/** The first Settings page through [SettingsScreen], as the app shows it: what its rows know, and what moved into others. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class FirstPageTest {
    @get:Rule val compose = createComposeRule()

    private val stack = mutableStateListOf<Any>(SettingsRoute.Overview)

    private val deps =
        object : SettingsDeps {
            override val settings = InMemorySettingsRepository()
            override val alertSettings = FakeAlertSettingsStore(AlertSettings())
            override val alertControls = RecordingControls()
            override val alertState = flowOf(AlertUiState())
            override val readiness = FakeReadiness()
            override val appVersion = "0.26.0"
            override val distribution = Distribution.GitHub
            override val appBuild = AppBuild.Release
            override val updates = null
            override val clock = FakeClock(Instant.ofEpochSecond(PumpScenes.NOW), ZoneOffset.UTC)
            override val sensor = flowOf(SensorState.None)
            override val appsShared = flowOf(emptySet<AppOutput>())
            override val systemAccess = NoSystemAccess
            override val pumpOffered = true
            override val pump = flowOf(PumpScenes.PUMP.pump)
            override val source = flowOf(SourceScenes.M780G.spec)
            override val sourceNow = flowOf(SourceScenes.M780G)
        }

    private fun show() =
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                (stack.last() as? SettingsRoute)?.let { route ->
                    SettingsScreen(
                        deps,
                        route,
                        { stack += it },
                        { stack.removeAt(stack.lastIndex) },
                        openSensor = { stack += SENSOR },
                        openSharing = {},
                    )
                }
            }
        }

    private fun summary(title: String): String =
        compose
            .onNodeWithText(title)
            .performScrollTo()
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.Text)
            .orEmpty()
            .joinToString(" | ")

    @Test
    fun `its rows say which pump and which source`() {
        show()
        compose.waitForIdle()
        assertEquals("Insulin pump | MiniMed 780G · 2 min ago", summary("Insulin pump"))
        assertEquals("Source | MiniMed 780G", summary("Source"))
        assertEquals("Sensor | Its life and reminders", summary("Sensor"))
    }

    @Test
    fun `Guides opens its guide by its card, and Back walks up`() {
        show()
        compose.onNodeWithText("Guides").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("What the symbols mean").assertIsDisplayed().performClick()
        assertEquals(listOf(SettingsRoute.Overview, SettingsRoute.Guides, SettingsRoute.Guide), stack.toList())
    }

    @Test
    fun `the search opens Sensor, then Sensor end inside it`() {
        show()
        compose.onAllNodesWithText("Search settings").onLast().performClick()
        compose.onAllNodes(hasSetTextAction()).onLast().performTextInput("sensor end")
        compose.waitForIdle()
        compose.onNodeWithText("Sensor end").performClick()
        assertEquals(listOf(SettingsRoute.Overview, SENSOR, SettingsRoute.SensorEnd), stack.toList())
    }

    private companion object {
        /** Settings › Sensor, the app's own page. */
        const val SENSOR = "sensor"
    }
}

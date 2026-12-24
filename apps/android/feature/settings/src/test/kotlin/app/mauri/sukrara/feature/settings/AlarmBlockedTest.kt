// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/**
 * *Like an alarm* while Android keeps alarms off the lock screen (#368): the alert's page and its night page say so with
 * *Allow*, and the row no longer promises it. Pictures in build/outputs/roborazzi with -Proborazzi.test.record=true.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class AlarmBlockedTest {
    @get:Rule val compose = createComposeRule()

    private val clock = FakeClock(Instant.parse("2026-10-27T14:00:00Z"))
    private val ui = AlertsUi(AlertSettings(), AlertUiState())
    private var allowed = 0

    private fun kind(
        kind: AlertKind,
        blocked: Boolean,
        dark: Boolean = false,
    ) = compose.setContent {
        SukraraTheme(dark = dark, dynamic = false) {
            AlertKindContent(kind, ui, clock, AlertKindActions(allowFullScreen = if (blocked) ({ allowed++ }) else null)) {}
        }
    }

    @Test fun `blocked, the alert's page says so with the step`() {
        kind(AlertKind.VERY_LOW, blocked = true)
        compose.onNodeWithText("Android doesn't let alerts open over the lock screen").performScrollTo()
        compose.onNodeWithText("Rings at alarm volume").assertExists()
        compose.onNodeWithText("Rings at alarm volume and opens over the lock screen").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/alarm-blocked-light.png")
        compose.onNodeWithText("Allow").performClick()
        assertEquals(1, allowed)
    }

    @Test fun `in Spanish, dark`() {
        RuntimeEnvironment.setQualifiers("+es")
        kind(AlertKind.VERY_LOW, blocked = true, dark = true)
        compose.onNodeWithText("Android no deja que las alertas se abran sobre la pantalla de bloqueo").performScrollTo()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/alarm-blocked-es-dark.png")
    }

    @Test fun `allowed, or for an alert that doesn't ring like an alarm, nothing is asked`() {
        kind(AlertKind.LOW, blocked = true)
        compose.onNodeWithText("Android doesn't let alerts open over the lock screen").assertDoesNotExist()
    }

    @Test fun `the night page says it too`() {
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                NightKindContent(
                    AlertKind.VERY_LOW,
                    ui.copy(settings = AlertSettings().let { it.copy(night = it.night.copy(on = true)) }),
                    {},
                    { allowed++ },
                ) {}
            }
        }
        compose.onNodeWithText("Allow").performScrollTo().performClick()
        assertEquals(1, allowed)
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.graph.GraphActions
import app.mauri.sukrara.feature.settings.graph.GraphContent
import app.mauri.sukrara.graph.GraphConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * A follower not in Custom (*Settings from*): the mirrored rows show the values in use and can't be changed; this
 * phone's own rows (alarm, sounds, the time per place, no data) stay editable.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReadOnlyRowsTest {
    @get:Rule val compose = createComposeRule()

    private val clock = FakeClock(Instant.parse("2026-10-27T14:00:00Z"))

    private fun kindPage(
        kind: AlertKind,
        mirrored: Boolean,
    ) = compose.setContent {
        SukraraTheme(dark = false, dynamic = false) {
            AlertKindContent(kind, AlertsUi(AlertSettings(), AlertUiState(), mirrored = mirrored), clock, AlertKindActions()) {}
        }
    }

    @Test fun mirroredAlertShowsItsRulesReadOnly() {
        kindPage(AlertKind.LOW, mirrored = true)
        compose.onNodeWithText("Use the low alert").assertIsNotEnabled()
        compose.onNodeWithText("Alert level").assertIsNotEnabled()
        compose.onNodeWithText("Like an alarm").assertIsEnabled()
    }

    @Test fun noDataStaysThisPhones() {
        kindPage(AlertKind.NO_DATA, mirrored = true)
        compose.onNodeWithText("Like an alarm").assertIsEnabled()
        assertTrue(!AlertsUi(AlertSettings(), AlertUiState(), mirrored = true).mirrors(AlertKind.NO_DATA))
    }

    @Test fun customEditsEverything() {
        kindPage(AlertKind.LOW, mirrored = false)
        compose.onNodeWithText("Alert level").assertIsEnabled()
    }

    @Test fun mirroredAlertsPageHasNoThresholdReview() {
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                AlertsSettingsContent(AlertsUi(AlertSettings(), AlertUiState(), mirrored = true), null, clock, AlertsActions()) {}
            }
        }
        assertEquals(0, compose.onAllNodesWithText("Review alert levels").fetchSemanticsNodes().size)
    }

    /** SPEC §10: this phone's own, only where another device reads the sensor (yours is on Settings › Sensor end). */
    @Test fun sensorEndedIsASwitchOnlyWhereSomeoneElsesGlucoseShows() {
        val ui = mutableStateOf(AlertsUi(AlertSettings(), AlertUiState(), mirrored = true, follower = true, owner = false))
        var edited = AlertSettings()
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                AlertsSettingsContent(ui.value, null, clock, AlertsActions(edit = { edited = it(edited) })) {}
            }
        }
        compose
            .onNodeWithText("Sensor ended")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        // off, nothing tells that the readings stopped: it says so first
        compose.onNodeWithText("Turn off Sensor ended?").assertIsDisplayed()
        assertEquals(true, edited.sensorEnded)
        compose.onNodeWithText("Turn off").performClick()
        assertEquals(false, edited.sensorEnded)
        assertEquals(0, compose.onAllNodesWithText("Turn off Sensor ended?").fetchSemanticsNodes().size)
        // on again without a question
        ui.value = ui.value.copy(settings = edited)
        compose.onNodeWithText("Sensor ended").performClick()
        assertEquals(true, edited.sensorEnded)
        ui.value = AlertsUi(AlertSettings(), AlertUiState())
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("Sensor ended").fetchSemanticsNodes().size)
    }

    @Test fun graphMirroredSectionsReadOnlyPerPlaceTimeEditable() {
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) { GraphContent(GraphConfig(), GraphActions(), {}, readOnly = true) }
        }
        compose.onNodeWithText("Vertical lines").assertIsNotEnabled()
        // Time shown opens its page, whose places are this phone's own (docs/38): the row stays enabled
        compose.onNodeWithText("Time shown").assertIsEnabled()
    }

    @Test fun rangesReadOnly() {
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) { ReadingsContent(GraphPrefs(), { _, _ -> }, {}, readOnly = true) }
        }
        compose.onNodeWithText("Low below").assertIsNotEnabled()
    }
}

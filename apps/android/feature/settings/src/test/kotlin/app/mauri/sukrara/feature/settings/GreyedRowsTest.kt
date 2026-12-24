// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.core.data.settings.SettingsFrom
import app.mauri.sukrara.core.model.AlertReadiness
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.designsystem.rows.SettingsHighlight
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.follower.SettingsFromActions
import app.mauri.sukrara.feature.settings.follower.SettingsFromContent
import app.mauri.sukrara.feature.settings.follower.SettingsFromState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneOffset

/**
 * #337: what can't be used now stays where it is, greyed, and says what it needs (docs/SETTINGS.md §2): the first page and
 * Alerts of a phone that follows someone, shows someone else's glucose from a service, or follows nobody.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-420dpi")
class GreyedRowsTest {
    @get:Rule val compose = createComposeRule()

    private val clock = FakeClock(Instant.parse("2026-10-27T14:00:00Z"), ZoneOffset.UTC)

    private fun show(content: @Composable () -> Unit) = compose.setContent { SukraraTheme(dark = false, dynamic = false) { content() } }

    /** Everything a row says: its title, what it is and why it is greyed. */
    private fun says(row: SemanticsNodeInteraction): List<String> =
        row
            .performScrollTo()
            .fetchSemanticsNode()
            .config[SemanticsProperties.Text]
            .flatMap { it.text.split("\n") }

    private fun firstPage(
        actions: OverviewActions,
        linked: Boolean,
        wearer: Boolean,
    ) = show {
        SettingsOverviewContent(
            true,
            AlertUiState(),
            AlertReadiness.Ready,
            clock,
            actions,
            sharing = OverviewSharing(wearer = wearer),
            settingsFrom = if (linked) SettingsFromState(SettingsFrom.Wearer, "Ana", null) else null,
        ) {}
    }

    @Test
    fun aFollowersFirstPageKeepsHowYouAppearAndBackup() {
        val opened = mutableListOf<String>()
        firstPage(
            OverviewActions(openProfile = { opened += "profile" }, openBackup = { opened += "backup" }),
            linked = true,
            wearer = false,
        )
        for (title in listOf("How you appear", "Backup")) {
            val row = compose.onNodeWithText(title)
            assertTrue(title, "Only with your own glucose" in says(row))
            row.performTouchInput { click() }
        }
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun settingsFromOpensAlsoWhileNobodyIsFollowed() {
        val opened = mutableListOf<SettingsRoute>()
        firstPage(OverviewActions(open = { opened += it }), linked = false, wearer = true)
        val row = compose.onNodeWithText("Settings from")
        assertTrue("Needs to follow someone" in says(row))
        row.performClick()
        assertEquals(listOf<SettingsRoute>(SettingsRoute.SettingsFrom), opened)
    }

    @Test
    fun aGreyedRowFoundInTheSearchFlashesOnTheFirstPage() {
        val opened = mutableListOf<Any>()
        firstPage(OverviewActions(open = { opened += it }, openBackup = { opened += "backup" }), linked = true, wearer = false)
        compose.onAllNodesWithText("Search settings").onLast().performClick()
        compose.onAllNodes(hasSetTextAction()).onLast().performTextInput("backup")
        compose.waitForIdle()
        compose.onAllNodes(hasText("Backup") and hasText("Settings", substring = true)).onLast().performClick()
        compose.waitForIdle()
        assertEquals(emptyList<Any>(), opened)
        assertEquals("Backup", SettingsHighlight.shown)
    }

    @Test
    fun settingsFromsPageIsGreyedWithoutAnyoneToFollow() {
        var chose = 0
        show {
            SettingsFromContent(
                SettingsFromState(SettingsFrom.Wearer, null, null),
                clock,
                SettingsFromActions(choose = { chose++ }),
                onBack = {},
                why = greyedUnless(false, "Needs to follow someone"),
            )
        }
        compose.onAllNodesWithText("Needs to follow someone", substring = true).onLast().assertExists()
        compose.onNodeWithText("This phone's own").assertIsNotEnabled().performTouchInput { click() }
        assertEquals(0, chose)
        // nothing is waited for: there is nobody
        compose.onNodeWithText("Waiting for their settings").assertDoesNotExist()
    }

    private fun alerts(
        ui: AlertsUi,
        actions: AlertsActions = AlertsActions(),
    ) = show { AlertsSettingsContent(ui, null, clock, actions) {} }

    @Test
    fun theUnansweredVeryLowSaysWhatItNeeds() {
        val edits = mutableListOf<AlertSettings>()
        val ui = AlertsUi(AlertSettings(), AlertUiState(), owner = false, follower = true, mirrored = false)
        alerts(ui, AlertsActions(edit = { edits += it(ui.settings) }))
        val row = compose.onNodeWithText("When they don't answer a very low")
        assertTrue("Needs their settings in use" in says(row))
        row.assertIsNotEnabled().performTouchInput { click() }
        assertEquals(emptyList<AlertSettings>(), edits)
    }

    @Test
    fun someoneElsesServiceHasNobodyToTell() {
        alerts(AlertsUi(AlertSettings(), AlertUiState(), owner = false))
        val row = compose.onNodeWithText("Tell my followers")
        assertTrue("Only with your own glucose" in says(row))
        row.assertIsNotEnabled()
        // the wearer's own phone can always use it, also before anyone follows
    }

    @Test
    fun theLevelsReviewIsTheirsWhileTheirSettingsApply() {
        var opened = 0
        alerts(
            AlertsUi(AlertSettings(), AlertUiState(), owner = false, follower = true, mirrored = true),
            AlertsActions(openReview = { opened++ }),
        )
        val row = compose.onNodeWithText("Review alert levels")
        assertTrue("Comes from their phone" in says(row))
        row.performTouchInput { click() }
        assertEquals(0, opened)
    }

    @Test
    fun theirPumpOpensAndItsAlarmsAreGreyedWithoutAnyoneToFollow() {
        var opened = 0
        alerts(AlertsUi(AlertSettings(), AlertUiState()), AlertsActions(openPumpAlarms = { opened++ }))
        val row = compose.onNodeWithText("Their pump")
        assertTrue("Needs to follow someone with a pump" in says(row))
        row.performClick()
        assertEquals(1, opened)
    }

    @Test
    fun theirPumpsAlarmsAreEditedOnTheirPage() {
        val ui = AlertsUi(AlertSettings(), AlertUiState(), follower = true, owner = false)
        val edits = mutableListOf<AlertSettings>()
        show { PumpAlarmsContent(ui, { edits += it(ui.settings) }) {} }
        val row = compose.onNodeWithText("Insulin low")
        assertTrue("Little left in the reservoir or the pod" in says(row))
        row.performClick()
        assertEquals(ui.settings.pump + PumpAlertKind.INSULIN_LOW, edits.single().pump)
    }

    @Test
    fun theirPumpsAlarmsAreGreyedForAWearer() {
        val edits = mutableListOf<AlertSettings>()
        show { PumpAlarmsContent(AlertsUi(AlertSettings(), AlertUiState()), { edits += it(AlertSettings()) }) {} }
        compose
            .onNodeWithText("Insulin low")
            .performScrollTo()
            .assertIsNotEnabled()
            .performTouchInput { click() }
        assertEquals(emptyList<AlertSettings>(), edits)
    }
}

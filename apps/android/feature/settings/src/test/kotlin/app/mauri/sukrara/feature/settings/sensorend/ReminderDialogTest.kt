// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sensorend

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.mauri.sukrara.core.model.SensorEndConfig
import app.mauri.sukrara.core.model.SensorReminder
import app.mauri.sukrara.core.model.SensorState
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
 * #181, #226: a reminder's dialog is SPA's SettingsDialog: the kind as radio rows (TalkBack: radio buttons, one
 * selected), the day or the hours through the one number input, the time row, what it does for this sensor, and
 * Remove / Cancel / Save.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class ReminderDialogTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-11-11T10:00:00Z")
    private val end = now.plusSeconds(3 * 86_400)
    private var config = SensorEndConfig(reminders = listOf(SensorReminder(1, 9 * 60)))

    private fun show() =
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                SensorEndContent(
                    SensorEndPrefs(config, 8, SensorState.Active(end)),
                    now,
                    SensorEndActions(change = { config = it(config) }),
                    onBack = {},
                )
            }
        }

    @Test
    fun theDayComesFromTheNumberInputAndIsSaved() {
        show()
        compose.onNodeWithText("1 day before", substring = true).performScrollTo().performClick()
        compose.onNode(hasText("On a day, at a time") and isSelectable()).assertIsSelected()
        compose.onNodeWithText("Day").performClick()
        val two = compose.onNodeWithText("2 days before")
        assertEquals(Role.RadioButton, two.fetchSemanticsNode().config[SemanticsProperties.Role])
        two.performClick()
        compose.onAllNodesWithText("Save").onLast().performClick()
        assertEquals(listOf(SensorReminder(2, 9 * 60)), config.reminders)
    }

    @Test
    fun hoursBeforeTheEndAreAKindOfTheirOwn() {
        show()
        compose.onNodeWithText("Add reminder").performScrollTo().performClick()
        compose.onNodeWithText("Hours before the end").performClick()
        compose.onNodeWithText("Hours before").performClick()
        compose.onNodeWithText("48 hours before the end").performClick()
        compose.onAllNodesWithText("Save").onLast().performClick()
        assertEquals(listOf(SensorReminder.hours(48), SensorReminder(1, 9 * 60)), config.normalized().reminders)
    }

    @Test
    fun aRepeatOfAReminderInTheListCantBeSaved() {
        show()
        compose.onNodeWithText("Add reminder").performScrollTo().performClick()
        compose.onNodeWithText("You have this reminder already").assertExists()
        compose.onAllNodesWithText("Save").onLast().assertIsNotEnabled()
    }

    @Test
    fun anExistingReminderCanBeRemoved() {
        show()
        compose.onNodeWithText("1 day before", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("Remove").performClick()
        assertEquals(emptyList<SensorReminder>(), config.reminders)
    }

    /** What the dialog says for this sensor: when it comes, already past, inside the end countdown, or a repeat. */
    @Test
    fun theFateForThisSensor() {
        val s = ReminderSensor(end.epochSecond, now.epochSecond, 8)
        val z = ZoneOffset.UTC
        assertEquals(ReminderFate.COMES, reminderFate(SensorReminder(1, 9 * 60), emptyList(), s, z).first)
        assertEquals(ReminderFate.PASSED, reminderFate(SensorReminder(7, 9 * 60), emptyList(), s, z).first)
        assertEquals(ReminderFate.COUNTDOWN, reminderFate(SensorReminder.hours(3), emptyList(), s, z).first)
        assertEquals(ReminderFate.COMES, reminderFate(SensorReminder.hours(3), emptyList(), s.copy(countdownHours = 0), z).first)
        assertEquals(ReminderFate.DUPLICATE, reminderFate(SensorReminder.hours(3), listOf(SensorReminder.hours(3)), s, z).first)
        assertEquals(ReminderFate.NONE, reminderFate(SensorReminder.hours(3), emptyList(), s.copy(end = null), z).first)
    }
}

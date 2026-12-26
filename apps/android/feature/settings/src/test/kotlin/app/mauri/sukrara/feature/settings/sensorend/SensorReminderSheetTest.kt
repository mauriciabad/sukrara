// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sensorend

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast
import java.time.Instant
import java.time.ZoneOffset

/** #181, #226, #315: a sensor reminder's sheet: days or hours before, what it does for this sensor, *Delete* with its *Undo*. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h891dp")
class SensorReminderSheetTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-11-11T10:00:00Z")
    private val end = now.plusSeconds(3 * 86_400)
    private var config by mutableStateOf(SensorEndConfig(reminders = listOf(SensorReminder(1, 9 * 60))))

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

    private fun save() {
        compose.onNodeWithTag("sheet-confirm").performClick()
        compose.waitForIdle()
    }

    @Test
    fun oneDayEarlier() {
        show()
        compose.onNodeWithText("1 day before", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("Edit reminder").assertExists()
        compose.onNodeWithText("Days before").assertIsSelected()
        compose.onNodeWithContentDescription("1 day earlier").performClick()
        save()
        assertEquals(listOf(SensorReminder(2, 9 * 60)), config.reminders)
    }

    @Test
    fun hoursBeforeTheEndAreAKindOfTheirOwn() {
        show()
        compose.onNodeWithContentDescription("Add reminder").performScrollTo().performClick()
        compose.onNodeWithText("Hours before").performClick()
        val wheel = compose.onNodeWithTag("number-wheel")
        val at = wheel.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        wheel.performSemanticsAction(SemanticsActions.SetProgress) { it(at.current + 36) }
        compose.waitForIdle()
        compose.onNodeWithTag("form-result").assertContentDescriptionContains("Next:", substring = true)
        save()
        assertEquals(listOf(SensorReminder.hours(48), SensorReminder(1, 9 * 60)), config.normalized().reminders)
    }

    @Test
    fun aRepeatOfAReminderInTheListCantBeSaved() {
        show()
        compose.onNodeWithContentDescription("Add reminder").performScrollTo().performClick()
        compose.onNodeWithTag("form-error").assertTextContains("You have this reminder already")
        compose.onNodeWithTag("sheet-confirm").assertIsNotEnabled().performClick()
        assertEquals("You have this reminder already", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun aDeletedReminderComesBackWithUndo() {
        show()
        compose.onNodeWithText("1 day before", substring = true).performScrollTo().performClick()
        compose.onNodeWithContentDescription("Delete reminder").performClick()
        compose.waitForIdle()
        assertEquals(emptyList<SensorReminder>(), config.reminders)
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        assertEquals(listOf(SensorReminder(1, 9 * 60)), config.reminders)
    }

    /** What the sheet says for this sensor: when it comes, already past, inside the end countdown, or a repeat. */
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

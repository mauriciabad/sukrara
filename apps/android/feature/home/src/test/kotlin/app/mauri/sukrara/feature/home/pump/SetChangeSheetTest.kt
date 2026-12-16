// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home.pump

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import app.mauri.sukrara.core.model.SensorReminder
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetConfig
import app.mauri.sukrara.core.model.pump.SetReminderConfig
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.graph.ClockText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** The Pump page's sheets (#315): a set change logged, corrected and deleted, and a reminder of the set, each with its way back. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h891dp")
class SetChangeSheetTest {
    @get:Rule val compose = createComposeRule()

    private val zone = ZoneId.of("Europe/Madrid")

    private fun at(s: String): Instant = LocalDateTime.parse(s).atZone(zone).toInstant()

    private val now = at("2026-12-16T19:00") // a Wednesday
    private val entry =
        Treatment(
            "s1",
            TreatmentKind.SiteChange,
            0.0,
            at("2026-12-14T20:14").plusSeconds(37),
            modifiedAt = at("2026-12-14T20:14"),
            origin = TreatmentOrigin.Phone,
            site = SiteSet("extended", 6), // logged when hers lasted 6 days
        )
    private var page by mutableStateOf(
        PumpPageState(
            now = now,
            treatments = listOf(entry),
            params = PumpParams(zone = zone, sets = SetConfig(chosen = listOf("set3", "extended"))),
            choice = SetChoice(listOf("set3", "extended"), "extended", 3),
            reminders = SetReminderConfig(),
            editable = entry,
        ),
    )
    private var done by mutableStateOf<SetDone?>(null)
    private val saved = mutableListOf<Triple<Treatment?, Instant?, String?>>()
    private val calls = mutableListOf<String>()

    @Before fun clock() {
        ClockText.hour24Source = { true }
    }

    @After fun clockBack() {
        ClockText.hour24Source = null
    }

    private fun show() =
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                PumpPage(
                    page,
                    done,
                    PumpCallbacks(
                        onSave = { e, t, type -> saved += Triple(e, t, type) },
                        onDelete = {
                            calls += "delete ${it.id}"
                            page = page.copy(treatments = emptyList(), editable = null)
                            done = SetDone.Deleted(it)
                        },
                        onUndo = {
                            calls += "undo"
                            done = null
                        },
                        onDoneGone = { done = null },
                        onReminders = { page = page.copy(reminders = it) },
                    ),
                    zone = zone,
                )
            }
        }

    private fun tap(text: String) = compose.onNode(hasText(text) and hasClickAction()).performClick()

    private fun turn(field: String, by: Int) {
        val at = compose.onNodeWithContentDescription(field).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        compose.onNodeWithContentDescription(field).performSemanticsAction(SemanticsActions.SetProgress) { it(at.current + by) }
        compose.waitForIdle()
    }

    private fun row(text: String) = compose.onNode(hasAnyAncestor(hasTestTag("pump-last-change")) and hasText(text))

    private fun result() = compose.onNodeWithTag("form-result")

    @Test
    fun logChangeIsNowWithTheSetSheUsedLast() {
        show()
        tap("Log change")
        compose.onNodeWithText("Log set change").assertExists()
        compose.onNodeWithText("Now").assertIsSelected()
        compose.onNode(hasText("Extended") and hasText("7 days") and isSelectable()).assertIsSelected()
        result().assertContentDescriptionContains("Wed 23", substring = true)
        compose.onNodeWithTag("sheet-delete").assertDoesNotExist()
        tap("Save")
        compose.waitForIdle()
        // no time: the log takes the moment of the tap
        assertEquals(listOf(Triple(null, null, "extended")), saved.toList())
        compose.onNodeWithText("Log set change").assertDoesNotExist()
    }

    @Test
    fun anotherSetAndYesterday() {
        show()
        tap("Log change")
        tap("Yesterday")
        compose.onNode(hasText("3-day set") and hasText("3 days") and isSelectable()).performClick()
        result().assertContentDescriptionContains("Fri 18", substring = true)
        turn("Hour", by = 1)
        tap("Save")
        compose.waitForIdle()
        assertEquals(listOf(Triple(null, at("2026-12-15T20:00"), "set3")), saved.toList())
    }

    @Test
    fun laterThanNowCantBeSavedUntilTheClockGetsThere() {
        show()
        tap("Log change")
        tap("Today")
        turn("Minute", by = 5)
        compose.onNodeWithText("Can't be in the future").assertExists()
        result().assertDoesNotExist()
        compose.onNodeWithTag("sheet-confirm").assertIsNotEnabled()
        page = page.copy(now = now.plusSeconds(300))
        compose.waitForIdle()
        compose.onNodeWithTag("sheet-confirm").assertIsEnabled()
    }

    /** A new reservoir she hasn't said anything about: both usually go in together. */
    @Test
    fun itOpensOnANewReservoirsTime() {
        page = page.copy(pendingRefill = at("2026-12-16T17:20").epochSecond)
        show()
        tap("Log change")
        compose.onNodeWithText("Today").assertIsSelected()
        tap("Save")
        compose.waitForIdle()
        assertEquals(at("2026-12-16T17:20"), saved.single().second)
    }

    @Test
    fun anOpenCalendarWaitsForItsDay() {
        show()
        tap("Log change")
        compose.onNodeWithContentDescription("Other day").performClick()
        compose.onNodeWithTag("sheet-confirm").assertIsNotEnabled()
        compose.onNodeWithText("Now").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("sheet-confirm").assertIsEnabled()
    }

    @Test
    fun cancelLeavesEverything() {
        show()
        tap("Log change")
        tap("Yesterday")
        tap("Cancel")
        compose.waitForIdle()
        compose.onNodeWithText("Log set change").assertDoesNotExist()
        assertEquals(emptyList<Any>(), saved)
    }

    @Test
    fun theLastChangeIsCorrectedWithItsOwnTimeSetAndDays() {
        show()
        row("Mon 14 Dec, 20:14").performClick()
        compose.onNodeWithText("Edit set change").assertExists()
        compose.onNodeWithText("Mon 14 Dec").assertIsSelected()
        // the length it was logged with, not today's
        compose.onNode(hasText("Extended") and hasText("6 days") and isSelectable()).assertIsSelected()
        result().assertContentDescriptionContains("Sun 20", substring = true)
        tap("Save")
        compose.waitForIdle()
        assertEquals(listOf(Triple(entry, entry.at, "extended")), saved.toList())
    }

    @Test
    fun deletedFromItsSheetItHasUndo() {
        show()
        row("Last change").performClick()
        compose.onNodeWithContentDescription("Delete set change").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Edit set change").assertDoesNotExist()
        compose.onNodeWithText("Set change deleted").assertExists()
        tap("Undo")
        compose.waitForIdle()
        assertEquals(listOf("delete s1", "undo"), calls)
    }

    @Test
    fun aChangeThatWasntSavedSaysSo() {
        show()
        done = SetDone.Failed
        compose.waitForIdle()
        compose.onNodeWithText("Set change not saved. Try again").assertExists()
    }

    @Test
    fun theConfirmationCorrectsAndUndoes() {
        val new = entry.copy(id = "s2", at = now, site = SiteSet("set3", 3))
        show()
        page = page.copy(treatments = listOf(entry, new), editable = new)
        done = SetDone.Logged(new)
        compose.waitForIdle()
        compose.onNodeWithText("Set changed 19:00 · 3-day set, 3 days").assertExists()
        compose.onNodeWithTag("pump-change").performClick()
        compose.onNodeWithText("Edit set change").assertExists()
        compose.onNodeWithText("Today").assertIsSelected()
        tap("Cancel")
        compose.waitForIdle()
        compose.onNodeWithTag("pump-undo").performClick()
        assertEquals(listOf("undo"), calls)
    }

    @Test
    fun aPumpsOwnReportIsntEditable() {
        val part = PumpPart(PartKind.Site, type = "extended", lifeDays = 7, start = at("2026-12-15T09:00").epochSecond, by = PartBy.Pump)
        page = page.copy(pump = PumpState(parts = listOf(part)))
        show()
        row("Tue 15 Dec, 09:00 · from the pump").assertHasNoClickAction()
    }

    /** A follower that may not log sees the wearer's set, without a button that would do nothing. */
    @Test
    fun whereNothingCanBeLoggedThereIsNoButton() {
        page = page.copy(choice = null, editable = null)
        show()
        compose.onNodeWithTag("pump-log-change").assertDoesNotExist()
        row("Last change").assertHasNoClickAction()
    }

    @Test
    fun aReminderOneDayEarlier() {
        show()
        compose.onNodeWithContentDescription("Add reminder").performScrollTo().performClick()
        compose.onNodeWithText("New reminder").assertExists()
        // it opens on the one she has: the due day at 20:00
        compose.onNodeWithText("You have this reminder already").assertExists()
        compose.onNodeWithTag("sheet-confirm").assertIsNotEnabled()
        compose.onNodeWithContentDescription("1 day later").assertIsNotEnabled()
        compose.onNodeWithContentDescription("1 day earlier").performClick()
        result().assertContentDescriptionContains("Next: Sat 19", substring = true)
        tap("Save")
        compose.waitForIdle()
        assertEquals(listOf(SensorReminder(1, 1200), SensorReminder(0, 1200)), page.reminders?.reminders)
    }

    @Test
    fun oneThatHasPassedForThisSetSaysSo() {
        show()
        compose.onNodeWithText("On the due day").performScrollTo().performClick()
        repeat(4) { compose.onNodeWithContentDescription("1 day earlier").performClick() } // Wed 16 at 20:00: in an hour
        result().assertContentDescriptionContains("Next: today, 20:00", substring = true)
        turn("Hour", by = -2)
        result().assertContentDescriptionContains("Already past for this set: from the next one", substring = true)
        compose.onNodeWithTag("sheet-confirm").assertIsEnabled()
    }

    @Test
    fun aDeletedReminderComesBackWithUndo() {
        show()
        compose.onNodeWithText("On the due day").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Delete reminder").performClick()
        compose.waitForIdle()
        assertEquals(emptyList<SensorReminder>(), page.reminders?.reminders)
        compose.onNodeWithText("Reminder deleted").assertExists()
        tap("Undo")
        compose.waitForIdle()
        assertEquals(listOf(SensorReminder(0, 1200)), page.reminders?.reminders)
    }

    @Test
    fun everyDayUntilItsChangedIsASwitchOfItsOwn() {
        page = page.copy(reminders = SetReminderConfig(reminders = listOf(SensorReminder(1, 9 * 60), SensorReminder(0, 21 * 60))))
        show()
        compose.onNodeWithText("From the day after it's due, at 21:00").performScrollTo().assertExists()
        compose.onNodeWithTag("pump-reminders-daily").performClick()
        assertEquals(false, page.reminders?.daily)
        assertEquals(true, page.reminders?.on)
    }
}

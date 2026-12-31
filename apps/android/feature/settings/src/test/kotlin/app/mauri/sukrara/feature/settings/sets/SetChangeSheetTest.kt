// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sets

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
import app.mauri.sukrara.core.model.pump.MySet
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
import org.robolectric.shadows.ShadowToast
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** The Infusion set page's sheets (#315): a set change logged, corrected and deleted, and a reminder of the set, each with its way back. */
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
            site = SiteSet("minimed-extended", 6), // logged when hers lasted 6 days
        )
    private val sets = listOf(MySet("minimed-mio-advance", 3), MySet("minimed-extended", 7))
    private var page by mutableStateOf(
        InfusionSetUi(
            now = now,
            treatments = listOf(entry),
            params = PumpParams(zone = zone, sets = SetConfig(sets)),
            choice = SetChoice(sets, "minimed-extended"),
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
                InfusionSetContent(
                    page,
                    done,
                    InfusionSetActions(
                        save = { e, t, type -> saved += Triple(e, t, type) },
                        delete = {
                            calls += "delete ${it.id}"
                            page = page.copy(treatments = emptyList(), editable = null)
                            done = SetDone.Deleted(it)
                        },
                        undo = {
                            calls += "undo"
                            done = null
                        },
                        doneGone = { done = null },
                        reminders = { page = page.copy(reminders = it) },
                        autoSet = { page = page.copy(autoSet = it) },
                        refill = { yes, _ -> calls += "refill:$yes" },
                        openAddSet = { calls += "add" },
                        openChoosePump = { calls += "pump" },
                        openMySets = { calls += "sets" },
                    ),
                    onBack = {},
                    zone = zone,
                )
            }
        }

    /** A tap on the greyed *Save* says why (a toast: a snackbar would be under the sheet). */
    private fun saveSays(why: String) {
        compose.onNodeWithTag("sheet-confirm").assertIsNotEnabled().performClick()
        compose.waitForIdle()
        assertEquals(why, ShadowToast.getTextOfLatestToast())
    }

    private fun tap(text: String) = compose.onNode(hasText(text) and hasClickAction()).performClick()

    private fun turn(field: String, by: Int) {
        val at = compose.onNodeWithContentDescription(field).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        compose.onNodeWithContentDescription(field).performSemanticsAction(SemanticsActions.SetProgress) { it(at.current + by) }
        compose.waitForIdle()
    }

    private fun row(text: String) = compose.onNode(hasAnyAncestor(hasTestTag("set-last-change")) and hasText(text))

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
        assertEquals(listOf(Triple(null, null, "minimed-extended")), saved.toList())
        compose.onNodeWithText("Log set change").assertDoesNotExist()
    }

    @Test
    fun anotherSetAndYesterday() {
        show()
        tap("Log change")
        tap("Yesterday")
        compose.onNode(hasText("Mio Advance") and hasText("3 days") and isSelectable()).performClick()
        result().assertContentDescriptionContains("Fri 18", substring = true)
        turn("Hour", by = 1)
        tap("Save")
        compose.waitForIdle()
        assertEquals(listOf(Triple(null, at("2026-12-15T20:00"), "minimed-mio-advance")), saved.toList())
    }

    @Test
    fun laterThanNowCantBeSavedUntilTheClockGetsThere() {
        show()
        tap("Log change")
        tap("Today")
        turn("Minute", by = 5)
        compose.onNodeWithTag("form-error").assertTextContains("Can't be in the future")
        result().assertDoesNotExist()
        saveSays("Can't be in the future")
        page = page.copy(now = now.plusSeconds(300))
        compose.waitForIdle()
        compose.onNodeWithTag("sheet-confirm").assertIsEnabled()
    }

    /** A new reservoir she hasn't said anything about: both usually go in together. */
    @Test
    fun oneSetCanOptOutWithoutTurningRemindersOff() {
        page = page.copy(params = page.params.copy(sets = SetConfig(sets.take(1))))
        show()
        compose.onNodeWithTag("set-auto").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(false, page.autoSet)
        assertEquals(true, page.reminders.on)
        compose.onNodeWithTag("set-auto").performClick()
        compose.waitForIdle()
        assertEquals(true, page.autoSet)
    }

    @Test
    fun withoutASetTheReservoirQuestionStillHasAnExit() {
        page =
            page.copy(
                params = PumpParams(zone = zone),
                choice = SetChoice(emptyList(), null),
                treatments = emptyList(),
                pendingRefill = now.epochSecond - 300,
            )
        show()
        compose.onNodeWithTag("set-refill-no").performScrollTo().performClick()
        assertEquals(listOf("refill:false"), calls)
    }

    @Test
    fun severalSetsAskWhichAtTheRefillTime() {
        page = page.copy(pendingRefill = at("2026-12-16T17:20").epochSecond)
        show()
        compose.onNodeWithTag("set-refill-yes").performClick()
        compose.waitForIdle()
        assertEquals(0, saved.size)
        tap("Save")
        compose.waitForIdle()
        assertEquals(at("2026-12-16T17:20"), saved.single().second)
    }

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
        saveSays("Pick a day")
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
        assertEquals(listOf(Triple(entry, entry.at, "minimed-extended")), saved.toList())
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
        val new = entry.copy(id = "s2", at = now, site = SiteSet("minimed-mio-advance", 3))
        show()
        page = page.copy(treatments = listOf(entry, new), editable = new)
        done = SetDone.Logged(new)
        compose.waitForIdle()
        compose.onNodeWithText("Set changed 19:00 · Mio Advance, 3 days").assertExists()
        compose.onNodeWithTag("set-change").performClick()
        compose.onNodeWithText("Edit set change").assertExists()
        compose.onNodeWithText("Today").assertIsSelected()
        tap("Cancel")
        compose.waitForIdle()
        compose.onNodeWithTag("set-undo").performClick()
        assertEquals(listOf("undo"), calls)
    }

    @Test
    fun aPumpsOwnReportIsntEditable() {
        val part =
            PumpPart(PartKind.Site, type = "minimed-extended", lifeDays = 7, start = at("2026-12-15T09:00").epochSecond, by = PartBy.Pump)
        page = page.copy(pump = PumpState(parts = listOf(part)))
        show()
        row("Tue 15 Dec, 09:00 · from the pump").assertHasNoClickAction()
    }

    /** A follower that may not log sees the wearer's set; what is on the wearer's phone is greyed, each with its reason. */
    @Test
    fun aFollowerSeesWhyItCantLogAndWhereTheRestIs() {
        page = page.copy(canLog = false, wearer = false, editable = null, params = PumpParams(zone = zone))
        show()
        compose.onNodeWithText("4 days left").assertExists()
        compose.onNodeWithTag("set-log-change").assertIsNotEnabled()
        // written under the button, and what the button itself says to TalkBack and to a tap
        compose.onAllNodesWithText("Only they can add treatments").assertCountEquals(2)
        row("Last change").assertHasNoClickAction()
        // the list is on their phone: the row says so and doesn't open
        compose.onNodeWithText("My infusion sets").performScrollTo().performClick()
        assertEquals(emptyList<String>(), calls)
        compose.onNodeWithText("Log set changes automatically").assertIsNotEnabled()
        // Her sets, automatic logging, reminders and the tap's snackbar all explain the restriction.
        compose.onAllNodesWithText("Comes from their phone", substring = true).assertCountEquals(7)
        compose.onNodeWithTag("set-reminders-daily").performScrollTo()
        compose.onNodeWithText("Every day until it's changed").assertIsNotEnabled()
    }

    /** The + after the sets leads to the list, and the sheet is still there on the way back. */
    @Test
    fun anotherSetIsAddedFromTheSheet() {
        show()
        tap("Log change")
        compose.onNodeWithTag("set-add").performScrollTo().performClick()
        assertEquals(listOf("add"), calls)
        page = page.copy(choice = SetChoice(sets + MySet("minimed-sure-t", 2), "minimed-extended"))
        compose.waitForIdle()
        compose.onNode(hasText("Sure-T") and isSelectable()).assertExists()
    }

    /** Nothing added yet: a change can still be logged (from the reminder, the dialog), it only has no days. */
    @Test
    fun withoutAnySetThePageAsksForOne() {
        page = page.copy(treatments = emptyList(), editable = null, choice = SetChoice(emptyList(), null), params = PumpParams(zone = zone))
        show()
        compose.onNodeWithText("No infusion sets yet").assertExists()
        compose.onNodeWithTag("set-log-change").assertDoesNotExist()
        // written once, under the switch; the rows below say it to TalkBack and to a tap
        compose.onNode(hasText("Needs an infusion set") and hasText("Remind me to change it")).assertExists()
        compose.onNodeWithText("On the due day").assertIsNotEnabled()
        tap("Add infusion set")
        assertEquals(listOf("add"), calls)
    }

    @Test
    fun withoutAPumpTheFirstRowIsTheWayToOne() {
        page = page.copy(hasPump = false, canLog = false)
        show()
        compose.onNodeWithText("This page needs one").performClick()
        assertEquals(listOf("pump"), calls)
        // the row above is the reason: nothing repeats it
        compose.onNodeWithText("Only they can add treatments").assertDoesNotExist()
        compose.onNodeWithTag("set-log-change").assertIsNotEnabled()
        compose.onNodeWithTag("set-last-change").assertDoesNotExist()
    }

    @Test
    fun aLateSetSaysHowLateAndSinceWhen() {
        page = page.copy(now = at("2026-12-22T19:00"))
        show()
        compose.onNodeWithText("2 days late").assertExists()
        compose.onNodeWithText("It was due on Sun 20 Dec").assertExists()
        compose.onNodeWithText("Next: today, 20:00").assertExists()
    }

    @Test
    fun aReminderOneDayEarlier() {
        show()
        compose.onNodeWithContentDescription("Add reminder").performScrollTo().performClick()
        compose.onNodeWithText("New reminder").assertExists()
        // it opens on the one she has: the due day at 20:00
        compose.onNodeWithTag("form-error").assertTextContains("You have this reminder already")
        saveSays("You have this reminder already")
        compose.onNodeWithContentDescription("1 day later").assertIsNotEnabled().performClick()
        assertEquals("It can't be later", ShadowToast.getTextOfLatestToast())
        compose.onNodeWithContentDescription("1 day earlier").performClick()
        result().assertContentDescriptionContains("Next: Sat 19", substring = true)
        tap("Save")
        compose.waitForIdle()
        assertEquals(listOf(SensorReminder(1, 1200), SensorReminder(0, 1200)), page.reminders.reminders)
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
        assertEquals(emptyList<SensorReminder>(), page.reminders.reminders)
        compose.onNodeWithText("Reminder deleted").assertExists()
        tap("Undo")
        compose.waitForIdle()
        assertEquals(listOf(SensorReminder(0, 1200)), page.reminders.reminders)
    }

    @Test
    fun everyDayUntilItsChangedIsASwitchOfItsOwn() {
        page = page.copy(reminders = SetReminderConfig(reminders = listOf(SensorReminder(1, 9 * 60), SensorReminder(0, 21 * 60))))
        show()
        compose.onNodeWithText("From the day after it's due, at 21:00").performScrollTo().assertExists()
        compose.onNodeWithTag("set-reminders-daily").performClick()
        assertEquals(false, page.reminders.daily)
        assertEquals(true, page.reminders.on)
    }
}

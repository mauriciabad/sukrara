// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * When something happened, by hand and by TalkBack (#315): *Now* is no clock time, every other button unfolds the time at
 * the present one, the calendar ends with a tap, and the wheel is set without scrolling.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // the parts measure their words
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h1200dp")
class MomentPickerTest {
    @get:Rule val compose = createComposeRule()

    private val zone = ZoneId.of("Europe/Madrid")
    private var now by mutableStateOf(Instant.parse("2026-12-16T13:00:00Z")) // Wed 16 Dec, 14:00
    private val today = LocalDate.of(2026, 12, 16)
    private val state = MomentState()
    private var error by mutableStateOf<String?>(null)
    private var daysShown by mutableStateOf(true)
    private var done = 0

    private fun show(
        hour24: Boolean = true,
        earliest: LocalDate? = null,
        width: Int = 363,
        ago: Boolean = false,
    ) = compose.setContent {
        SukraraTheme(dark = false, dynamic = false) {
            Column(Modifier.width(width.dp).verticalScroll(rememberScrollState())) {
                MomentPicker(
                    state,
                    now,
                    is24Hour = hour24,
                    zone = zone,
                    earliest = earliest,
                    error = error,
                    ago = ago,
                    daysShown = daysShown,
                    onDone = { done++ },
                )
            }
        }
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    /** What TalkBack's swipe up or down on a field does. */
    private fun turn(
        field: String,
        by: Int,
    ) {
        val at = compose.onNodeWithContentDescription(field).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        compose.onNodeWithContentDescription(field).performSemanticsAction(SemanticsActions.SetProgress) { it(at.current + by) }
        compose.waitForIdle()
    }

    private fun field(name: String) =
        compose.onNodeWithContentDescription(name).fetchSemanticsNode().config[SemanticsProperties.StateDescription]

    @Test
    fun opensOnNowWithoutAnyClockTime() {
        show()
        compose.onNodeWithText("Now").assertIsSelected()
        compose.onNodeWithTag("time-wheels").assertDoesNotExist()
        assertEquals(now, state.instant(now, zone))
        now = now.plusSeconds(600)
        assertEquals(now, state.instant(now, zone))
    }

    @Test
    fun theButtonsAreOneChoiceOfFour() {
        show()
        for (b in listOf("Now", "Today", "Yesterday")) {
            assertEquals(Role.RadioButton, compose.onNodeWithText(b).fetchSemanticsNode().config[SemanticsProperties.Role])
        }
        val calendar = compose.onNodeWithContentDescription("Other day")
        assertEquals(Role.RadioButton, calendar.fetchSemanticsNode().config[SemanticsProperties.Role])
        val group = compose.onNodeWithTag("moment-days").fetchSemanticsNode()
        assertTrue(SemanticsProperties.SelectableGroup in group.config)
        assertEquals(1, group.children.count { it.config[SemanticsProperties.Selected] })
    }

    @Test
    fun anotherDayUnfoldsThePresentTimeAndNowFoldsIt() {
        show()
        tap("Yesterday")
        assertEquals(Moment.At(today.minusDays(1), 14 * 60), state.moment)
        assertEquals("14" to "0", field("Hour") to field("Minute"))
        tap("Today")
        assertEquals(Moment.At(today, 14 * 60), state.moment)
        compose.onNodeWithTag("form-error").assertDoesNotExist()
        tap("Now")
        compose.onNodeWithTag("time-wheels").assertDoesNotExist()
        assertEquals(Moment.Now, state.moment)
    }

    @Test
    fun theWheelIsSetWithoutScrolling() {
        show()
        tap("Yesterday")
        turn("Hour", 6)
        turn("Minute", 14)
        assertEquals(Moment.At(today.minusDays(1), 20 * 60 + 14), state.moment)
        assertEquals("20" to "14", field("Hour") to field("Minute"))
        // the next day keeps the time
        tap("Today")
        assertEquals(Moment.At(today, 20 * 60 + 14), state.moment)
    }

    @Test
    fun aFingerTurnsItToo() {
        show()
        tap("Yesterday")
        compose.onNodeWithContentDescription("Hour").performTouchInput { swipeUp(centerY, centerY - 200f, 400) }
        compose.waitForIdle()
        val hour = (state.moment as Moment.At).minute / 60
        assertTrue("turned to $hour", hour in 15..23)
        assertEquals(hour.toString(), field("Hour"))
    }

    @Test
    fun laterThanNowSaysSoAndIsNoTime() {
        show()
        tap("Today")
        turn("Hour", 1)
        compose.onNodeWithText("Can't be in the future").assertExists()
        assertNull(state.instant(now, zone))
        // the clock gets there: it can be saved
        now = now.plusSeconds(3600)
        compose.waitForIdle()
        compose.onNodeWithText("Can't be in the future").assertDoesNotExist()
        assertEquals(now, state.instant(now, zone))
    }

    @Test
    fun theFormsOwnErrorShowsUnderTheTimeAndTheFutureComesFirst() {
        error = "Already ended"
        show()
        tap("Today")
        compose.onNodeWithText("Already ended").assertExists()
        turn("Hour", 2)
        compose.onNodeWithText("Already ended").assertDoesNotExist()
        compose.onNodeWithText("Can't be in the future").assertExists()
    }

    @Test
    fun theCalendarEndsWithADayAndItsButtonSaysIt() {
        show()
        tap("Yesterday")
        turn("Hour", 6)
        compose.onNodeWithContentDescription("Other day").performClick()
        assertTrue(state.calendar)
        compose.onNodeWithTag("time-wheels").assertDoesNotExist()
        day("14").performClick()
        assertFalse(state.calendar)
        assertEquals(Moment.At(today.minusDays(2), 20 * 60), state.moment)
        compose.onNodeWithText("Mon 14 Dec").assertIsSelected()
        compose.onNodeWithContentDescription("Other day, Monday 14 December").assertExists()
        // the day already chosen, tapped again, ends it too
        tap("Mon 14 Dec")
        day("14").performClick()
        assertFalse(state.calendar)
        assertEquals(Moment.At(today.minusDays(2), 20 * 60), state.moment)
    }

    @Test
    fun theCalendarsButtonClosesItAgainAndNothingChanged() {
        show()
        compose.onNodeWithContentDescription("Other day").performClick()
        compose.onNodeWithContentDescription("Other day").assertIsSelected()
        compose.onNodeWithContentDescription("Other day").performClick()
        compose.onNodeWithText("Now").assertIsSelected()
        assertEquals(Moment.Now, state.moment)
        assertFalse(state.calendar)
    }

    @Test
    fun laterDaysAndTheOnesBeforeTheFirstAreOff() {
        show(earliest = LocalDate.of(2026, 12, 3))
        compose.onNodeWithContentDescription("Other day").performClick()
        day("2").assertIsNotEnabled()
        day("3").assertIsEnabled()
        day("16").assertIsEnabled()
        day("17").assertIsNotEnabled()
    }

    @Test
    fun yesterdayIsOffBeforeTheFirstDay() {
        show(earliest = today)
        compose.onNodeWithText("Yesterday").assertIsNotEnabled()
        compose.onNodeWithText("Today").assertIsEnabled()
    }

    @Test
    fun theTimeCanBeTypedAndOnlyATimeIsTaken() {
        show()
        tap("Yesterday")
        keyboard().performClick()
        compose.onNodeWithTag("time-typed").assertExists()
        val hour = compose.onNode(hasSetTextAction() and hasContentDescription("for hour", substring = true))
        hour.performTextReplacement("29")
        compose.waitForIdle()
        assertNull(state.instant(now, zone))
        assertEquals(14 * 60, (state.moment as Moment.At).minute)
        hour.performTextReplacement("08")
        compose.waitForIdle()
        assertEquals(8 * 60, (state.moment as Moment.At).minute)
        assertEquals(Instant.parse("2026-12-15T07:00:00Z"), state.instant(now, zone))
        // back to the wheel at the typed time, and what was wrong while typing doesn't stay
        compose.onNode(hasClickAction() and hasContentDescription("scroll", substring = true, ignoreCase = true)).performClick()
        assertEquals("8", field("Hour"))
    }

    @Test
    fun aTwelveHourPhoneHasItsTwoHalves() {
        show(hour24 = false)
        tap("Yesterday")
        assertEquals("2", field("Hour"))
        compose.onNodeWithText("pm", ignoreCase = true).assertIsSelected()
        compose.onNodeWithText("am", ignoreCase = true).performClick()
        assertEquals(Moment.At(today.minusDays(1), 2 * 60), state.moment)
        turn("Hour", -2) // 12 am
        assertEquals("12", field("Hour"))
        assertEquals(Moment.At(today.minusDays(1), 0), state.moment)
    }

    @Test
    fun theFormCanMoveTheWheel() {
        show()
        tap("Yesterday")
        compose.runOnIdle { state.moment = Moment.At(today.minusDays(1), 7 * 60 + 5) }
        compose.waitForIdle()
        assertEquals("7" to "5", field("Hour") to field("Minute"))
        assertEquals(Moment.At(today.minusDays(1), 7 * 60 + 5), state.moment)
    }

    @Test
    fun itComesBackAfterRotationAndProcessDeath() {
        val kept = Instant.parse("2026-12-14T19:14:33Z")
        var held: MomentState? = null
        val tester = StateRestorationTester(compose)
        tester.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                val state = rememberMomentState(Moment.of(kept, zone)).also { held = it }
                Column { MomentPicker(state, now, zone = zone, is24Hour = true) }
            }
        }
        turn("Hour", 0)
        tester.emulateSavedInstanceStateRestore()
        assertEquals(kept, held!!.instant(now, zone))
        assertEquals("20" to "14", field("Hour") to field("Minute"))
        turn("Hour", -1)
        compose.onNodeWithText("Mon 14 Dec").performClick()
        tester.emulateSavedInstanceStateRestore()
        assertTrue(held!!.calendar)
        assertEquals(Instant.parse("2026-12-14T18:14:00Z"), held!!.instant(now, zone))
        // turned back after it, the entry's own seconds are still there
        compose.runOnIdle { held!!.calendar = false }
        compose.waitForIdle()
        turn("Hour", 1)
        assertEquals(kept, held!!.instant(now, zone))
    }

    @Test
    fun anEntryAheadOfThisClockHasNoErrorUntilItIsMovedAhead() {
        val ahead = now.plusSeconds(70)
        val state = MomentState(Moment.of(ahead, zone))
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                Column { MomentPicker(state, now, zone = zone, is24Hour = true) }
            }
        }
        compose.onNodeWithTag("form-error").assertDoesNotExist()
        assertEquals(ahead, state.instant(now, zone))
        turn("Minute", 5)
        compose.onNodeWithText("Can't be in the future").assertExists()
        assertNull(state.instant(now, zone))
        turn("Minute", -5)
        compose.onNodeWithText("Can't be in the future").assertDoesNotExist()
        assertEquals(ahead, state.instant(now, zone))
    }

    @Test
    fun minutesAgoAreOfferedOnlyWhereTheFormAsks() {
        show()
        compose.onNodeWithTag("moment-ago").assertDoesNotExist()
    }

    @Test
    fun minutesAgoAreHeldAsSuchAndAreTheWholeChoice() {
        show(ago = true)
        for (m in listOf(5, 10, 15, 20, 30)) compose.onNodeWithContentDescription("$m minutes ago").assertExists()
        compose.onNodeWithContentDescription("20 minutes ago").performClick()
        assertEquals(Moment.Ago(20), state.moment)
        assertEquals(1, done)
        compose.onNodeWithContentDescription("20 minutes ago").assertIsSelected()
        assertEquals(now.minusSeconds(1200), state.instant(now, zone))
        // one choice in all: no day button is it
        assertEquals(
            0,
            compose
                .onNodeWithTag("moment-days")
                .fetchSemanticsNode()
                .children
                .count { it.config[SemanticsProperties.Selected] },
        )
        // Today starts the wheel there
        tap("Today")
        assertEquals(Moment.At(today, 13 * 60 + 40), state.moment)
        compose.onNodeWithTag("moment-ago").assertDoesNotExist()
        assertEquals(1, done)
    }

    @Test
    fun theChosenMinutesAreAlwaysAmongTheOnesThatFit() {
        assertEquals(listOf(5, 10, 15, 20, 30), agoOffered(null) { it <= 5 })
        assertEquals(listOf(5, 10, 20, 30), agoOffered(20) { it <= 4 })
        assertEquals(listOf(5, 20, 30), agoOffered(20) { it <= 3 })
        assertEquals(listOf(10, 15, 30), agoOffered(10) { it <= 3 })
    }

    @Test
    fun nowIsAWholeChoiceEvenWhenItIsChosenAlready() {
        show(ago = true)
        tap("Now")
        assertEquals(1, done)
        tap("Yesterday")
        assertEquals(1, done)
        tap("Now")
        assertEquals(2, done)
    }

    @Test
    fun theFormCanHideTheDaysWhileTheTimeIsTyped() {
        show()
        tap("Yesterday")
        keyboard().performClick()
        assertTrue(state.typing)
        daysShown = false
        compose.waitForIdle()
        compose.onNodeWithTag("moment-days").assertDoesNotExist()
        compose.onNodeWithTag("time-typed").assertExists()
        daysShown = true
        compose.waitForIdle()
        // another day keeps the fields, Now folds them and the next time is the wheel
        tap("Today")
        compose.onNodeWithTag("time-typed").assertExists()
        tap("Now")
        tap("Today")
        compose.onNodeWithTag("time-wheels").assertExists()
    }

    @Test
    @Config(qualifiers = "en-rGB-w360dp-h1200dp", fontScale = 2f)
    fun largeTextKeepsEveryButtonWhole() {
        show(width = 280)
        compose.onNodeWithContentDescription("Other day").performClick()
        day("14").performClick()
        for (b in listOf("Now", "Today", "Yesterday", "14 Dec")) {
            val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            compose.onNodeWithText(b).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertFalse(b, layouts.single().isLineEllipsized(0))
        }
    }

    /** The buttons' layout as the room goes: one line, its shorter date, smaller words, two lines. */
    @Test
    fun theButtonsTakeTheirShorterWordThenShrinkThenTwoLines() {
        val words = listOf(listOf(28.dp), listOf(38.dp), listOf(64.dp), listOf(76.dp, 46.dp))

        fun lines(
            room: Int,
            smallest: Float = 1f,
        ) = ButtonLines.of(words, room.dp, smallest).lines.map { line -> line.map { it.index to it.word } }
        val full = listOf(0 to 0, 1 to 0, 2 to 0, 3 to 0)
        assertEquals(listOf(full), lines(363))
        assertEquals(listOf(full.dropLast(1) + (3 to 1)), lines(270))
        assertEquals(listOf(full.take(2), full.drop(2)), lines(200))
        assertEquals(listOf(full.take(2), listOf(2 to 0, 3 to 1)), lines(150))
        // large text: on one line while it stays as large as it usually is
        val large = words.map { w -> w.map { it * 1.86f } }
        val fit = ButtonLines.of(large, 280.dp, smallest = 1 / 1.86f)
        assertEquals(1, fit.lines.size)
        assertTrue("${fit.scale}", fit.scale in 0.54f..0.65f)
        assertTrue(fit.lines.single().fold(6.dp) { sum, b -> sum + b.width } <= 280.dp)
    }

    private fun keyboard() =
        compose.onNode(
            hasClickAction() and
                SemanticsMatcher("the keyboard button") { n ->
                    n.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }.any { "text input" in it.lowercase() }
                },
        )

    private fun day(n: String) =
        compose.onNode(
            hasClickAction() and
                hasText("December", substring = true) and
                SemanticsMatcher("day $n") { node ->
                    node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.any { Regex("\\b$n December").containsMatchIn(it.text) }
                },
        )
}

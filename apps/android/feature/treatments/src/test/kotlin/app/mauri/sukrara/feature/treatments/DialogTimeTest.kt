// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.pump.QuickSide
import app.mauri.sukrara.designsystem.form.Moment
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.graph.ClockText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/**
 * The time inside the dialog (#315): a tap on the chip unfolds the moment picker under the title line, and one thing is
 * open at a time: the keyboard leaves and comes back, the calendar and the typed time take the fields' place. Synthetic.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = TestTreatmentsApp::class)
class DialogTimeTest {
    @get:Rule val compose = createComposeRule()

    /** Wednesday, 14:00. */
    private var now by mutableStateOf(Instant.parse("2026-12-16T14:00:00Z"))
    private val today = LocalDate.of(2026, 12, 16)
    private val form = TreatmentFormState()
    private val set = TreatmentFormState.set()
    private var side by mutableStateOf(QuickSide.Treatment)
    private val saved = mutableListOf<Pair<TreatmentKind, Instant?>>()
    private var unfolded = 0
    private var quietMin = 0
    private lateinit var back: OnBackPressedDispatcher

    @Before
    fun setUp() {
        Locale.setDefault(Locale.US)
        ClockText.hour24Source = { true }
    }

    @After
    fun tearDown() {
        ClockText.hour24Source = null
    }

    private fun show(
        width: Dp = 379.dp,
        pump: Boolean = true,
        lock: LockInfo? = null,
        entry: TreatmentFormState = form,
        restored: StateRestorationTester? = null,
    ) {
        val content = @androidx.compose.runtime.Composable {
            back = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            set.sets = ONE_SET
            SukraraTheme(dark = false, dynamic = false) {
                Box(Modifier.width(width)) {
                    TreatmentDialogContent(
                        form = entry,
                        focus = TreatmentKind.Carbs,
                        zone = ZoneOffset.UTC,
                        now = { now },
                        onSave = { list, at -> list.forEach { saved += it.kind to at } },
                        onCancel = {},
                        onOpenApp = if (lock == null) ({}) else null,
                        lock = lock,
                        quiet = QuietRules(afterInsulinMin = 60, afterCarbsMin = quietMin),
                        quick = if (pump) QuickActions(side, { side = it }, set, part = setPart(2)) else null,
                        onUnfold = { unfolded++ },
                    )
                }
            }
        }
        if (restored == null) compose.setContent(content) else restored.setContent(content)
        compose.waitForIdle()
    }

    private fun node(tag: String) = compose.onNodeWithTag(tag)

    private fun box(tag: String): Rect = node(tag).fetchSemanticsNode().boundsInRoot

    private fun height(): Float = with(compose.density) { box("treatment-dialog").height.toDp().value }

    private fun tapTime() {
        node("treatment-when").performClick()
        compose.waitForIdle()
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }

    /** The picker's *Now*, not the chip's. */
    private fun now() {
        compose.onNode(hasText("Now") and hasAnyAncestor(hasTestTag("moment-days"))).performClick()
        compose.waitForIdle()
    }

    private fun assertOpen(open: Boolean) {
        if (open) node("treatment-time").assertExists() else node("treatment-time").assertDoesNotExist()
        // TalkBack hears "expanded" / "collapsed"
        node("treatment-when").assert(
            SemanticsMatcher.keyIsDefined(if (open) SemanticsActions.Collapse else SemanticsActions.Expand),
        )
    }

    private fun back() {
        compose.runOnIdle { back.onBackPressed() }
        compose.waitForIdle()
    }

    /** Between the title line and the fields, which stay; the keyboard leaves. The approved heights. */
    @Test fun aTapUnfoldsItUnderTheTitleLine() {
        show()
        node("treatment-carbs").assertIsFocused()
        assertOpen(false)
        assertEquals(308f, height(), 1f)
        tapTime()
        assertOpen(true)
        assertEquals("told before it opens, once", 1, unfolded)
        node("treatment-carbs").assertIsNotFocused()
        val picker = box("treatment-time")
        assertTrue("$picker under the title line", picker.top >= box("treatment-when").bottom)
        assertTrue("$picker over the fields", picker.bottom <= box("treatment-carbs").top)
        assertEquals(428f, height(), 1f)
        tap("Today")
        assertEquals(524f, height(), 1f)
    }

    /** With a pen, without a switch, the same. */
    @Test fun withAPen() {
        show(pump = false)
        tapTime()
        assertOpen(true)
        assertEquals(428f, height(), 1f)
        compose.onNodeWithText("Add treatment").assertExists()
    }

    /** Minutes ago and *Now* fold it, and the cursor is back where it was, in its field and in its number. */
    @Test fun minutesAgoAndNowBringTheCursorBack() {
        show()
        node("treatment-rapid").performClick()
        node("treatment-rapid").performTextInput("4.5")
        compose.runOnIdle { form.rapidText.edit { selection = TextRange(1) } }
        tapTime()
        compose.onNodeWithContentDescription("20 minutes ago").performClick()
        compose.waitForIdle()
        assertOpen(false)
        assertEquals(Moment.Ago(20), form.moment)
        compose.onNodeWithText("20 min ago").assertExists()
        node("treatment-rapid").assertIsFocused()
        assertEquals(TextRange(1), form.rapidText.selection)
        tapTime()
        compose.onNodeWithTag("treatment-time").assertExists()
        now()
        assertOpen(false)
        assertEquals(Moment.Now, form.moment)
        node("treatment-rapid").assertIsFocused()
        node("treatment-save").performClick()
        assertEquals(listOf<Pair<TreatmentKind, Instant?>>(TreatmentKind.RapidInsulin to null), saved)
    }

    /** A field, the arrow or back fold it with its time kept. */
    @Test fun aFieldTheArrowOrBackKeepTheTime() {
        show()
        val at = Moment.At(today.minusDays(1), 14 * 60)
        tapTime()
        tap("Yesterday")
        assertOpen(true)
        assertEquals(at, form.moment)
        node("treatment-note").performClick()
        compose.waitForIdle()
        assertOpen(false)
        node("treatment-note").assertIsFocused()
        assertEquals(at, form.moment)
        compose.onNodeWithText("Yesterday 14:00").assertExists()

        tapTime()
        node("time-wheels").assertExists()
        tapTime()
        assertOpen(false)
        node("treatment-note").assertIsNotFocused()
        assertEquals(at, form.moment)

        tapTime()
        back()
        assertOpen(false)
        assertEquals(at, form.moment)
    }

    /** The wheels turn under a finger, slow or quick, in a dialog that scrolls too. */
    @Test fun theWheelsTurn() {
        show()
        tapTime()
        tap("Yesterday")
        var minute = 14 * 60
        for (ms in listOf(1_200L, 600L, 300L, 150L)) {
            val before = box("treatment-note")
            compose.onNodeWithContentDescription("Hour").performTouchInput {
                val px = 84.dp.toPx()
                swipe(center + Offset(0f, px / 2), center - Offset(0f, px / 2), ms)
            }
            compose.waitForIdle()
            val now = (form.moment as Moment.At).minute
            assertTrue("$ms ms: $minute to $now", now > minute && now % 60 == 0)
            assertEquals("only the wheel moves", before, box("treatment-note"))
            minute = now
        }
    }

    /** The calendar takes the fields' place until a day is tapped; any past day is saved. */
    @Test fun anyPastDay() {
        show()
        node("treatment-carbs").performTextInput("45")
        tapTime()
        compose.onNodeWithContentDescription("Other day").performClick()
        compose.waitForIdle()
        node("moment-calendar").assertExists()
        node("treatment-carbs").assertDoesNotExist()
        node("treatment-note").assertDoesNotExist()
        compose.onNode(hasText("December 3, 2026", substring = true)).performClick()
        compose.waitForIdle()
        assertOpen(true)
        node("time-wheels").assertExists()
        // the fields are back, the cursor isn't: nobody asked for the keyboard
        node("treatment-carbs").assertIsNotFocused()
        assertEquals(Moment.At(LocalDate.of(2026, 12, 3), 14 * 60), form.moment)
        node("treatment-save").performClick()
        assertEquals(listOf<Pair<TreatmentKind, Instant?>>(TreatmentKind.Carbs to Instant.parse("2026-12-03T14:00:00Z")), saved)
    }

    /** The typed time takes the fields' place; folded and opened again it is the wheel. */
    @Test fun theTypedTime() {
        show()
        tapTime()
        tap("Today")
        type()
        node("treatment-carbs").assertDoesNotExist()
        node("moment-days").assertExists()
        back()
        assertOpen(false)
        node("treatment-carbs").assertExists()
        tapTime()
        node("time-wheels").assertExists()
        node("treatment-carbs").assertExists()
    }

    /** M3's button beside the wheel. */
    private fun type() {
        compose.onNode(hasClickAction() and hasContentDescription("text input", substring = true, ignoreCase = true)).performClick()
        compose.waitForIdle()
        node("time-typed").assertExists()
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xxhdpi")
    fun onASmallPhoneTheDaysGoWhileItIsTyped() {
        show(width = 328.dp)
        tapTime()
        tap("Today")
        assertTrue("${height()} in 560", height() <= 560f)
        type()
        node("moment-days").assertDoesNotExist()
        // the chip says the day
        compose.onNodeWithText("Today 14:00").assertExists()
        assertTrue("${height()} over the number pad, 329", height() <= 329f)
    }

    /** Later than now: the error, *Save* off, the folded chip red; the clock, another time or *Now* end it. */
    @Test fun laterThanNow() {
        quietMin = 30
        show()
        node("treatment-carbs").performTextInput("45")
        node("treatment-quiet").assertExists()
        compose.runOnIdle { form.moment = Moment.At(today, 14 * 60 + 2) }
        tapTime()
        // not saved: it quiets nothing
        node("treatment-quiet").assertDoesNotExist()
        node("form-error").assertTextContains("Can't be in the future")
        node("treatment-save").assertIsNotEnabled()
        val error = SemanticsMatcher.expectValue(SemanticsProperties.Error, "Can't be in the future")
        node("treatment-when").assert(!error)
        tapTime()
        node("treatment-when").assert(error)
        node("treatment-save").assertIsNotEnabled()
        compose.onNodeWithText("Today 14:02").assertExists()
        // the clock gets there with nothing touched
        now = now.plusSeconds(130)
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitForIdle()
        node("treatment-when").assert(!error)
        node("treatment-save").assertIsEnabled()
    }

    /** The chip follows the clock. */
    @Test fun theChipCounts() {
        form.moment = Moment.At(today, 13 * 60 + 2)
        show()
        compose.onNodeWithText("58 min ago").assertExists()
        now = now.plusSeconds(120)
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitForIdle()
        compose.onNodeWithText("Today 13:02").assertExists()
    }

    /** The other side starts folded, with its own time, and so does this one again. */
    @Test fun theOtherSideIsFolded() {
        show()
        tapTime()
        node("quick-set").performClick()
        compose.waitForIdle()
        assertOpen(false)
        tapTime()
        assertOpen(true)
        tap("Yesterday")
        node("treatment-set").assertExists()
        compose.onNodeWithText("Next change Tue 22 Dec").assertExists()
        assertEquals(Moment.Now, form.moment)
        tapTime()
        tapTime()
        // no field had the cursor: nothing brings the keyboard
        now()
        node("treatment-note").assertIsNotFocused()
        tapTime()
        node("quick-treatment").performClick()
        compose.waitForIdle()
        assertOpen(false)
        node("treatment-carbs").assertIsFocused()
    }

    /** Over the lock screen the countdown stays on *Cancel*, and *Unlock* beside it. */
    @Test fun overTheLockScreen() {
        show(lock = LockInfo(9, onUnlock = {}, spokenSeconds = 10))
        tapTime()
        node("treatment-unlock").assertExists()
        node("treatment-actions").assertExists()
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Closes in 10 seconds")).assertExists()
    }

    /** Turned while open, the dialog stays so; *Now* still knows where the cursor was. */
    @Test fun aRotationKeepsItOpen() {
        val restored = StateRestorationTester(compose)
        show(restored = restored)
        node("treatment-long").performClick()
        tapTime()
        restored.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        assertOpen(true)
        node("treatment-carbs").assertIsNotFocused()
        now()
        assertOpen(false)
        node("treatment-long").assertIsFocused()
    }

    /** An entry from a list: its day and time unfold, and it saves to the second while they are the same. */
    @Test fun anEntrysTime() {
        val at = Instant.parse("2026-12-13T20:14:37Z")
        show(pump = false, entry = TreatmentFormState(carbs = "30", moment = Moment.of(at, ZoneOffset.UTC), editing = TreatmentKind.Carbs))
        tapTime()
        node("time-wheels").assertExists()
        compose.onNodeWithContentDescription("Other day, Sunday, December 13").assertExists()
        tapTime()
        node("treatment-save").performClick()
        assertEquals(listOf<Pair<TreatmentKind, Instant?>>(TreatmentKind.Carbs to at), saved)
    }
}

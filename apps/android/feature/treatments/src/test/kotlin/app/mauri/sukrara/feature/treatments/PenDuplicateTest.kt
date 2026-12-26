// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.app.KeyguardManager
import android.os.Bundle
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.PenFill
import app.mauri.sukrara.core.model.PenNearEntry
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.TreatmentKind
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * *Already logged by your pen?* lives in the activity's saved state: a rotation asks it again (never drops it) and,
 * over the lock screen, the countdown stands still while it is open.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = TestTreatmentsApp::class)
class PenDuplicateTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<TestTreatmentsApp>()
    private val title get() = app.getString(R.string.treatment_pen_duplicate_title)

    @Before
    fun setUp() {
        app.glucose.value = GlucoseState.Initial.copy(spec = SourceSpec.YourSensor)
        app.penLog = listOf(pen("pen-1", 8.5))
    }

    /** What a pen logged [minutesAgo] (the test's now is 12:00). */
    private fun pen(
        id: String,
        units: Double,
        minutesAgo: Long = 2,
        kind: TreatmentKind = TreatmentKind.RapidInsulin,
    ) = LoggedAlready(kind, PenNearEntry(id, units, Instant.parse("2026-01-15T12:00:00Z").minusSeconds(minutesAgo * 60).epochSecond))

    @After
    fun tearDown() {
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(false)
    }

    private fun typeAndSave(
        field: Int = R.string.treatment_rapid,
        amount: String = "8",
    ) {
        compose.onNodeWithText(app.getString(field)).performTextInput(amount)
        compose.onNodeWithTag("treatment-save").performClick()
        settle()
    }

    /** A few frames (the lock-screen countdown runs every frame: an auto-advancing test clock would run it out). */
    private fun settle() {
        repeat(5) { compose.mainClock.advanceTimeByFrame() }
        compose.waitForIdle()
    }

    private fun assertSays(vararg words: String) = words.forEach { compose.onNodeWithText(it, substring = true).assertExists() }

    private fun logAnyway() {
        compose.onNodeWithText(app.getString(R.string.treatment_pen_duplicate_log)).performClick()
        settle()
    }

    private fun stored() = runBlocking { app.repo.changedSince(Instant.EPOCH) }.map { it.treatment.kind to it.treatment.amount }

    @Test fun theQuestionSurvivesARotation() {
        ActivityScenario.launch<QuickTreatmentActivity>(QuickTreatmentIntents.open(app, QuickSource.Home)).use { scenario ->
            typeAndSave()
            compose.onNodeWithText(title).assertExists()
            scenario.recreate()
            compose.waitForIdle()
            compose.onNodeWithText(title).assertExists()
            // Cancel goes back to the form with what was typed
            compose.onAllNodesWithText(app.getString(R.string.treatment_cancel))[1].performClick()
            compose.waitForIdle()
            compose.onNodeWithText(title).assertDoesNotExist()
            compose.onNodeWithText("8").assertExists()
        }
    }

    /** Two doses said with two times: *Log anyway* after a rotation still stores each at its own (#200). */
    @Test fun eachOnesTimeSurvivesARotation() {
        val hourAgo = Instant.parse("2026-01-15T11:00:00Z")
        val asked =
            PenDuplicate(
                listOf(NewEntry(TreatmentKind.RapidInsulin, 5.0), NewEntry(TreatmentKind.LongInsulin, 18.0, at = hourAgo)),
                emptyList(),
                null,
            )
        assertEquals(asked, PenDuplicate.restore(Bundle().also(asked::save)))
    }

    @Test fun overTheLockScreenTheCountdownWaitsForTheAnswer() {
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch<QuickTreatmentActivity>(QuickTreatmentIntents.open(app, QuickSource.Notification)).use { scenario ->
            settle()
            scenario.onActivity { assertFalse(it.countdownPaused) }
            typeAndSave()
            scenario.onActivity {
                assertFalse("the dialog closed before the question", it.isFinishing)
                assertTrue(it.countdownPaused)
            }
            scenario.recreate()
            settle()
            scenario.onActivity { assertTrue(it.countdownPaused) }
            compose.onAllNodesWithText(app.getString(R.string.treatment_cancel))[1].performClick()
            settle()
            scenario.onActivity { assertFalse(it.countdownPaused) }
        }
    }

    /**
     * The owner's 0.14.3 report: 5.5u rapid from the smart pen, then 15u long-acting from a plain pen typed at the same
     * time. Only a pen entry of the typed insulin asks; long-acting is never the rapid pen's injection (and back).
     */
    @Test fun onlyAPenEntryOfTheTypedInsulinAsks() =
        runBlocking {
            val m = app.treatments
            val long = NewEntry(TreatmentKind.LongInsulin, 15.0)
            val rapid = NewEntry(TreatmentKind.RapidInsulin, 5.5)

            suspend fun asks(vararg typed: NewEntry) = m.loggedAlready(typed.toList(), null).map { it.kind }
            assertEquals(emptyList<TreatmentKind>(), asks(long))
            assertEquals(emptyList<TreatmentKind>(), asks(long, NewEntry(TreatmentKind.Carbs, 30.0)))
            assertEquals(listOf(TreatmentKind.RapidInsulin), asks(long, rapid))
            app.penLog = listOf(pen("pen-2", 14.5, kind = TreatmentKind.LongInsulin))
            assertEquals(emptyList<TreatmentKind>(), asks(rapid))
            assertEquals(listOf(TreatmentKind.LongInsulin), asks(rapid, long))
        }

    /**
     * #389: both insulins, each logged by its pen, typed again. The question names both, as *Log anyway* logs both; *Cancel* saves
     * nothing and everything typed stays.
     */
    @Test fun twoPensAndBothDosesTypedAgain() {
        app.penLog += pen("pen-2", 14.5, kind = TreatmentKind.LongInsulin)
        ActivityScenario.launch<QuickTreatmentActivity>(QuickTreatmentIntents.open(app, QuickSource.Home)).use {
            compose.onNodeWithText(app.getString(R.string.treatment_long)).performTextInput("14")
            typeAndSave(amount = "4")
            compose.onNodeWithText(title).assertExists()
            assertSays("Your pen logged 8.5u rapid insulin at", "Your pen logged 14.5u long-acting insulin at")
            compose.onAllNodesWithText(app.getString(R.string.treatment_cancel))[1].performClick()
            settle()
            compose.onNodeWithText(title).assertDoesNotExist()
            for (typed in listOf("4", "14")) compose.onNodeWithText(typed).assertExists()
            assertEquals(emptyList<Any>(), stored())
        }
    }

    /**
     * #389: 5u for the meal, 2u to correct, and the 5u typed again. It named only the nearest, 2u: not what was typed, so *Log
     * anyway* seemed right. *Log anyway* stores the dose once, also with two taps before the dialog can go.
     */
    @Test fun twoInjectionsOfOneInsulinAreBothNamed() {
        app.penLog = listOf(pen("meal", 5.0, minutesAgo = 35), pen("correction", 2.0, minutesAgo = 5))
        ActivityScenario.launch<QuickTreatmentActivity>(QuickTreatmentIntents.open(app, QuickSource.Home)).use {
            typeAndSave(amount = "5")
            assertSays("Your pen logged 5u rapid insulin at", "Your pen logged 2u rapid insulin at", "Log what you typed too?")
            val log = compose.onNodeWithText(app.getString(R.string.treatment_pen_duplicate_log)).fetchSemanticsNode()
            val tap = log.config[SemanticsActions.OnClick].action!!
            compose.runOnUiThread {
                tap()
                tap()
            }
            settle()
            assertEquals(listOf(TreatmentKind.RapidInsulin to 5.0), stored())
        }
    }

    /** #389: two insulins typed and one of them logged: the question says which. */
    @Test fun oneOfTwoTypedInsulinsIsNamed() {
        app.penLog = listOf(pen("pen-2", 8.5, kind = TreatmentKind.LongInsulin))
        ActivityScenario.launch<QuickTreatmentActivity>(QuickTreatmentIntents.open(app, QuickSource.Home)).use {
            compose.onNodeWithText(app.getString(R.string.treatment_long)).performTextInput("9")
            typeAndSave(amount = "8")
            assertSays("Your pen logged 8.5u long-acting insulin at")
        }
    }

    /**
     * #389: a dose that another phone logs while the question is open isn't in it. *Log anyway* saves nothing and asks again with
     * it; the second tap of a quick pair doesn't answer that. Then it saves everything typed, once.
     */
    @Test fun aDoseThatArrivesWhileItAsksIsAskedAboutToo() {
        app.penLog = listOf(pen("pen-1", 2.0, minutesAgo = 30))
        ActivityScenario.launch<QuickTreatmentActivity>(QuickTreatmentIntents.open(app, QuickSource.Home)).use { scenario ->
            compose.onNodeWithText(app.getString(R.string.treatment_carbs)).performTextInput("45")
            typeAndSave(amount = "4")
            app.penLog += pen("pen-2", 4.0)
            logAnyway()
            val again = app.getString(R.string.treatment_duplicate_again)
            assertSays(again, "Your pen logged 2u rapid insulin at", "Your pen logged 4u rapid insulin at")
            logAnyway()
            assertEquals(emptyList<Any>(), stored())
            scenario.recreate()
            compose.waitForIdle()
            assertSays(again)
            logAnyway()
            assertEquals(2, stored().size)
            assertEquals(setOf(TreatmentKind.RapidInsulin to 4.0, TreatmentKind.Carbs to 45.0), stored().toSet())
        }
    }

    /** #389: the pen held to the phone while the question is open: its dose fills the field, and *Save* logs only the carbs. */
    @Test fun aPenReadAnswersTheQuestion() {
        app.penLog = listOf(pen("pen-1", 2.0, minutesAgo = 30))
        ActivityScenario.launch<QuickTreatmentActivity>(QuickTreatmentIntents.open(app, QuickSource.Home)).use { scenario ->
            compose.onNodeWithText(app.getString(R.string.treatment_carbs)).performTextInput("45")
            typeAndSave(amount = "4")
            compose.onNodeWithText(title).assertExists()
            val read = pen("pen-2", 4.0)
            app.penLog += read
            scenario.onActivity { it.penRead(PenFill.Logged("rapid", 4.0, 0.0, read.dose.t, also = 0)) }
            settle()
            compose.onNodeWithText(title).assertDoesNotExist()
            compose.onNodeWithTag("treatment-save").performClick()
            settle()
            assertEquals(listOf(TreatmentKind.Carbs to 45.0), stored())
        }
    }

    @Test fun longActingTypedAfterARapidPenReadIsSavedWithoutAsking() {
        ActivityScenario.launch<QuickTreatmentActivity>(QuickTreatmentIntents.open(app, QuickSource.Home)).use { scenario ->
            typeAndSave(R.string.treatment_long, "15")
            compose.onNodeWithText(title).assertDoesNotExist()
            val saved = runBlocking { app.repo.changedSince(Instant.EPOCH) }.map { it.treatment }
            assertEquals(listOf(TreatmentKind.LongInsulin to 15.0), saved.map { it.kind to it.amount })
            scenario.onActivity { assertFalse(it.countdownPaused) }
        }
    }

    /** The same over the lock screen: saved at once, the countdown never stood still for a question. */
    @Test fun overTheLockScreenLongActingIsSavedWithoutAsking() {
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch<QuickTreatmentActivity>(QuickTreatmentIntents.open(app, QuickSource.Notification)).use { scenario ->
            settle()
            typeAndSave(R.string.treatment_long, "15")
            compose.onNodeWithText(title).assertDoesNotExist()
            scenario.onActivity { assertFalse(it.countdownPaused) }
            val saved = runBlocking { app.repo.changedSince(Instant.EPOCH) }.map { it.treatment }
            assertEquals(listOf(TreatmentKind.LongInsulin to 15.0), saved.map { it.kind to it.amount })
        }
    }

    @Test fun theQuestionRoundTripsThroughTheSavedState() {
        val d =
            PenDuplicate(
                listOf(NewEntry(TreatmentKind.RapidInsulin, 8.0), NewEntry(TreatmentKind.Note, 0.0, "lunch")),
                listOf(
                    LoggedAlready(TreatmentKind.RapidInsulin, PenNearEntry("pen-1", 8.5, 1000)),
                    LoggedAlready(TreatmentKind.RapidInsulin, PenNearEntry("pump", 3.0, 900), pump = true),
                ),
                Instant.ofEpochMilli(5000),
            )
        val b = Bundle().also(d::save)
        assertEquals(d, PenDuplicate.restore(b))
        val again = d.copy(at = null, again = true)
        assertEquals(again, PenDuplicate.restore(Bundle().also(again::save)))
        assertNull(PenDuplicate.restore(Bundle()))
    }
}

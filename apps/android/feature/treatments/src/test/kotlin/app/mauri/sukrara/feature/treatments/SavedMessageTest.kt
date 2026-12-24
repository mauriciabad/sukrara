// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.content.Intent
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.designsystem.message.AppMessage
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/**
 * The message after Save (#373): over another app it goes at the first touch outside it, in the app the page under the
 * sheet says it. Neither way of closing it changes what was stored, and *Undo* takes back exactly that.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = TestTreatmentsApp::class)
class SavedMessageTest {
    private val app = ApplicationProvider.getApplicationContext<TestTreatmentsApp>()

    @get:Rule val compose = createEmptyComposeRule()

    @Before fun wearer() {
        app.glucose.value = GlucoseState.Initial.copy(spec = SourceSpec.YourSensor)
        // an entry from before: nothing here may touch it
        runBlocking { app.treatments.log.add(listOf(NewEntry(TreatmentKind.RapidInsulin, 2.0)), Instant.parse("2026-06-15T08:00:00Z")) }
    }

    private fun log() =
        runBlocking { app.repo.changedSince(Instant.EPOCH) }
            .map { it.treatment }
            .filter { !it.deleted }
            .map { it.amount }
            .sorted()

    /** Opens the dialog, saves 15g of carbs and waits for the dialog to leave; time then moves by hand. */
    private fun saved(
        extras: Intent.() -> Unit = {},
        test: (ActivityScenario<QuickTreatmentActivity>, QuickTreatmentActivity) -> Unit,
    ) = ActivityScenario.launch<QuickTreatmentActivity>(QuickTreatmentIntents.open(app, QuickSource.Widget).apply(extras)).use { s ->
        compose.waitForIdle()
        var a: QuickTreatmentActivity? = null
        s.onActivity { a = it }
        compose.onNodeWithTag("treatment-carbs").performTextInput("15")
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("treatment-save").performScrollTo().performClick()
        pass(1_000)
        assertEquals(listOf(2.0, 15.0), log())
        test(s, a!!)
    }

    private fun pass(ms: Long) {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    private fun touch(at: Offset) {
        compose.onNodeWithTag("treatment-around").performTouchInput { down(at) }
        compose.waitForIdle()
    }

    @Test fun aTouchOutsideClosesItAsItGoesDown() =
        saved { _, a ->
            compose.onNodeWithText("Saved: 15g carbs").assertIsDisplayed()
            compose.onNodeWithTag("treatment-saved").captureRoboImage("build/outputs/roborazzi/treatment-saved-message.png")
            assertFalse(a.isFinishing)
            touch(Offset(200f, 400f))
            assertTrue(a.isFinishing)
            assertTrue(
                "the next touch goes through while it closes",
                a.window.attributes.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0,
            )
            assertEquals("closing it changes nothing", listOf(2.0, 15.0), log())
        }

    @Test fun itsCloseButtonClosesIt() =
        saved { _, a ->
            compose.onNodeWithContentDescription("Dismiss").performClick()
            compose.waitForIdle()
            assertTrue(a.isFinishing)
            assertEquals(listOf(2.0, 15.0), log())
        }

    @Test fun aSwipeClosesIt() =
        saved { _, a ->
            compose.onNodeWithText("Saved: 15g carbs").performTouchInput { swipeRight() }
            pass(1_000)
            assertTrue(a.isFinishing)
            assertEquals(listOf(2.0, 15.0), log())
        }

    /** A thumb just beside *Undo* wanted *Undo*: the margin around the bar and its words don't close it. */
    @Test fun aTouchOnItsEdgeKeepsIt() =
        saved { _, a ->
            compose.onNodeWithTag("treatment-saved").performTouchInput {
                down(Offset(right - 4f, centerY))
                up()
            }
            compose.onNodeWithText("Saved: 15g carbs").performClick()
            pass(100)
            assertFalse(a.isFinishing)
            compose.onNodeWithText("Undo").performClick()
            pass(500)
            compose.onNodeWithText("Undone").assertExists()
            assertEquals("exactly that entry", listOf(2.0), log())
            // and it goes by itself
            pass(1_600)
            assertTrue(a.isFinishing)
        }

    @Test fun itGoesByItself() =
        saved { _, a ->
            pass(2_000)
            assertFalse(a.isFinishing)
            pass(2_500)
            assertTrue(a.isFinishing)
            assertEquals(listOf(2.0, 15.0), log())
        }

    /** The second tap of a double tap on *Save* lands as the message appears: it must still be seen. */
    @Test fun aDoubleTapOnSaveLeavesItAndSavesOnce() {
        var closed = 0
        ActivityScenario.launch(androidx.activity.ComponentActivity::class.java).use { s ->
            compose.mainClock.autoAdvance = false
            s.onActivity { it.setSaved(onClose = { closed++ }) }
            compose.mainClock.advanceTimeByFrame()
            touch(Offset(200f, 400f))
            assertEquals(0, closed)
            compose.onNodeWithTag("treatment-around").performTouchInput { up() }
            pass(400)
            touch(Offset(200f, 400f))
            assertEquals(1, closed)
        }
    }

    /** Turned while it shows: the message again, never the form with the dose just saved in it. */
    @Test fun turningThePhoneNeverOffersTheDoseAgain() =
        saved { s, _ ->
            s.recreate()
            pass(500)
            compose.onNodeWithTag("treatment-save").assertDoesNotExist()
            compose.onNodeWithText("Saved: 15g carbs").assertExists()
            compose.onNodeWithText("Undo").performClick()
            pass(500)
            assertEquals(listOf(2.0), log())
        }

    /** Over the lock screen this window says it, wherever it was opened from. */
    @Test fun overTheLockScreenToo() {
        val keyguard = Shadows.shadowOf(app.getSystemService(android.app.KeyguardManager::class.java))
        keyguard.setKeyguardLocked(true)
        try {
            compose.mainClock.autoAdvance = false
            ActivityScenario.launch<QuickTreatmentActivity>(QuickTreatmentIntents.open(app, QuickSource.Widget)).use { s ->
                var a: QuickTreatmentActivity? = null
                s.onActivity { a = it }
                pass(100)
                compose.onNodeWithTag("treatment-carbs").performTextInput("15")
                pass(50)
                compose.onNodeWithTag("treatment-save").performScrollTo().performClick()
                pass(1_000)
                compose.onNodeWithText("Saved: 15g carbs").assertIsDisplayed()
                touch(Offset(200f, 400f))
                assertTrue(a!!.isFinishing)
                assertEquals(listOf(2.0, 15.0), log())
            }
        } finally {
            keyguard.setKeyguardLocked(false)
        }
    }

    private val inApp: Intent.() -> Unit = { putExtra(NavTargets.EXTRA_FROM_APP, true) }

    @Test fun insideTheAppThePageSaysItAndThisWindowIsGone() =
        saved(inApp) { _, a ->
            compose.onNodeWithTag("treatment-saved").assertDoesNotExist()
            assertTrue(a.isFinishing)
            val m: AppMessage = app.messages.current.value!!
            assertEquals("Saved: 15g carbs", m.text)
            m.undo!!()
            assertEquals("exactly that entry", listOf(2.0), log())
            assertEquals("Undone", app.messages.current.value!!.text)
            assertNull(app.messages.current.value!!.undo)
        }

    /** The phone refuses the *Undo*: it says so, with *Undo* again, and the entry is still there. */
    @Test fun insideTheAppAnUndoThatFailedCanBeTriedAgain() =
        saved(inApp) { _, _ ->
            app.full = true
            app.messages.current.value!!.undo!!()
            val failed = app.messages.current.value!!
            assertEquals("Not undone. Try again.", failed.text)
            assertFalse("no check on something that failed", failed.done)
            assertEquals(listOf(2.0, 15.0), log())
            app.full = false
            assertNotNull(failed.undo)
            failed.undo!!()
            assertEquals(listOf(2.0), log())
        }

    /** The message over another app, for a look: build/outputs/roborazzi. */
    @Test fun overAnotherApp() =
        ActivityScenario.launch(androidx.activity.ComponentActivity::class.java).use { s ->
            s.onActivity { it.setSaved(text = "Saved: 4.5u rapid insulin · 30g carbs") }
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/treatment-saved-outside.png")
        }

    private fun androidx.activity.ComponentActivity.setSaved(
        text: String = "Saved: 15g carbs",
        onClose: () -> Unit = {},
    ) = setContentOf {
        SukraraTheme(dark = false, dynamic = false) {
            Box(Modifier.fillMaxSize().background(Color(0xFFDDE3EA))) {
                SavedMessage(Confirmation(text, Saved { true }), onUndo = {}, onClose = onClose)
            }
        }
    }

    private fun androidx.activity.ComponentActivity.setContentOf(content: @androidx.compose.runtime.Composable () -> Unit) =
        setContentView(androidx.compose.ui.platform.ComposeView(this).apply { setContent(content) })
}

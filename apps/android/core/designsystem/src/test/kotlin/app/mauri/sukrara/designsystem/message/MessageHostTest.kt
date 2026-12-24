// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.message

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import app.mauri.sukrara.designsystem.rows.showUndo
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** THE message at the bottom of a page (#373): it never blocks the page, and a swipe, × or *Undo* ends it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class MessageHostTest {
    @get:Rule val compose = createComposeRule()

    private var page = 0
    private var answer: Boolean? = null
    private var clock = 0L
    private val messages = AppMessages { clock }

    private fun page(undo: Boolean = false) =
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                val state = remember { SnackbarHostState() }
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().testTag("page").clickable { page++ })
                    MessageHost(state, Modifier.align(Alignment.BottomCenter))
                }
                if (undo) LaunchedEffect(Unit) { answer = state.showUndo("Deleted: 15g carbs", "Undo") }
                ShowAppMessages(messages, state)
            }
        }

    @Test fun theTouchesBesideItReachThePage() {
        page(undo = true)
        compose.onNodeWithTag("page").performTouchInput { click(center) }
        compose.onNodeWithText("Deleted: 15g carbs").assertExists()
        assertEquals(1, page)
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        assertEquals(true, answer)
        assertEquals("a tap on it is its own", 1, page)
    }

    @Test fun aSwipeToEitherSideTakesItAway() {
        page()
        for (swipe in listOf(true, false)) {
            messages.post(AppMessage("Saved: 15g carbs") { error("a swipe is no Undo") })
            compose.waitForIdle()
            compose.onNodeWithText("Saved: 15g carbs").performTouchInput { if (swipe) swipeLeft() else swipeRight() }
            compose.waitForIdle()
            compose.onNodeWithText("Saved: 15g carbs").assertDoesNotExist()
            assertNull(messages.current.value)
        }
    }

    @Test fun theCloseButtonIsNoUndo() {
        page(undo = true)
        compose.onNodeWithContentDescription("Dismiss").performClick()
        compose.waitForIdle()
        assertEquals(false, answer)
        compose.onNodeWithText("Deleted: 15g carbs").assertDoesNotExist()
    }

    @Test fun aNewerMessageTakesThePlaceOfTheLast() {
        var undone = ""
        page()
        messages.post(AppMessage("Saved: 15g carbs") { undone += "carbs" })
        compose.waitForIdle()
        messages.post(AppMessage("Saved: 2u rapid insulin") { undone += "insulin" })
        compose.waitForIdle()
        compose.onNodeWithText("Saved: 15g carbs").assertDoesNotExist()
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        assertEquals("the one it names", "insulin", undone)
        assertNull(messages.current.value)
    }

    /** Left before anyone saw it: hours later it would look like something just saved. */
    @Test fun oneNobodySawIsNotToldLate() {
        messages.post(AppMessage("Saved: 15g carbs"))
        clock = AppMessages.FRESH_MS
        page()
        compose.waitForIdle()
        compose.onNodeWithText("Saved: 15g carbs").assertDoesNotExist()
        assertNull(messages.current.value)
        // but something that failed is still to be known
        messages.post(AppMessage("Not undone. Try again.", done = false) {})
        clock += AppMessages.FRESH_MS
        compose.waitForIdle()
        compose.onNodeWithText("Not undone. Try again.").assertExists()
    }
}

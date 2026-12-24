// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.designsystem.sheet.SukraraSheet
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * The wheel where it lives (#315): a finger that turns it down turns only it, in the sheet that a drag down closes and in
 * a dialog that scrolls; and what TalkBack meets, in order.
 */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h891dp")
class MomentInSurfacesTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-12-16T14:00:00Z")
    private val state = MomentState(Moment.At(LocalDate.of(2026, 12, 15), 14 * 60 + 30))
    private var closed by mutableStateOf(false)

    @Composable
    private fun Form() {
        Text("Log set change")
        MomentPicker(state, now, is24Hour = true, zone = ZoneOffset.UTC)
        SetCards(listOf(SetCard("a", null, "Extended", 7), SetCard("b", null, "Sure-T", 2)), "a", {}, onAdd = {})
    }

    /** Pulls the hour down, towards earlier hours: in a sheet, the way that closes it. */
    private fun turnsOnlyTheWheel() {
        val before = compose.onNodeWithText("Log set change").getBoundsInRoot()
        compose.onNodeWithContentDescription("Hour").performTouchInput { swipeDown(centerY - 40, centerY + 160, 300) }
        compose.waitForIdle()
        val hour = (state.moment as Moment.At).minute / 60
        assertTrue("turned back to $hour", hour < 14)
        assertEquals(30, (state.moment as Moment.At).minute % 60)
        assertEquals(before, compose.onNodeWithText("Log set change").getBoundsInRoot())
        assertFalse(closed)
    }

    @Test
    fun inTheSheetThatADragCloses() {
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) { if (!closed) SukraraSheet({ closed = true }) { Form() } }
        }
        compose.waitForIdle()
        turnsOnlyTheWheel()
    }

    @Test
    fun inADialogThatScrolls() {
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                BasicAlertDialog({ closed = true }) {
                    Surface { Column(Modifier.height(260.dp).verticalScroll(rememberScrollState()).padding(24.dp)) { Form() } }
                }
            }
        }
        compose.waitForIdle()
        turnsOnlyTheWheel()
    }

    @Test
    fun talkBackGoesFromTheDayToTheTimeToTheSet() {
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) { Column(Modifier.testTag("form")) { Form() } }
        }
        val heard = mutableListOf<String>()

        fun walk(n: SemanticsNode) {
            val said =
                n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
                    ?: n.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
            val state = n.config.getOrNull(SemanticsProperties.StateDescription)
            if (said != null) heard += listOfNotNull(said, state).joinToString(" ")
            n.children.forEach(::walk)
        }
        walk(compose.onNodeWithTag("form").fetchSemanticsNode())
        assertEquals(
            listOf(
                "Log set change",
                "Now",
                "Today",
                "Yesterday",
                "Other day",
                "Hour 14",
                "Minute 30",
                "Switch to text input mode",
                "Infusion set",
                "Extended, 7 days",
                "Sure-T, 2 days",
                "Add infusion set",
            ),
            heard,
        )
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import android.content.Context
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.pen.engine.PenEntry
import app.mauri.sukrara.pen.engine.Report
import app.mauri.sukrara.pen.engine.UndoRecord
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What saves the carbs typed on a pen's read: its button, and the keyboard's Done only while the dose is logged (#234). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class PenSaveButtonTest {
    @get:Rule val compose = createComposeRule()

    private var saves = 0

    private fun show(undone: Boolean) {
        val text = PenCardText(ApplicationProvider.getApplicationContext<Context>())
        val now = 1_792_497_600L
        val st =
            PenReadState(
                PenReadState.Stage.Done,
                "P1",
                Report("P1", created = listOf("a")),
                UndoRecord("P1", emptyList(), emptyMap()),
                undone = undone,
                entries = listOf(PenEntry("a", "rapid", 8.5, now, u = 1, pen = "P1")),
            )
        compose.setContent {
            SukraraTheme {
                PenMomentScreen(
                    m = PenMoment.of(st, text.card(st), text, canUndo = !undone),
                    text = text,
                    nowS = now,
                    onAction = {},
                    onDone = { saves++ },
                    also = PenAlsoTook(mapOf(TreatmentKind.Carbs to "45")),
                    fields = listOf(TreatmentKind.Carbs),
                )
            }
        }
    }

    @Test fun `with the dose logged the keyboard's Done saves as the button does`() {
        show(undone = false)
        compose.onNodeWithTag("pen-also-carbs").performImeAction()
        compose.runOnIdle { assertEquals(1, saves) }
        compose.onNodeWithTag("pen-moment-done").performClick()
        compose.runOnIdle { assertEquals(2, saves) }
    }

    @Test fun `after Undo only the button saves`() {
        show(undone = true)
        compose.onNodeWithTag("pen-also-carbs").performImeAction()
        compose.runOnIdle { assertEquals(0, saves) }
        compose.onNodeWithTag("pen-moment-done").performClick()
        compose.runOnIdle { assertEquals(1, saves) }
    }
}

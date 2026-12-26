// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneOffset

/**
 * #181 (2026-11-14): the form says only what it needs. No example in the empty note, no pen reminder under the fields
 * (setup is where a pen is added).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp", application = TestTreatmentsApp::class)
class AddTreatmentQuietFormTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-06-15T12:30:00Z")

    private fun show(form: TreatmentFormState = TreatmentFormState()) {
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                TreatmentDialogContent(
                    form = form,
                    focus = TreatmentKind.RapidInsulin,
                    zone = ZoneOffset.UTC,
                    now = { now },
                    onSave = { _, _ -> },
                    onCancel = {},
                    penLine = { PenFillLine(PenLine.Ready, onUndo = {}) },
                )
            }
        }
    }

    @Test fun theEmptyNoteHasNoExample() {
        show()
        compose.onNodeWithText("Pizza, exercise, sick…").assertDoesNotExist()
    }

    @Test fun noPenReminderUnderTheFields() {
        show()
        compose.onNodeWithText("Injected? Hold your pen to the phone.").assertDoesNotExist()
    }
}

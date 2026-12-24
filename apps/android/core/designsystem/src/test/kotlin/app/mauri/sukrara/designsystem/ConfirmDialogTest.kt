// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.mauri.sukrara.designsystem.dialog.ConfirmDialog
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** THE confirmation (#337): nothing happens before its action, *Cancel* changes nothing, and it is closed when it acts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ConfirmDialogTest {
    @get:Rule val compose = createComposeRule()

    private val did = mutableListOf<String>()
    private var asking by mutableStateOf(true)

    private fun show() =
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                if (asking) {
                    ConfirmDialog("Sign out?", "The upload stops.", "Sign out", {
                        did += "closed"
                        asking = false
                    }, danger = true) { did += "signed out" }
                }
            }
        }

    @Test
    fun itActsOnceClosed() {
        show()
        assertEquals(emptyList<String>(), did)
        compose.onNodeWithText("Sign out").performClick()
        assertEquals(listOf("closed", "signed out"), did)
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    @Test
    fun cancelChangesNothing() {
        show()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("closed"), did)
        compose.onNode(isDialog()).assertDoesNotExist()
    }
}

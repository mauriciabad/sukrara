// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.sheet

import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

/** A form in a sheet (#315): one way to save, to leave and to delete, all of them in sight however long the form is. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w360dp-h640dp")
class FormSheetTest {
    @get:Rule val compose = createComposeRule()

    private val done = mutableListOf<String>()
    private var open by mutableStateOf(true)
    private var greyed by mutableStateOf<Greyed?>(null)

    private fun show(
        lines: Int = 1,
        delete: Boolean = false,
    ) = compose.setContent {
        SukraraTheme(dark = false, dynamic = false) {
            if (open) {
                FormSheet(
                    "Edit reminder",
                    onSave = { done += "save" },
                    onClose = {
                        done += "close"
                        open = false
                    },
                    confirmGreyed = greyed,
                    onDelete = if (delete) ({ done += "delete" }) else null,
                    deleteLabel = "Delete reminder",
                ) { repeat(lines) { Text("Line $it", Modifier.height(100.dp)) } }
            }
        }
    }

    @Test
    fun saveIsOneAnswerAndTheSheetGoes() {
        show()
        compose.onNodeWithText("Save").performClick()
        compose.waitForIdle()
        assertEquals(listOf("save", "close"), done)
        compose.onNodeWithText("Edit reminder").assertDoesNotExist()
    }

    @Test
    fun cancelOnlyLeaves() {
        show()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertEquals(listOf("close"), done)
    }

    @Test
    fun deleteIsABinThatSaysItAll() {
        show(delete = true)
        compose.onNodeWithText("Delete").assertDoesNotExist()
        compose.onNodeWithContentDescription("Delete reminder").performClick()
        compose.waitForIdle()
        assertEquals(listOf("delete", "close"), done)
    }

    @Test
    fun aNewOneHasNothingToDelete() {
        show()
        compose.onNodeWithTag("sheet-delete").assertDoesNotExist()
    }

    @Test
    fun whatCantBeSavedCanStillBeLeft() {
        greyed = Greyed("Pick a day")
        show()
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("Save").performClick()
        compose.waitForIdle()
        assertEquals("Pick a day", ShadowToast.getTextOfLatestToast())
        assertEquals(emptyList<String>(), done)
        compose.onNodeWithText("Cancel").assertIsEnabled()
    }

    @Test
    fun aLongFormScrollsUnderItsTitleAndItsButtons() {
        show(lines = 12, delete = true)
        compose.onNodeWithText("Edit reminder").assertIsDisplayed()
        compose.onNodeWithText("Line 11").assertIsNotDisplayed()
        val save = compose.onNodeWithText("Save").assertIsDisplayed().getBoundsInRoot()
        compose.onNodeWithText("Line 11").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Edit reminder").assertIsDisplayed()
        assertEquals(save, compose.onNodeWithText("Save").getBoundsInRoot())
    }

    @Test
    fun cancelAndSaveAreTheSameSize() {
        show()
        val cancel = compose.onNodeWithText("Cancel").getBoundsInRoot()
        val save = compose.onNodeWithText("Save").getBoundsInRoot()
        assertEquals((cancel.right - cancel.left).value, (save.right - save.left).value, 0.5f)
        assertEquals((cancel.bottom - cancel.top).value, (save.bottom - save.top).value, 0.5f)
    }
}

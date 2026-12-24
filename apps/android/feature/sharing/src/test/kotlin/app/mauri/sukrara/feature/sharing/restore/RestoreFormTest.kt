// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.restore

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.sharing.R
import app.mauri.sukrara.feature.sharing.backup.PasswordManager.Got
import app.mauri.sukrara.feature.sharing.setup.RestoreGate
import app.mauri.sukrara.feature.sharing.setup.RestoreUi
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The recovery code and the password manager (#315): in setup its sheet comes up by itself once a restore could run, it
 * only fills the field, and the field is one a password manager knows. Made-up codes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h1200dp")
class RestoreFormTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val asked = mutableListOf<Boolean>()
    private val restored = mutableListOf<String>()
    private var live by mutableStateOf(true)

    private fun form(
        offer: Boolean,
        answer: Got,
    ) {
        compose.setContent {
            SukraraTheme(dynamic = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RestoreForm(
                        gate = RestoreGate.evaluate(live, SourceKind.Sensor),
                        restore = RestoreUi.Idle,
                        busy = false,
                        onRestore = { code, _ -> restored += code },
                        onClearError = {},
                        offer = offer,
                        ask = { _, o ->
                            asked += o
                            answer
                        },
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun text(id: Int) = compose.activity.getString(id)

    @Test
    fun setupOffersItOnceTheRestoreCanRunAndOnlyFillsIt() {
        live = false
        form(offer = true, answer = Got.Secret(CODE))
        assertEquals(emptyList<Boolean>(), asked)
        live = true
        compose.waitForIdle()
        assertEquals(listOf(true), asked)
        assertEquals(emptyList<String>(), restored)
        compose.onNode(hasText(text(R.string.sh_restore_action)) and !hasSetTextAction()).assertIsEnabled().performClick()
        assertEquals(listOf(CODE), restored)
        // a reading that comes late and back never asks again
        live = false
        compose.waitForIdle()
        live = true
        compose.waitForIdle()
        assertEquals(listOf(true), asked)
    }

    /** Nothing saved, or the sheet closed: the step as it was, no error nobody asked for. */
    @Test
    fun anOfferWithNothingToGiveSaysNothing() {
        form(offer = true, answer = Got.NoneSaved)
        assertEquals(listOf(true), asked)
        compose.onNodeWithText(text(R.string.sh_restore_manager_none)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.sh_restore_manager)).assertIsEnabled()
    }

    @Test
    fun anotherPasswordOfSukraraIsNeverSent() {
        form(offer = true, answer = Got.Secret("made-up-password"))
        compose.onNodeWithText(text(R.string.sh_restore_manager_not_identity)).assertIsDisplayed()
        assertEquals(emptyList<String>(), restored)
    }

    /** Backup › Replace this identity asks only when tapped; a tap on the button restores an nsec at once. */
    @Test
    fun withoutAnOfferOnlyTheButtonAsks() {
        form(offer = false, answer = Got.Secret(CODE))
        assertEquals(emptyList<Boolean>(), asked)
        compose.onNodeWithText(text(R.string.sh_restore_manager)).performClick()
        compose.waitForIdle()
        assertEquals(listOf(false), asked)
        assertEquals(listOf(CODE), restored)
    }

    /** The code's field takes what was saved for Sukrara; the ncryptsec's own password never does. */
    @Test
    fun onlyTheCodeIsAPasswordToThePasswordManager() {
        form(offer = false, answer = Got.Cancelled)
        compose
            .onNode(hasText(text(R.string.sh_restore_code)) and hasSetTextAction())
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentType, ContentType.Password))
            .performTextInput("ncryptsec1madeup")
        compose
            .onNode(hasText(text(R.string.sh_restore_password)) and hasSetTextAction())
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDataType, ContentDataType.None))
    }

    private companion object {
        const val CODE = "nsec1madeup"
    }
}

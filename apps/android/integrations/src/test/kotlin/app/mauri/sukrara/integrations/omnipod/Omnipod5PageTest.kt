// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.omnipod

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.mauri.sukrara.core.model.notifications.AccessRestriction
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** The notification access on Omnipod 5's page: one tap where Android allows it, the steps where it blocks it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class Omnipod5PageTest {
    @get:Rule val compose = createComposeRule()

    private val opened = ArrayList<String>()

    private fun show(view: Omnipod5View) =
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Omnipod5Content(
                        view,
                        Instant.ofEpochSecond(1_797_120_000),
                        Omnipod5Actions(openAccess = { opened += "access" }, openAppInfo = { opened += "app info" }),
                    )
                }
            }
        }

    /** App info has *Allow restricted settings* only after Android refused the access once: opened first it is a dead end. */
    @Test
    fun `installed from a file, the access page comes before App info`() {
        show(Omnipod5View(installed = "4.1.0", restriction = AccessRestriction.Restricted))
        compose.onNodeWithText("Try it once").assertExists()
        compose.onNodeWithText("Open App info").assertDoesNotExist()
        compose.onNodeWithText("Allow").performScrollTo().performClick()
        assertEquals(listOf("access"), opened)
    }

    @Test
    fun `a store's install has the row, and it opens the access page`() {
        show(Omnipod5View(installed = "4.1.0"))
        compose.onNodeWithText("Try it once").assertDoesNotExist()
        compose.onNodeWithText("Off: Sukrara can't read Omnipod 5", substring = true).performScrollTo().performClick()
        assertEquals(listOf("access"), opened)
    }

    @Test
    fun `on, it says what is read`() {
        show(Omnipod5View(installed = "4.1.0", access = true, restriction = AccessRestriction.Restricted))
        compose.onNodeWithText("Try it once").assertDoesNotExist()
        compose.onNodeWithText("On · Sukrara reads only", substring = true).assertExists()
    }
}

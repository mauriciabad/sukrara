// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.localserver

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * The page's own switch is its main switch (stock MainSwitchPreference) and the Wi-Fi option under it stays on the page,
 * greyed with why while the API is off, instead of appearing only once the switch is on.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NightscoutApiPageTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-11-14T14:00:00Z")

    private fun page(ui: NsApiUi) =
        compose.setContent { SukraraTheme(dark = false, dynamic = false) { NightscoutApiContent(ui, now, NsApiActions()) } }

    @Test fun offGreysTheWifiOptionAndSaysWhy() {
        page(NsApiUi(false, NsApiState.Off))
        compose.onNodeWithText("Share with apps on this phone").assertIsOff()
        compose.onNodeWithText("Also on this Wi-Fi").assertIsNotEnabled()
        // under the switch, and read by TalkBack with it
        assertTrue(compose.onAllNodesWithText("Needs sharing with apps on").fetchSemanticsNodes().isNotEmpty())
        assertEquals(0, compose.onAllNodesWithText("Status").fetchSemanticsNodes().size)
    }

    /** #337: the secret stays on the page, greyed; one on screen can be hidden whatever the switch says. */
    @Test fun offKeepsTheSecretGreyedAndOneShownCanBeHidden() {
        var ui by mutableStateOf(NsApiUi(false, NsApiState.Off))
        compose.setContent { SukraraTheme(dark = false, dynamic = false) { NightscoutApiContent(ui, now, NsApiActions()) } }
        compose.onNodeWithText("Show API secret").assertIsNotEnabled()
        ui = ui.copy(secret = SecretView.Shown("synthetic-secret", null))
        compose.onNodeWithText("Hide API secret").assertIsEnabled()
    }

    @Test fun onShowsStatusAndTheWifiOption() {
        page(NsApiUi(true, NsApiState.Listening(null)))
        compose.onNodeWithText("Share with apps on this phone").assertIsOn()
        compose.onNodeWithText("Status").assertExists()
        compose.onNodeWithText("Also on this Wi-Fi").assertIsEnabled()
    }

    @Test fun wifiLeftOnCanStillBeTurnedOffWithTheApiOff() {
        page(NsApiUi(false, NsApiState.Off, lanOn = true, lan = LanState.ApiStopped))
        compose.onNodeWithText("Also on this Wi-Fi").assertIsEnabled()
    }
}

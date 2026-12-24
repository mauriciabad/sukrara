// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.integrations.garmin.GarminActions
import app.mauri.sukrara.integrations.garmin.GarminContent
import app.mauri.sukrara.integrations.garmin.GarminLinkState
import app.mauri.sukrara.integrations.garmin.GarminUi
import app.mauri.sukrara.integrations.localserver.XdripState
import app.mauri.sukrara.integrations.omnipod.Omnipod5Actions
import app.mauri.sukrara.integrations.omnipod.Omnipod5Content
import app.mauri.sukrara.integrations.omnipod.Omnipod5View
import app.mauri.sukrara.integrations.tidepool.TidepoolActions
import app.mauri.sukrara.integrations.tidepool.TidepoolContent
import app.mauri.sukrara.integrations.tidepool.TpPageState
import app.mauri.sukrara.integrations.tidepool.TpSettings
import app.mauri.sukrara.integrations.tidepool.TpSignInUi
import app.mauri.sukrara.integrations.upload.UploadStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * #337: Share with apps and its services' pages keep what can't be used now, greyed with what it needs (docs/SETTINGS.md
 * §2), for someone else's glucose, with the switch off and with another source.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-420dpi")
class GreyedPagesTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-10-27T14:00:00Z")

    private fun show(content: @Composable () -> Unit) =
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) { Column(Modifier.verticalScroll(rememberScrollState())) { content() } }
        }

    @Test
    fun someoneElsesGlucoseGoesToNoAppAndEveryPageStillOpens() {
        val opened = mutableListOf<String>()
        show {
            AppsContent(
                AppsUi(false, XdripState.Off, emptyList(), UploadStatus.Off),
                now,
                AppsActions(
                    openLibreView = { opened += "LibreView" },
                    openNightscout = { opened += "Nightscout upload" },
                    openBroadcasts = { opened += "Send glucose to apps" },
                    openHealthConnect = { opened += "Health Connect" },
                ),
            )
        }
        val rows = listOf("LibreView", "Nightscout upload", "Send glucose to apps", "Health Connect")
        for (row in rows) {
            compose.onNode(hasText(row) and hasText("Only with your own glucose")).performScrollTo().performClick()
        }
        assertEquals(rows, opened)
        // what it is for stays beside what it needs
        compose.onNode(hasText("Nightscout upload") and hasText("To your own Nightscout site")).assertExists()
    }

    @Test
    fun importHistoryIsGreyedForAFollower() {
        show { DataFileRowsContent(AppsUi(false, XdripState.Off, emptyList(), UploadStatus.Off), {}, {}) }
        compose.onNode(hasText("Import history") and hasText("It comes from their phone")).assertExists()
        compose.onNodeWithText("Export data").assertIsEnabled()
    }

    private fun tidepool(kind: SourceKind) =
        show {
            TidepoolContent(
                TpPageState(TpSettings(on = true), true, "a@example.invalid", UploadStatus.Off, SourceSpec(Person.Yours, kind)),
                TpSignInUi.Idle,
                now,
                TidepoolActions(),
                false,
                {},
            )
        }

    @Test
    fun tidepoolsOtherSourcesSayWhichTheyNeed() {
        tidepool(SourceKind.LibreLinkUp)
        compose.onNodeWithText("Glucose from LibreLinkUp").assertIsEnabled()
        compose.onNode(hasText("Glucose from Dexcom") and hasText("Needs Dexcom as the source")).assertIsNotEnabled()
        compose
            .onNode(hasText("Glucose and treatments from Nightscout") and hasText("Needs Nightscout or a MiniMed pump as the source"))
            .assertIsNotEnabled()
    }

    @Test
    fun omnipod5SaysThatItsAppIsMissing() {
        show { Omnipod5Content(Omnipod5View(on = true, access = true), now, Omnipod5Actions()) }
        compose.onNode(hasText("Omnipod 5 app") and hasText("Needs Omnipod 5 on this phone")).assertIsNotEnabled()
    }

    @Test
    fun garminsButtonsStayWithTheSwitchOff() {
        var sent = 0
        show { GarminContent(GarminUi(GarminLinkState(on = false, garminConnect = true)), now, GarminActions(sendNow = { sent++ })) }
        compose.onNodeWithText("Send").assertIsNotEnabled().performTouchInput { click() }
        assertEquals(0, sent)
    }
}

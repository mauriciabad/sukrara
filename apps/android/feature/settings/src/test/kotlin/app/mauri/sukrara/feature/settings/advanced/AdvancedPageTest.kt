// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.advanced

import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdvancedPageTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `an import says how many settings it couldn't use, only when there are`() {
        val res = RuntimeEnvironment.getApplication().resources
        assertEquals("42 settings imported", importedText(res, SettingsImport.Done(42)))
        assertEquals("39 settings imported. 3 couldn't be used", importedText(res, SettingsImport.Done(39, unused = 3)))
    }

    /** The alert levels' review opens over the page as soon as an import has brought other alerts. */
    @Test
    fun `a result that a page covered at once is said on the way back, once`() {
        var covered by mutableStateOf(false)
        var say: (String) -> Unit = {}
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                val pages = rememberSaveableStateHolder()
                if (!covered) {
                    pages.SaveableStateProvider("files") {
                        val snackbar = remember { SnackbarHostState() }
                        say = rememberSay(snackbar)
                        SnackbarHost(snackbar)
                    }
                }
            }
        }

        fun goes() {
            compose.mainClock.advanceTimeBy(15_000)
            compose.waitForIdle()
            compose.onNodeWithText("42 settings imported").assertDoesNotExist()
        }
        compose.runOnIdle {
            say("42 settings imported")
            covered = true
        }
        goes()
        compose.runOnIdle { covered = false }
        compose.onNodeWithText("42 settings imported").assertExists()
        goes()
        compose.runOnIdle { covered = true }
        compose.runOnIdle { covered = false }
        compose.onNodeWithText("42 settings imported").assertDoesNotExist()
    }

    @Test
    fun `helpers name the file, the relay host and order the log`() {
        assertEquals("sukrara-settings-2026-10-28.json", settingsFileName(LocalDate.of(2026, 10, 28)))
        assertEquals("relay.example.invalid", hostOf("wss://relay.example.invalid/"))
        assertEquals("not a url", hostOf("not a url"))
        assertEquals(listOf("c", "b"), newestFirst("a\nb\n\nc\n").take(2))
        assertEquals(300, newestFirst((1..400).joinToString("\n")).size)
    }

    @Test
    fun `statistics - the wearer sees what was sent, a follower what is stored and refused`() {
        var follower by mutableStateOf(false)
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                AdvancedContent(
                    AdvancedState(follower = follower, stats = AdvancedStats(live = 1, chunks = 2, stored = 900, refused = 1, posted = 3)),
                    AdvancedActions(),
                ) {}
            }
        }
        compose.onNodeWithText("Sent to your followers").performScrollTo()
        compose.onNodeWithText("1 live reading · 2 hours of history").assertExists()
        compose.onNodeWithText("3 updates · 0 skipped (nothing new)").assertExists()
        compose.onNodeWithText("Readings on this phone").assertDoesNotExist()
        follower = true
        compose.onNodeWithText("Readings on this phone").performScrollTo()
        compose.onNodeWithText("900 stored · 1 event refused").assertExists()
        compose.onNodeWithText("Sent to your followers").assertDoesNotExist()
    }

    @Test
    fun `the settings file's reset asks first, then runs (Import and export)`() {
        var reset = 0
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                ImportExportContent(SettingsFileActions(reset = { reset++ }), onBack = {})
            }
        }
        compose.onNodeWithText("Reset all settings").performScrollTo().performClick()
        assertEquals(0, reset)
        compose.onNodeWithText("Reset").performClick()
        assertEquals(1, reset)
    }

    @Test
    fun `reconnect and log are one tap`() {
        var check = 0
        var log = 0
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                AdvancedContent(
                    AdvancedState(relays = listOf(RelayRow("wss://r.example.invalid", connected = false))),
                    AdvancedActions(checkNow = { check++ }, openLog = { log++ }),
                ) {}
            }
        }
        compose.onNodeWithText("Reconnect now").performScrollTo().performClick()
        compose.onNodeWithText("Recent activity").performScrollTo().performClick()
        assertTrue(check == 1 && log == 1)
    }
}

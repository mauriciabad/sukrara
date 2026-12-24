// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import app.mauri.sukrara.core.model.AlertReadiness
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** Dexcom Share's Connect step as the person meets it (docs/56 "The person's way through it"). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-h1400dp")
class DexcomStepTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var dexcom by mutableStateOf(DexcomUi(DexcomConnection(country = DexcomCountry.Another)))
    private val done = mutableListOf<String>()
    private val actions =
        SetupActions(
            connectDexcom = { c, n, p -> done += "$c $n $p" },
            recheckDexcom = { done += "again" },
            useDexcomAnyway = { done += "anyway" },
            changeDexcom = {
                done += "change"
                dexcom = DexcomUi()
            },
        )

    private fun show(step: SetupStep = SetupStep.Sensor) =
        compose.setContent {
            SetupContent(
                SetupUi(
                    step = step,
                    index = 5,
                    count = 6,
                    facts =
                        SetupFacts(
                            spec = SourceSpec(Person.Yours, SourceKind.DexcomShare),
                            ownSensorLive = false,
                            hasIdentity = false,
                        ),
                    record = SetupRecord(),
                    readiness = AlertReadiness(emptySet()),
                    alerts =
                        AlertThresholds(
                            app.mauri.sukrara.alerts
                                .AlertSettings(),
                        ),
                    gate = RestoreGate.evaluate(false),
                    share = app.mauri.sukrara.share.owner.OwnerShareState.NoIdentity,
                    restore = RestoreUi.Idle,
                    busy = false,
                    single = false,
                    canBack = true,
                    dexcom = dexcom,
                ),
                actions,
            )
        }

    @Test
    fun `the country, the name and the password are one try, and the second refusal says what more do`() {
        show()
        compose.onNodeWithText("Country of residence").performClick()
        compose.onNodeWithText("Japan").performClick()
        compose.onNodeWithText("Username, email or phone").performTextInput(" ana.example ")
        compose.onNodeWithText("Password").performTextInput("secret")
        compose.onNodeWithText("Sign in").performScrollTo().performClick()
        assertEquals(listOf("Japan ana.example secret"), done)
        // the keyboard goes with the tap: it covered Dexcom's answer
        compose.onNodeWithText("Password").assertIsNotFocused()

        dexcom = DexcomUi(DexcomConnection(refusals = 1), result = DexcomConnectOutcome.Refused)
        compose.waitForIdle()
        compose.onNodeWithText("Dexcom refused it", substring = true).assertIsDisplayed()
        compose.onNodeWithText("More wrong tries lock", substring = true).assertDoesNotExist()
        dexcom = DexcomUi(DexcomConnection(refusals = 2), result = DexcomConnectOutcome.Refused)
        compose.waitForIdle()
        compose.onNodeWithText("More wrong tries lock", substring = true).assertIsDisplayed()
    }

    /** The keyboard can cover the button: its own key signs in too, once, and only while the button would. */
    @Test
    fun `the keyboard's key is Sign in too, never when that is greyed`() {
        show()
        compose.onNodeWithText("Password").performTextInput("secret")
        compose.onNodeWithText("Password").performImeAction()
        assertEquals("no name yet", emptyList<String>(), done)
        compose.onNodeWithText("Username, email or phone").performTextInput("ana.example")
        compose.onNodeWithText("Password").performImeAction()
        assertEquals(listOf("Another ana.example secret"), done)
        dexcom = DexcomUi(DexcomConnection(country = DexcomCountry.Another), connecting = true)
        compose.waitForIdle()
        compose.onNodeWithText("Password").performImeAction()
        assertEquals("one try at a time", 1, done.size)
    }

    @Test
    fun `a locked account greys Sign in with its time, another one can be tried`() {
        val lock = DexcomLocked(DexcomCountry.Another, "ana.example", Instant.now().plusSeconds(900))
        dexcom = DexcomUi(DexcomConnection(name = "ana.example", locked = lock))
        show()
        compose.onNodeWithText("Password").performTextInput("secret")
        compose.onNodeWithText("Sign in").performScrollTo().assertIsNotEnabled()
        // written in the notice too: the greyed button says it only when tapped or read out
        compose.onNodeWithText("Dexcom locked this account", substring = true).assertTextContains("Wait until", substring = true)
        // a parent locked their own, and types the child's
        compose.onNodeWithText("ana.example").performTextReplacement("leo.example")
        compose.onNodeWithText("Dexcom locked this account", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Sign in").performScrollTo().assertIsEnabled()
        compose.onNodeWithText("leo.example").performTextReplacement(" Ana.example ")
        compose.onNodeWithText("Sign in").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun `an account without glucose has its three ways on`() {
        dexcom = DexcomUi(waiting = true)
        show()
        compose.onNodeWithText("Signed in, but no glucose yet").assertIsDisplayed()
        compose.onNodeWithText("Try again").performScrollTo().performClick()
        compose.onNodeWithText("Use it anyway").performScrollTo().performClick()
        compose.onNodeWithText("Change account").performScrollTo().performClick()
        assertEquals(listOf("again", "anyway", "change"), done)
        compose.waitForIdle()
        compose.onNodeWithText("Password").assertIsDisplayed()
    }

    /** The form jumped up under the new title while it faded. */
    @Test
    fun `the form leaves with its own title`() {
        show()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        dexcom = DexcomUi(waiting = true)
        // frame by frame: whenever the form is still there, so is its title
        var both = 0
        repeat(12) {
            compose.mainClock.advanceTimeByFrame()
            if (compose.onAllNodesWithText("Password").fetchSemanticsNodes().isNotEmpty()) {
                compose.onNodeWithText("Sign in to Dexcom Share").assertExists()
                both++
            }
        }
        assertTrue("$both", both > 1)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText("Sign in to Dexcom Share").assertDoesNotExist()
        compose.onNodeWithText("Signed in, but no glucose yet").assertIsDisplayed()
    }

    @Test
    fun `the history step says the last 24 hours came only when they did`() {
        show(SetupStep.History)
        compose.onNodeWithText("Import your history from Tidepool or a file.").assertIsDisplayed()
        dexcom = DexcomUi(DexcomConnection(signedIn = true, newest = Instant.now()))
        compose.waitForIdle()
        compose.onNodeWithText("Your last 24 hours came with Dexcom Share", substring = true).assertIsDisplayed()
    }

    @Test
    fun `signed out keeps the country and the name in the form`() {
        dexcom =
            DexcomUi(DexcomConnection(DexcomCountry.UnitedStates, "ana.example", signedIn = false, health = OnlineHealth.SignedOut))
        show()
        compose.onNodeWithText("United States").assertIsDisplayed()
        compose.onNodeWithText("ana.example").assertIsDisplayed()
    }
}

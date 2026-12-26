// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.intl.LocaleList
import androidx.lifecycle.Lifecycle
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.AlertReadiness
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceGroup
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import app.mauri.sukrara.core.model.minimed.MiniMedChannelState
import app.mauri.sukrara.core.model.minimed.MiniMedCheck
import app.mauri.sukrara.share.owner.OwnerShareState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * *Read MiniMed Mobile* as TalkBack meets it (docs/51 "States and exits"): each checklist line one node read with its
 * state (*Done* / *To do*) in a polite live region; MiniMed's quoted words in MiniMed's language (a locale span), the
 * rest in Sukrara's; the alerts step's line (D6) only for MiniMed.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en")
class MiniMedStepTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun ui(
        step: SetupStep,
        kind: SourceKind = SourceKind.MiniMed,
        installed: Boolean = true,
        careLinkOnly: Boolean = false,
        access: Boolean = true,
        restriction: AccessRestriction = AccessRestriction.None,
    ) = SetupUi(
        step = step,
        index = 5,
        count = 6,
        facts = SetupFacts(spec = SourceSpec(Person.Yours, kind), ownSensorLive = false, hasIdentity = false),
        record = SetupRecord(),
        readiness = AlertReadiness(emptySet()),
        alerts = AlertThresholds(AlertSettings()),
        gate = RestoreGate.evaluate(false),
        share = OwnerShareState.NoIdentity,
        restore = RestoreUi.Idle,
        busy = false,
        single = false,
        canBack = true,
        miniMed =
            MiniMedSetup(
                access = access,
                restriction = restriction,
                installed = installed,
                careLinkOnly = careLinkOnly,
                version = "1.0",
                check = MiniMedCheck.Passed,
                passed = 282,
                total = 282,
                channel = MiniMedChannelState.NoReading,
                message = "Kein Kontakt zum Sensor",
                messageLang = "de",
            ),
    )

    private fun state(text: String) =
        compose
            .onNodeWithText(text, substring = true, useUnmergedTree = false)
            .fetchSemanticsNode()
            .config

    @Test
    fun `each line is read with its state, in a polite live region`() {
        compose.setContent { SetupContent(ui(SetupStep.Sensor), SetupActions()) }
        for ((line, want) in listOf(
            "Notification access" to "Done",
            "Checked with MiniMed Mobile 1.0" to "Done",
            "Waiting for MiniMed" to "To do",
        )) {
            val c = state(line)
            assertEquals(line, want, c.getOrNull(SemanticsProperties.StateDescription))
            assertEquals(line, LiveRegionMode.Polite, c.getOrNull(SemanticsProperties.LiveRegion))
        }
    }

    @Test
    fun `MiniMed's quoted words carry its language, the sentence around them Sukrara's`() {
        compose.setContent { SetupContent(ui(SetupStep.Sensor), SetupActions()) }
        val quoted =
            compose
                .onAllNodesWithText("Kein Kontakt zum Sensor", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }
                .single { "Kein Kontakt" in it.text }
        val span = quoted.spanStyles.single { it.item.localeList != null }
        assertEquals(LocaleList("de"), span.item.localeList)
        assertEquals("Kein Kontakt zum Sensor", quoted.text.substring(span.start, span.end))
    }

    @Test
    fun `MiniMed Mobile here is one setup with CareLink under its checklist`() {
        val places = mutableListOf<CareLinkPlace>()
        compose.setContent { SetupContent(ui(SetupStep.Sensor), SetupActions(careLink = { places += it })) }
        compose.onNodeWithText("Read MiniMed Mobile and CareLink").assertExists()
        compose.onNodeWithText("Notification access").assertExists()
        assertEquals(CareLinkPlace.Paired, places.last())
    }

    @Test
    fun `MiniMed CareLink picked is CareLink alone, even with MiniMed Mobile here`() {
        val places = mutableListOf<CareLinkPlace>()
        compose.setContent { SetupContent(ui(SetupStep.Sensor, careLinkOnly = true), SetupActions(careLink = { places += it })) }
        compose.onNodeWithText("MiniMed CareLink").assertExists()
        compose.onNodeWithText("Sukrara reads your glucose from CareLink", substring = true).assertExists()
        compose.onNodeWithText("Notification access").assertDoesNotExist()
        assertEquals(CareLinkPlace.Only, places.last())
    }

    @Test
    fun `MiniMed Mobile + CareLink without MiniMed Mobile says so, with CareLink alone as the way on`() {
        val picked = mutableListOf<Boolean>()
        compose.setContent {
            SetupContent(ui(SetupStep.Sensor, installed = false), SetupActions(reviewMiniMed = { picked += it }))
        }
        compose.onNodeWithText("Read MiniMed Mobile and CareLink").assertExists()
        compose.onNodeWithText("MiniMed Mobile isn't on this phone", substring = true).assertExists()
        compose.onNodeWithText("Notification access").assertDoesNotExist()
        compose.onNodeWithText("Use CareLink alone").performScrollTo().performClick()
        assertEquals(listOf(true), picked)
    }

    /** One row for the pump; how it is read (its notification or CareLink alone) follows what is on this phone. */
    @Test
    fun `the picker has one MiniMed 780G, read with its app's notification when that is here`() {
        val picked = mutableListOf<Boolean>()
        var here by mutableStateOf(true)
        compose.setContent {
            SetupContent(
                ui(SetupStep.Source, installed = here).let { it.copy(facts = it.facts.copy(spec = null, running = null)) },
                SetupActions(reviewMiniMed = { picked += it }),
            )
        }
        compose.onNodeWithText("MiniMed 780G").performScrollTo().performClick()
        here = false
        compose.onNodeWithText("MiniMed 780G").performScrollTo().performClick()
        assertEquals(listOf(false, true), picked)
    }

    @Test
    fun `the alerts step says the pump and MiniMed Mobile alert first, only for MiniMed`() {
        val line = "Your pump and MiniMed Mobile alert too"
        compose.setContent { SetupContent(ui(SetupStep.Alerts), SetupActions()) }
        compose.onNodeWithText(line, substring = true).assertExists()
    }

    @Test
    fun `through CareLink alone the alerts step says about 2 min`() {
        compose.setContent { SetupContent(ui(SetupStep.Alerts, careLinkOnly = true), SetupActions()) }
        compose.onNodeWithText("Sukrara's alerts come about 2 min after theirs", substring = true).assertExists()
    }

    @Test
    fun `no MiniMed line on another source's alerts step`() {
        compose.setContent { SetupContent(ui(SetupStep.Alerts, SourceKind.Nightscout), SetupActions()) }
        compose.onNodeWithText("Your pump and MiniMed Mobile alert too", substring = true).assertDoesNotExist()
    }

    /** Away to a system page and back (the step pauses and resumes), then the settle before the step moves on. */
    private fun awayAndBack(ms: Long) {
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        // the settle counts from when the step has seen that it is back
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    private fun stateOf(text: String) = state(text).getOrNull(SemanticsProperties.StateDescription)

    @Test
    fun `a store's install keeps the one access line`() {
        compose.setContent { SetupContent(ui(SetupStep.Sensor, access = false), SetupActions()) }
        compose.onNodeWithText("Try it once").assertDoesNotExist()
        compose.onNodeWithText("Allow restricted settings").assertDoesNotExist()
        assertEquals("To do", stateOf("Notification access"))
    }

    @Test
    fun `a file install walks the steps past restricted settings, the access page again by itself`() {
        val opened = mutableListOf<MiniMedScreen>()
        var u by mutableStateOf(ui(SetupStep.Sensor, access = false, restriction = AccessRestriction.Restricted))
        compose.setContent { SetupContent(u, SetupActions(miniMedOpen = { opened += it })) }
        // the refusal first, said before it comes; App info's ⋮ has nothing until then
        assertEquals("To do", stateOf("Try it once"))
        assertEquals(LiveRegionMode.Polite, state("Try it once").getOrNull(SemanticsProperties.LiveRegion))
        compose.onNodeWithText("App was denied access", substring = true).assertExists()
        compose.onNodeWithText("Open App info").assertDoesNotExist()
        compose.onNodeWithText("Allow").performScrollTo().performClick()
        assertEquals(listOf(MiniMedScreen.Access), opened)
        // back without access: refused, App info next
        awayAndBack(500)
        assertEquals("Done", stateOf("Try it once"))
        compose.onNodeWithText("Open App info").performScrollTo().performClick()
        assertEquals(MiniMedScreen.AppInfo, opened.last())
        // back from App info: that step ticks and the access page opens again by itself
        awayAndBack(1_200)
        assertEquals("Done", stateOf("Allow restricted settings"))
        assertEquals(listOf(MiniMedScreen.Access, MiniMedScreen.AppInfo, MiniMedScreen.Access), opened)
        // still refused there (restricted settings not allowed after all): App info again
        awayAndBack(500)
        assertEquals("To do", stateOf("Allow restricted settings"))
        compose.onNodeWithText("Open App info").assertExists()
        // granted: every step ticks
        u = ui(SetupStep.Sensor, access = true, restriction = AccessRestriction.Restricted)
        compose.waitForIdle()
        for (line in listOf("Try it once", "Allow restricted settings", "Notification access")) assertEquals(line, "Done", stateOf(line))
    }

    @Test
    fun `another installer, the steps after a return without access`() {
        val opened = mutableListOf<MiniMedScreen>()
        compose.setContent {
            SetupContent(
                ui(SetupStep.Sensor, access = false, restriction = AccessRestriction.Unsure),
                SetupActions(miniMedOpen = {
                    opened +=
                        it
                }),
            )
        }
        compose.onNodeWithText("Try it once").assertDoesNotExist()
        compose.onNodeWithText("Allow").performScrollTo().performClick()
        awayAndBack(500)
        assertEquals("Done", stateOf("Try it once"))
        compose.onNodeWithText("Open App info").assertExists()
    }

    /** #371: an app installed from a file is refused in other words before Android 15. */
    @Test
    @Config(sdk = [33])
    fun `on Android 13 the refusal is quoted as that Android says it`() {
        val refused = ui(SetupStep.Sensor, access = false, restriction = AccessRestriction.Restricted)
        compose.setContent { SetupContent(refused, SetupActions()) }
        compose.onNodeWithText("Restricted setting”: tap OK", substring = true).assertExists()
        compose.onNodeWithText("App was denied access", substring = true).assertDoesNotExist()
    }
}

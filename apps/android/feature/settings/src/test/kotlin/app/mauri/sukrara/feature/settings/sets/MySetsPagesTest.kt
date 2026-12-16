// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sets

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpSets
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.SetConfig
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneOffset

/** The pages of her sets (#315): each tap adds or takes out the set it lands on, also when the list changes under it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h1500dp")
class MySetsPagesTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-12-16T19:00:00Z")
    private val calls = mutableListOf<String>()
    private var before: List<MySet>? by mutableStateOf(null)
    private var ui by mutableStateOf(InfusionSetUi(now = now, params = params(emptyList())))

    private fun params(sets: List<MySet>) = PumpParams(zone = ZoneOffset.UTC, sets = SetConfig(sets))

    private fun set(sets: List<MySet>) {
        ui = ui.copy(params = params(sets))
    }

    private val ids get() = ui.mine.map { it.id }

    private val actions =
        MySetsActions(
            put = { s -> set(if (ui.mine.any { it.id == s.id }) ui.mine.map { if (it.id == s.id) s else it } else ui.mine + s) },
            remove = { id ->
                before = ui.mine
                set(ui.mine.filter { it.id != id })
            },
            undoRemove = {
                set(before.orEmpty())
                before = null
            },
            removedGone = { before = null },
            openSet = { calls += it },
            openAdd = { calls += "add" },
            openBrands = { calls += "brands" },
            openBrand = { calls += it },
            openCustom = { calls += "custom" },
        )

    private fun model(model: String?) {
        ui = ui.copy(pump = PumpState(status = model?.let { PumpStatus(t = now.epochSecond - 60, model = it) }))
    }

    private fun tap(text: String) {
        compose.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun show(page: @androidx.compose.runtime.Composable () -> Unit) =
        compose.setContent { SukraraTheme(dark = false, dynamic = false) { page() } }

    @Test
    fun eachTapAddsOrTakesOutItsOwnSetAlsoWhenThePumpIsKnownLater() {
        show { AddSetContent(ui, before, actions, {}) }
        compose.onNodeWithText("Tandem").assertExists()
        compose.onNodeWithText("Extended").assertDoesNotExist()
        model("minimed_780g")
        compose.waitForIdle()
        compose.onNodeWithText("For your MiniMed 780G").assertExists()
        tap("Extended")
        tap("Sure-T")
        assertEquals(listOf("minimed-extended", "minimed-sure-t"), ids)
        assertEquals(listOf(7, 2), ui.mine.map { it.days })
        tap("Extended")
        assertEquals(listOf("minimed-sure-t"), ids)
        compose.onNodeWithText("Set removed").assertExists()
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        assertEquals(listOf("minimed-extended", "minimed-sure-t"), ids)
    }

    @Test
    fun aBrandWithOneSetAddsItThere() {
        model("minimed_780g")
        show { SetBrandContent(null, ui, before, actions, {}) }
        tap("Medtrum TouchCare Nano")
        tap("Kaleido")
        assertEquals(listOf("medtrum-nano", "kaleido"), ids)
        tap("Tandem")
        assertEquals(listOf("Tandem"), calls)
    }

    /** The bar on the page opens over it with the same list; what is typed narrows it, and closing it starts over. */
    @Test
    fun theSearchFindsWhatIsNoLongerSoldAndSaysIt() {
        model("minimed_780g")
        show { AddSetContent(ui, before, actions, {}) }
        compose.onNodeWithTag("list-search").performClick()
        compose.waitForIdle()
        val field = hasSetTextAction() and hasAnyAncestor(isDialog())
        compose.onNode(hasText("For your MiniMed 780G") and hasAnyAncestor(isDialog())).assertExists()
        compose.onNode(field).performTextInput("mio")
        compose.onNodeWithText("MiniMed · 3 days · no longer sold").performClick()
        compose.waitForIdle()
        assertEquals(listOf("minimed-mio"), ids)
        compose.onNode(hasText("Extended") and hasAnyAncestor(isDialog())).assertDoesNotExist()
        // taken out again: its *Undo* is where she sees it
        compose.onNodeWithText("MiniMed · 3 days · no longer sold").performClick()
        compose.waitForIdle()
        compose.onNode(hasText("Set removed") and hasAnyAncestor(isDialog())).assertExists()
        compose.onNode(field).performTextInput("zzz")
        compose.onNodeWithText("No set matches", substring = true).assertExists()
        // the way on is still there
        compose.onNode(hasText("Custom set") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        assertEquals(listOf("custom"), calls)
        compose.onAllNodesWithContentDescription("Clear search").onLast().performClick()
        compose.onNode(hasText("For your MiniMed 780G") and hasAnyAncestor(isDialog())).assertExists()
        compose.onAllNodesWithContentDescription("Close search").onLast().performClick()
        compose.waitForIdle()
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    @Test
    fun aCustomSetNeedsAName() {
        show { CustomSetContent(null, ui, actions, { calls += "back" }) }
        compose.onNodeWithTag("set-save").assertIsNotEnabled().performClick()
        compose.waitForIdle()
        // the button's own, for TalkBack, and the snackbar
        compose.onAllNodesWithText("Type a name").assertCountEquals(2)
        compose.onNodeWithTag("set-name").performTextInput("  The blue one ")
        compose.onNodeWithTag("set-look-grip").performScrollTo().performClick()
        compose.onNodeWithTag("set-look-grip").assertIsSelected()
        tap("Days it lasts")
        tap("4 days")
        compose
            .onNodeWithTag("set-save")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        val set = ui.mine.single()
        assertEquals(MySet(set.id, 4, "The blue one", "grip"), set)
        assertTrue(set.id, PumpSets.custom(set.id) && Regex("own-[0-9a-f]{8}").matches(set.id))
        assertEquals(listOf("back"), calls)
    }

    @Test
    fun theDaysOfTheOneSheWearsSayWhenItIsDueThen() {
        set(listOf(MySet("minimed-extended", 7)))
        ui =
            ui.copy(
                treatments =
                    listOf(
                        Treatment(
                            "s1",
                            TreatmentKind.SiteChange,
                            0.0,
                            Instant.parse("2026-12-14T20:14:00Z"),
                            modifiedAt = Instant.parse("2026-12-14T20:14:00Z"),
                            origin = TreatmentOrigin.Phone,
                            site = SiteSet("minimed-extended", 7),
                        ),
                    ),
            )
        show { SetContent(ui.mine.single(), PumpSets.set("minimed-extended")!!, ui, actions, {}, zone = ZoneOffset.UTC) }
        compose.onNodeWithText("The one you wear is due on Mon 21 Dec", substring = true).assertExists()
        compose.onNodeWithText("MiniMed 780G, Flex, 770G, 670G, 640G, 630G").assertExists()
        tap("Days it lasts")
        tap("4 days")
        assertEquals(listOf(MySet("minimed-extended", 4)), ui.mine)
        compose.onNodeWithText("Its maker says 7 days", substring = true).assertExists()
    }

    @Test
    fun myInfusionSetsOpenAndNoneAsksForOne() {
        set(listOf(MySet("minimed-extended", 7), MySet("own-1a2b3c4d", 3, "The blue one", "grip")))
        show { MySetsContent(ui, before, actions, {}) }
        tap("The blue one")
        compose.onNodeWithText("Custom set · 3 days").assertExists()
        compose.onNodeWithContentDescription("Add infusion set").performClick()
        assertEquals(listOf("own-1a2b3c4d", "add"), calls)
        set(emptyList())
        compose.waitForIdle()
        compose.onNodeWithText("No infusion sets yet").assertExists()
    }
}

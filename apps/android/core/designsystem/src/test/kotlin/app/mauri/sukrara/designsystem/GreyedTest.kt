// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import app.mauri.sukrara.designsystem.dialog.Choice
import app.mauri.sukrara.designsystem.dialog.ChoiceDialog
import app.mauri.sukrara.designsystem.rows.ActionRow
import app.mauri.sukrara.designsystem.rows.CheckboxRow
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.GreyedBelow
import app.mauri.sukrara.designsystem.rows.GreyedFix
import app.mauri.sukrara.designsystem.rows.MainSwitchRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.RadioRow
import app.mauri.sukrara.designsystem.rows.SectionButton
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SettingsScaffoldPage
import app.mauri.sukrara.designsystem.rows.SplitSwitchRow
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.rows.UsableAnyway
import app.mauri.sukrara.designsystem.rows.ValueRow
import app.mauri.sukrara.designsystem.rows.greyedWhile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import app.mauri.sukrara.core.designsystem.R as DsR

/** Greyed means explained (docs/SETTINGS.md §2): the reason once in writing, for TalkBack on every row, and on a tap. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-420dpi")
class GreyedTest {
    @get:Rule val compose = createComposeRule()

    private val why = "Needs an insulin pump"

    private fun page(content: @Composable () -> Unit) =
        compose.setContent { SettingsScaffoldPage("Page", onBack = {}) { content() } }

    /** What TalkBack reads of the row titled [title]: its texts, in order. */
    private fun read(title: String): List<String> =
        compose
            .onNodeWithText(title)
            .fetchSemanticsNode()
            .config[SemanticsProperties.Text]
            .map { it.text }

    private fun state(node: SemanticsNodeInteraction) =
        node.fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)

    private val snackbar get() = compose.onAllNodesWithText(why).onLast()

    @Test
    fun everyKindOfRowSaysItsReasonAndDoesNothing() {
        val did = mutableListOf<String>()
        val g = Greyed(why)
        page {
            SettingsGroup {
                SwitchRow("Switch", true, { did += "switch" }, summary = "What it is", greyed = g)
                ValueRow("Value", "3 h", { did += "value" }, greyed = g)
                ActionRow("Action", { did += "action" }, greyed = g)
                RadioRow("Radio", false, { did += "radio" }, greyed = g)
                CheckboxRow("Check", false, { did += "check" }, greyed = g)
            }
        }
        // the description and the value stay, the reason comes after them
        assertEquals(listOf("Switch", "What it is", why), read("Switch"))
        assertEquals(listOf("Value", "3 h", why), read("Value"))
        for (row in listOf("Switch", "Value", "Action", "Radio", "Check")) {
            compose.onNodeWithText(row).assertIsNotEnabled().performClick()
            assertTrue(row, why in read(row))
        }
        assertEquals(emptyList<String>(), did)
    }

    /** A tap shows the reason in the page's snackbar (no toast), and once: the same reason isn't queued again. */
    @Test
    fun aTapSaysItInTheSnackbar() {
        page { SettingsGroup { SwitchRow("Switch", true, {}, greyed = Greyed(why)) } }
        compose.onAllNodesWithText(why).assertCountEquals(1)
        repeat(3) { compose.onNodeWithText("Switch").performClick() }
        compose.onAllNodesWithText(why).assertCountEquals(2)
        snackbar.assertIsDisplayed()
        assertNull(ShadowToast.getLatestToast())
    }

    /** Scrolling from a greyed row scrolls. */
    @Test
    fun aDragIsNoTap() {
        page { SettingsGroup { for (i in 1..20) SwitchRow("Switch $i", true, {}, greyed = Greyed("$why $i")) } }
        compose.onNodeWithText("Switch 5").performTouchInput { swipeUp() }
        compose.onAllNodesWithText("$why 5").assertCountEquals(1)
    }

    /** The fix is on another page: the snackbar's button goes there. */
    @Test
    fun theSnackbarLeadsToTheFix() {
        var opened = 0
        page { SettingsGroup { SwitchRow("Switch", true, {}, greyed = Greyed(why, GreyedFix("Choose pump", { opened++ }))) } }
        compose.onNodeWithText("Switch").performClick()
        compose.onNodeWithText("Choose pump").performClick()
        compose.waitForIdle()
        assertEquals(1, opened)
    }

    /** A whole group says it once, under its title; its rows only to TalkBack and on a tap. */
    @Test
    fun aGroupWritesItOnce() {
        page {
            SettingsGroup(title = "Group", greyed = Greyed(why)) {
                SwitchRow("One", true, {}, summary = "First")
                SwitchRow("Two", false, {}, greyed = Greyed("Another reason"))
                UsableAnyway { ActionRow("Works", {}) }
            }
        }
        // written: the group's own line; the rows' reason has no size
        val sizes = compose.onAllNodesWithText(why, useUnmergedTree = true).fetchSemanticsNodes().map { it.size.height }
        assertEquals(1, sizes.count { it > 0 })
        assertEquals(listOf("One", "First", why), read("One"))
        // the outer reason wins
        assertEquals(listOf("Two", why), read("Two"))
        compose.onNodeWithText("Works").assertIsEnabled()
        compose.onNodeWithText("Two").performClick()
        snackbar.assertIsDisplayed()
    }

    /** Below a main switch nothing is written: the switch is the reason. */
    @Test
    fun belowASwitchNothingIsWritten() {
        page {
            MainSwitchRow("Use it", false, {})
            GreyedBelow(Greyed(why)) { SettingsGroup(greyed = Greyed("x")) { SwitchRow("One", true, {}) } }
            SettingsGroup(title = "Group", greyedAbove = Greyed(why)) { SwitchRow("Two", true, {}) }
        }
        val sizes = compose.onAllNodesWithText(why, useUnmergedTree = true).fetchSemanticsNodes().map { it.size.height }
        assertEquals(listOf(0, 0), sizes)
        compose.onNodeWithText("x").assertDoesNotExist()
        compose.onNodeWithText("One").assertIsNotEnabled()
        assertEquals(listOf("Two", why), read("Two"))
    }

    /** A row that leads to a page still opens it; TalkBack hears it isn't available, and why. */
    @Test
    fun aGreyedRowStillOpensItsPage() {
        var opened = 0
        val no =
            androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().getString(
                DsR.string.ds_not_available,
            )
        page {
            SettingsGroup {
                NavigationRow("Pump", { opened++ }, summary = "Its settings", greyed = Greyed(why))
                SplitSwitchRow("Alert", true, { opened += 10 }, { opened++ }, greyed = Greyed(why))
                NavigationRow("Set", { opened += 100 }, greyed = Greyed(why), opensGreyed = false)
            }
        }
        compose.onNodeWithText("Pump").assertIsEnabled().performClick()
        compose.onNodeWithText("Alert").assertIsEnabled().performClick()
        assertEquals(2, opened)
        assertEquals(no, state(compose.onNodeWithText("Pump")))
        assertEquals(listOf("Pump", "Its settings", why), read("Pump"))
        // the switch beside it, and a row with nothing to show: the reason
        compose.onNode(isToggleable()).assertIsNotEnabled().performTouchInput { click() }
        compose.onNodeWithText("Set").assertIsNotEnabled().performClick()
        assertEquals(2, opened)
        snackbar.assertIsDisplayed()
    }

    /** A main switch that can't be used says why under it. */
    @Test
    fun aMainSwitchSaysItUnderIt() {
        page { MainSwitchRow("Use it", false, {}, greyed = Greyed(why), note = "All off") }
        compose.onNodeWithText("All off").assertDoesNotExist()
        compose.onNodeWithText("Use it").assertIsNotEnabled()
        assertEquals(listOf("Use it", why), read("Use it"))
        compose.onAllNodesWithText(why).onLast().assertIsDisplayed()
    }

    /** A button, and the one under a list: the reason is for TalkBack and the tap. */
    @Test
    fun buttonsSayItToo() {
        var did = 0
        page {
            Greyable(Greyed(why)) { usable -> Button({ did++ }, enabled = usable) { Text("Save") } }
            SectionButton(DsR.drawable.ds_ic_add, "Reminder", { did++ }, greyed = Greyed("Needs a set"))
        }
        compose.onNodeWithText("Save").assertIsNotEnabled().performClick()
        snackbar.assertIsDisplayed()
        compose.onNodeWithText("Reminder").performClick()
        compose.onNodeWithText("Needs a set").assertIsDisplayed()
        assertEquals(0, did)
    }

    /** While something runs the row says so itself: the reason isn't written too. */
    @Test
    fun workingIsNotWrittenTwice() {
        page { SettingsGroup { ActionRow("Save it", {}, summary = "Asking…", greyed = greyedWhile(true)) } }
        val wait = read("Save it").last()
        assertEquals(
            0,
            compose
                .onNodeWithText(wait, useUnmergedTree = true)
                .fetchSemanticsNode()
                .size.height,
        )
    }

    /** Over a dialog the page's snackbar is hidden: a toast, one at a time. */
    @Test
    fun inADialogItIsAToast() {
        page { ChoiceDialog("Choose", listOf(Choice("A", 1), Choice("B", 2, greyed = Greyed(why))), 1, {}) {} }
        compose.onNodeWithText("B").assertIsNotEnabled()
        compose.onNode(hasText("B") and hasAnyAncestor(isDialog())).performTouchInput { click() }
        assertEquals(why, ShadowToast.getTextOfLatestToast())
    }

    /** Outside a page with a snackbar (home's cards, the lock screen's dialog): a toast too. */
    @Test
    fun withoutASnackbarItIsAToast() {
        compose.setContent { Column { Greyable(Greyed(why)) { usable -> Button({}, enabled = usable) { Text("Save") } } } }
        compose.onNodeWithText("Save").performClick()
        assertEquals(why, ShadowToast.getTextOfLatestToast())
    }

    /** What can be used has no reason anywhere, and a tap does what it did. */
    @Test
    fun usableThingsAreLeftAlone() {
        var on = false
        page { SettingsGroup(title = "Group") { SwitchRow("Switch", false, { on = it }) } }
        assertEquals(listOf("Switch"), read("Switch"))
        compose.onNodeWithText("Switch").performClick()
        assertTrue(on)
    }
}

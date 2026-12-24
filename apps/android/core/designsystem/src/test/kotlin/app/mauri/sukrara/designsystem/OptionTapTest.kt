// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import app.mauri.sukrara.designsystem.form.ButtonChoice
import app.mauri.sukrara.designsystem.form.ChoiceButtons
import app.mauri.sukrara.designsystem.form.SetCard
import app.mauri.sukrara.designsystem.form.SetCards
import app.mauri.sukrara.designsystem.rows.ActionRow
import app.mauri.sukrara.designsystem.rows.CheckboxRow
import app.mauri.sukrara.designsystem.rows.ChoiceRow
import app.mauri.sukrara.designsystem.rows.DangerRow
import app.mauri.sukrara.designsystem.rows.MainSwitchRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.RadioRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SettingsScaffoldPage
import app.mauri.sukrara.designsystem.rows.SplitSwitchRow
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.rows.ValueRow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A tap on an option changes that option and no other (#315), for every row a list of options is built of. The two ways
 * a row kept an older tap: the list changed under it (the options shown before the pump is known, then its own), and
 * another option was ticked since. A new kind of row that can be tapped gets its line here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h1200dp")
class OptionTapTest {
    @get:Rule val compose = createComposeRule()

    private val before = listOf("A", "C", "D", "B", "E")
    private val after = listOf("A", "B", "C", "D")

    private fun tap(text: String) {
        compose.onNodeWithText(text).performScrollTo().performTouchInput { click() }
        compose.waitForIdle()
    }

    /** The list is [before] when the page opens and [after] when she taps: every tap names its own option. */
    private fun reachesItsOwn(row: @Composable (option: String, onTap: () -> Unit) -> Unit) {
        var options by mutableStateOf(before)
        val tapped = mutableListOf<String>()
        compose.setContent {
            SettingsScaffoldPage("Page", onBack = {}) {
                SettingsGroup(title = "Group") { for (o in options) row("Option $o") { tapped += o } }
            }
        }
        compose.waitForIdle()
        options = after
        compose.waitForIdle()
        for (o in after) tap("Option $o")
        assertEquals(after, tapped)
    }

    @Test fun checkbox() = reachesItsOwn { o, tap -> CheckboxRow(o, checked = false, onCheckedChange = { tap() }) }

    @Test fun switch() = reachesItsOwn { o, tap -> SwitchRow(o, checked = false, onCheckedChange = { tap() }) }

    @Test fun mainSwitch() = reachesItsOwn { o, tap -> MainSwitchRow(o, checked = false, onCheckedChange = { tap() }) }

    @Test fun splitSwitch() =
        reachesItsOwn { o, tap -> SplitSwitchRow(o, checked = false, onCheckedChange = {}, onClick = tap) }

    @Test fun radio() = reachesItsOwn { o, tap -> RadioRow(o, selected = false, onSelect = tap) }

    @Test fun choice() = reachesItsOwn { o, tap -> ChoiceRow(o, onClick = tap) }

    @Test fun navigation() = reachesItsOwn { o, tap -> NavigationRow(o, onClick = tap) }

    @Test fun action() = reachesItsOwn { o, tap -> ActionRow(o, onClick = tap) }

    @Test fun value() = reachesItsOwn { o, tap -> ValueRow(o, value = "1", onClick = tap) }

    @Test fun formButton() = reachesItsOwn { o, tap -> ChoiceButtons(listOf(ButtonChoice(listOf(o))), chosen = -1, onPick = { tap() }) }

    @Test fun setCard() = reachesItsOwn { o, tap -> SetCards(listOf(SetCard("set", null, o, null)), null, { tap() }, label = null) }

    /** The confirmation is the row's own too. */
    @Test
    fun danger() {
        var options by mutableStateOf(before)
        val done = mutableListOf<String>()
        compose.setContent {
            SettingsScaffoldPage("Page", onBack = {}) {
                SettingsGroup {
                    for (o in options) DangerRow("Option $o", "Title", "Text", "Confirm", onConfirm = { done += o })
                }
                Text("End")
            }
        }
        compose.waitForIdle()
        options = after
        compose.waitForIdle()
        for (o in after) {
            tap("Option $o")
            compose.onNodeWithText("Confirm").performTouchInput { click() }
            compose.waitForIdle()
        }
        assertEquals(after, done)
    }

    /** Ticking one option after another keeps the first: a row's tap works from the ticks as they are now. */
    @Test
    fun ticksAddUp() = addsUp { o, on, change -> CheckboxRow(o, on, change) }

    @Test
    fun switchesAddUp() = addsUp { o, on, change -> SwitchRow(o, on, change) }

    private fun addsUp(row: @Composable (option: String, on: Boolean, change: (Boolean) -> Unit) -> Unit) {
        var chosen by mutableStateOf(emptySet<String>())
        compose.setContent {
            val now = chosen
            SettingsScaffoldPage("Page", onBack = {}) {
                SettingsGroup {
                    for (o in after) row("Option $o", o in now) { on -> chosen = if (on) now + o else now - o }
                }
            }
        }
        val expected = mutableSetOf<String>()
        for (o in after) {
            tap("Option $o")
            expected += o
            assertEquals(expected, chosen)
        }
        for (o in after) {
            tap("Option $o")
            expected -= o
            assertEquals(expected, chosen)
        }
    }
}

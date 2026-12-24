// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** The infusion set of a form (#315): one of the person's own, or a + for another; and the line of what it means. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // the parts measure their words
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h891dp")
class SetCardsTest {
    @get:Rule val compose = createComposeRule()

    private val names = listOf("Extended" to 7, "Mio Advance" to 3, "Sure-T" to 2, "Quick-set" to 3, "Silhouette" to 3)
    private var sets by mutableStateOf(emptyList<SetCard>())
    private var chosen by mutableStateOf<String?>(null)
    private var added = 0

    private fun show(
        n: Int,
        width: Int = 363,
        add: Boolean = true,
    ) {
        sets = names.take(n).map { (name, days) -> SetCard(name, null, name, days) }
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                Box(Modifier.width(width.dp)) { SetCards(sets, chosen, { chosen = it }, onAdd = if (add) ({ added++ }) else null) }
            }
        }
    }

    @Test
    fun oneIsChosenAndATapChoosesAnother() {
        chosen = "Extended"
        show(3)
        val card = compose.onNodeWithText("Extended")
        card.assertIsSelected()
        assertEquals(Role.RadioButton, card.fetchSemanticsNode().config[SemanticsProperties.Role])
        // TalkBack reads the card as one: its name and its days
        assertEquals(listOf("Extended", "7 days"), card.fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text })
        compose.onNodeWithText("Mio Advance").performClick()
        assertEquals("Mio Advance", chosen)
        compose.onNodeWithText("Mio Advance").assertIsSelected()
    }

    /** A card taps its own set after the list changed under it (the catalogue read, another set added). */
    @Test
    fun aTapIsTheCardsOwnAfterTheListChanged() {
        show(3)
        sets = sets.reversed()
        compose.waitForIdle()
        for (s in sets) {
            compose.onNodeWithText(s.name).performClick()
            assertEquals(s.key, chosen)
        }
    }

    @Test
    fun theLastThingIsAPlus() {
        show(2)
        compose.onNodeWithContentDescription("Add infusion set").performClick()
        assertEquals(1, added)
    }

    @Test
    fun withoutAWayToAddThereIsNoPlus() {
        show(1, add = false)
        compose.onNodeWithTag("set-add").assertDoesNotExist()
        compose.onNodeWithText("Extended").assertIsDisplayed()
    }

    @Test
    fun fiveScrollAndTheChosenOneIsInSight() {
        chosen = "Silhouette"
        show(5)
        compose.waitForIdle()
        compose.onNodeWithText("Silhouette").assertIsDisplayed()
        compose.onNodeWithText("Extended").assertIsNotDisplayed()
        compose.onNodeWithText("Extended").performScrollTo().performClick()
        assertEquals("Extended", chosen)
    }

    @Test
    fun noneYetSaysWhatItIsGoodFor() {
        show(0)
        compose.onNodeWithText("So you know when the next change is due").assertIsDisplayed()
        compose.onNodeWithContentDescription("Add infusion set. So you know when the next change is due").performClick()
        assertEquals(1, added)
    }

    @Test
    fun theNextChangeInWords() {
        val res = ApplicationProvider.getApplicationContext<android.content.Context>().resources
        val next = ResultText.nextChange(res, LocalDate.of(2026, 12, 22))
        assertEquals(ResultText("Next change: Tue 22 Dec", "Tue 22 Dec"), next)
        var shown by mutableStateOf<ResultText?>(next)
        compose.setContent { SukraraTheme(dark = false, dynamic = false) { ResultLine(shown) } }
        compose.onNodeWithContentDescription("Next change: Tue 22 Dec").assertIsDisplayed()
        shown = null
        compose.waitForIdle()
        compose.onNodeWithTag("form-result").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "es-rES")
    fun theNextChangeInSpanish() {
        val res = ApplicationProvider.getApplicationContext<android.content.Context>().resources
        assertEquals("Próximo cambio: mar 22 dic", ResultText.nextChange(res, LocalDate.of(2026, 12, 22)).text)
    }
}

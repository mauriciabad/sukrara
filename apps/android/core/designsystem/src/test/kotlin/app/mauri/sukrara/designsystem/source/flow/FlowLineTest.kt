// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.source.flow

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.flow.FlowInk
import app.mauri.sukrara.core.model.flow.FlowLayout
import app.mauri.sukrara.core.model.flow.FlowPicture
import app.mauri.sukrara.core.model.flow.FlowPlace
import app.mauri.sukrara.core.model.flow.FlowSay
import app.mauri.sukrara.core.model.flow.FlowWord
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/** [FlowLine]: what TalkBack gets, the clinic's button and its menu, its words, and its motion's two ends. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class FlowLineTest {
    @get:Rule val compose = createComposeRule()

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    /** Both languages' strings are the contract's, word for word (the Mac's: FlowTextTests). */
    @Test
    fun theWordsAreTheContracts() {
        val words = FlowCases.doc.getValue("words").jsonObject
        val sentences = FlowCases.doc.getValue("sentences").jsonObject
        assertEquals(FlowWord.entries.map { it.id }.toSet(), words.keys)
        assertEquals(FlowSay.entries.map { it.id }.toSet(), sentences.keys)
        for (lang in listOf("en", "es")) {
            val res =
                ctx
                    .createConfigurationContext(
                        Configuration(ctx.resources.configuration).apply {
                            setLocale(Locale.forLanguageTag(lang))
                        },
                    ).resources
            for (w in FlowWord.entries) {
                val want =
                    words
                        .getValue(w.id)
                        .jsonObject
                        .getValue(lang)
                        .jsonPrimitive.content
                assertEquals("$lang ${w.id}", want, w.brand ?: FlowTexts.word(w)?.let(res::getString) ?: "%1\$s")
            }
            for (s in FlowSay.entries) {
                assertEquals(
                    "$lang ${s.id}",
                    sentences
                        .getValue(s.id)
                        .jsonObject
                        .getValue(lang)
                        .jsonPrimitive.content,
                    res.getString(FlowTexts.sentence(s)),
                )
            }
        }
    }

    @Test
    fun oneItemReadsTheWholeMap() {
        show("Omnipod 5 + Dexcom G7: the notification isn't read")
        compose
            .onNodeWithContentDescription(
                "Your sensor sends the glucose to Sukrara, to the Dexcom app and to your pump, by Bluetooth. " +
                    "Your pump doesn't arrive: nothing comes from the Omnipod\u00A05 app.",
            ).assertExists()
        // the names are drawn, never read one by one
        compose.onNodeWithText("Dexcom app").assertDoesNotExist()
    }

    @Test
    fun theClinicIsAButtonThatSetsItUpOrSaysNo() {
        val done = mutableListOf<String>()
        show("Libre 3, no pump: LibreView could be set up", FlowClinicActions({ done += it.id }, { done += "no" }))
        val button = compose.onNodeWithContentDescription("Set up LibreView")
        button.assertHasClickAction().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        button.performClick()
        compose.onNodeWithText("Set up Tidepool").performClick()
        assertEquals(listOf(FlowPlace.Tidepool.id), done)
        button.performClick()
        compose.onNodeWithText("Don't suggest it").performClick()
        assertEquals(listOf(FlowPlace.Tidepool.id, "no"), done)
    }

    @Test
    fun withoutActionsNothingIsAButton() {
        show("Choose source: Sukrara reads your sensor", FlowClinicActions({}, {}))
        compose.onNodeWithContentDescription("Set up LibreView").assertDoesNotExist()
    }

    /** A change plays and ends on the new map; with reduced motion it is there at once. */
    @Test
    fun aChangeEndsOnTheNewMap() {
        var name by mutableStateOf("MiniMed 780G")
        var reduced by mutableStateOf(false)
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                CompositionLocalProvider(LocalReducedMotion provides reduced) { FlowLine(FlowCases[name]) }
            }
        }
        for (r in listOf(false, true)) {
            reduced = r
            for (next in listOf(
                "MiniMed 780G: the notification isn't read",
                "Tandem + Dexcom G7",
                "Nothing connected yet",
                "MiniMed 780G",
            )) {
                name = next
                compose.waitForIdle()
                compose.onNodeWithContentDescription(FlowTexts.says(ctx.resources, FlowCases[next])).assertExists()
            }
        }
    }

    @Test
    fun aBreakRunsToItsDiscAndARepairGoesOn() {
        val works = FlowCases["MiniMed 780G"]
        val broken = FlowCases["MiniMed 780G: the notification isn't read"]
        val ink =
            object : FlowInk {
                override val lineHeight = 16.0

                override fun width(text: String) = text.length * 6.0
            }

        fun plan(p: FlowPicture) = FlowLayout.of(p, 312.0, ink) { it.word.id }
        // nothing moves when a way breaks, and nothing new runs
        val a = FlowMotion(plan(works), plan(broken), 0.5f, 0f)
        for (s in a.to.spots) assertEquals(0f to 0f, a.shift(s.stop.place))
        assertEquals(0f, a.end)
        // the repaired way alone has a drop, and Sukrara pops when it lands
        val b = FlowMotion(plan(broken), plan(works), 1f, 1f)
        assertEquals(1, b.drops().size)
        assertTrue(b.end > POP_MS)
    }

    private fun show(
        case: String,
        clinic: FlowClinicActions? = null,
    ) = compose.setContent { SukraraTheme(dark = false, dynamic = false) { FlowLine(FlowCases[case], clinic = clinic) } }
}

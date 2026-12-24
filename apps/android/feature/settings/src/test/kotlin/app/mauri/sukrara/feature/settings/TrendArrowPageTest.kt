// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.mauri.sukrara.core.model.TrendSame
import app.mauri.sukrara.core.model.TrendSetting
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.graph.ArrowStyle
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Readings › Trend arrow (#315): the parent over how the trend is calculated and how the arrow looks. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h1500dp-xhdpi")
class TrendArrowPageTest {
    @get:Rule val compose = createComposeRule()

    private val did = mutableListOf<String>()

    private fun show(ui: TrendArrowUi) =
        compose.setContent {
            SukraraTheme(dynamic = false) {
                androidx.compose.runtime.CompositionLocalProvider(LocalReducedMotion provides true) {
                    TrendArrowContent(ui, TrendArrowActions({ did += "same $it" }, { did += it.id }, { did += it.key }), {})
                }
            }
        }

    private fun option(title: String) = compose.onNode(isSelectable() and hasText(title))

    private fun parent(title: String) = compose.onNode(isToggleable() and hasText(title))

    @Test fun `with a pump the parent is on and what the pump shows is picked under it, greyed`() {
        show(TrendArrowUi(own = TrendSetting.Quick, pump = true, pumpName = "MiniMed 780G"))
        compose.onNodeWithText("· from your pump", substring = true).assertExists()
        compose.onNodeWithText("The arrows you see on your MiniMed 780G. Turn it off to choose yours.").assertIsDisplayed()
        option("By your pump").assertIsSelected().assertIsNotEnabled()
        option("Number of arrows").assertIsSelected().assertIsNotEnabled()
        parent("Same as your pump").assertIsEnabled().performClick()
        assertEquals(listOf("same false"), did)
    }

    @Test fun `turned off, the person's own choices are back and can change`() {
        show(TrendArrowUi(TrendSame.Off, TrendSetting.Quick, ArrowStyle.STEPPED, pump = true, pumpName = "MiniMed 780G"))
        compose.onNodeWithText("· from the last readings", substring = true).assertExists()
        compose.onNodeWithText("Turn it on for the arrows of your MiniMed 780G.").assertIsDisplayed()
        option("Quick").assertIsSelected()
        option("45° steps").assertIsSelected()
        option("Smooth").performClick()
        option("Precise angle").performScrollTo().performClick()
        assertEquals(listOf("smooth", "turning"), did)
    }

    @Test fun `a sensor that sends no arrow greys the parent only while it is off`() {
        show(TrendArrowUi(arrives = false))
        // written under it, and said by the switch itself
        compose.onAllNodesWithText("Your sensor doesn't send its arrow").assertCountEquals(2)
        parent("Same as your sensor's app").assertIsNotEnabled()
        option("Balanced").assertIsSelected().assertIsEnabled()
    }

    @Test fun `on without an arrow the calculation that stands in is the one picked, and it can be turned off`() {
        show(TrendArrowUi(TrendSame.On, TrendSetting.Smooth, arrives = false))
        compose.onNodeWithText("No arrow arrives now, so the trend comes from the last readings.").assertIsDisplayed()
        option("Smooth").assertIsSelected().assertIsNotEnabled()
        parent("Same as your sensor's app").assertIsEnabled().performClick()
        assertEquals(listOf("same false"), did)
    }

    @Test
    fun `Readings' row says how it is calculated and how it looks, or the parent alone`() {
        var ui by mutableStateOf(TrendArrowUi())
        var text = ""
        compose.setContent { text = trendInUse(ui) }

        fun says(it: TrendArrowUi): String {
            ui = it
            compose.waitForIdle()
            return text
        }
        assertEquals("Balanced · Precise angle", says(TrendArrowUi()))
        assertEquals("Quick · 45° steps", says(TrendArrowUi(TrendSame.Off, TrendSetting.Quick, ArrowStyle.STEPPED, pump = true)))
        assertEquals("Same as your pump", says(TrendArrowUi(pump = true)))
    }
}

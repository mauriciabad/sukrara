// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.statusbar

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.LiveUpdateApp
import app.mauri.sukrara.core.model.LiveUpdatesNow
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.OwnPreview
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.graph.PumpHere
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings › Status bar › *Hide the chip* (#345, #281): every state says what it does and has a way on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h1500dp")
class ChipHidePageTest {
    @get:Rule val compose = createComposeRule()

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private var hide by mutableStateOf(ChipHidePrefs())
    private var asked = 0

    private val actions =
        ChipHideActions(
            setOn = { hide = hide.copy(on = it) },
            setHides = { pkg, hides -> hide = hide.copy(stays = if (hides) hide.stays - pkg else hide.stays + pkg) },
            openAccess = { asked++ },
        )

    private fun show(style: NotificationStyle = NotificationStyle.Chip) =
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                ChipHideContent(BarScenes.prefs(style, pump = false).copy(chipHide = hide), PumpHere(), actions, OwnPreview()) {}
            }
        }

    private fun says(
        res: Int,
        vararg args: Any,
    ) = compose.onAllNodesWithText(ctx.getString(res, *args), substring = true)[0].assertExists()

    private fun switch(title: String) = compose.onNode(hasText(title) and isToggleable())

    @Test fun `off by default, on it asks for the access and lists the apps as they come`() {
        show()
        val main = ctx.getString(R.string.st_chip_switch)
        switch(main).assertIsOff()
        says(R.string.st_chip_off)
        says(R.string.st_chip_access_off)
        switch(main).performClick()
        compose.waitForIdle()
        switch(main).assertIsOn()
        says(R.string.st_chip_on)
        compose.onNodeWithText(ctx.getString(R.string.st_source_saved_access)).performScrollTo().performClick()
        assertEquals(1, asked)
        says(R.string.st_chip_no_apps)
        hide = hide.copy(now = LiveUpdatesNow(allowed = true, apps = listOf(MAPS, PHONE), showing = setOf(MAPS.pkg)))
        compose.waitForIdle()
        says(R.string.st_chip_access_on)
        says(R.string.st_chip_app_now, ctx.getString(R.string.st_chip_app_hides))
        switch(MAPS.name).assertIsOn()
        assertEquals(listOf(MAPS), hide.hiddenFor)
        switch(MAPS.name).performScrollTo().performClick()
        compose.waitForIdle()
        switch(MAPS.name).assertIsOff()
        says(R.string.st_chip_app_stays)
        assertTrue(hide.hiddenFor.isEmpty())
    }

    @Test fun `the picture shows both, and hides nothing it can't`() {
        hide = ChipHidePrefs(on = true)
        show()
        says(R.string.st_chip_app_hides)
        says(R.string.st_chip_app_stays)
        // the example's glucose is in the bar only where the chip stays: its icon is the number, with no text
        val chips = compose.onAllNodes(SemanticsMatcher.keyIsDefined(ChipShown), useUnmergedTree = true)
        chips.assertCountEquals(1)
        assertEquals(listOf("ARROW"), chips[0].fetchSemanticsNode().config[ChipShown])
    }

    @Test fun `an install from a file is told the way`() {
        hide = ChipHidePrefs(on = true, now = LiveUpdatesNow(restricted = true))
        show()
        says(R.string.st_chip_access_restricted)
    }

    @Test fun `without the chip everything stays, greyed with why`() {
        hide = ChipHidePrefs(on = true, now = LiveUpdatesNow(allowed = true, apps = listOf(MAPS)))
        show(NotificationStyle.Icon)
        says(R.string.st_chip_needs_chip)
        switch(ctx.getString(R.string.st_chip_switch)).assertIsNotEnabled()
        switch(MAPS.name).assertIsNotEnabled()
    }

    private companion object {
        val MAPS = LiveUpdateApp("com.example.maps", "Maps")
        val PHONE = LiveUpdateApp("com.example.phone", "Phone")
    }
}

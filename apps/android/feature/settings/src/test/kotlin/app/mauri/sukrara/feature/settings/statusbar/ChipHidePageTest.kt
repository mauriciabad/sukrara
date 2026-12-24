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
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.LiveUpdateApp
import app.mauri.sukrara.core.model.LiveUpdatesNow
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.pump.PumpSystem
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
    private var allowed = 0

    private val actions =
        ChipHideActions(
            setOn = { hide = hide.copy(on = it) },
            setHides = { pkg, hides -> hide = hide.copy(stays = if (hides) hide.stays - pkg else hide.stays + pkg) },
            openAccess = { asked++ },
            allowLiveUpdates = { allowed++ },
        )

    private fun show(
        style: NotificationStyle = NotificationStyle.Chip,
        liveUpdates: Boolean = true,
    ) = compose.setContent {
        SukraraTheme(dark = false, dynamic = false) {
            val prefs = BarScenes.prefs(style, pump = false).copy(chipHide = hide)
            ChipHideContent(prefs, PumpHere(), actions, OwnPreview(), liveUpdates) {}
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

    /** The pump apps are read through the same access: turned off here, their readings end too. */
    @Test fun `the access says what else stops with it`() {
        val on = ctx.getString(R.string.st_chip_access_on)
        val says =
            listOf(
                Triple(true, PumpSystem.MiniMed, ctx.getString(R.string.st_chip_access_minimed_too, on)),
                Triple(false, PumpSystem.MiniMed, ctx.getString(R.string.st_chip_access_minimed)),
                Triple(true, PumpSystem.Omnipod5, ctx.getString(R.string.st_chip_access_omnipod_too, on)),
                Triple(false, PumpSystem.Omnipod5, ctx.getString(R.string.st_chip_access_omnipod)),
                Triple(true, null, on),
                Triple(false, null, ctx.getString(R.string.st_source_saved_access_summary)),
            )
        show()
        for ((hides, pump, text) in says) {
            hide = ChipHidePrefs(on = hides, now = LiveUpdatesNow(allowed = true, pump = pump))
            compose.waitForIdle()
            compose.onNodeWithText(text, useUnmergedTree = true).assertExists()
        }
    }

    @Test fun `with Live Updates off in Android everything is greyed with why, and the way there`() {
        hide = ChipHidePrefs(on = true, now = LiveUpdatesNow(allowed = false, apps = listOf(MAPS)))
        show(liveUpdates = false)
        says(R.string.st_chip_needs_live_updates)
        switch(ctx.getString(R.string.st_chip_switch)).assertIsNotEnabled()
        switch(MAPS.name).assertIsNotEnabled()
        switch(ctx.getString(R.string.st_chip_switch)).performTouchInput { click() }
        compose.onNodeWithText(ctx.getString(R.string.st_taps_allow)).performClick()
        assertEquals(1, allowed)
    }

    @Test fun `the Status bar page says why the chip is hidden, and nothing wrong when it isn't`() {
        val hiding = BarScenes.HIDING
        var liveUpdates by mutableStateOf(true)
        hide = hiding
        compose.setContent { SukraraTheme(dark = false, dynamic = false) { ChipHideRow(hide, chip = true, liveUpdates) {} } }
        says(R.string.st_chip_hidden_now, MAPS.name)
        hide = hiding.copy(alert = true)
        compose.waitForIdle()
        says(R.string.st_chip_summary_on)
        hide = hiding
        liveUpdates = false
        compose.waitForIdle()
        says(R.string.st_chip_needs_live_updates)
        compose.onAllNodesWithText(ctx.getString(R.string.st_chip_hidden_now, MAPS.name), substring = true).assertCountEquals(0)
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

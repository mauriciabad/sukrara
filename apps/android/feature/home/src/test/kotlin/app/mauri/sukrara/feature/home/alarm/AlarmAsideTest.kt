// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home.alarm

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import app.mauri.sukrara.core.model.AlarmUp
import app.mauri.sukrara.core.model.AlertQuietReason
import app.mauri.sukrara.core.model.AlertQuietSide
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.home.Samples
import app.mauri.sukrara.feature.home.Samples.NOW
import app.mauri.sukrara.graph.GraphConfig
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** An alarm's page (#368) for a low of the Dexcom app that isn't the card's number (docs/56): its words, never the card's older 144. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class AlarmAsideTest {
    @get:Rule val compose = createComposeRule()

    private val older = AlarmGlucose(Samples.wearer(), emptyList(), GraphConfig(), NOW)

    private fun low(title: String, body: String) =
        AlarmUp("very_low", title, body, treatment = true, rangeSaid = true, aside = true)

    private val unsure = low("Very low", "LO · below 40 mg/dL · check with a meter · Dexcom app, age unknown")

    private fun draw(
        page: AlarmPage,
        name: String,
        dark: Boolean = true,
        fontScale: Float = 1f,
        locked: Boolean = false,
        data: AlarmGlucose = older,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                SukraraTheme(dark = dark, dynamic = false) {
                    AlarmScreen(page, data, AlarmActions({}, {}, {}, {}, {}), locked = locked)
                }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/alarm-aside-$name.png")
    }

    @Test fun `it says the low and what to do, without the card`() {
        draw(AlarmPage.Up(unsure), "dark")
        compose.onNodeWithTag("alarm-card").assertDoesNotExist()
        compose.onNodeWithText("check with a meter", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Mute").assertIsDisplayed()
        compose.onNodeWithText("Treatment").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "+es")
    fun `Spanish, the largest text`() {
        val lasts = low("Muy baja", "LO · por debajo de 40 mg/dL · usa un glucómetro · app Dexcom, desde las 7:49")
        draw(AlarmPage.Up(lasts), "es-largest-light", dark = false, fontScale = 2f)
        compose.onNodeWithText("Silenciar").assertIsDisplayed()
    }

    @Test fun `muted, the older number doesn't come back`() {
        val until = NOW.plusSeconds(1800)
        draw(AlarmPage.Quiet(unsure, AlertQuietSide("very_low", true, AlertQuietReason.Muted, until, 0, false)), "muted-dark")
        compose.onNodeWithTag("alarm-card").assertDoesNotExist()
        compose.onNodeWithText("Unmute").assertIsDisplayed()
    }

    @Test fun `over, the new reading is the card's`() {
        draw(AlarmPage.Over(unsure), "over-dark")
        compose.onNodeWithTag("alarm-card").assertExists()
    }

    @Test fun `with glucose kept off the lock screen it says no number`() {
        draw(AlarmPage.Up(unsure), "hidden-dark", locked = true, data = older.copy(onLockScreen = false))
        compose.onNodeWithText("LO", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Very low").assertIsDisplayed()
    }
}

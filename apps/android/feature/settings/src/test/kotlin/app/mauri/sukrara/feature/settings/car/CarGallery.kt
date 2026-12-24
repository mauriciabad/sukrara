// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.car

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.pump.RoundMask
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.RoundedFont
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Settings › Android Auto whole, in every state, for a person to look at. Nothing is committed (build/outputs/roborazzi/car). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h2900dp-xhdpi", shadows = [RoundMask::class])
class CarGallery {
    @get:Rule val compose = createComposeRule()

    @Before fun ready() {
        ClockText.hour24Source = { true }
        RoundedFont.init(RuntimeEnvironment.getApplication())
    }

    @After fun clockBack() {
        ClockText.hour24Source = null
    }

    private fun all(
        tag: String,
        dark: Boolean,
        font: Float = 1f,
        pages: Set<String> = CarScenes.PAGES.keys,
    ) {
        var page: @Composable () -> Unit by mutableStateOf({})
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, font),
                LocalReducedMotion provides true,
                LocalInspectionMode provides true,
            ) { SukraraTheme(dark = dark, dynamic = false) { page() } }
        }
        for (name in pages) {
            page = CarScenes.PAGES.getValue(name)
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/car/car-$name-$tag.png")
        }
    }

    @Test fun english() = all("en-light", false)

    @Test fun englishDark() = all("en-dark", true, pages = setOf("on-pump", "whole", "no-access"))

    @Test
    @Config(qualifiers = "es-rES-w411dp-h2900dp-xhdpi")
    fun spanish() = all("es-dark", true)

    @Test
    @Config(qualifiers = "es-rES-w360dp-h6400dp-xhdpi")
    fun largestText() = all("es-font2x", false, 2f, setOf("no-access", "waits", "whole", "off"))

    /** The dialog that a tap on the row titled [open] opens. */
    private fun dialog(
        name: String,
        ui: CarUi,
        open: Int,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                SukraraTheme(dark = false, dynamic = false) { CarScenes.Page(ui) }
            }
        }
        compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(open)).performClick()
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/car/car-dialog-$name.png")
    }

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h891dp-xhdpi")
    fun askEnglish() = dialog("access-en", CarScenes.OFF, R.string.st_car_on)

    @Test
    @Config(qualifiers = "es-rES-w411dp-h891dp-xhdpi")
    fun askSpanish() = dialog("access-es", CarScenes.OFF, R.string.st_car_on)

    @Test
    @Config(qualifiers = "es-rES-w411dp-h2900dp-xhdpi")
    fun metricsSpanish() = dialog("metrics-es", CarScenes.ON, R.string.st_shown)
}

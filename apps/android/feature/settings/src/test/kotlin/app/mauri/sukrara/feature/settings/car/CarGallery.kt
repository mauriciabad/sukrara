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
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import app.mauri.sukrara.core.model.CarState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.pump.RoundMask
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.GraphConfig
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
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h3400dp-xhdpi", shadows = [RoundMask::class])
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
    @Config(qualifiers = "es-rES-w411dp-h3400dp-xhdpi")
    fun spanish() = all("es-dark", true)

    @Test
    @Config(qualifiers = "es-rES-w360dp-h7000dp-xhdpi")
    fun largestText() = all("es-font2x", false, 2f, setOf("no-access", "waits", "whole", "off"))

    /**
     * The dialog that a tap on the row titled [open] opens, with Android's name of the access, [listed]. [toItsEnd]: a second
     * picture, of its text scrolled down.
     */
    private fun dialog(
        name: String,
        ui: CarUi,
        open: Int,
        listed: String = "MiniMed Mobile, Omnipod 5 and music in the car",
        dark: Boolean = false,
        font: Float = 1f,
        toItsEnd: Boolean = false,
    ) {
        CarScenes.nameAccess(listed)
        RuntimeEnvironment.setFontScale(font)
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true, LocalReducedMotion provides true) {
                SukraraTheme(dark = dark, dynamic = false) { CarScenes.Page(ui) }
            }
        }
        compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(open)).performScrollTo().performClick()
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/car/car-dialog-$name.png")
        if (!toItsEnd) return
        compose.onNode(hasScrollAction() and hasAnyAncestor(isDialog())).performTouchInput { swipeUp() }
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/car/car-dialog-$name-end.png")
    }

    @Test
    @Config(qualifiers = PHONE_EN)
    fun askEnglish() = dialog("access-en", CarScenes.OFF, R.string.st_car_on)

    @Test
    @Config(qualifiers = PHONE_ES)
    fun askSpanish() = dialog("access-es", CarScenes.OFF, R.string.st_car_on, LISTED_ES, dark = true)

    @Test
    @Config(qualifiers = PHONE_EN)
    fun askLargestText() = dialog("access-en-font2x", CarScenes.OFF, R.string.st_car_on, font = 2f)

    @Test
    @Config(qualifiers = PHONE_EN)
    fun askFromAFile() = dialog("access-file-en", FROM_FILE, R.string.st_car_on)

    @Test
    @Config(qualifiers = PHONE_ES)
    fun askFromAFileSpanish() = dialog("access-file-es", FROM_FILE, R.string.st_car_on, LISTED_ES, dark = true)

    /** The longest there is, on a small phone. */
    @Test
    @Config(qualifiers = "es-rES-w360dp-h640dp-xhdpi")
    fun askFromAFileSpanishLargestText() =
        dialog("access-file-es-font2x-small", FROM_FILE, R.string.st_car_on, LISTED_ES, font = 2f, toItsEnd = true)

    @Test
    @Config(qualifiers = PHONE_EN)
    fun wholeEnglish() = dialog("whole-en", CarScenes.ON, R.string.st_car_size_whole)

    @Test
    @Config(qualifiers = PHONE_ES)
    fun wholeSpanish() = dialog("whole-es", CarScenes.ON, R.string.st_car_size_whole, dark = true)

    @Test
    @Config(qualifiers = PHONE_ES)
    fun wholeLargestText() = dialog("whole-es-font2x", CarScenes.ON, R.string.st_car_size_whole, font = 2f)

    @Test
    @Config(qualifiers = PHONE_EN)
    fun wholeInMmol() =
        dialog("whole-en-mmol", CarScenes.ON.copy(config = GraphConfig(unit = GlucoseUnit.MMOL)), R.string.st_car_size_whole)

    @Test
    @Config(qualifiers = PHONE_EN)
    fun wheelEnglish() = dialog("wheel-en", CarScenes.ON, R.string.st_car_wheel)

    @Test
    @Config(qualifiers = "es-rES-w360dp-h640dp-xhdpi")
    fun wheelSpanishLargestText() = dialog("wheel-es-font2x-small", CarScenes.ON, R.string.st_car_wheel, font = 2f, toItsEnd = true)

    @Test
    @Config(qualifiers = PHONE_ES)
    fun wheelSpanish() = dialog("wheel-es", CarScenes.ON, R.string.st_car_wheel, dark = true)

    @Test
    @Config(qualifiers = "es-rES-w411dp-h3400dp-xhdpi")
    fun metricsSpanish() = dialog("metrics-es", CarScenes.ON, R.string.st_shown)

    private companion object {
        const val PHONE_EN = "en-rGB-w411dp-h891dp-xhdpi"
        const val PHONE_ES = "es-rES-w411dp-h891dp-xhdpi"
        const val LISTED_ES = "MiniMed Mobile, Omnipod 5 y música en el coche"
        val FROM_FILE = CarScenes.OFF.copy(car = CarState(restriction = AccessRestriction.Restricted))
    }
}

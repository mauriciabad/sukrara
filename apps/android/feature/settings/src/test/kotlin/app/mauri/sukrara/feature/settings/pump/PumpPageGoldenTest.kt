// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.pump

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.graph.RoundedFont
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziComposeOptions
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.size
import com.github.takahirom.roborazzi.uiMode
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale
import java.util.TimeZone

/**
 * Goldens of Settings › Insulin pump (#315; synthetic: a made-up 780G's numbers): the page without a pump and with one,
 * every state its top says, the mode names, and the pages of the active-insulin shape and the chart. Light and dark,
 * reduced motion, tall enough for the whole page.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class PumpPageGoldenTest {
    private val savedZone = TimeZone.getDefault()
    private val savedLocale = Locale.getDefault()

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Locale.setDefault(Locale.US)
        RoundedFont.init(RuntimeEnvironment.getApplication())
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(savedZone)
        Locale.setDefault(savedLocale)
    }

    private fun shot(
        name: String,
        dark: Boolean,
        heightDp: Int = 891,
        page: @Composable () -> Unit,
    ) {
        val options =
            RoborazziComposeOptions {
                size(widthDp = 411, heightDp = heightDp)
                uiMode(if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
            }
        captureRoboImage("build/goldens/$name.png", GOLDEN, options) {
            SukraraTheme(dark = dark, dynamic = false) {
                // the app icons load at once, so a picture never depends on how fast they came
                CompositionLocalProvider(LocalReducedMotion provides true, LocalInspectionMode provides true) { page() }
            }
        }
    }

    @Test
    fun offLight() =
        shot(
            "pump-page-off-light",
            dark = false,
            heightDp = 1400,
        ) { InsulinPumpContent(PumpScenes.OFF, InsulinPumpActions(), {}) }

    @Test
    fun linkedLight() =
        shot(
            "pump-page-light",
            dark = false,
            heightDp = 1400,
        ) { InsulinPumpContent(PumpScenes.PUMP, InsulinPumpActions(), {}) }

    @Test
    fun linkedDark() =
        shot(
            "pump-page-dark",
            dark = true,
            heightDp = 1400,
        ) { InsulinPumpContent(PumpScenes.PUMP, InsulinPumpActions(), {}) }

    @Test
    fun modeNamesLight() = shot("pump-mode-names-light", dark = false) { ModeNamesContent(PumpScenes.PUMP, InsulinPumpActions(), {}) }

    /** The one top of Insulin pump, Infusion set and Sensor, in every state. */
    @Test
    fun heads() {
        shot("heads-pump-light", dark = false, heightDp = TALL) { HeadScenes.Pumps() }
        shot("heads-set-dark", dark = true, heightDp = TALL) { HeadScenes.Sets() }
        shot("heads-sensor-light", dark = false, heightDp = TALL) { HeadScenes.Sensors() }
    }

    private companion object {
        const val TALL = 2700
    }
}

/** A golden: always drawn into build/goldens, whatever Roborazzi's task; `verifyGoldens` compares its fingerprint. */
@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)

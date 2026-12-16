// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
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

/** Goldens of Readings › Trend arrow (#315): the pump's arrows with the parent on, and a sensor's with it off. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class TrendArrowGoldenTest {
    private val savedLocale = Locale.getDefault()

    @Before
    fun setUp() {
        Locale.setDefault(Locale.US)
        RoundedFont.init(RuntimeEnvironment.getApplication())
    }

    @After
    fun tearDown() = Locale.setDefault(savedLocale)

    private fun shot(
        name: String,
        dark: Boolean,
        ui: TrendArrowUi,
    ) {
        val options =
            RoborazziComposeOptions {
                size(widthDp = 411, heightDp = 1300)
                uiMode(if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
            }
        captureRoboImage("build/goldens/$name.png", GOLDEN, options) {
            SukraraTheme(dark = dark, dynamic = false) {
                CompositionLocalProvider(LocalReducedMotion provides true) { TrendArrowContent(ui, TrendArrowActions(), {}) }
            }
        }
    }

    @Test
    fun pumpLight() = shot("trend-arrow-pump-light", dark = false, TrendArrowGallery.PUMP)

    @Test
    fun sensorOffDark() = shot("trend-arrow-sensor-off-dark", dark = true, TrendArrowGallery.PEN)
}

/** A golden: always drawn into build/goldens, whatever Roborazzi's task; `verifyGoldens` compares its fingerprint. */
@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)

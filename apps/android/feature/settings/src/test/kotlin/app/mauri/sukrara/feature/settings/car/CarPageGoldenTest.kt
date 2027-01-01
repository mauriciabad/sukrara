// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.car

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.RoundedFont
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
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
import java.util.TimeZone

/** The goldens of Settings › Android Auto (#366): a pen user's, a pump user's with the whole cover, and a look that waits. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h3100dp-xhdpi")
class CarPageGoldenTest {
    @get:Rule val compose = createComposeRule()

    private val savedZone = TimeZone.getDefault()

    @Before fun ready() {
        // The example has a fixed timestamp. Render its time and graph ticks identically on every runner.
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        ClockText.hour24Source = { true }
        RoundedFont.init(RuntimeEnvironment.getApplication())
    }

    @After fun clockBack() {
        TimeZone.setDefault(savedZone)
        ClockText.hour24Source = null
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun shot(
        name: String,
        dark: Boolean = false,
    ) {
        compose.setContent {
            SukraraTheme(dark = dark, dynamic = false) {
                CompositionLocalProvider(LocalInspectionMode provides true, LocalReducedMotion provides true) {
                    CarScenes.PAGES.getValue(name)()
                }
            }
        }
        compose.waitForIdle()
        captureScreenRoboImage("build/goldens/car-$name-${if (dark) "dark" else "light"}.png", roborazziOptions = GOLDEN)
    }

    @Test fun on() = shot("on")

    @Test fun whole() = shot("whole", dark = true)

    @Test
    @Config(qualifiers = "es-rES-w411dp-h3100dp-xhdpi")
    fun waits() = shot("waits")
}

/** A golden: always drawn into build/goldens, whatever Roborazzi's task; `verifyGoldens` compares its fingerprint. */
@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)

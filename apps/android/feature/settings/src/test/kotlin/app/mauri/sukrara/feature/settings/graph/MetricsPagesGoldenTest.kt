// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.graph

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createComposeRule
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

/** The metrics' pages' goldens (#315): the three groups, a metric, how many, the order, the pump's statuses with and without a pump. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h1600dp-xhdpi")
class MetricsPagesGoldenTest {
    @get:Rule val compose = createComposeRule()

    @Before fun ready() {
        ClockText.hour24Source = { true }
        RoundedFont.init(RuntimeEnvironment.getApplication())
    }

    @After fun clockBack() {
        ClockText.hour24Source = null
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun shot(
        name: String,
        pump: Boolean = true,
        dark: Boolean = false,
    ) {
        val content: @Composable () -> Unit = MetricsScenes.pages(if (pump) MetricsScenes.PUMP else MetricsScenes.PEN).getValue(name)
        compose.setContent {
            // the app icons load at once, so a picture never depends on how fast they came
            SukraraTheme(dark = dark, dynamic = false) { CompositionLocalProvider(LocalInspectionMode provides true) { content() } }
        }
        compose.waitForIdle()
        val who = if (pump) "pump" else "pen"
        captureScreenRoboImage("build/goldens/$who-$name-${if (dark) "dark" else "light"}.png", roborazziOptions = GOLDEN)
    }

    @Test fun metrics() = shot("metrics")

    @Test fun metricsWithoutPump() = shot("metrics", pump = false, dark = true)

    @Test fun second() = shot("metric-second")

    @Test fun shown() = shot("metrics-shown")

    @Test fun order() = shot("order", dark = true)

    @Test fun status() = shot("status")

    @Test fun statusWithoutPump() = shot("status", pump = false)

    @Test fun last() = shot("last")
}

/** A golden: always drawn into build/goldens, whatever Roborazzi's task; `verifyGoldens` compares its fingerprint. */
@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)

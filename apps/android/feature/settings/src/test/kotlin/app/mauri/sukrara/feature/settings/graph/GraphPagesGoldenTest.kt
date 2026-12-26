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

/** The graph's pages' goldens (#315 step 4): Graph, the status line, the time left, the shape and its scale, with and without a pump. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h1600dp-xhdpi")
class GraphPagesGoldenTest {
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
        val content: @Composable () -> Unit = GraphScenes.pages(if (pump) GraphScenes.PUMP else GraphScenes.PEN).getValue(name)
        // the app icons load at once, so a picture never depends on how fast they came
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) { SukraraTheme(dark = dark, dynamic = false) { content() } }
        }
        compose.waitForIdle()
        val who = if (pump) "pump" else "pen"
        captureScreenRoboImage("build/goldens/$who-$name-${if (dark) "dark" else "light"}.png", roborazziOptions = GOLDEN)
    }

    @Test fun graph() = shot("graph")

    @Test fun graphWithoutPump() = shot("graph", pump = false, dark = true)

    @Test fun treatments() = shot("graph-treatments", pump = false)

    @Test fun iob() = shot("graph-iob", dark = true)

    @Test fun line() = shot("line")

    @Test fun lineWithoutPump() = shot("line", pump = false)

    @Test fun lineWithBasalAtZero() = shot("line-zero", dark = true)

    @Test fun reservoir() = shot("left-reservoir")

    @Test fun shape() = shot("active")

    @Test fun shapeCookie() = shot("active-cookie", dark = true)

    @Test fun scale() = shot("scale", dark = true)

    @Test fun scaleOfHerOwn() = shot("scale-off")
}

/** A golden: always drawn into build/goldens, whatever Roborazzi's task; `verifyGoldens` compares its fingerprint. */
@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)

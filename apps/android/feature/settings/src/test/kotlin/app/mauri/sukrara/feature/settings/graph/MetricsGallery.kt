// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.graph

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
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import app.mauri.sukrara.designsystem.theme.SukraraTheme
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

/**
 * The metrics' pages whole (#315), a pump user's and a pen user's, for a person to look at beside the drawings: light
 * and dark, English and Spanish, and the largest text. Nothing is committed (build/outputs/roborazzi/metrics).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h2000dp-xxhdpi", shadows = [RoundIcons::class])
class MetricsGallery {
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
        font: Float = 1f,
        only: Set<String>? = null,
    ) {
        var page: @Composable () -> Unit by mutableStateOf({})
        var dark by mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, font),
                LocalInspectionMode provides true,
            ) {
                SukraraTheme(dark = dark, dynamic = false) { page() }
            }
        }
        for ((who, p) in listOf("pump" to MetricsScenes.PUMP, "pen" to MetricsScenes.PEN)) {
            for ((name, content) in MetricsScenes.pages(p)) {
                if (only != null && name !in only) continue
                for (d in listOf(false, true)) {
                    dark = d
                    page = content
                    compose.waitForIdle()
                    compose.onRoot().captureRoboImage("build/outputs/roborazzi/metrics/$who-$name-$tag-${if (d) "dark" else "light"}.png")
                }
            }
        }
    }

    @Test fun english() = all("en")

    @Test
    @Config(qualifiers = "es-rES-w411dp-h2000dp-xxhdpi")
    fun spanish() = all("es")

    @Test
    @Config(qualifiers = "es-rES-w360dp-h3600dp-xhdpi")
    fun largestText() = all("es-font2x", 2f, setOf("metrics", "metric-second", "metrics-shown", "order", "status", "last"))

    /** The dialogs, over their page. */
    @Test
    @Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
    fun dialogs() {
        var page: @Composable () -> Unit by mutableStateOf({})
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) { SukraraTheme(dark = false, dynamic = false) { page() } }
        }
        for ((name, at) in listOf(
            "metric-second" to "Period",
            "metrics-shown" to "Notification",
            "last" to "Carbs",
        )) {
            page = MetricsScenes.pages(MetricsScenes.PUMP).getValue(name)
            compose.onNodeWithText(at).performScrollTo().performClick()
            compose.waitForIdle()
            captureScreenRoboImage("build/outputs/roborazzi/metrics/pump-$name-dialog-en-light.png")
            compose.onNodeWithText("Cancel").performClick()
            compose.waitForIdle()
        }
    }
}

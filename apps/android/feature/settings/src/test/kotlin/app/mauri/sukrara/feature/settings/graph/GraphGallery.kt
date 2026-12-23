// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.graph

import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** Robolectric's adaptive icons are square; a phone's have its launcher's shape: round, as on a Pixel, in these pictures. */
@Implements(AdaptiveIconDrawable::class)
class RoundIcons {
    @Implementation
    @Suppress("ktlint:standard:function-naming")
    fun getIconMask(): Path = Path().apply { addCircle(50f, 50f, 50f, Path.Direction.CW) }
}

/**
 * The graph's pages whole (#315 step 4), a pump user's and a pen user's, for a person to look at beside the drawings: light
 * and dark, English and Spanish, and the largest text. Nothing is committed (build/outputs/roborazzi/graph).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h2000dp-xxhdpi", shadows = [RoundIcons::class])
class GraphGallery {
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
        for ((who, p) in listOf("pump" to GraphScenes.PUMP, "pen" to GraphScenes.PEN)) {
            for ((name, content) in GraphScenes.pages(p)) {
                if (only != null && name !in only) continue
                for (d in listOf(false, true)) {
                    dark = d
                    page = content
                    compose.waitForIdle()
                    compose.onRoot().captureRoboImage("build/outputs/roborazzi/graph/$who-$name-$tag-${if (d) "dark" else "light"}.png")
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
    fun largestText() = all("es-font2x", 2f, setOf("graph", "line", "left-reservoir", "active", "scale"))

    /** The dialogs, over their page. */
    @Test
    @Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
    fun dialogs() {
        var page: @Composable () -> Unit by mutableStateOf({})
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) { SukraraTheme(dark = false, dynamic = false) { page() } }
        }
        for ((name, at) in listOf(
            "line" to "Insulin suspended",
            "line-zero" to "Basal at 0",
            "graph" to "Line",
            "graph-iob" to "Widgets",
            "scale-off" to "Multiplier",
        )) {
            page = GraphScenes.pages(GraphScenes.PUMP).getValue(name)
            compose.onAllNodesWithText(at)[0].performScrollTo()
            // a number's field blinks its cursor: the clock by hand
            compose.mainClock.autoAdvance = false
            compose.onAllNodesWithText(at)[0].performClick()
            compose.mainClock.advanceTimeBy(1_000)
            captureScreenRoboImage("build/outputs/roborazzi/graph/pump-$name-dialog-en-light.png")
            compose.onNodeWithText("Cancel").performClick()
            compose.mainClock.advanceTimeBy(1_000)
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
        }
    }
}

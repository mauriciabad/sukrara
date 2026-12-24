// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import app.mauri.sukrara.core.model.TrendSame
import app.mauri.sukrara.core.model.TrendSetting
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.pump.RoundMask
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.RoundedFont
import com.github.takahirom.roborazzi.captureRoboImage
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
 * Readings › Trend arrow whole (#315), a pump user's and a pen user's, on and off, for a person to look at beside the
 * drawings. Nothing is committed (build/outputs/roborazzi/trend).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h1500dp-xhdpi", shadows = [RoundMask::class])
class TrendArrowGallery {
    @get:Rule val compose = createComposeRule()

    @Before fun ready() {
        ClockText.hour24Source = { true }
        RoundedFont.init(RuntimeEnvironment.getApplication())
    }

    @After fun clockBack() {
        ClockText.hour24Source = null
    }

    private val pages: Map<String, @Composable () -> Unit> =
        mapOf(
            "pump-trend" to { TrendArrowContent(PUMP, TrendArrowActions(), {}) },
            "pump-trend-off" to { TrendArrowContent(PUMP.copy(same = TrendSame.Off), TrendArrowActions(), {}) },
            "pen-trend" to { TrendArrowContent(PEN.copy(same = TrendSame.On), TrendArrowActions(), {}) },
            "pen-trend-off" to { TrendArrowContent(PEN, TrendArrowActions(), {}) },
            "none-trend" to { TrendArrowContent(PEN.copy(arrives = false), TrendArrowActions(), {}) },
            "none-trend-on" to {
                TrendArrowContent(PEN.copy(same = TrendSame.On, own = TrendSetting.Smooth, arrives = false), TrendArrowActions(), {})
            },
            "theirs-trend" to { TrendArrowContent(PUMP, TrendArrowActions(), {}, readOnly = true) },
            "pump-readings" to { ReadingsContent(GraphPrefs(trend = PUMP), { _, _ -> }, {}) },
        )

    private fun all(
        tag: String,
        dark: Boolean,
        font: Float = 1f,
    ) {
        var page: @Composable () -> Unit by mutableStateOf({})
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, font),
                LocalReducedMotion provides true,
            ) { SukraraTheme(dark = dark, dynamic = false) { page() } }
        }
        for ((name, content) in pages) {
            page = content
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/trend/$name-$tag.png")
        }
    }

    @Test fun english() = all("en-light", false)

    @Test
    @Config(qualifiers = "es-rES-w411dp-h1500dp-xhdpi")
    fun spanish() = all("es-dark", true)

    @Test
    @Config(qualifiers = "es-rES-w360dp-h2600dp-xhdpi")
    fun largestText() = all("es-font2x", false, 2f)

    companion object {
        internal val PUMP = TrendArrowUi(pump = true, pumpName = "MiniMed 780G")
        internal val PEN = TrendArrowUi(libre = true)
    }
}

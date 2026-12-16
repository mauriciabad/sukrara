// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.guide

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.graph.GraphConfig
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
 * Goldens of Settings › What the symbols mean (#303; made-up examples): the whole page without a pump and with one, light and
 * dark, reduced motion, tall enough for every section.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class GuidePageGoldenTest {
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
        heightDp: Int,
        page: @Composable () -> Unit,
    ) {
        val options =
            RoborazziComposeOptions {
                size(widthDp = 411, heightDp = heightDp)
                uiMode(if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
            }
        captureRoboImage("build/goldens/$name.png", GOLDEN, options) {
            SukraraTheme(dark = dark, dynamic = false) {
                CompositionLocalProvider(LocalReducedMotion provides true) { page() }
            }
        }
    }

    @Test
    fun noPumpLight() = shot("guide-page-light", dark = false, heightDp = SHORT) { GuideContent(false, GraphConfig(), {}) }

    @Test
    fun noPumpDark() = shot("guide-page-dark", dark = true, heightDp = SHORT) { GuideContent(false, GraphConfig(), {}) }

    @Test
    fun pumpLight() = shot("guide-page-pump-light", dark = false, heightDp = TALL) { GuideContent(true, GraphConfig(), {}) }

    @Test
    fun pumpDark() = shot("guide-page-pump-dark", dark = true, heightDp = TALL) { GuideContent(true, GraphConfig(), {}) }

    private companion object {
        const val SHORT = 2300
        const val TALL = 5200
    }
}

/** A golden: always drawn into build/goldens, whatever Roborazzi's task; `verifyGoldens` compares its fingerprint. */
@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)

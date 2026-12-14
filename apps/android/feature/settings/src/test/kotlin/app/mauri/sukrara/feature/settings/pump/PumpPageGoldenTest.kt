// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.pump

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.graph.PumpShapeKind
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
 * Goldens of Settings › Insulin pump (docs/54 S2; synthetic: the made-up 780G's numbers): the page before she says she
 * uses a pump (the switch alone), with a pump linked (the Shape tiles and the *How to read it* grid drawn by the
 * renderer, *Full at* with her shape under each choice, the badges, mode names, the chart, the status bar), the
 * cookie, and its two chart pages. Light and dark, reduced motion, tall enough for the whole page.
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
                CompositionLocalProvider(LocalReducedMotion provides true) { page() }
            }
        }
    }

    @Test
    fun offLight() = shot("pump-page-off-light", dark = false) { PumpContent(PumpScenes.OFF, PumpActions(), {}) }

    @Test
    fun linkedLight() = shot("pump-page-light", dark = false, heightDp = TALL) { PumpContent(PumpScenes.LINKED, PumpActions(), {}) }

    @Test
    fun linkedDark() = shot("pump-page-dark", dark = true, heightDp = TALL) { PumpContent(PumpScenes.LINKED, PumpActions(), {}) }

    /** The cookie chosen, a fixed *Full at*, a follower's mirrored rows read-only. */
    @Test
    fun cookieFixedReadOnly() =
        shot("pump-page-cookie-light", dark = false, heightDp = TALL) {
            val ui = PumpScenes.LINKED
            PumpContent(ui.copy(look = ui.look.copy(shape = PumpShapeKind.COOKIE, fullFixed = 1.5), readOnly = true), PumpActions(), {})
        }

    @Test
    fun lineLight() = shot("pump-line-light", dark = false) { PumpLineContent(PumpScenes.LINKED, PumpActions(), {}) }

    @Test
    fun bandsDark() = shot("pump-bands-dark", dark = true) { PumpBandsContent(PumpScenes.LINKED, PumpActions(), {}) }

    private companion object {
        const val TALL = 2700
    }
}

/** A golden: always drawn into build/goldens, whatever Roborazzi's task; `verifyGoldens` compares its fingerprint. */
@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.statusbar

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import app.mauri.sukrara.core.model.NotificationStyle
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

/** Goldens of Settings › Status bar (#315): the chip of a pump user, the text of a pen user, and the places. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class StatusBarGoldenTest {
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
        heightDp: Int,
        page: @Composable () -> Unit,
    ) {
        val options =
            RoborazziComposeOptions {
                size(widthDp = 411, heightDp = heightDp)
                uiMode(if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
            }
        captureRoboImage("build/goldens/$name.png", GOLDEN, options) {
            SukraraTheme(dark = dark, dynamic = false) { CompositionLocalProvider(LocalReducedMotion provides true) { page() } }
        }
    }

    @Test
    fun chipLight() = shot("status-bar-chip-light", dark = false, heightDp = 2500) { BarScenes.Page(NotificationStyle.Chip, pump = true) }

    @Test
    fun textDark() = shot("status-bar-text-dark", dark = true, heightDp = 2500) { BarScenes.Page(NotificationStyle.Text, pump = false) }

    @Test
    fun chipHideLight() =
        shot("status-bar-chip-hide-light", dark = false, heightDp = 1100) {
            // the apps' icons at once, not whenever they are loaded
            CompositionLocalProvider(LocalInspectionMode provides true) { BarScenes.Hide(BarScenes.HIDING) }
        }

    @Test
    fun placementLight() = shot("status-bar-placement-light", dark = false, heightDp = 1200) { BarScenes.Placement() }
}

/** A golden: always drawn into build/goldens, whatever Roborazzi's task; `verifyGoldens` compares its fingerprint. */
@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)

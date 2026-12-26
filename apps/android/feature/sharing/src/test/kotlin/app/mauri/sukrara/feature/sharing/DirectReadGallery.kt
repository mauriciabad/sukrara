// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing

import android.content.res.Configuration
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import com.github.takahirom.roborazzi.RoborazziComposeOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.fontScale
import com.github.takahirom.roborazzi.size
import com.github.takahirom.roborazzi.uiMode
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * *Read your sensor directly?* and the explainer on the source picker and the sensor's step (the owner, 2026-12-03):
 * [SharingScreenshotTest]'s scenes of it alone, light + dark × default + largest font, and Spanish. A review gallery
 * into build/outputs/roborazzi (written only with roborazzi.test.record), never compared.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class DirectReadGallery {
    @Test fun english() = gallery("", dark = listOf(false, true))

    @Test
    @Config(qualifiers = "es")
    fun spanish() = gallery("es-", dark = listOf(true))

    private fun gallery(
        prefix: String,
        dark: List<Boolean>,
    ) {
        val names = setOf("setup-3-direct-read", "setup-3-source-compare", "setup-4-sensor-direct")
        val scenes = SharingScreenshotTest().also { it.setUp() }.scenes().filter { it.first in names }
        for (d in dark) {
            for (largest in listOf(false, true)) {
                val options =
                    RoborazziComposeOptions {
                        size(widthDp = 411, heightDp = 891)
                        uiMode(if (d) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
                        fontScale(if (largest) 2f else 1f)
                    }
                for ((name, content) in scenes) {
                    val suffix = (if (d) "-dark" else "-light") + if (largest) "-largest" else ""
                    captureRoboImage("build/outputs/roborazzi/$prefix$name$suffix.png", roborazziComposeOptions = options) {
                        CompositionLocalProvider(LocalInspectionMode provides true) {
                            SukraraTheme(dark = d, dynamic = false) {
                                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) { content() }
                            }
                        }
                    }
                }
            }
        }
    }
}

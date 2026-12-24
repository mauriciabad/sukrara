// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.statusbar

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.data.settings.HookPosition
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.LiveUpdatesNow
import app.mauri.sukrara.core.model.NotificationIcon
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.SystemAccessState
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.pump.RoundMask
import app.mauri.sukrara.graph.BarInsulin
import app.mauri.sukrara.graph.BarText
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.GraphConfig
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
 * Settings › Status bar whole (#315), a pump user's and a pen user's, every choice, for a person to look at beside the
 * drawings. Nothing is committed (build/outputs/roborazzi/bar).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h2700dp-xhdpi", shadows = [RoundMask::class])
class StatusBarGallery {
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
            "pump-bar-chip" to { BarScenes.Page(NotificationStyle.Chip, pump = true) },
            "pump-bar-text" to { BarScenes.Page(NotificationStyle.Text, pump = true) },
            "pump-bar-text-first" to { BarScenes.Page(NotificationStyle.Text, pump = true, shows = BarText.INSULIN_FIRST) },
            "pump-bar-icon" to { BarScenes.Page(NotificationStyle.Icon, pump = true, coloured = true) },
            "pump-bar-icon-insulin" to { BarScenes.Page(NotificationStyle.Icon, pump = true, icon = NotificationIcon.Insulin) },
            "pump-bar-off" to { BarScenes.Page(NotificationStyle.Off, pump = true) },
            "pump-bar-own" to { BarScenes.Page(NotificationStyle.Text, pump = true, own = true) },
            "pen-bar-chip" to { BarScenes.Page(NotificationStyle.Chip, pump = false) },
            "pen-bar-noroot" to { BarScenes.Page(NotificationStyle.Text, pump = false, access = SystemAccessState()) },
            "pump-bar-placement" to { BarScenes.Placement() },
            "nomodule-bar-placement" to { BarScenes.Placement(module = false) },
            "bar-widths" to { Widths() },
            "bar-beside" to { BarScenes.Beside() },
            "pen-bar-chip-hiding" to { BarScenes.Page(NotificationStyle.Chip, pump = false, hide = BarScenes.HIDING) },
            "chip-hide-off" to { BarScenes.Hide(ChipHidePrefs()) },
            "chip-hide-access" to { BarScenes.Hide(ChipHidePrefs(on = true)) },
            "chip-hide-restricted" to { BarScenes.Hide(ChipHidePrefs(on = true, now = LiveUpdatesNow(restricted = true))) },
            "chip-hide-on" to { BarScenes.Hide(BarScenes.HIDING) },
            "chip-hide-own" to { BarScenes.Hide(BarScenes.HIDING, own = true) },
            "chip-hide-minimed" to { BarScenes.Hide(BarScenes.HIDING.copy(now = BarScenes.HIDING.now.copy(pump = PumpSystem.MiniMed))) },
            "chip-hide-refused" to { BarScenes.Hide(BarScenes.HIDING, liveUpdates = false) },
            "chip-hide-icon" to { BarScenes.Hide(BarScenes.HIDING, NotificationStyle.Icon) },
        )

    /** Not a page: the words with short, long and missing numbers, to see that there are no gaps. */
    @Composable
    private fun Widths() =
        Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(vertical = 8.dp)) {
            val config = GraphConfig()
            val look = ExampleCard.highLook(CardSurface.NOTIFICATION_ICON_PREVIEW, GlucoseUnit.MGDL)
            for (shows in listOf(BarText.WITH_INSULIN, BarText.INSULIN_FIRST)) {
                for (place in listOf(HookPosition.AFTER_CLOCK, HookPosition.DEFAULT)) {
                    for ((text, insulin) in listOf("98" to 0.4, "101" to 12.5, "101" to null)) {
                        val scene = BarScene(look.copy(text = text, rate = 2.6, band = 2), 101, BarInsulin(insulin), config)
                        StatusBarStrip(BarChoice(NotificationStyle.Text, shows, NotificationIcon.None, place), scene)
                    }
                }
            }
            for ((text, insulin) in listOf("98" to 0.4, "101" to 12.5, "101" to null)) {
                val scene = BarScene(look.copy(text = text), 101, BarInsulin(insulin), config)
                StatusBarStrip(BarChoice(NotificationStyle.Chip, BarText.WITH_INSULIN), scene)
            }
        }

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
                LocalInspectionMode provides true,
            ) { SukraraTheme(dark = dark, dynamic = false) { page() } }
        }
        for ((name, content) in pages) {
            page = content
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/bar/$name-$tag.png")
        }
    }

    @Test fun english() = all("en-light", false)

    @Test
    @Config(qualifiers = "es-rES-w411dp-h2700dp-xhdpi")
    fun spanish() = all("es-dark", true)

    @Test
    @Config(qualifiers = "es-rES-w360dp-h4500dp-xhdpi")
    fun largestText() = all("es-font2x", false, 2f)
}

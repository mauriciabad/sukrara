// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.pump

import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Looper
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
import androidx.compose.ui.unit.Density
import app.mauri.sukrara.core.data.settings.SettingsFrom
import app.mauri.sukrara.core.model.AlertReadiness
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SystemClock
import app.mauri.sukrara.core.model.pump.SetReminderConfig
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.BackupState
import app.mauri.sukrara.feature.settings.OverviewAbout
import app.mauri.sukrara.feature.settings.OverviewActions
import app.mauri.sukrara.feature.settings.OverviewSharing
import app.mauri.sukrara.feature.settings.SettingsOverviewContent
import app.mauri.sukrara.feature.settings.follower.SettingsFromState
import app.mauri.sukrara.feature.settings.source.SourceNow
import app.mauri.sukrara.feature.settings.source.SourceScenes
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowDrawable

/**
 * Settings › Insulin pump whole (#315), a pump user's and a pen user's, every state of its top and its mode names, for a
 * person to look at beside the drawings. Nothing is committed (build/outputs/roborazzi/pump).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h1500dp-xxhdpi", shadows = [RoundMask::class])
class PumpGallery {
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
        pages: Map<String, @Composable () -> Unit>,
        font: Float = 1f,
        darks: List<Boolean> = listOf(false, true),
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
        for ((name, content) in pages) {
            for (d in darks) {
                dark = d
                page = content
                compose.waitForIdle()
                compose.onRoot().captureRoboImage("build/outputs/roborazzi/pump/$name-$tag-${if (d) "dark" else "light"}.png")
            }
        }
    }

    private val pages: Map<String, @Composable () -> Unit> =
        mapOf(
            "pump-insulin-pump" to { InsulinPumpContent(PumpScenes.PUMP, InsulinPumpActions(), {}) },
            "pen-insulin-pump" to { InsulinPumpContent(PumpScenes.OFF, InsulinPumpActions(), {}) },
            "omnipod-insulin-pump" to { InsulinPumpContent(PumpScenes.OMNIPOD_PUMP, InsulinPumpActions(), {}) },
            "old-insulin-pump" to { InsulinPumpContent(PumpScenes.HEADS.getValue("old"), InsulinPumpActions(), {}) },
            "unread-insulin-pump" to { InsulinPumpContent(PumpScenes.HEADS.getValue("unread"), InsulinPumpActions(), {}) },
            "theirs-insulin-pump" to { InsulinPumpContent(PumpScenes.HEADS.getValue("theirs"), InsulinPumpActions(), {}) },
            "mode-names" to { ModeNamesContent(PumpScenes.PUMP, InsulinPumpActions(), {}) },
            "pen-mode-names" to { ModeNamesContent(PumpScenes.OFF, InsulinPumpActions(), {}) },
            "aaps-mode-names" to { ModeNamesContent(PumpScenes.AAPS_PUMP, InsulinPumpActions(), {}) },
            "loop-mode-names" to { ModeNamesContent(PumpScenes.LOOP_PUMP, InsulinPumpActions(), {}) },
        )

    private val heads: Map<String, @Composable () -> Unit> =
        mapOf(
            "heads-pump" to { HeadScenes.Pumps() },
            "heads-set" to { HeadScenes.Sets() },
            "heads-sensor" to { HeadScenes.Sensors() },
        )

    private val overviews: Map<String, @Composable () -> Unit> =
        mapOf(
            "pump-overview" to { Overview(PumpScenes.PUMP.copy(reminders = SetReminderConfig()), SourceScenes.M780G) },
            "pen-overview" to { Overview(PumpScenes.OFF, SourceScenes.LIBRE3) },
            "follower-overview" to { Overview(PumpScenes.HEADS.getValue("theirs"), SourceScenes.ANA) },
            "no-car-overview" to { Overview(PumpScenes.OFF, SourceScenes.LIBRE3, androidAuto = false) },
        )

    @Composable
    private fun Overview(
        ui: InsulinPumpUi,
        from: SourceNow,
        androidAuto: Boolean = true,
    ) {
        val wearer = from.spec?.kind != SourceKind.Sukrara
        SettingsOverviewContent(
            true,
            AlertUiState(),
            AlertReadiness.Ready,
            SystemClock,
            OverviewActions(
                pens = wearer,
                pumpOffered = true,
                infusionSet = true,
                infusionSetPump = ui.usesPump,
                androidAuto = androidAuto,
            ),
            sharing = OverviewSharing(name = "Alex", backup = BackupState.Saved, wearer = wearer),
            settingsFrom = if (wearer) null else SettingsFromState(SettingsFrom.Wearer, "Ana", ui.now),
            about = OverviewAbout("0.26.0"),
            source = from.spec,
            sourceName = from.name,
            sourceNow = from,
            pump = ui,
            ownSensor = from.libreView,
        ) {}
    }

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h2250dp-xhdpi")
    fun overviewEnglish() = all("en", overviews, darks = listOf(false))

    @Test
    @Config(qualifiers = "es-rES-w411dp-h2250dp-xhdpi")
    fun overviewSpanish() = all("es", overviews, darks = listOf(true))

    @Test fun english() = all("en", pages)

    @Test
    @Config(qualifiers = "es-rES-w411dp-h1500dp-xxhdpi")
    fun spanish() = all("es", pages)

    @Test
    @Config(qualifiers = "es-rES-w360dp-h3000dp-xhdpi")
    fun largestText() = all("es-font2x", pages, 2f, listOf(false))

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h2700dp-xhdpi")
    fun headsEnglish() = all("en", heads, darks = listOf(false))

    @Test
    @Config(qualifiers = "es-rES-w411dp-h2700dp-xhdpi")
    fun headsSpanish() = all("es", heads, darks = listOf(true))

    @Test
    @Config(qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
    fun nameDialog() {
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                SukraraTheme(dark = false, dynamic = false) { ModeNamesContent(PumpScenes.PUMP, InsulinPumpActions(), {}) }
            }
        }
        // the field's cursor blinks for ever
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Temp Target").performClick()
        repeat(40) {
            compose.mainClock.advanceTimeByFrame()
            shadowOf(Looper.getMainLooper()).idle()
        }
        captureScreenRoboImage("build/outputs/roborazzi/pump/mode-name-en-light.png")
    }
}

/**
 * The category icons of a review gallery are round, as on a phone (`CategoryIcon` takes the launcher's mask, in a box of 100;
 * Robolectric's is a square). Never in a golden.
 */
@Implements(AdaptiveIconDrawable::class)
class RoundMask : ShadowDrawable() {
    @Implementation
    protected fun getIconMask(): Path = Path().apply { addCircle(50f, 50f, 50f, Path.Direction.CW) }
}

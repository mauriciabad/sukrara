// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.source

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.source.WhosePumpDialog
import app.mauri.sukrara.designsystem.source.nameRes
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziComposeOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.fontScale
import com.github.takahirom.roborazzi.locale
import com.github.takahirom.roborazzi.size
import com.github.takahirom.roborazzi.uiMode
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Settings › Source and the pumps' pages, every state, for the UX review (made-up data): English and Spanish, light and
 * dark, and the longest ones at 360 dp with 2x text. Images go to build/outputs/roborazzi/source (no goldens).
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi", shadows = [RoundIcons::class])
class SourceGallery {
    @Before
    fun icon() = ownIcon()

    private fun shot(
        name: String,
        height: Int = 1180,
        looks: List<Pair<String, Boolean>> = listOf("en" to false, "en" to true, "es" to false, "es" to true),
        width: Int = 411,
        font: Float = 1f,
        page: @Composable () -> Unit,
    ) {
        for ((lang, dark) in looks) {
            val options =
                RoborazziComposeOptions {
                    size(widthDp = width, heightDp = height)
                    fontScale(font)
                    locale(lang)
                    uiMode(if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
                }
            captureRoboImage(
                "build/outputs/roborazzi/source/$name-$lang-${if (dark) "dark" else "light"}.png",
                roborazziComposeOptions = options,
            ) {
                SukraraTheme(dark = dark, dynamic = false) {
                    CompositionLocalProvider(LocalReducedMotion provides true, LocalInspectionMode provides true) { page() }
                }
            }
        }
    }

    @Composable
    private fun Source(n: SourceNow) =
        SettingsPage(stringResource(R.string.st_source_title), {}) {
            // the question has its own pictures: here the page under it
            SourcePageContent(SourcePageState(n.copy(whose = n.whose?.copy(asks = false))), SourceScenes.NOW, SourceActions())
        }

    @Composable
    private fun Connect(
        system: PumpSystem,
        n: SourceNow,
        used: Boolean = false,
    ) = SettingsPage(stringResource(system.nameRes), {}) {
        ConnectPumpContent(ConnectPumpState(system, n, used), SourceScenes.NOW, ConnectPumpActions())
    }

    private val sources =
        with(SourceScenes) {
            mapOf(
                "none" to NONE,
                "pen" to LIBRE3,
                "dexcom-app" to DEXCOM_APP,
                "dexcom-app-same" to DEXCOM_APP_SAME,
                "dexcom-app-first-low" to DEXCOM_APP_FIRST,
                "dexcom-app-blocked" to DEXCOM_APP_BLOCKED,
                "780g" to M780G,
                "780g-lost" to M780G_LOST,
                "780g-libre3" to M780G_LIBRE3,
                "omnipod" to OMNIPOD,
                "omnipod-broken" to OMNIPOD_BLOCKED,
                "omnipod-libre" to OMNIPOD_LIBRE,
                "aaps" to AAPS,
                "loop" to LOOP,
                "tandem" to TANDEM,
                "not-listed" to NOT_LISTED,
                "medtrum-asks" to MEDTRUM_ASKS,
                "medtrum-yours" to MEDTRUM_YOURS,
                "medtrum-else" to MEDTRUM_ELSE,
                "ana" to ANA,
                "ana-librelinkup" to ANA_LLU,
                "ana-your-omnipod" to ANA_YOUR_OMNIPOD,
                "ana-her-omnipod" to ANA_HER_OMNIPOD,
            )
        }

    @Test
    fun source() {
        for ((name, n) in sources) shot("source-$name") { Source(n) }
    }

    @Test
    fun connect() {
        val s = SourceScenes
        shot("connect-780g", 960) { Connect(PumpSystem.MiniMed, s.LIBRE3) }
        shot("connect-780g-first", 960) { Connect(PumpSystem.MiniMed, s.NONE) }
        shot("connect-omnipod", 1040) { Connect(PumpSystem.Omnipod5, s.LIBRE3) }
        shot("connect-omnipod-from-780g", 1040) { Connect(PumpSystem.Omnipod5, s.M780G) }
        shot("connect-tandem", 1040) { Connect(PumpSystem.Tandem, s.DEXCOM) }
        shot("connect-aaps", 1040) { Connect(PumpSystem.Aaps, s.LIBRE3) }
        shot("aaps", 1180) { Connect(PumpSystem.Aaps, s.AAPS, used = true) }
        shot("connect-omnipod-ana", 891) { Connect(PumpSystem.Omnipod5, s.ANA_LLU) }
    }

    /** The question, by the name of the person shown. */
    @Test
    fun whosePump() {
        val s = SourceScenes
        for ((name, n) in mapOf("yours" to s.MEDTRUM_ASKS, "ana" to s.ANA_MEDTRUM_ASKS, "ana-omnipod" to s.ANA_YOUR_OMNIPOD)) {
            shot("whose-$name", 891) {
                Source(n)
                WhosePumpDialog(n.whose!!, {}, {})
            }
        }
    }

    @Test
    fun large() {
        val looks = listOf("en" to false, "es" to true)
        for (name in listOf("omnipod", "medtrum-asks", "ana", "780g-lost")) {
            shot("large-source-$name", 2000, looks, width = 360, font = 2f) { Source(sources.getValue(name)) }
        }
        shot("large-connect-omnipod", 1900, looks, width = 360, font = 2f) { Connect(PumpSystem.Omnipod5, SourceScenes.LIBRE3) }
        shot("large-whose", 891, looks, width = 360, font = 2f) { WhosePumpDialog(SourceScenes.ANA_MEDTRUM_ASKS.whose!!, {}, {}) }
    }
}

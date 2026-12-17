// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.AlertReadiness
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.flow.FlowClinic
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.share.owner.OwnerShareState
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziComposeOptions
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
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
 * *Choose pump* and *Choose source*, as Settings › Source's pages and as setup's steps, for the UX review: English and
 * Spanish, light and dark, and 2x text at 360 dp. Images go to build/outputs/roborazzi/source (no goldens).
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi", shadows = [RoundIcons::class])
class SourceListsGallery {
    @Before
    fun icon() = ownIcon()

    private fun ui(
        step: SetupStep,
        spec: SourceSpec?,
        pump: PumpSystem? = null,
        visit: Boolean = true,
        sensor: String? = null,
    ) = SetupUi(
        step = step,
        index = 2,
        count = 8,
        facts =
            SetupFacts(
                spec = spec,
                ownSensorLive = spec != null,
                hasIdentity = false,
                pump = pump != null,
                pumpSystem = pump,
                pumpAnswered = visit,
            ),
        record = SetupRecord(),
        readiness = AlertReadiness(emptySet()),
        alerts = AlertThresholds(AlertSettings()),
        gate = RestoreGate.evaluate(false),
        share = OwnerShareState.NoIdentity,
        restore = RestoreUi.Idle,
        busy = false,
        single = visit,
        canBack = !visit,
        visit = visit,
        sensor = sensor,
        personName = "Ana".takeIf { spec?.person == Person.Theirs },
        clinic = FlowClinic(suggest = true),
    )

    private val yours = SourceSpec.YourSensor
    private val miniMed = SourceSpec(Person.Yours, SourceKind.MiniMed)
    private val pages =
        mapOf(
            "choose-pump-pen" to (1700 to ui(SetupStep.Pump, yours)),
            "choose-pump-omnipod" to (1700 to ui(SetupStep.Pump, yours, PumpSystem.Omnipod5)),
            // an update that lost the pump: the one read before comes first, ticked, taken by its button
            "choose-pump-suggested" to
                (
                    1900 to
                        ui(
                            SetupStep.Pump,
                            yours,
                        ).let { it.copy(facts = it.facts.copy(pumpAnswered = false, pumpSuggested = PumpSystem.Omnipod5)) }
                ),
            "choose-pump-ana" to (1900 to ui(SetupStep.Pump, SourceSpec.TheirSukrara)),
            "setup-pump" to (1700 to ui(SetupStep.Pump, null, visit = false)),
            "choose-source-pen" to (1800 to ui(SetupStep.Source, yours, sensor = "libre3")),
            "choose-source-omnipod" to (1700 to ui(SetupStep.Source, yours, PumpSystem.Omnipod5, sensor = "dexcom-g7")),
            "choose-source-780g" to (1800 to ui(SetupStep.Source, miniMed, PumpSystem.MiniMed)),
            "choose-source-leaving" to
                (1700 to ui(SetupStep.Source, miniMed, PumpSystem.MiniMed).copy(pending = PendingPump(null, PumpSystem.MiniMed))),
            "choose-source-ana" to (1100 to ui(SetupStep.Source, SourceSpec.TheirSukrara)),
            "setup-source" to (1800 to ui(SetupStep.Source, null, visit = false)),
        )

    private fun shot(
        name: String,
        height: Int,
        u: SetupUi,
        lang: String,
        dark: Boolean,
        width: Int = 411,
        font: Float = 1f,
    ) {
        val options =
            RoborazziComposeOptions {
                size(widthDp = width, heightDp = height)
                fontScale(font)
                locale(lang)
                uiMode(if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
            }
        captureRoboImage(
            "build/outputs/roborazzi/source/$name-$lang-${if (dark) "dark" else "light"}.png",
            // this module records no gallery by itself (only its goldens)
            roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record),
            roborazziComposeOptions = options,
        ) {
            SukraraTheme(dark = dark, dynamic = false) {
                CompositionLocalProvider(
                    LocalReducedMotion provides true,
                    LocalInspectionMode provides true,
                ) { SetupContent(u, SetupActions()) }
            }
        }
    }

    @Test
    fun pages() {
        for ((name, p) in pages) {
            for (lang in listOf(
                "en",
                "es",
            )) {
                for (dark in listOf(false, true)) shot(name, p.first, p.second, lang, dark)
            }
        }
    }

    @Test
    fun large() {
        for (name in listOf("choose-pump-omnipod", "choose-source-pen")) {
            for ((lang, dark) in listOf(
                "en" to false,
                "es" to true,
            )) {
                shot("large-$name", 3400, pages.getValue(name).second, lang, dark, 360, 2f)
            }
        }
    }
}

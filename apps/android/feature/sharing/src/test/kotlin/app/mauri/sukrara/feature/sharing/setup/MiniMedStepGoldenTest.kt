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
import app.mauri.sukrara.core.model.minimed.MiniMedChannelState
import app.mauri.sukrara.core.model.notifications.AccessRestriction
import app.mauri.sukrara.core.model.notifications.AppCheck
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.share.owner.OwnerShareState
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale
import java.util.TimeZone

/**
 * Goldens of *Read MiniMed Mobile* (docs/51 M2): access on, MiniMed Mobile checked, waiting for its next reading with
 * MiniMed's own message quoted, Developer options on (the warning with *Turn off*); and the alerts step's line for
 * MiniMed (D6). Light and dark, reduced motion (the path's drop stands still), the app icons loaded before the shot.
 * Synthetic: the fake's version 1.0.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class MiniMedStepGoldenTest {
    private val savedZone = TimeZone.getDefault()
    private val savedLocale = Locale.getDefault()

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Locale.setDefault(Locale.US)
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(savedZone)
        Locale.setDefault(savedLocale)
    }

    private val facts = SetupFacts(spec = SourceSpec(Person.Yours, SourceKind.MiniMed), ownSensorLive = false, hasIdentity = true)

    private fun ui(
        step: SetupStep,
        restricted: Boolean = false,
    ) = SetupUi(
        step = step,
        index = if (step == SetupStep.Alerts) 6 else 5,
        count = 6,
        facts = facts,
        record = SetupRecord(),
        readiness = AlertReadiness(emptySet()),
        alerts = AlertThresholds(AlertSettings()),
        gate = RestoreGate.evaluate(false),
        share = OwnerShareState.NoIdentity,
        restore = RestoreUi.Idle,
        busy = false,
        single = false,
        canBack = true,
        miniMed =
            MiniMedSetup(
                access = !restricted,
                restriction = if (restricted) AccessRestriction.Restricted else AccessRestriction.None,
                installed = true,
                version = "1.0",
                check = AppCheck.Passed,
                passed = 282,
                total = 282,
                devOptions = true,
                channel = MiniMedChannelState.NoReading,
                message = "Sensor out of touch",
                messageLang = "en",
            ),
    )

    private fun shot(
        name: String,
        dark: Boolean,
        step: SetupStep,
        restricted: Boolean = false,
    ) {
        val options =
            RoborazziComposeOptions {
                size(widthDp = 411, heightDp = 891)
                uiMode(if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
            }
        captureRoboImage("build/goldens/$name.png", GOLDEN, options) {
            // app icons load off the main thread (AppIcons), so a shot could catch MiniMed Mobile's icon before or after it
            // came (#300): inspection mode loads them at once, as the person sees the screen a moment later
            CompositionLocalProvider(LocalInspectionMode provides true) {
                SukraraTheme(dark = dark, dynamic = false) {
                    CompositionLocalProvider(LocalReducedMotion provides true) { SetupContent(ui(step, restricted), SetupActions()) }
                }
            }
        }
    }

    @Test
    fun stepLight() = shot("minimed-step-light", dark = false, SetupStep.Sensor)

    @Test
    fun stepDark() = shot("minimed-step-dark", dark = true, SetupStep.Sensor)

    /** A file install (#216): the steps past restricted settings in the access line's place. */
    @Test
    fun restrictedLight() = shot("minimed-step-restricted-light", dark = false, SetupStep.Sensor, restricted = true)

    @Test
    fun alertsLineLight() = shot("minimed-alerts-light", dark = false, SetupStep.Alerts)
}

/** A golden: always drawn into build/goldens, whatever Roborazzi's task; `verifyGoldens` compares its fingerprint. */
@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)

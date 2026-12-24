// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.AlertReadiness
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.UndatedNumber
import app.mauri.sukrara.core.model.dexcomapp.DexcomHealth
import app.mauri.sukrara.core.model.dexcomapp.DexcomRepeats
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
import com.github.takahirom.roborazzi.fontScale
import com.github.takahirom.roborazzi.locale
import com.github.takahirom.roborazzi.size
import com.github.takahirom.roborazzi.uiMode
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

private val T0 = Instant.parse("2026-12-23T12:00:00Z")
private val G7 = DexcomSetupApp("com.dexcom.g7", "Dexcom G7", "2.10.1", bluetooth = true)
private val G6 = DexcomSetupApp("com.dexcom.g6", "Dexcom G6", "1.15.0", bluetooth = false)
private val READY =
    DexcomAppSetup(access = true, apps = listOf(G6), app = G6, check = AppCheck.Passed, total = 412, health = DexcomHealth.Waiting)

private fun ui(d: DexcomAppSetup) =
    SetupUi(
        step = SetupStep.Sensor,
        index = 5,
        count = 6,
        facts = SetupFacts(spec = SourceSpec(Person.Yours, SourceKind.DexcomApp), ownSensorLive = false, hasIdentity = false),
        record = SetupRecord(),
        readiness = AlertReadiness(emptySet()),
        alerts = AlertThresholds(AlertSettings()),
        gate = RestoreGate.evaluate(false),
        share = OwnerShareState.NoIdentity,
        restore = RestoreUi.Idle,
        busy = false,
        single = false,
        canBack = true,
        dexcomApp = d,
    )

/** *Read the Dexcom app* as the person meets it (docs/56). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-h1800dp")
class DexcomAppStepTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val did = mutableListOf<String>()
    private var dexcom by mutableStateOf(READY)
    private val actions =
        SetupActions(
            reviewSource = { did += "review ${it.kind}" },
            dexcomAppChoose = { did += it },
            dexcomAppOpen = { did += "$it" },
            useDexcomApp = { did += "use" },
        )

    private fun show(d: DexcomAppSetup) {
        dexcom = d
        compose.setContent { SetupContent(ui(dexcom), actions) }
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    @Test
    fun `Continue waits for the access and the check, not for a reading`() {
        show(READY.copy(access = false, check = null))
        compose.onNodeWithText("Continue").performScrollTo().assertIsNotEnabled()
        dexcom = READY.copy(check = null)
        compose.waitForIdle()
        compose.onNodeWithText("Continue").assertIsNotEnabled()
        dexcom = READY
        compose.waitForIdle()
        compose.onNodeWithText("Continue").assertIsEnabled()
        tap("Continue")
        assertEquals(listOf("use"), did)
    }

    /** The person picks the notification for a sensor Sukrara can read itself: the better way is said first. */
    @Test
    fun `a G7 is offered by Bluetooth, a G6 isn't`() {
        show(READY.copy(apps = listOf(G7), app = G7))
        compose.onNodeWithText("Sukrara can read a Dexcom G7 sensor itself", substring = true).assertExists()
        tap("Read the sensor")
        assertEquals(listOf("review ${SourceKind.Sensor}"), did)
        dexcom = READY
        compose.waitForIdle()
        compose.onNodeWithText("Read the sensor").assertDoesNotExist()
        // a G6 beside its app: every reading with its time comes from Dexcom Share alone
        compose.onNodeWithText("Dexcom Share gives Sukrara every reading of a Dexcom G6", substring = true).assertExists()
        tap("Use Dexcom Share")
        assertEquals(listOf("review ${SourceKind.Sensor}", "review ${SourceKind.DexcomShare}"), did)
    }

    @Test
    fun `the one chosen is gone and another one was beside it - the person says whether it is theirs`() {
        show(READY.copy(app = null, check = null))
        compose.onNodeWithText("Choose Dexcom G6 if it has your sensor", substring = true).assertExists()
        compose.onNodeWithText("Continue").performScrollTo().assertIsNotEnabled()
        tap("Dexcom G6")
        assertEquals(listOf(G6.pkg), did)
    }

    @Test
    fun `LOW and a slanted arrow are never called steady`() {
        val same = READY.copy(health = DexcomHealth.Unchanged, newest = T0)
        show(same.copy(repeats = DexcomRepeats(steady = false, bound = UndatedNumber(T0, 39))))
        compose.onNodeWithText("Dexcom G6 shows < 40 mg/dL since", substring = true).assertExists()
        dexcom = same.copy(repeats = DexcomRepeats(steady = false))
        compose.waitForIdle()
        compose.onNodeWithText("so it can be old", substring = true).assertExists()
        compose.onNodeWithText("steady", substring = true).assertDoesNotExist()
        dexcom = same
        compose.waitForIdle()
        compose.onNodeWithText("steady, or the sensor is out of range", substring = true).assertExists()
    }

    @Test
    fun `several Dexcom apps ask which one has the sensor`() {
        show(READY.copy(apps = listOf(G7, G6), app = null, check = null))
        compose.onNodeWithText("Continue").performScrollTo().assertIsNotEnabled()
        tap("Dexcom G6")
        assertEquals(listOf(G6.pkg), did)
    }

    @Test
    fun `no Dexcom app here says so, with Dexcom Share for one on another phone`() {
        show(DexcomAppSetup())
        compose.onNodeWithText("No Dexcom app Sukrara can read on this phone", substring = true).assertExists()
        tap("Use Dexcom Share")
        assertEquals(listOf("review ${SourceKind.DexcomShare}"), did)
    }

    @Test
    fun `the number it shows is said with its unit, and a silent app has its two ways out`() {
        show(READY.copy(shows = UndatedNumber(T0, 142)))
        compose.onNodeWithText("Dexcom G6 shows 142 mg/dL, age unknown", substring = true).assertExists()
        dexcom = READY.copy(health = DexcomHealth.NotPosting)
        compose.waitForIdle()
        tap("Its notifications")
        assertEquals(listOf("${DexcomAppScreen.Notifications}"), did)
    }

    @Test
    fun `Dexcom's own Signal Loss alert is asked for`() {
        show(READY)
        compose.onNodeWithText("Turn on the Signal Loss alert in the Dexcom app", substring = true).assertExists()
        tap("Open the Dexcom app")
        assertEquals(listOf("${DexcomAppScreen.Dexcom}"), did)
    }
}

/** The step in each state, for the UX review (made-up data). Images go to build/outputs/roborazzi/dexcomapp (no goldens). */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi", shadows = [RoundIcons::class])
class DexcomAppStepGallery {
    @Before
    fun icon() = ownIcon()

    private val states =
        mapOf(
            "missing" to DexcomAppSetup(),
            "access" to READY.copy(access = false, check = null),
            "restricted" to READY.copy(access = false, check = null, restriction = AccessRestriction.Restricted),
            "several" to READY.copy(apps = listOf(G7, G6), app = null, check = null),
            "left" to READY.copy(app = null, check = null),
            "checking" to READY.copy(check = AppCheck.Checking, checking = 80 to 412),
            "failed" to READY.copy(check = AppCheck.Failed, health = DexcomHealth.AppChanged),
            "waiting" to READY,
            "unsure" to READY.copy(shows = UndatedNumber(T0, 142)),
            "silent" to READY.copy(health = DexcomHealth.NotPosting),
            "g7" to READY.copy(apps = listOf(G7), app = G7, setting = "Quick Glance"),
            "received" to READY.copy(health = DexcomHealth.Live, newest = T0),
        )

    private fun shot(
        name: String,
        d: DexcomAppSetup,
        lang: String,
        dark: Boolean,
        width: Int = 411,
        height: Int = 1300,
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
            "build/outputs/roborazzi/dexcomapp/step-$name-$lang-${if (dark) "dark" else "light"}.png",
            roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record),
            roborazziComposeOptions = options,
        ) {
            SukraraTheme(dark = dark, dynamic = false) {
                CompositionLocalProvider(LocalReducedMotion provides true, LocalInspectionMode provides true) {
                    SetupContent(ui(d), SetupActions())
                }
            }
        }
    }

    @Test
    fun states() {
        for ((name, d) in states) for (lang in listOf("en", "es")) for (dark in listOf(false, true)) shot(name, d, lang, dark)
    }

    @Test
    fun large() = shot("large", states.getValue("g7"), "es", dark = false, width = 360, height = 3000, font = 2f)
}

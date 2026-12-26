// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home.pump

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpBattery
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpInsulin
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.SetConfig
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.RoundedFont
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import java.util.TimeZone

/**
 * Goldens of the Pump page (docs/50 "The infusion set"; S3): an Extended set a day late, the way to its
 * page, and the parts. Light and dark, a synthetic pump. Drawn into build/goldens on every run; `verifyGoldens` compares them with goldens/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h1500dp-xxhdpi")
class PumpPageGoldenTest {
    @get:Rule val compose = createComposeRule()

    private val savedZone = TimeZone.getDefault()
    private val savedLocale = Locale.getDefault()

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Locale.setDefault(Locale.US)
        // the parts' badges in the app's rounded face, not the system sans another test's init may or may not leave
        RoundedFont.init(RuntimeEnvironment.getApplication())
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(savedZone)
        Locale.setDefault(savedLocale)
        ClockText.hour24Source = null
    }

    private val now = Instant.parse("2026-01-15T19:00:00Z")
    private val t = now.epochSecond
    private val source =
        PumpSourceInfo(
            "synthetic",
            "minimed_780g",
            PumpAlgorithm.Pump,
            PumpCaps(
                liveRate = false,
                separatesAutoBoluses = true,
                sendsIob = true,
                sendsMinus = false,
                sendsMax = false,
                liveBolus = true,
            ),
            PumpRank.Online,
            everyS = 300,
            delayS = 60,
        )

    /** An Extended set put in 8 days ago (a day late); a new reservoir 20 min ago, no set change with it. */
    private val pump =
        PumpState(
            source = source,
            status =
                PumpStatus(
                    t = t - 60,
                    model = "minimed_780g",
                    iob = PumpIob(1.2, IobCounts.Bolus, t - 60),
                    insulin = PumpInsulin(290.0, t = t - 60),
                    battery = PumpBattery(80.0, false, t - 60),
                ),
            parts =
                listOf(
                    PumpPart(PartKind.Insulin, start = t - 20 * 60, by = PartBy.Pump),
                    PumpPart(PartKind.Battery, start = t - 5 * 86_400L, by = PartBy.Pump),
                ),
        )
    private val entry =
        Treatment(
            "s1",
            TreatmentKind.SiteChange,
            0.0,
            now.minusSeconds(8 * 86_400L),
            modifiedAt = now.minusSeconds(8 * 86_400L),
            origin = TreatmentOrigin.Phone,
            site = SiteSet("minimed-extended", 7),
        )
    private val sets = SetConfig(listOf(MySet("minimed-mio-advance", 3), MySet("minimed-extended", 7)))

    private val state =
        PumpPageState(
            now = now,
            pump = pump,
            treatments = listOf(entry),
            params = PumpParams(zone = ZoneOffset.UTC, sets = sets),
        )

    private fun shot(
        name: String,
        dark: Boolean,
    ) {
        show(dark)
        compose.waitForIdle()
        captureScreenRoboImage("build/goldens/$name.png", roborazziOptions = GOLDEN)
    }

    private val opened = mutableListOf<String>()

    private fun show(dark: Boolean = false) =
        compose.setContent {
            SukraraTheme(dark = dark, dynamic = false) {
                PumpPage(state, {}, { opened += "set" }, { opened += "settings" }, zone = ZoneOffset.UTC)
            }
        }

    @Test fun pageLight() = shot("pump-page-light", dark = false)

    @Test fun pageDark() = shot("pump-page-dark", dark = true)

    /** The set with its days, as the card counts them, is the door to its page. */
    @Test fun theSetOpensItsPage() {
        show()
        compose.onNodeWithText("Extended · 1 day late").assertExists()
        compose.onNodeWithTag("pump-set").performClick()
        assertEquals(listOf("set"), opened)
    }
}

/** A golden: always drawn into build/goldens, whatever Roborazzi's task; `verifyGoldens` compares its fingerprint. */
@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)

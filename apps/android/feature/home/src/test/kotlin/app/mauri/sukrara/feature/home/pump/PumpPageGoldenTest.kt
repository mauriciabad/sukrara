// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home.pump

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.mauri.sukrara.core.model.SensorReminder
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.IobCounts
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
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetConfig
import app.mauri.sukrara.core.model.pump.SetReminderConfig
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
 * Goldens of the Pump page (docs/50 "The infusion set"; S3): an Extended set a day late with the reservoir prompt
 * waiting, the reminders (the due evening at 20:00 and every day until changed), Sets I use; and the reminders turned off. Light and
 * dark, a synthetic pump. Drawn into build/goldens on every run; `verifyGoldens` compares them with goldens/.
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
            site = SiteSet("extended", 7),
        )
    private val sets = SetConfig(chosen = listOf("set3", "extended"))

    private fun state(reminders: SetReminderConfig) =
        PumpPageState(
            now = now,
            pump = pump,
            treatments = listOf(entry),
            params = PumpParams(zone = ZoneOffset.UTC, sets = sets),
            choice = SetChoice(listOf("set3", "extended"), "extended", 3),
            reminders = reminders,
            pendingRefill = t - 20 * 60,
            editable = entry,
        )

    private fun shot(
        name: String,
        dark: Boolean,
        reminders: SetReminderConfig = SetReminderConfig(),
    ) {
        val s = state(reminders)
        compose.setContent {
            SukraraTheme(dark = dark, dynamic = false) {
                PumpPage(s, done = null, callbacks = PumpCallbacks(), zone = ZoneOffset.UTC)
            }
        }
        compose.waitForIdle()
        captureScreenRoboImage("build/goldens/$name.png", roborazziOptions = GOLDEN)
    }

    @Test fun pageLight() = shot("pump-page-light", dark = false)

    @Test fun pageDark() = shot("pump-page-dark", dark = true)

    @Test fun remindersOffLight() = shot("pump-page-reminders-off", dark = false, reminders = SetReminderConfig(on = false))

    @Test fun twoRemindersDark() =
        shot(
            "pump-page-two-reminders-dark",
            dark = true,
            reminders = SetReminderConfig(reminders = listOf(SensorReminder(1, 20 * 60), SensorReminder(0, 20 * 60))),
        )

    /** The page's sheets (#315): a change logged now, and a new reminder. */
    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun logSetLight() = sheet("set-log-light", dark = false) { compose.onNodeWithTag("pump-log-change").performClick() }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun newReminderDark() =
        sheet("set-reminder-dark", dark = true) {
            compose.onNodeWithContentDescription("Add reminder").performScrollTo().performClick()
            compose.onNodeWithContentDescription("1 day earlier").performClick()
        }

    private fun sheet(
        name: String,
        dark: Boolean,
        open: () -> Unit,
    ) {
        ClockText.hour24Source = { true }
        val s = state(SetReminderConfig()).copy(pendingRefill = null, now = Instant.parse("2026-01-09T19:00:00Z"))
        compose.setContent {
            SukraraTheme(dark = dark, dynamic = false) { PumpPage(s, done = null, callbacks = PumpCallbacks(), zone = ZoneOffset.UTC) }
        }
        open()
        compose.waitForIdle()
        captureScreenRoboImage("build/goldens/$name.png", roborazziOptions = GOLDEN)
    }

    /** The prompt's answers and the reminders' switch reach the callbacks (the way without the notification). */
    @Test fun theAnswersAndTheSwitch() {
        val answers = mutableListOf<Boolean>()
        var config: SetReminderConfig? = null
        val s = state(SetReminderConfig())
        compose.setContent {
            SukraraTheme(dynamic = false) {
                PumpPage(
                    s,
                    done = null,
                    callbacks = PumpCallbacks(onRefill = { answers += it }, onReminders = { config = it }),
                    zone = ZoneOffset.UTC,
                )
            }
        }
        compose.onNodeWithTag("pump-refill").assertIsDisplayed()
        compose.onNodeWithTag("pump-refill-no").performClick()
        compose.onNodeWithTag("pump-refill-yes").performClick()
        assertEquals(listOf(false, true), answers)
        compose.onNodeWithTag("pump-reminders-on").performClick()
        assertEquals(false, config?.on)
    }
}

/** A golden: always drawn into build/goldens, whatever Roborazzi's task; `verifyGoldens` compares its fingerprint. */
@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)

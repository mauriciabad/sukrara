// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sensorend

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import app.mauri.sukrara.core.model.SensorReminder
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.sensor.SensorStartSheet
import app.mauri.sukrara.feature.settings.sensor.WornSensor
import app.mauri.sukrara.graph.ClockText
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.ZoneOffset

/** Goldens of the sensor's two sheets (#315): a reminder some hours before the end, and the start the person set. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h891dp-xxhdpi")
class SensorSheetsGoldenTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-12-16T19:00:00Z")

    @Before fun clock() {
        ClockText.hour24Source = { true }
    }

    @After fun clockBack() {
        ClockText.hour24Source = null
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun shot(
        name: String,
        dark: Boolean,
        sheet: @Composable () -> Unit,
    ) {
        compose.setContent { SukraraTheme(dark = dark, dynamic = false) { sheet() } }
        compose.waitForIdle()
        captureScreenRoboImage("build/goldens/$name.png", roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record))
    }

    @Test fun reminderHoursLight() =
        shot("sensor-reminder-hours-light", dark = false) {
            val sensor = ReminderSensor(now.plusSeconds(15 * 86_400).epochSecond, now.epochSecond, countdownHours = 8)
            SensorReminderSheet(
                SensorReminder.hours(12),
                emptyList(),
                sensor,
                onClose = {},
                onDelete = {},
                onSave = {},
                zone = ZoneOffset.UTC,
            )
        }

    @Test fun startDark() =
        shot("sensor-start-dark", dark = true) {
            SensorStartSheet(
                WornSensor(),
                now.minusSeconds(2 * 86_400 + 35_280),
                15 * 1440,
                now,
                ZoneOffset.UTC,
                onClose = {},
                onDelete = {},
            ) {}
        }
}

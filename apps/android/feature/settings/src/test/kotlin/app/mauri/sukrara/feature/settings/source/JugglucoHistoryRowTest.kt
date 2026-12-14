// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.source

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import app.mauri.sukrara.core.data.history.FillStatus
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.sensor.SensorSettingsActions
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/**
 * #299: Settings › Source with Juggluco says how its history comes back (the Nightscout row's states, Juggluco's words);
 * a tap is the person's ask, or *Stop* while it runs. Review images: build/outputs/roborazzi/juggluco-history-*.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class JugglucoHistoryRowTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun theRowSaysEachStateAndATapAsksOrStops() {
        var pulling by mutableStateOf<Instant?>(Instant.parse("2025-03-03T12:00:00Z"))
        var fill by mutableStateOf(FillStatus.Running)
        val taps = ArrayList<String>()
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                SourcePageContent(
                    SourcePageState(SourceSpec(Person.Yours, SourceKind.PhoneApp), answered = true),
                    null,
                    Instant.parse("2026-12-14T12:00:00Z"),
                    SourceActions(),
                    SensorSettingsActions(),
                    jugglucoHistory = { JugglucoHistoryRow(pulling, fill, pull = { taps += "pull" }, stop = { taps += "stop" }) },
                )
            }
        }
        compose.onNodeWithText("Bringing back readings: back to", substring = true).performClick()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/juggluco-history-running.png")
        pulling = null
        for ((status, line) in listOf(
            FillStatus.Stopped to "Stopped: tap to continue",
            FillStatus.Retrying to "Juggluco didn't answer: it tries again later",
            FillStatus.Fills to "Juggluco's history comes back by itself",
            FillStatus.None to "Every reading Juggluco has, never twice",
        )) {
            fill = status
            compose.onNodeWithText(line).performClick()
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/juggluco-history-none.png")
        assertEquals(listOf("stop", "pull", "pull", "pull", "pull"), taps)
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/**
 * Home speaks of the moment it is drawn for ([HomeUiState.now]), never of the phone's own clock: drawn for days far from
 * today ([Samples.FAR_DAYS]), what it says about the sensor's end is one thing. The pen's pictures, drawn for October, once
 * said *Sensor ended* right above *Sensor ends in 6 days* (#362).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HomeMomentTest {
    @get:Rule val compose = createComposeRule()

    private var shown by mutableStateOf<HomeUiState?>(null)

    /** Home for [glucose] at [now], from scratch: nothing of the state before is still leaving. */
    private fun show(
        glucose: GlucoseState,
        now: Instant,
    ) {
        val first = shown == null
        val look = homeLook(glucose, now, GlucoseUnit.MGDL)
        shown =
            HomeUiState(
                glucose = glucose,
                now = now,
                look = look,
                reason = NoDataReason.of(glucose, look, now),
                banner = null,
                firstProblem = null,
                nextSetupStep = null,
                dataProblems = emptyList(),
                treatments = emptyList(),
                undo = null,
            )
        if (first) {
            compose.setContent {
                SukraraTheme(dark = false, dynamic = false) { shown?.let { key(it.now) { HomeContent(it, HomeCallbacks()) } } }
            }
        }
        compose.waitForIdle()
    }

    private fun says(text: String) = compose.onNodeWithText(text, substring = true).assertExists()

    private fun saysNot(text: String) = compose.onNodeWithText(text, substring = true).assertDoesNotExist()

    @Test fun `before its end the sensor ends in 6 days, on any day`() {
        for (now in Samples.FAR_DAYS) {
            show(Samples.wearerAt(now, SensorState.Active(now.plus(Duration.ofDays(6)))), now)
            says("Sensor ends in 6 days")
            saysNot("Sensor ended")
            saysNot("past its end")
        }
    }

    @Test fun `past its end while its readings come it says since when, on any day`() {
        for (now in Samples.FAR_DAYS) {
            show(Samples.wearerAt(now, SensorState.PastEnd(now.minus(Duration.ofMinutes(49)))), now)
            says("Sensor 49 min past its end")
            saysNot("Sensor ended")
            saysNot("Sensor ends in")
        }
    }

    /** The hub still says that it runs (a phone that slept): the card and every line under it have moved on together. */
    @Test fun `once its readings have stopped it has ended, on any day`() {
        for (now in Samples.FAR_DAYS) {
            show(Samples.wearerAt(now, SensorState.Active(now.minus(Duration.ofMinutes(49))), ageMin = 49), now)
            says("Sensor ended")
            saysNot("Sensor ends in")
            saysNot("past its end")
        }
    }

    /** The phase goes by whole seconds and so does the line: half a second before the end nothing is past it. */
    @Test fun `in its last second the sensor still ends in a minute`() {
        val end = Samples.NOW
        show(Samples.wearerAt(end, SensorState.Active(end)), end.minusMillis(500))
        says("Sensor ends in 1 min")
        saysNot("past its end")
        show(Samples.wearerAt(end, SensorState.Active(end)), end)
        says("Sensor 1 min past its end")
        saysNot("Sensor ends in")
    }
}

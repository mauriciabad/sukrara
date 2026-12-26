// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.ZoneId

/** A reminder's two parts beside its time (#315): the day, a tap at a time, and the hours as one wheel. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rGB-w360dp-h640dp")
class ReminderPartsTest {
    @get:Rule val compose = createComposeRule()

    private var days by mutableIntStateOf(0)
    private var hours by mutableIntStateOf(12)
    private var typing by mutableStateOf(false)
    private var valid = true

    private fun show() =
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                Column(Modifier.width(312.dp)) {
                    DayStepper(days, { days = it }, 0..2, words = { if (it == 0) "On the due day" else "$it days before" })
                    NumberPicker(
                        hours,
                        { hours = it },
                        1..72,
                        name = "Hours before",
                        after = "hours before the end",
                        typing = typing,
                        onTyping = { typing = it },
                        onValid = { valid = it },
                    )
                }
            }
        }

    @Test
    fun theDayStopsAtBothEnds() {
        show()
        compose.onNodeWithContentDescription("1 day later").assertIsNotEnabled()
        repeat(2) { compose.onNodeWithContentDescription("1 day earlier").performClick() }
        compose.onNodeWithText("2 days before").assertExists()
        compose.onNodeWithContentDescription("1 day earlier").assertIsNotEnabled()
        compose.onNodeWithContentDescription("1 day later").assertIsEnabled().performClick()
        assertEquals(1, days)
    }

    @Test
    fun theWheelSaysAndSetsTheNumber() {
        show()
        val wheel = compose.onNodeWithContentDescription("Hours before")
        assertEquals("12", wheel.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        val at = wheel.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        wheel.performSemanticsAction(SemanticsActions.SetProgress) { it(at.current + 12) }
        compose.waitForIdle()
        assertEquals(24, hours)
    }

    @Test
    fun typedOutOfTheRangeItSaysTheRangeAndKeepsTheLastGoodOne() {
        typing = true
        show()
        val field = compose.onNodeWithTag("number-typed")
        field.performTextReplacement("48")
        compose.waitForIdle()
        assertEquals(48, hours)
        field.performTextReplacement("90")
        compose.waitForIdle()
        compose.onNodeWithText("1 to 72").assertExists()
        assertFalse(valid)
        assertEquals(48, hours)
        // back on the wheel, a good one again
        typing = false
        compose.waitForIdle()
        assertTrue(valid)
        assertEquals(
            "48",
            compose.onNodeWithContentDescription("Hours before").fetchSemanticsNode().config[SemanticsProperties.StateDescription],
        )
    }

    @Test
    @Config(qualifiers = "es-rES")
    fun aDayAndItsTimeInASentenceAndAlone() {
        val res = ApplicationProvider.getApplicationContext<android.content.Context>().resources
        val zone = ZoneId.of("Europe/Madrid")
        val now = Instant.parse("2026-12-16T13:00:00Z")
        assertEquals("Próximo: hoy, 20:00", ResultText.next(res, Instant.parse("2026-12-16T19:00:00Z"), "20:00", now, zone).text)
        assertEquals("Termina: jue 31 dic, 19:00", ResultText.ends(res, Instant.parse("2026-12-31T18:00:00Z"), "19:00", now, zone).text)
        assertEquals("Lun 14 dic, 20:14", DayWords.time(res, Instant.parse("2026-12-14T19:14:00Z"), "20:14", now, zone, alone = true))
    }
}

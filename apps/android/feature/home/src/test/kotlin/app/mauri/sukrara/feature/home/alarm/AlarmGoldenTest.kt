// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home.alarm

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.AlarmUp
import app.mauri.sukrara.core.model.AlertQuietReason
import app.mauri.sukrara.core.model.AlertQuietSide
import app.mauri.sukrara.core.model.CardStatus
import app.mauri.sukrara.core.model.TrendSetting
import app.mauri.sukrara.core.testing.trended
import app.mauri.sukrara.designsystem.dialog.NumberDialog
import app.mauri.sukrara.designsystem.dialog.NumberInput
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.home.Samples
import app.mauri.sukrara.feature.home.Samples.NOW
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.settings.SettingsSpec
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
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
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.TimeZone

/**
 * Goldens of an alarm's page over the lock screen (#368): a very low at night, with a second alert, no data on a follower's
 * phone, *Sensor ended*, muted, over; dark and light, English and Spanish, the largest text and a turned phone. Made-up
 * readings. The buttons do what they say and stay in reach in each of them.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class AlarmGoldenTest {
    @get:Rule val compose = createComposeRule()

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

    /** Two hours of a slow fall to [last]. */
    private fun data(
        last: Int,
        ageMin: Long = 1,
        status: CardStatus = CardStatus.None,
    ): AlarmGlucose {
        val recent =
            (0..36)
                .map { i ->
                    Samples.readings(last).last().copy(
                        t = NOW.minus(Duration.ofMinutes(ageMin + (36 - i) * 5L)),
                        mgdl = last + (36 - i) * 3 / 2,
                    )
                }.trended(TrendSetting.DEFAULT)
        val state = Samples.wearer().copy(recent = recent, latest = recent.last())
        return AlarmGlucose(state.copy(alerts = state.alerts.copy(status = status)), emptyList(), GraphConfig(), NOW)
    }

    private val needsCarbs = data(48, status = CardStatus.Needed(lowSide = true))
    private val pressed = mutableListOf<String>()
    private val actions =
        AlarmActions(
            treatment = { pressed += "treatment" },
            mute = { pressed += "mute" },
            unmute = { pressed += "unmute" },
            close = { pressed += "close" },
            openApp = { pressed += "open" },
        )

    private fun shot(
        name: String,
        page: AlarmPage,
        data: AlarmGlucose?,
        dark: Boolean = true,
        fontScale: Float = 1f,
        locked: Boolean = false,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                SukraraTheme(dark = dark, dynamic = false) { AlarmScreen(page, data, actions, locked = locked) }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/goldens/alarm-$name.png", RoborazziOptions(taskType = RoborazziTaskType.Record))
    }

    private fun spanish() {
        Locale.setDefault(Locale.forLanguageTag("es"))
        RuntimeEnvironment.setQualifiers("+es")
    }

    private fun veryLow(title: String = "Very low") = AlarmUp("very_low", title, treatment = true, rangeSaid = true)

    /** Every button in reach without scrolling, and each does its one thing. */
    private fun press(vararg labels: String) {
        for (label in labels) compose.onNodeWithText(label).assertIsDisplayed().performClick()
    }

    @Test fun `very low at night, dark`() {
        shot("very-low-dark", AlarmPage.Up(veryLow()), needsCarbs)
        press("Treatment", "Mute", "Close", "Open Sukrara")
        assertEquals(listOf("treatment", "mute", "close", "open"), pressed)
        // TalkBack: the alert is the page's heading, the card is one sentence with the value
        compose.onNode(isHeading() and hasText("Very low"), useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("48 milligrams per decilitre", substring = true).assertIsDisplayed()
        // and what Close does, which its one word doesn't say
        assertEquals("stop the sound and leave the alert up", said("Close"))
        assertEquals(null, said("Open Sukrara"))
    }

    /** What TalkBack says that a double tap on [button] does. */
    private fun said(button: String): String? =
        compose
            .onNodeWithText(button)
            .fetchSemanticsNode()
            .config[SemanticsActions.OnClick]
            .label

    @Test fun `very low, light`() = shot("very-low-light", AlarmPage.Up(veryLow()), needsCarbs, dark = false)

    @Test fun `very low, Spanish, dark`() {
        spanish()
        shot("very-low-es-dark", AlarmPage.Up(veryLow("Muy baja"), listOf("Bajada rápida")), needsCarbs)
        press("Tratamiento", "Silenciar", "Cerrar", "Abrir Sukrara")
    }

    @Test fun `very low, Spanish, light`() {
        spanish()
        shot("very-low-es-light", AlarmPage.Up(veryLow("Muy baja"), listOf("Bajada rápida")), needsCarbs, dark = false)
    }

    @Test fun `the followed person's very low nobody answers, with a second alert`() {
        val alarm = AlarmUp("very_low", "Very low · no response", who = "Ana", rangeSaid = true)
        shot("follower-dark", AlarmPage.Up(alarm, listOf("Falling fast")), needsCarbs)
        compose.onNodeWithText("Treatment").assertDoesNotExist()
    }

    @Test fun `no data says since when`() =
        shot(
            "no-data-light",
            AlarmPage.Up(AlarmUp("no_data", "No data")),
            data(120, ageMin = 25),
            dark = false,
        )

    @Test fun `a sensor that ended has nothing to mute`() {
        shot(
            "sensor-ended-dark",
            AlarmPage.Up(AlarmUp(AlarmUp.SENSOR_ENDED, "Sensor ended", "No readings until a new sensor starts.", who = "Ana")),
            data(120, ageMin = 25),
        )
        compose.onNodeWithText("Mute").assertDoesNotExist()
        press("Close", "Open Sukrara")
    }

    @Test fun `muted, until when and the way back`() {
        val until = Instant.parse("2026-01-15T12:30:00Z")
        shot(
            "muted-dark",
            AlarmPage.Quiet(veryLow(), AlertQuietSide("low", true, AlertQuietReason.Muted, until, 0, false)),
            data(48, status = CardStatus.Paused(lowSide = true, until.epochSecond)),
        )
        assertEquals("nothing sounds", null, said("Close"))
        press("Unmute", "Close")
        assertEquals(listOf("unmute", "close"), pressed)
    }

    @Test fun `after the carbs it is quiet, not over`() {
        val until = NOW.plus(Duration.ofMinutes(15))
        val quiet = AlertQuietSide("low", true, AlertQuietReason.AfterCarbs, until, 0, false)
        shot("after-carbs-dark", AlarmPage.Quiet(veryLow(), quiet), data(48))
        press("Alert me anyway")
        assertEquals(listOf("unmute"), pressed)
    }

    /** *Glucose on the lock screen* off: what its notification says there, never a value nor whose. */
    @Test fun `locked with glucose kept off the lock screen, the alert and its buttons alone`() {
        shot("hidden-dark", AlarmPage.Up(veryLow().copy(who = "Ana")), needsCarbs.copy(onLockScreen = false), locked = true)
        compose.onNodeWithTag("alarm-card").assertDoesNotExist()
        compose.onNodeWithText("Ana").assertDoesNotExist()
        press("Treatment", "Mute", "Close", "Open Sukrara")
    }

    /** The lengths over the page, as `:app`'s MuteSheet asks for them: a row is no harder to hit than the page's buttons. */
    @Test fun `the lengths of Mute are as large as the page`() {
        compose.setContent {
            SukraraTheme(dark = true, dynamic = false) {
                AlarmScreen(AlarmPage.Up(veryLow()), needsCarbs, actions)
                NumberDialog(
                    "Mute lows",
                    NumberInput(SettingsSpec.ACTION_MUTE),
                    30.0,
                    { "For ${it.toInt()} min" },
                    onClose = { pressed += "closed" },
                    large = true,
                ) { pressed += "${it.toInt()}" }
            }
        }
        compose.waitForIdle()
        val dialog = compose.onNode(isDialog())
        dialog.captureRoboImage("build/goldens/alarm-lengths-dark.png", RoborazziOptions(taskType = RoborazziTaskType.Record))
        compose.onNodeWithText("For 30 min").assertHeightIsAtLeast(64.dp).performClick()
        assertEquals(listOf("30", "closed"), pressed)
        compose.onNodeWithText("Cancel").assertHeightIsAtLeast(56.dp).assertIsDisplayed()
    }

    @Test fun `over, the new value`() {
        shot("over-dark", AlarmPage.Over(veryLow()), data(88))
        compose.onNodeWithText("Mute").assertDoesNotExist()
    }

    @Test fun `before the alerts and the glucose are read, the ring's own words`() {
        shot("opening-dark", AlarmPage.Opening("Very low"), null)
        press("Close")
    }

    @Test fun `the largest text keeps the buttons in reach`() {
        spanish()
        shot("largest-es-dark", AlarmPage.Up(veryLow("Muy baja"), listOf("Bajada rápida")), needsCarbs, fontScale = 2f)
        press("Tratamiento", "Silenciar", "Cerrar", "Abrir Sukrara")
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun `a turned phone has the buttons beside the card`() {
        shot("land-dark", AlarmPage.Up(veryLow()), needsCarbs)
        press("Treatment", "Mute", "Close", "Open Sukrara")
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun `a small phone`() {
        shot("small-dark", AlarmPage.Up(veryLow()), needsCarbs)
        press("Treatment", "Mute", "Close", "Open Sukrara")
    }
}

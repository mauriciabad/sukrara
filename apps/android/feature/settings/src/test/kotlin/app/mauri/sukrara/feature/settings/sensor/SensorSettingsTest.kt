// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sensor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import app.mauri.sukrara.core.model.CatalogSensor
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SensorAction
import app.mauri.sukrara.core.model.SensorCatalog
import app.mauri.sukrara.core.model.SensorLook
import app.mauri.sukrara.core.model.SensorSale
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

/** Settings › Sensor: the source switch asks first, every problem state shows its way out, the account opens its screen. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SensorSettingsTest {
    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-10-27T14:00:00Z")
    private val sensor = SensorSummary("3MH00ABCDEF", now.minusSeconds(5 * 86_400), now.plusSeconds(10 * 86_400))
    private val working =
        SensorSettingsState(
            SourceChoice.Libre3Direct,
            SensorState.Active(sensor.endsAt),
            sensor,
            LibreViewSummary("me@example.invalid", 123456789),
            worn = WornSensor.read("libre3", "FreeStyle Libre 3 / 3 Plus"),
        )

    private class FakePort(initial: SensorSettingsState) : SensorSettingsPort {
        override val state = MutableStateFlow(initial)
        val sources = mutableListOf<SourceChoice>()

        override fun setSource(source: SourceChoice) {
            sources += source
            state.value = state.value.copy(source = source)
        }
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private fun show(
        state: SensorSettingsState,
        actions: SensorSettingsActions = SensorSettingsActions(),
    ) = compose.setContent { SukraraTheme(dark = false, dynamic = false) { SensorSettingsContent(state, now, ZoneOffset.UTC, actions) {} } }

    @Test
    fun `where the glucose comes from is said here and chosen in Settings › Source`() {
        var opened = 0
        show(working, SensorSettingsActions(openSource = { opened++ }))
        compose.onNodeWithText("The sensor, read by this phone").assertExists()
        compose.onNodeWithText("Glucose from").performScrollTo().performClick()
        assertEquals(1, opened)
        compose.onNodeWithText("Read glucose from Juggluco?").assertDoesNotExist()
    }

    @Test
    fun `shows the sensor, when it ends and the account`() {
        show(working)
        compose.onNodeWithText("3MH00ABCDEF").assertExists()
        compose.onNodeWithText("10 days left").assertExists()
        compose.onNodeWithText("FreeStyle Libre 3 / 3 Plus").assertExists()
        compose.onNodeWithText("Ends Fri, Nov 6", substring = true).assertExists()
        compose.onNodeWithText("me@example.invalid").performScrollTo().assertExists()
        compose.onNodeWithText("123456789", substring = true).performScrollTo().assertExists()
    }

    @Test
    fun `monitoring stopped with a pairing says so with Resume, never no sensor`() {
        var resumed = 0
        show(working.copy(state = SensorState.None, paired = true, stopped = true), SensorSettingsActions(resume = { resumed++ }))
        compose.onNodeWithText("Monitoring is stopped", substring = true).assertExists()
        compose.onNodeWithText("No sensor", substring = true).assertDoesNotExist()
        compose.onAllNodesWithTextFirst("Monitoring stopped").assertExists()
        compose.onNodeWithText("Resume").performClick()
        assertEquals(1, resumed)
    }

    @Test
    fun `Juggluco refusing the secret says so and the secret can be typed, saved or removed`() {
        val saved = mutableListOf<String>()
        val refused =
            working.copy(source = SourceChoice.Juggluco, link = SourceLink.JugglucoRefused, jugglucoSecret = true)
        show(refused, SensorSettingsActions(setJugglucoSecret = { saved += it }))
        compose.onNodeWithText("Juggluco refuses Sukrara", substring = true).assertExists()
        compose.onNodeWithText("Juggluco on this phone").assertExists()
        compose.onNodeWithText("Change API secret").performClick()
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("s3cret")
        compose.onNodeWithText("Save").performClick()
        assertEquals(listOf("s3cret"), saved)
        compose.onNodeWithText("Change API secret").performClick()
        compose.onNodeWithText("Remove").performClick()
        assertEquals(listOf("s3cret", ""), saved)
    }

    /** #374: whose readings these are, what comes next, and the way to change it. Review image: build/outputs/roborazzi. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `two sensors in Juggluco say which one counts, and the other can be used now`() {
        val used = mutableListOf<String>()
        val two =
            working.copy(
                source = SourceChoice.Juggluco,
                spec = SourceSpec(Person.Yours, SourceKind.PhoneApp),
                worn = WornSensor(),
                two = TwoSensorsNow("3MH00ABCDEF", "3MH00NEW002"),
            )
        show(two, SensorSettingsActions(useOther = { used += it }))
        compose.onNodeWithText("Juggluco reads two sensors. Sukrara uses 3MH00ABCDEF until it stops, then 3MH00NEW002.").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/sensor-two-in-juggluco.png")
        compose.onNodeWithText("Use the other now").performClick()
        assertEquals("asked first", emptyList<String>(), used)
        compose.onNodeWithText("Use 3MH00NEW002 now?").assertExists()
        compose.onNodeWithText("Use it now").performClick()
        assertEquals(listOf("3MH00NEW002"), used)
    }

    @Test
    fun `an ended sensor offers Pair new sensor`() {
        var paired = 0
        show(working.copy(state = SensorState.Ended), SensorSettingsActions(pairNewSensor = { paired++ }))
        compose.onNodeWithText("Sensor ended").assertExists()
        compose.onNodeWithText("Pair new sensor").performClick()
        assertEquals(1, paired)
    }

    @Test
    fun `an ended sensor shows no time left`() {
        show(working.copy(state = SensorState.Ended))
        compose.onNodeWithText(" left", substring = true).assertDoesNotExist()
    }

    /** #343: its readings still come: the time since its end, and that they can stop, never *Sensor ended*. */
    @Test
    fun `a sensor past its end says for how long, with Pair new sensor`() {
        fun past(s: Long) = now.minusSeconds(s).let { working.copy(state = SensorState.PastEnd(it), sensor = sensor.copy(endsAt = it)) }
        var state by mutableStateOf(past(540))
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) { SensorSettingsContent(state, now, ZoneOffset.UTC, SensorSettingsActions()) {} }
        }
        compose.onNodeWithText("9 min past its end").assertExists()
        compose.onNodeWithText("Since Tue, Oct 27", substring = true).assertExists()
        compose.onNodeWithText("Readings can stop at any moment", substring = true).assertExists()
        compose.onNodeWithText("Pair new sensor").assertExists()
        compose.onNodeWithText("Working: Sukrara reads the sensor").assertExists()
        compose.onNodeWithText("ended", substring = true, ignoreCase = true).assertDoesNotExist()
        state = past(10)
        compose.onNodeWithText("1 min past its end").assertExists()
        state = past(2 * 86_400 + 3600)
        compose.onNodeWithText("2 days past its end").assertExists()
    }

    /** A site that says no start: the new sensor's readings look like the old one's past its end until you set it. */
    @Test
    fun `a site's sensor past its end asks for a new one's start`() {
        val end = now.minusSeconds(2 * 3600)
        show(
            working.copy(
                state = SensorState.PastEnd(end),
                sensor = null,
                spec = SourceSpec(Person.Yours, SourceKind.Nightscout),
                life = LifeRows(end.minusSeconds(10 * 86_400), end, true, true, 14400, "source.nightscoutWear"),
                worn = WornSensor(canChoose = true),
            ),
        )
        compose.onNodeWithText("2 h past its end").assertExists()
        compose.onNodeWithText("Applied a new one?", substring = true).assertExists()
        compose.onNodeWithText("Set start").assertExists()
        compose.onNodeWithText("Running").assertDoesNotExist()
    }

    @Test
    fun `a silent Juggluco is never shown as working`() {
        show(working.copy(source = SourceChoice.Juggluco, link = SourceLink.JugglucoUnreachable))
        compose.onNodeWithText("Juggluco isn’t answering: no readings").assertExists()
        compose.onNodeWithText("Working", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Juggluco doesn’t answer", substring = true).assertExists()
    }

    @Test
    fun `a connecting sensor is not shown as working`() {
        show(working.copy(link = SourceLink.Connecting))
        compose.onNodeWithText("Connecting to the sensor: no readings yet").assertExists()
    }

    @Test
    fun `an untested family is named and tagged, its no-value reasons are said`() {
        show(
            working.copy(
                family = SensorFamily("Dexcom G7 / ONE+", untested = true),
                worn = WornSensor.read("dexcom-g7", "Dexcom G7 / ONE+"),
                link = SourceLink.NoValueCalibration,
            ),
        )
        compose.onNodeWithText("Dexcom G7 / ONE+").assertExists()
        compose.onNodeWithText("Untested").assertExists()
        compose.onNodeWithText("asks for a calibration", substring = true).assertExists()
        compose.onNodeWithText("Working", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a sensor error offers Pair new sensor`() {
        var paired = 0
        show(working.copy(link = SourceLink.NoValueSensorError), SensorSettingsActions(pairNewSensor = { paired++ }))
        compose.onAllNodes(hasText("the sensor reports an error", substring = true)).onFirst().assertExists()
        compose.onAllNodesWithTextFirst("Pair new sensor").performClick()
        assertEquals(1, paired)
    }

    /** #315: nobody named it: the plain drawing's name, how to say it, and what the source doesn't say. */
    @Test
    fun `a site's sensor is yours until you choose it`() {
        var choose = 0
        val site =
            working.copy(
                sensor = null,
                spec = SourceSpec(Person.Yours, SourceKind.Nightscout),
                life = LifeRows(now.minusSeconds(86_400), now.plusSeconds(9 * 86_400), false, true, 14400, "source.nightscoutWear"),
                worn = WornSensor(canChoose = true),
            )
        show(site, SensorSettingsActions(chooseSensor = { choose++ }))
        compose.onNodeWithText("9 days left").assertExists()
        compose.onNodeWithText("Your sensor").assertExists()
        // greyed, with why (#337): another device starts it and reads it
        compose.onNode(hasText("Pair new sensor") and hasText("Its own app starts a new one")).assertIsNotEnabled()
        compose.onNodeWithText("Nightscout doesn't say which sensor it is", substring = true).assertExists()
        compose.onNodeWithText("Choose sensor").performScrollTo().performClick()
        assertEquals(1, choose)
    }

    @Test
    fun `no sensor has no name, the last day is in hours`() {
        var state by mutableStateOf(working.copy(state = SensorState.None, sensor = null, worn = WornSensor()))
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) { SensorSettingsContent(state, now, ZoneOffset.UTC, SensorSettingsActions()) {} }
        }
        compose.onAllNodesWithTextFirst("No sensor paired yet").assertExists()
        compose.onNodeWithText("Your sensor").assertDoesNotExist()
        state = working.copy(sensor = sensor.copy(endsAt = now.plusSeconds(5 * 3600)))
        compose.onNodeWithText("5 h left").assertExists()
    }

    @Test
    fun `choosing a sensor, by its name or brand, also one no longer made`() {
        val chosen = mutableListOf<String?>()
        compose.setContent {
            SukraraTheme(
                dark = false,
                dynamic = false,
            ) { ChooseSensorContent("nightscout", "stelo", { chosen += it }, {}) }
        }
        compose.onNodeWithText("Dexcom G6").assertDoesNotExist()
        // the same search as *Add infusion set*: it opens over the page with the whole list, and a choice puts it back
        compose.onNodeWithTag("list-search").performClick()
        compose.waitForIdle()
        compose.onNode(hasText("Dexcom G7") and hasAnyAncestor(isDialog())).assertExists()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("dexcom g6")
        compose.onNode(hasStateDescription("No longer made")).assertExists()
        compose.onNode(hasText("Dexcom G6") and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithText("Another sensor").performScrollTo().performClick()
        assertEquals(listOf("dexcom-g6", null), chosen)
    }

    @Test
    fun `the search reads every word, accents aside, and never offers what isn't on sale yet`() {
        val all = SensorCatalog.choices("nightscout")
        assertEquals(listOf("libre-2-plus"), SensorSearch.find(all, " Líbre  2 plus ").map { it.id })
        assertEquals(listOf("smartguide"), SensorSearch.find(all, "roche").map { it.id })
        assertEquals(emptyList<CatalogSensor>(), SensorSearch.find(all, "G8"))
        assertTrue(SensorSearch.find(all, "").all { it.sale == SensorSale.Current })
    }

    /** The lengths *Lasts* names sensors under are the catalogue's. */
    @Test
    fun `the length's examples last that long`() {
        val res = RuntimeEnvironment.getApplication().resources
        for (days in listOf(10, 14, 15)) {
            val names = SensorCatalog.SENSORS.filter { it.days == days }.map { it.name }
            for (only in listOf(null, SensorLook.Libre3, SensorLook.DexcomG7)) {
                val hint = wearHint(res, days * 1440.0, only) ?: continue
                for (n in hint.split(", ", " or ")) {
                    assertTrue(
                        "$n: $days days",
                        names.any {
                            it.removePrefix("FreeStyle ").removePrefix("Dexcom ") ==
                                n.removePrefix("FreeStyle ").removePrefix("Dexcom ")
                        },
                    )
                }
            }
        }
    }

    @Test
    fun `an old sensor skipped while searching is said`() {
        show(working.copy(family = SensorFamily("Dexcom G7 / ONE+", untested = true, skippedOld = 1), link = SourceLink.Searching))
        compose.onNodeWithText("An older Dexcom G7 / ONE+ nearby has ended", substring = true).assertExists()
        compose.onNodeWithText("Looking for the sensor", substring = true).assertExists()
    }

    @Test
    fun `the account opens the one LibreView account screen, which signs out (issue 177)`() {
        var opened = 0
        show(working, SensorSettingsActions(signIn = { opened++ }))
        compose.onNodeWithText("Sign out").assertDoesNotExist()
        compose.onAllNodesWithTextFirst("me@example.invalid").assertExists()
        compose.onAllNodesWithTextFirst("Signed in as").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `a password LibreView no longer accepts asks to sign in again`() {
        var opened = 0
        show(
            working.copy(account = LibreViewSummary("me@example.invalid", 123456789, signInAgain = true)),
            SensorSettingsActions(signIn = {
                opened++
            }),
        )
        compose.onAllNodesWithTextFirst("Sign in to LibreView again").performClick()
        assertEquals(1, opened)
        // the receiver ID still starts sensors meanwhile
        compose.onNodeWithText("123456789", substring = true).performScrollTo().assertExists()
    }

    @Test
    fun `signed out shows Sign in`() {
        var signIn = 0
        show(
            working.copy(state = SensorState.ActionNeeded(SensorAction.SignInLibreView), account = null),
            SensorSettingsActions(signIn = {
                signIn++
            }),
        )
        compose.onAllNodesWithTextFirst("Sign in to LibreView").performClick()
        assertEquals(1, signIn)
    }

    @Test
    fun `the view model switches through the port and ignores the current source`() {
        val port = FakePort(working)
        val vm = SensorSettingsViewModel(port)
        compose.setContent { SensorSettingsScreen(vm, FakeClock(now), {}, {}, {}) }
        compose.waitForIdle()
        vm.setSource(SourceChoice.Libre3Direct)
        vm.setSource(SourceChoice.Juggluco)
        compose.waitForIdle()
        assertEquals(listOf(SourceChoice.Juggluco), port.sources)
        compose.onNodeWithText("Juggluco on this phone").assertExists()
    }

    @Test
    fun `forget asks first, Cancel keeps the sensor, open on scan toggles`() {
        var forgot = 0
        val scan = mutableListOf<Boolean>()
        show(
            working.copy(paired = true, openOnScan = OpenOnScan(on = false)),
            SensorSettingsActions(forget = { forgot++ }, setOpenOnScan = { scan += it }),
        )
        compose.onNodeWithText("Open Sukrara when you scan a sensor").performScrollTo().performClick()
        assertEquals(listOf(true), scan)
        compose.onNodeWithText("Forget this sensor").performScrollTo().performClick()
        compose.onNodeWithText("Forget this sensor?").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(0, forgot)
        compose.onNodeWithText("Forget this sensor").performClick()
        compose.onNodeWithText("Forget").performClick()
        assertEquals(1, forgot)
    }

    @Test
    fun `blocked sensor taps show the card at the top and a warning row, both open Android's screen`() {
        var allowed = 0
        val scan = mutableListOf<Boolean>()
        show(
            working.copy(paired = true, openOnScan = OpenOnScan(on = true, blocked = true)),
            SensorSettingsActions(setOpenOnScan = { scan += it }, allowTaps = { allowed++ }),
        )
        compose.onNodeWithText("Sensor taps are blocked").assertExists()
        compose.onNodeWithText("Allow").performScrollTo().performClick()
        assertEquals(1, allowed)
        // the warning row: the row opens Android's screen, its switch still turns it off
        compose.onNodeWithText("Blocked · tap to allow").performScrollTo().performClick()
        assertEquals(2, allowed)
        compose.onNode(isToggleable()).performScrollTo().performClick()
        assertEquals(listOf(false), scan)
    }

    @Test
    fun `allowed or off, the sensor taps card is gone`() {
        show(working.copy(paired = true, openOnScan = OpenOnScan(on = true, blocked = false)))
        compose.onNodeWithText("Sensor taps are blocked").assertDoesNotExist()
        compose.onNodeWithText("A sensor tap opens pairing when no sensor is being read").assertExists()
    }

    @Test
    fun `with Juggluco as the source the This phone rows are greyed, and say why once`() {
        var forgot = 0
        show(
            working.copy(source = SourceChoice.Juggluco, paired = true, openOnScan = OpenOnScan(on = true)),
            SensorSettingsActions(forget = { forgot++ }),
        )
        compose.onNode(hasText("Forget this sensor") and hasText("For a sensor this phone reads")).assertIsNotEnabled()
        compose.onNodeWithText("Open Sukrara when you scan a sensor").assertIsNotEnabled()
        compose.onNodeWithText("Forget this sensor").performScrollTo().performTouchInput { click() }
        compose.onNodeWithText("Forget this sensor?").assertDoesNotExist()
        assertEquals(0, forgot)
    }

    /** #337: what this sensor, or this phone, doesn't have stays on the page with what it needs. */
    @Test
    fun `a phone without NFC or a paired sensor keeps the rows greyed`() {
        show(working.copy(paired = false, openOnScan = null))
        compose.onNode(hasText("Forget this sensor") and hasText("Needs a paired sensor")).assertIsNotEnabled()
        compose.onNode(hasText("Open Sukrara when you scan a sensor") and hasText("Needs NFC", substring = true)).assertIsNotEnabled()
        compose.onNode(hasText("Move to the Libre app") and hasText("For a Libre 3 this phone reads")).assertIsNotEnabled()
    }

    private fun ComposeContentTestRule.onAllNodesWithTextFirst(text: String) = onAllNodes(hasText(text)).onFirst().performScrollTo()

    /** Signed out, the hub says no end: a start just set by hand read *Start not known*. */
    @Test
    fun `a start set by hand counts while its source isn't read`() {
        val at = Instant.parse("2026-12-23T16:00:00Z")

        fun life(end: Instant?) =
            LifeRows(
                end?.minusSeconds(15 * 86_400L),
                end,
                manual = true,
                canSetStart = true,
                21_600,
                "source.dexcomWear",
            )
        val unknown = SensorState.Active(endsAt = null)
        val end = at.plusSeconds(86_400)
        assertEquals(SensorState.Active(end), unknown.knowing(life(end), at))
        assertEquals(SensorState.Active(end), SensorState.None.knowing(life(end), at))
        assertEquals(SensorState.Ended, unknown.knowing(life(at.minusSeconds(60)), at))
        assertEquals(unknown, unknown.knowing(life(null), at))
        assertEquals(unknown, unknown.knowing(null, at))
        // what the hub knows stays
        assertEquals(SensorState.WarmingUp(end), SensorState.WarmingUp(end).knowing(life(end), at))
        assertEquals(SensorState.Ended, SensorState.Ended.knowing(life(end), at))
    }
}

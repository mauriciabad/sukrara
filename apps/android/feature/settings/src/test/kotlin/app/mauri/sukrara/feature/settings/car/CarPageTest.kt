// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.car

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.settings.CarSettings
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.AppBuild
import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.CarPort
import app.mauri.sukrara.core.model.CarState
import app.mauri.sukrara.core.model.CardStatus
import app.mauri.sukrara.core.model.CoverSize
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.minimed.AccessReader
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.AppOutput
import app.mauri.sukrara.feature.settings.Distribution
import app.mauri.sukrara.feature.settings.FakeAlertSettingsStore
import app.mauri.sukrara.feature.settings.FakeReadiness
import app.mauri.sukrara.feature.settings.NoSystemAccess
import app.mauri.sukrara.feature.settings.OwnPreview
import app.mauri.sukrara.feature.settings.PreviewChoice
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.RecordingControls
import app.mauri.sukrara.feature.settings.SettingsDeps
import app.mauri.sukrara.feature.settings.SettingsRoute
import app.mauri.sukrara.feature.settings.SettingsScreen
import app.mauri.sukrara.feature.settings.androidEditions
import app.mauri.sukrara.feature.settings.available
import app.mauri.sukrara.graph.A11y
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.CoverLook
import app.mauri.sukrara.graph.GlucoseCard
import app.mauri.sukrara.graph.GlucoseCover
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.RoundedFont
import app.mauri.sukrara.graph.cover
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import app.mauri.sukrara.core.designsystem.R as DsR

/** Settings › Android Auto (#366): what each choice stores, what waits for another one and says so, and the way to the access. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h3400dp")
class CarPageTest {
    @get:Rule val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val settings = InMemorySettingsRepository()

    private class FakeCar(
        first: CarState,
    ) : CarPort {
        override val state = MutableStateFlow(first)
        override val carMayTap = MutableStateFlow<Boolean?>(null)
        val opened = mutableListOf<String>()

        override fun refresh() = Unit

        override fun openAccess() {
            opened += "access"
        }

        override fun openAppInfo() {
            opened += "app info"
        }

        override fun showLetter(letter: Char?) = Unit
    }

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        RoundedFont.init(context)
    }

    @After fun tearDown() {
        Dispatchers.resetMain()
        RuntimeEnvironment.setFontScale(1f)
    }

    private fun text(
        id: Int,
        vararg args: Any,
    ) = context.getString(id, *args)

    private fun <T> stored(read: suspend () -> T): T = runBlocking { read() }

    /** The page with its ViewModel, as the app shows it. */
    private fun show(car: FakeCar = FakeCar(CarState(access = true))): FakeCar {
        val vm = CarViewModel(settings, car, flowOf(false))
        compose.setContent {
            SukraraTheme {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    val ui by vm.ui.collectAsState()
                    ui?.let {
                        CarContent(
                            it,
                            CarActions(
                                vm::setOn,
                                vm::setLook,
                                vm::setSize,
                                vm::setLabels,
                                vm::setMetrics,
                                vm::setOwnCard,
                                vm::openAccess,
                                setScreen = vm::setScreen,
                                setLarge = vm::setLarge,
                                setFullArea = vm::setFullArea,
                                setUseHeaderSpace = vm::setUseHeaderSpace,
                            ),
                            {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        return car
    }

    private fun page(
        ui: CarUi,
        actions: CarActions = CarActions(),
    ) = compose.setContent { SukraraTheme { CarScenes.Page(ui, actions = actions) } }

    private fun row(title: Int) = compose.onNodeWithText(text(title))

    /** A look's tile, or a size's row: its radio button. */
    private fun choice(name: Int) = compose.onNode(isSelectable() and hasText(text(name)))

    /** The question before *Whole cover*: its text, for this value and what a cut leaves of it, and its buttons. */
    private fun question(
        value: String = "163",
        left: String = "63",
    ) = compose.onNodeWithText(text(R.string.st_car_size_whole_ask, value, left))

    private fun answer(button: Int) {
        compose.onNode(hasText(text(button)) and hasAnyAncestor(isDialog())).performClick()
        compose.waitForIdle()
    }

    private fun storedSize() = stored { settings.flow(CarSettings.Size).first() }

    /** [title]'s row says [reason], and can't be used. */
    private fun greyed(
        title: Int,
        reason: Int,
    ) = compose.onNode(hasText(text(title)) and hasText(text(reason))).assertIsNotEnabled()

    @Test fun `launcher works by default with no access and turning it off keeps the layout`() {
        val car = show(FakeCar(CarState()))
        row(R.string.st_car_screen).assertIsOn()
        choice(R.string.st_car_full_area).assertIsSelected()
        choice(R.string.st_car_compact).performClick()
        choice(R.string.st_car_compact).assertIsSelected()
        row(R.string.st_car_large).performClick()
        row(R.string.st_car_screen).performClick()
        compose.waitForIdle()
        row(R.string.st_car_large).assertIsNotEnabled()
        choice(R.string.st_car_full_area).assertIsNotEnabled()
        choice(R.string.st_car_compact).assertIsSelected().assertIsNotEnabled()
        assertFalse(stored { settings.flow(CarSettings.FullArea).first() })
        assertFalse(stored { settings.flow(CarSettings.Screen).first() })
        assertTrue(stored { settings.flow(CarSettings.Large).first() })
        row(R.string.st_car_screen).performClick()
        compose.waitForIdle()
        row(R.string.st_car_large).assertIsOn()
        choice(R.string.st_car_compact).assertIsSelected().assertIsEnabled()
        choice(R.string.st_car_full_area).performClick()
        choice(R.string.st_car_full_area).assertIsSelected()
        assertTrue(stored { settings.flow(CarSettings.FullArea).first() })
        row(R.string.st_car_large).assertIsOn()
        assertTrue(car.opened.isEmpty())
        row(R.string.st_car_on).assertIsOff()
    }

    @Test fun `using the top row follows Full area and survives changing the layout`() {
        show()
        val header = R.string.st_car_header_space
        row(header).assertIsEnabled().assertIsOn().performClick()
        compose.waitForIdle()
        assertFalse(stored { settings.flow(CarSettings.UseHeaderSpace).first() })
        choice(R.string.st_car_compact).performClick()
        greyed(header, R.string.st_car_header_space_needs)
        choice(R.string.st_car_full_area).performClick()
        row(header).assertIsEnabled().assertIsOff().performClick()
        row(R.string.st_car_screen).performClick()
        row(header).assertIsNotEnabled()
        assertTrue(stored { settings.flow(CarSettings.UseHeaderSpace).first() })
    }

    @Test fun `Play and GitHub both allow the full graph and compact`() {
        var edition by mutableStateOf(Distribution.GooglePlay)
        var full by mutableStateOf(true)
        val actions = CarActions(setFullArea = { full = it })
        compose.setContent {
            SukraraTheme {
                CarScenes.Page(
                    CarScenes.ON.copy(choices = CarScenes.ON.choices.copy(fullArea = full)),
                    actions = actions,
                    supportsFullArea = androidEditions().available("fullArea", edition),
                )
            }
        }
        choice(R.string.st_car_full_area).assertIsEnabled().assertIsSelected()
        choice(R.string.st_car_compact).assertIsEnabled().performClick()
        choice(R.string.st_car_compact).assertIsSelected()
        edition = Distribution.GitHub
        choice(R.string.st_car_compact).assertIsSelected()
        choice(R.string.st_car_full_area).assertIsEnabled().performClick()
        edition = Distribution.GooglePlay
        choice(R.string.st_car_full_area).assertIsEnabled().assertIsSelected()
    }

    @Test fun `a compact only build leaves the full area preference alone`() {
        var supported by mutableStateOf(false)
        val actions = CarActions(setFullArea = { error("Switching editions must not write a preference") })
        compose.setContent {
            SukraraTheme {
                CarScenes.Page(CarScenes.ON, actions = actions, supportsFullArea = supported)
            }
        }
        choice(R.string.st_car_compact).assertIsSelected().assertIsEnabled()
        choice(R.string.st_car_compact).performClick()
        greyed(R.string.st_car_full_area, R.string.st_car_full_area_github)
        row(R.string.st_car_compact_visibility).assertExists()
        row(R.string.st_car_visibility).assertDoesNotExist()
        row(R.string.st_car_large).assertIsEnabled()
        row(R.string.st_car_on).assertIsOn()
        supported = true
        choice(R.string.st_car_full_area).assertIsEnabled().assertIsSelected()
        row(R.string.st_car_visibility).assertExists()
        row(R.string.st_car_compact_visibility).assertDoesNotExist()
    }

    @Test fun `launcher help stays available while sharing is off and cannot change the car choices`() {
        var opened = false
        page(CarScenes.OFF, CarActions(launcherHelp = { opened = true }))
        row(R.string.st_car_launcher_help).performScrollTo().assertIsEnabled().performClick()
        assertTrue(opened)
        row(R.string.st_car_on).assertIsOff()
    }

    @Test fun `no external setup link without a GitHub action`() {
        page(CarScenes.ON)
        row(R.string.st_car_launcher_help).assertDoesNotExist()
    }

    @Test fun `missing launcher explains the alternative and leaves the music cover available`() {
        compose.setContent { SukraraTheme { CarContent(CarScenes.ON, CarActions(), {}, launcher = false) } }
        row(R.string.st_car_screen).assertIsNotEnabled()
        row(R.string.st_car_large).assertIsNotEnabled()
        row(R.string.st_car_on).assertIsEnabled()
        compose.onAllNodesWithText(text(R.string.st_car_github))[0].assertExists()
    }

    @Test fun `music cover off until turned on, and all below it keeps its value`() {
        show()
        row(R.string.st_car_on).assertIsOff()
        for (title in listOf(R.string.st_car_access, R.string.st_car_labels, R.string.st_shown, R.string.st_car_own)) {
            row(title).assertIsNotEnabled()
        }
        for (look in CoverLook.entries) choice(coverLookName(look)).assertIsNotEnabled()
        choice(R.string.st_car_look_mini).assertIsSelected()
        choice(R.string.st_car_size_any).assertIsSelected()
        row(R.string.st_car_own).assertIsOff()
        // whoever has a tall screen reads it before turning it on
        row(R.string.st_car_tall).assertExists()
        row(R.string.st_car_on).performClick()
        compose.waitForIdle()
        assertEquals(true, stored { settings.flow(CarSettings.On).first() })
        choice(R.string.st_car_look_mini).assertIsEnabled()
    }

    @Test fun `each choice is stored`() {
        show()
        row(R.string.st_car_on).performScrollTo().performClick()
        choice(R.string.st_car_look_number).performScrollTo().performClick()
        assertEquals(CoverLook.NUMBER.key, stored { settings.flow(CarSettings.Look).first() })
        choice(R.string.st_car_size_whole).performScrollTo().performClick()
        answer(R.string.st_car_waits_use)
        assertEquals(CoverSize.WHOLE.key, storedSize())
        choice(R.string.st_car_look_mini).performScrollTo().performClick()
        row(R.string.st_car_labels)
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        row(R.string.st_car_labels).assertIsOn()
        assertEquals(true, stored { settings.flow(CarSettings.AxisLabels).first() })
        row(R.string.st_car_own).performScrollTo().assertIsDisplayed().performClick()
        row(R.string.st_car_own).assertIsOn()
        assertEquals(true, stored { settings.flow(CarSettings.OwnCard).first() })
        // two at most, also of the app's three
        row(R.string.st_shown).performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Same as the app (up to 2)").assertIsSelected()
        compose.onAllNodesWithText(text(R.string.st_shown_3)).assertCountEquals(0)
        row(R.string.st_shown_1).performClick()
        assertEquals("1", stored { settings.flow(CarSettings.Metrics).first() })
    }

    /** Android Auto's older design cuts the number's first digit off, and what is left looks like a value (docs/58). */
    @Test fun `Whole cover asks first, Cancel keeps Fits wide screens, and its row says what a cut does before and after`() {
        val cut = text(R.string.st_car_size_whole_cut, "163", "63")
        assertEquals("Where the sides are cut, 163\u00A0reads\u00A063", cut)
        show()
        row(R.string.st_car_on).performClick()
        choice(R.string.st_car_size_whole).assert(hasText(cut, substring = true)).performClick()
        question().assertExists()
        choice(R.string.st_car_size_any).assertIsSelected()
        answer(R.string.st_cancel)
        question().assertDoesNotExist()
        assertEquals(CoverSize.ANY.key, storedSize())
        choice(R.string.st_car_size_any).assertIsSelected()
        choice(R.string.st_car_size_whole).performClick()
        answer(R.string.st_car_waits_use)
        assertEquals(CoverSize.WHOLE.key, storedSize())
        choice(R.string.st_car_size_whole).assertIsSelected().assert(hasText(cut, substring = true))
        // chosen already, or back to the smaller one: nothing to ask. Again whole: asked again, it may be another car by then
        choice(R.string.st_car_size_whole).performClick()
        choice(R.string.st_car_size_any).performClick()
        compose.waitForIdle()
        question().assertDoesNotExist()
        assertEquals(CoverSize.ANY.key, storedSize())
        choice(R.string.st_car_size_whole).performClick()
        question().assertExists()
    }

    @Test fun `the question's value is in the person's unit`() {
        page(CarScenes.ON.copy(config = GraphConfig(unit = GlucoseUnit.MMOL)))
        choice(R.string.st_car_size_whole).assert(hasText("16.3\u00A0reads\u00A06.3", substring = true)).performClick()
        question("16.3", "6.3").assertExists()
    }

    @Test fun `a look that needs Whole cover never turns it on`() {
        show()
        row(R.string.st_car_on).performClick()
        for (look in listOf(R.string.st_car_look_half, R.string.st_car_look_corner)) choice(look).performClick()
        compose.waitForIdle()
        question().assertDoesNotExist()
        assertEquals(CoverSize.ANY.key, storedSize())
        assertEquals(CoverLook.MINI.key, stored { settings.flow(CarSettings.Look).first() })
    }

    /** Without the access nothing shows in the car, so the switch never says "on" to someone who said no. */
    @Test fun `without the access it asks first, and Not now leaves it off`() {
        val car = show(FakeCar(CarState()))
        row(R.string.st_car_on).performClick()
        compose.onNodeWithText(text(R.string.st_car_ask), substring = true).assertExists()
        row(R.string.st_car_ask_later).performClick()
        compose.waitForIdle()
        row(R.string.st_car_on).assertIsOff()
        assertEquals(false, stored { settings.flow(CarSettings.On).first() })
        assertEquals(emptyList<String>(), car.opened)
    }

    @Test fun `Continue turns it on and opens Android's page, and until the access is there it says that nothing shows`() {
        val car = show(FakeCar(CarState()))
        row(R.string.st_car_on).performClick()
        row(R.string.st_car_ask_continue).performClick()
        compose.waitForIdle()
        assertEquals(listOf("access"), car.opened)
        row(R.string.st_car_on).assertIsOn()
        compose.onNodeWithText(text(R.string.st_car_on_waits)).assertExists()
        // back without it: the row is the way there, and choosing ahead works
        row(R.string.st_car_access).assertIsEnabled().performClick()
        assertEquals(listOf("access", "access"), car.opened)
        choice(R.string.st_car_look_number).assertIsEnabled()
        car.state.value = CarState(access = true)
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.st_car_access_on), substring = true).assertExists()
        compose.onNodeWithText(text(R.string.st_car_on_what)).assertExists()
        // taken away on Android's page: it is on, and says so again
        car.state.value = CarState()
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.st_car_on_waits)).assertExists()
    }

    @Test fun `an install from a file is told that Android refuses it first`() {
        show(FakeCar(CarState(restriction = AccessRestriction.Restricted)))
        row(R.string.st_car_on).performClick()
        compose.onNodeWithText(text(R.string.st_car_ask_refused), substring = true).assertExists()
    }

    /** On a small phone at the largest text it is longer than the screen, and its end is the one instruction. */
    @Test
    @Config(qualifiers = "es-rES-w360dp-h640dp-xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the longest question scrolls to its end, with its buttons in view`() {
        RuntimeEnvironment.setFontScale(2f)
        CarScenes.nameAccess("MiniMed Mobile, Omnipod 5 y música en el coche")
        page(CarUi(car = CarState(restriction = AccessRestriction.Restricted)))
        row(R.string.st_car_on).performScrollTo().performClick()
        compose.waitForIdle()
        val said = compose.onNode(hasScrollAction() and hasAnyAncestor(isDialog()))
        said
            .assert(hasText(text(R.string.st_car_ask), substring = true))
            .assert(hasText("«MiniMed Mobile, Omnipod 5 y música en el coche»", substring = true))
            .assert(hasText(text(R.string.st_car_ask_refused), substring = true))
            .performTouchInput { repeat(6) { swipeUp() } }
        compose.waitForIdle()
        val scrolled = said.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        assertTrue("it doesn't fit, else this proves nothing", scrolled.maxValue() > 0f)
        assertEquals("its last line", scrolled.maxValue(), scrolled.value(), 1f)
        row(R.string.st_car_ask_later).assertIsDisplayed()
        row(R.string.st_car_ask_continue).assertIsDisplayed()
    }

    @Test fun `with the access given, turning it on asks nothing`() {
        show()
        row(R.string.st_car_on).performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText(text(R.string.st_car_ask), substring = true).assertCountEquals(0)
    }

    @Test fun `a look that waits for the whole cover stays chosen, says what the car shows, and is one tap away`() {
        show()
        row(R.string.st_car_on).performClick()
        // on any car's cover they have no place
        choice(R.string.st_car_look_half).assertIsNotEnabled()
        greyed(R.string.st_car_look_corner, R.string.st_car_needs_whole)
        choice(R.string.st_car_size_whole).performClick()
        answer(R.string.st_car_waits_use)
        choice(R.string.st_car_look_half).performClick()
        choice(R.string.st_car_size_any).performClick()
        compose.waitForIdle()
        val said = text(R.string.st_car_waits, text(R.string.st_car_look_half), text(R.string.st_car_look_mini))
        assertEquals("Lower half needs Whole cover. Until then your car shows Mini graph.", said)
        compose.onNodeWithText(said).assertExists()
        choice(R.string.st_car_look_half).assertIsSelected().assertIsNotEnabled()
        assertEquals(CoverLook.HALF.key, stored { settings.flow(CarSettings.Look).first() })
        // the way back asks as its row does
        row(R.string.st_car_waits_use).performClick()
        question().assertExists()
        assertEquals(CoverSize.ANY.key, storedSize())
        answer(R.string.st_car_waits_use)
        assertEquals(CoverSize.WHOLE.key, storedSize())
        choice(R.string.st_car_look_half).assertIsSelected().assertIsEnabled()
        compose.onAllNodesWithText(said).assertCountEquals(0)
    }

    @Test fun `on any car's cover the labels wait for the size`() {
        page(CarScenes.ON)
        greyed(R.string.st_car_labels, R.string.st_car_needs_whole)
        row(R.string.st_shown).assertIsEnabled()
        compose.onAllNodesWithText(text(DsR.string.ds_needs_switch)).assertCountEquals(0)
    }

    /** Under the older card's veil the graph has no labels either: there the size is the reason. */
    @Test fun `the graph has labels only on the whole cover`() {
        page(CarScenes.GRAPH.copy(choices = CarScenes.GRAPH.choices.copy(size = CoverSize.ANY)))
        greyed(R.string.st_car_labels, R.string.st_car_needs_whole)
    }

    @Test fun `on the whole cover the graph always has its labels`() {
        page(CarScenes.GRAPH)
        greyed(R.string.st_car_labels, R.string.st_car_labels_graph)
    }

    @Test fun `the corner has no labels and no metrics`() {
        page(CarScenes.CORNER)
        greyed(R.string.st_car_labels, R.string.st_car_labels_mini)
        greyed(R.string.st_shown, R.string.st_car_metrics_corner)
    }

    @Test fun `without Android Auto the page is there, and a tap leads to it`() {
        var got = 0
        page(CarScenes.NOT_HERE, CarActions(getAndroidAuto = { got++ }))
        row(R.string.st_car_on).assertIsNotEnabled().performClick()
        compose.waitForIdle()
        row(R.string.st_car_get).performClick()
        compose.waitForIdle()
        assertEquals(1, got)
        // See also works all the same
        row(R.string.st_metrics_title).assertIsEnabled()
    }

    @Test fun `Sukrara's card says its cost, and while it waits how it comes instead`() {
        var ui by mutableStateOf(CarScenes.CARD_WAITS)
        compose.setContent { SukraraTheme { CarScenes.Page(ui) } }

        // its switch: *In the car now* says the card's name too once it stands
        val card = isToggleable() and hasText(text(R.string.st_car_own))

        fun says(line: Int) = compose.onNode(card).assert(hasText(text(line), substring = true))
        compose.onNode(card).assertIsOn()
        says(R.string.st_car_own_waits)
        compose.onNodeWithText(text(R.string.st_car_now_play)).assertExists()
        // such music has played: the card stands, and the row says its cost again
        ui = ui.copy(car = ui.car.copy(ownCardWaits = false, ownCard = true))
        compose.waitForIdle()
        says(R.string.st_car_own_cost)
        // off, it waits for nothing
        ui = CarScenes.CARD_WAITS.copy(choices = CarScenes.ON.choices)
        compose.waitForIdle()
        says(R.string.st_car_own_cost)
    }

    @Test fun `it says what the car has now, and what is missing`() {
        var ui by mutableStateOf(CarScenes.IN_CAR)
        compose.setContent { SukraraTheme { CarScenes.Page(ui) } }

        fun says(
            now: String,
            next: CarUi,
        ) {
            ui = next
            compose.waitForIdle()
            compose.onNodeWithText(now).assertExists()
        }
        says("On Spotify's cover", CarScenes.IN_CAR)
        says("Connected. Play music to see your glucose", CarScenes.PARKED)
        // it plays, and the card comes by itself
        says("Connected", CarScenes.PARKED.copy(car = CarScenes.PARKED.car.copy(soon = true)))
        // the row or the switch above is what's missing, and says so
        says("Connected", CarScenes.PARKED.copy(car = CarScenes.PARKED.car.copy(access = false)))
        says("Connected", CarScenes.PARKED.copy(choices = CarScenes.OFF.choices))
        says("Android Auto isn't connected", CarScenes.ON)
    }

    @Test fun `the preview says its glucose, the example's or the person's own`() {
        page(CarScenes.ON)
        compose.onAllNodes(hasContentDescription("Example: ", substring = true)).assertCountEquals(3)
        compose.onAllNodesWithText(text(R.string.st_preview_yours))[0].performClick()
        compose.waitForIdle()
        compose.onAllNodes(hasContentDescription("163", substring = true)).assertCountEquals(3)
    }

    @Test fun `both layouts speak the reading without the phone's alert actions or chart summary`() {
        val own = CarScenes.MINE.copy(status = CardStatus.Needed(lowSide = true))
        val config = CarScenes.ON.config
        val reading = A11y.value(own, config.bands.sane(), CardSurface.SETTINGS_EXAMPLE, config.unit, badge = false)
        var large by mutableStateOf(false)
        compose.setContent {
            SukraraTheme {
                CarContent(
                    CarScenes.ON.copy(choices = CarChoices(large = large)),
                    CarActions(),
                    {},
                    preview = OwnPreview(choice = PreviewChoice().apply { yours = true }),
                    ownCard = { own },
                )
            }
        }
        for (size in listOf(false, true)) {
            large = size
            for (area in listOf(R.string.st_car_full_area, R.string.st_car_compact)) {
                choice(area).assert(hasContentDescription(reading))
            }
        }
    }

    @Test fun `both car app previews drop an old reading when showing your own data`() {
        val own = CarScenes.MINE
        val stale = own.copy(nowS = own.nowS + 600)
        compose.setContent {
            SukraraTheme {
                CarContent(
                    CarScenes.ON,
                    CarActions(),
                    {},
                    preview = OwnPreview(choice = PreviewChoice().apply { yours = true }),
                    ownCard = { stale },
                )
            }
        }
        for (area in listOf(R.string.st_car_full_area, R.string.st_car_compact)) {
            choice(area)
                .assert(hasContentDescription("No new reading since", substring = true))
                .assert(!hasContentDescription("163", substring = true))
        }
    }

    /** The arrows drawn on [surface]'s covers while [draw] runs, as the layout report names them. */
    private fun arrows(
        surface: CardSurface,
        draw: () -> Unit,
    ): Set<String> {
        val seen = mutableSetOf<String>()
        GlucoseCard.observer = { l -> if (l.surface == surface) l.all("value.trend").forEach { seen += it.info } }
        try {
            draw()
        } finally {
            GlucoseCard.observer = null
        }
        return seen
    }

    /** #289: with *Same as your pump* untouched the arrow is the pump's own. The car draws from `AppGraph.graphConfig`: the same call. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `with a MiniMed pump the page draws the arrow that the car draws`() {
        val deps =
            object : SettingsDeps {
                override val settings = this@CarPageTest.settings
                override val alertSettings = FakeAlertSettingsStore()
                override val alertControls = RecordingControls()
                override val alertState = flowOf(AlertUiState())
                override val readiness = FakeReadiness()
                override val appVersion = "0.27.0"
                override val distribution = Distribution.GitHub
                override val appBuild = AppBuild.Release
                override val updates = null
                override val clock = FakeClock()
                override val sensor = flowOf(SensorState.None)
                override val appsShared = flowOf(emptySet<AppOutput>())
                override val systemAccess = NoSystemAccess
                override val car = FakeCar(CarState(access = true))
                override val pumpArrows = flowOf(true)
            }
        val config = stored { GraphSettings.config(settings, deps.pumpArrows).first() }
        val cover = CarChoices().cover(config)
        val car = arrows(CardSurface.MUSIC_COVER) { GlucoseCover.image(null, CarScenes.MINE, config, cover.options, cover.shape) }
        val page =
            arrows(CardSurface.SETTINGS_EXAMPLE) {
                compose.setContent {
                    SukraraTheme(dark = false, dynamic = false) {
                        SettingsScreen(
                            deps,
                            SettingsRoute.AndroidAuto,
                            navigate = {},
                            onBack = {},
                            openSensor = {},
                            openSharing = {},
                            ownCard = { CarScenes.MINE },
                            previewChoice = PreviewChoice().apply { yours = true },
                        )
                    }
                }
                compose.waitForIdle()
                compose.onRoot().captureToImage()
            }
        assertEquals("the pump's, not the turning arrow", setOf("stacked 1 down"), car)
        assertEquals("the preview, the sizes and every look", car, page)
    }

    /** TalkBack hears each look by its name and what its picture shows. */
    @Test fun `each look is said in words`() {
        page(CarScenes.ON)
        choice(R.string.st_car_look_mini)
            .assert(hasContentDescription(text(R.string.st_car_look_mini_spoken)))
            .assert(hasText(text(R.string.st_recommended)))
        choice(R.string.st_car_look_corner).assert(hasContentDescription(text(R.string.st_car_look_corner_spoken)))
        val said = compose.onNode(hasContentDescription(text(R.string.st_car_look_mini_spoken)), useUnmergedTree = true)
        val size = said.fetchSemanticsNode().size
        assertTrue("Android gives a screen reader nothing without a size", size.width > 0 && size.height > 0)
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp")
    fun `with the phone turned each look is whole on the screen`() {
        page(CarScenes.ON)
        for (look in CoverLook.entries) {
            val high =
                with(compose.density) {
                    choice(coverLookName(look))
                        .fetchSemanticsNode()
                        .size.height
                        .toDp()
                }
            assertTrue("$look: $high", high < 320.dp)
        }
    }

    /** With MiniMed Mobile as the source, turning it off there takes the glucose itself. */
    @Test fun `the access says what else needs it`() {
        var ui by mutableStateOf(CarScenes.ON)
        compose.setContent { SukraraTheme { CarScenes.Page(ui) } }
        val access = compose.onNode(hasText(text(R.string.st_car_access)) and hasClickAction())
        val lines = listOf(R.string.st_car_access_minimed, R.string.st_car_access_omnipod5).map { text(it) }

        fun says(vararg said: String) {
            compose.waitForIdle()
            for (l in lines) access.assert(if (l in said) hasText(l, substring = true) else !hasText(l, substring = true))
        }
        says()
        ui = ui.copy(reader = AccessReader.MiniMed)
        says(lines[0])
        ui = ui.copy(car = ui.car.copy(access = false))
        says(lines[0])
        ui = ui.copy(reader = AccessReader.Omnipod5)
        says(lines[1])
    }

    @Test
    @Config(qualifiers = "es-rES-w411dp-h3400dp")
    fun `in Spanish`() {
        page(CarScenes.WAITS)
        compose.onNodeWithText("Mitad inferior necesita Portada entera. Mientras tanto, tu coche muestra Minigráfica.").assertExists()
        compose.onNodeWithText("Glucosa en la portada de la música").assertIsOn()
        compose.onNodeWithText("Usar Portada entera").assertIsEnabled()
    }
}

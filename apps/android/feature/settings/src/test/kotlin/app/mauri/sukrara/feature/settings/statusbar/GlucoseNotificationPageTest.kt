// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.statusbar

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.settings.HookPosition
import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.model.ModuleState
import app.mauri.sukrara.core.model.NotificationIcon
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.RootAccess
import app.mauri.sukrara.core.model.SystemAccessPort
import app.mauri.sukrara.core.model.SystemAccessState
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.designsystem.root.AccessStep
import app.mauri.sukrara.designsystem.root.accessStep
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.graph.PumpHere
import app.mauri.sukrara.graph.BarText
import app.mauri.sukrara.graph.GraphConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * docs/36 §11, §14: Settings › Status bar is one choice (chip, notification icon, status bar text with
 * root, nothing) and under it only the chosen one's rows, with the one step Android's settings still need. #178 still holds: the page never waits for root it never asked for; choosing
 * the status bar text is the request; each answer has its card and way out; the page asks again on its own only while
 * that choice is on and root isn't granted (back from the root manager).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h2400dp")
class GlucoseNotificationPageTest {
    @get:Rule val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun text(id: Int) = context.getString(id)

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    /** A port whose `su` answers [answer]; counts the requests. */
    internal class FakeAccess(
        var answer: RootAccess,
        seen: Boolean = false,
    ) : SystemAccessPort {
        override val state = MutableStateFlow(SystemAccessState(rootSeen = seen, module = ModuleState.Restart))
        var asked = 0
        var refreshed = 0

        override suspend fun checkRoot() {
            asked++
            state.update { it.copy(root = answer) }
        }

        override fun refresh() {
            refreshed++
        }

        override suspend fun restartSystemUi(): String? = null

        override suspend fun requestScope(): String? = null
    }

    /** The page as the app shows it, wired to [vm]. */
    private fun show(
        vm: StatusBarViewModel,
        liveUpdates: Boolean = true,
        shown: Boolean = true,
    ) = compose.setContent { Page(vm, AndroidNotification(liveUpdates, shown)) }

    @Composable
    private fun Page(
        vm: StatusBarViewModel,
        android: AndroidNotification,
    ) = SukraraTheme(dark = false, dynamic = false) {
        val prefs by vm.prefs.collectAsState()
        val access by vm.access.collectAsState()
        val busy by vm.busy.collectAsState()
        val problem by vm.problem.collectAsState()
        prefs?.let {
            StatusBarContent(
                it,
                android,
                access,
                busy,
                problem,
                NotificationPageActions(
                    setStyle = vm::setStyle,
                    setIcon = vm::setIcon,
                    setColorize = vm::setColorize,
                    setLockScreen = vm::setLockScreen,
                    setAlertsInside = vm::setAlertsInside,
                    checkRoot = vm::checkRoot,
                ),
                onBack = {},
            )
        }
    }

    @Test fun `the step follows root first, then the module, only while the root choice is on`() {
        val granted = SystemAccessState(root = RootAccess.Granted)
        assertNull(accessStep(SystemAccessState(root = RootAccess.Missing), valueOn = false))
        assertNull("not asked yet: the request is on its way", accessStep(SystemAccessState(), valueOn = true))
        assertEquals(AccessStep.Asking, accessStep(SystemAccessState(asking = true), valueOn = true))
        assertEquals(AccessStep.NoRoot, accessStep(SystemAccessState(root = RootAccess.Missing), valueOn = true))
        assertEquals(AccessStep.NotAllowed, accessStep(SystemAccessState(root = RootAccess.Missing, rootSeen = true), valueOn = true))
        assertEquals(AccessStep.Refused, accessStep(SystemAccessState(root = RootAccess.Refused, rootSeen = true), valueOn = true))
        assertEquals(AccessStep.NoAnswer, accessStep(SystemAccessState(root = RootAccess.NoAnswer), valueOn = true))
        assertEquals(AccessStep.ModuleOff, accessStep(granted.copy(module = ModuleState.Missing), valueOn = true))
        assertEquals(AccessStep.NoScope, accessStep(granted.copy(module = ModuleState.NoScope), valueOn = true))
        assertEquals(AccessStep.Restart, accessStep(granted.copy(module = ModuleState.Restart), valueOn = true))
        assertEquals(AccessStep.Update, accessStep(granted.copy(module = ModuleState.Update), valueOn = true))
        assertNull(accessStep(granted.copy(module = ModuleState.Active), valueOn = true))
        // granted root re-checked: the module's step stays, no "asking" card over a working status bar
        assertEquals(AccessStep.Restart, accessStep(granted.copy(module = ModuleState.Restart, asking = true), valueOn = true))
    }

    /** The row whose title it is (a row's texts are its title, its line, its reason). */
    private fun row(
        title: Int,
        line: Int? = null,
    ) = compose.onNode(
        SemanticsMatcher("titled ${text(title)}") {
            it.config
                .getOrNull(SemanticsProperties.Text)
                ?.firstOrNull()
                ?.text == text(title)
        } and (isSelectable() or isToggleable() or hasClickAction()) and (line?.let { hasText(text(it)) } ?: hasAnyText),
    )

    private val hasAnyText = SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)

    /** A reason is on the page: written once, and said by every row it greys. */
    private fun says(reason: Int) = compose.onAllNodesWithText(text(reason))[0].assertExists()

    @Test fun `every row is always there, and what the choice doesn't have is greyed with why`() {
        val settings = InMemorySettingsRepository()
        val vm = StatusBarViewModel(settings, FakeAccess(RootAccess.Granted))
        show(vm, liveUpdates = false)
        // the chip (default): Android's Live Updates switch while it's off; its icon is the trend, its notification Android's
        compose.onNodeWithText(text(R.string.st_statusbar_allow_live_updates)).assertExists()
        says(R.string.st_bar_chip_icon)
        row(R.string.st_statusbar_icon_trend).assertIsSelected().assertIsNotEnabled()
        row(R.string.st_statusbar_colorize).assertIsNotEnabled()
        says(R.string.st_bar_android_draws)
        row(R.string.st_statusbar_lock_screen).assertIsEnabled()
        row(R.string.st_root_colour).assertIsNotEnabled()
        compose.onNodeWithText(text(DsR.string.ds_notif_style_icon)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.st_statusbar_allow_live_updates)).assertDoesNotExist()
        row(R.string.st_statusbar_icon_value_trend).assertIsSelected().assertIsEnabled()
        row(R.string.st_statusbar_icon_none).assertIsNotEnabled()
        row(R.string.st_bar_glucose, R.string.st_bar_glucose_summary).assertIsNotEnabled()
        row(R.string.st_statusbar_colorize).assertIsEnabled()
        compose.onAllNodesWithText(text(DsR.string.ds_notif_style_root))[0].performClick()
        compose.waitForIdle()
        // hiding the icon only with the text, tagged Root
        row(R.string.st_statusbar_icon_none).assertIsSelected().assertIsEnabled()
        row(R.string.st_bar_glucose, R.string.st_bar_glucose_summary).assertIsEnabled()
        compose.onNodeWithText(text(DsR.string.ds_notif_style_off)).performClick()
        compose.waitForIdle()
        says(R.string.st_bar_chose_nothing)
        row(R.string.st_statusbar_icon_none).assertIsSelected().assertIsNotEnabled()
        row(R.string.st_statusbar_lock_screen).assertIsNotEnabled()
    }

    private fun shown(
        shows: BarText,
        style: NotificationStyle,
        pump: PumpHere = PUMP,
    ) {
        val config = GraphConfig()
        compose.setContent {
            SukraraTheme(dark = false, dynamic = false) {
                StatusBarContent(
                    NotificationPagePrefs(
                        style,
                        NotificationIcon.DEFAULT,
                        true,
                        false,
                        HookPosition.DEFAULT,
                        true,
                        true,
                        shows,
                        BarScene(null, null, null, config),
                    ),
                    AndroidNotification(liveUpdates = true, shown = true),
                    SystemAccessState(root = RootAccess.Granted, module = ModuleState.Active),
                    false,
                    null,
                    NotificationPageActions(),
                    pump,
                ) {}
            }
        }
    }

    @Test fun `with the chip the insulin first is greyed, and the glucose and active insulin is what it shows`() {
        shown(BarText.INSULIN_FIRST, NotificationStyle.Chip)
        row(R.string.st_bar_with_insulin).assertIsSelected().assertIsEnabled()
        row(R.string.st_bar_insulin_first).assertIsNotEnabled()
        says(R.string.st_bar_chip_first)
    }

    @Test fun `without a pump the text is the glucose, whatever was chosen`() {
        shown(BarText.INSULIN_FIRST, NotificationStyle.Text, PumpHere())
        row(R.string.st_bar_glucose, R.string.st_bar_glucose_summary).assertIsSelected()
        row(R.string.st_bar_with_insulin).assertIsNotEnabled()
        row(R.string.st_statusbar_icon_insulin).assertIsNotEnabled()
    }

    @Test
    @Config(fontScale = 1.5f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `at a large text size the chip has no room for active insulin, and says so`() {
        shown(BarText.WITH_INSULIN, NotificationStyle.Chip)
        row(R.string.st_bar_glucose, R.string.st_bar_glucose_summary).assertIsSelected()
        row(R.string.st_bar_with_insulin).assertIsNotEnabled()
        says(R.string.st_bar_no_room)
    }

    @Test fun `Nothing asks for the one step in Android's settings until the notification is off`() {
        val vm = StatusBarViewModel(InMemorySettingsRepository(), FakeAccess(RootAccess.Missing))
        vm.setStyle(NotificationStyle.Off)
        show(vm, shown = true)
        compose.onNodeWithText(text(R.string.st_statusbar_turn_off)).assertExists()
    }

    @Test fun `the notification off in Android under Nothing - no step, its rows greyed`() {
        val vm = StatusBarViewModel(InMemorySettingsRepository(), FakeAccess(RootAccess.Missing))
        vm.setStyle(NotificationStyle.Off)
        show(vm, shown = false)
        compose.onNodeWithText(text(R.string.st_statusbar_turn_off)).assertDoesNotExist()
        row(R.string.st_statusbar_alerts).assertIsNotEnabled()
    }

    @Test fun `a choice that needs the notification while Android has it off asks to turn it on`() {
        val vm = StatusBarViewModel(InMemorySettingsRepository(), FakeAccess(RootAccess.Missing))
        vm.setStyle(NotificationStyle.Icon)
        show(vm, shown = false)
        compose.onNodeWithText(text(R.string.st_statusbar_turn_on)).assertExists()
        row(R.string.st_statusbar_icon_value, R.string.st_statusbar_icon_value_summary).assertIsNotEnabled()
    }

    @Test fun `alerts in the notification is the separate alerts setting the other way round`() =
        runTest {
            val settings = InMemorySettingsRepository()
            val vm = StatusBarViewModel(settings, FakeAccess(RootAccess.Missing))
            show(vm)
            compose.onNodeWithText(text(R.string.st_statusbar_alerts_on)).assertExists()
            compose.onNodeWithText(text(R.string.st_statusbar_alerts)).performScrollTo().performClick()
            compose.waitForIdle()
            assertTrue(settings.flow(SurfaceSettings.SeparateAlerts).first())
            compose.onNodeWithText(text(R.string.st_statusbar_alerts_off)).assertExists()
        }

    /** #370: an alert's own notification keeps its value (a watch gets it), so there Android's setting decides. */
    @Test fun `off on the lock screen says what still shows there`() {
        val vm = StatusBarViewModel(InMemorySettingsRepository(), FakeAccess(RootAccess.Missing))
        show(vm)
        row(R.string.st_statusbar_lock_screen, R.string.st_statusbar_lock_screen_on).performScrollTo().performClick()
        compose.waitForIdle()
        row(R.string.st_statusbar_lock_screen, R.string.st_statusbar_lock_screen_off).assertIsEnabled()
        compose.onNodeWithText(text(R.string.st_statusbar_alerts)).performScrollTo().performClick()
        compose.waitForIdle()
        row(R.string.st_statusbar_lock_screen, R.string.st_statusbar_lock_screen_off_alerts).assertIsEnabled()
    }

    @Test fun `never asked - choosing the status bar text asks`() =
        runTest {
            // the owner's phone on 0.12.0: never asked, the switch was disabled behind "Checking root…" for good
            val access = FakeAccess(RootAccess.Missing, seen = true)
            val settings = InMemorySettingsRepository()
            val vm = StatusBarViewModel(settings, access)
            show(vm)
            vm.refresh()
            assertEquals("back on the page with another choice: no su", 0, access.asked)
            assertEquals(1, access.refreshed)
            compose.onAllNodesWithText(text(DsR.string.ds_notif_style_root))[0].performClick()
            compose.waitForIdle()
            assertEquals("choosing it is the request", 1, access.asked)
            assertEquals(NotificationStyle.Text.key, settings.flow(SurfaceSettings.StatusShow).first())
            assertEquals(
                "the status bar shows it: the notification's icon goes",
                NotificationIcon.None.key,
                settings.flow(SurfaceSettings.NotifIcon).first(),
            )
            // KernelSU hides su until Sukrara is allowed; LSPosed says root is there: how to allow it
            compose.onNodeWithText(text(DsR.string.ds_access_not_allowed_title)).assertExists()
            // the group says why it is greyed, once; its place (a page) still opens
            compose.onAllNodesWithText(text(R.string.st_needs_root))[0].assertExists()
            // allowed in the root manager, then back: the page asks again by itself
            access.answer = RootAccess.Granted
            vm.refresh()
            assertEquals(2, access.asked)
            assertEquals(RootAccess.Granted, access.state.value.root)
            // granted: back on the page asks nothing (Magisk would toast each time)
            vm.refresh()
            assertEquals(2, access.asked)
        }

    @Test fun `a refusal says so and Check again asks again`() =
        runTest {
            val access = FakeAccess(RootAccess.Refused, seen = true)
            access.state.update { it.copy(root = RootAccess.Refused) }
            val settings = InMemorySettingsRepository()
            settings.set(SurfaceSettings.StatusShow, NotificationStyle.Text.key)
            val vm = StatusBarViewModel(settings, access)
            show(vm)
            compose.onNodeWithText(text(DsR.string.ds_access_refused_title)).assertExists()
            compose.onNodeWithText(text(DsR.string.ds_access_root_action)).performClick()
            compose.waitForIdle()
            assertEquals(1, access.asked)
            // asking shows its own card, without a button to press twice
            access.state.update { SystemAccessState(asking = true) }
            compose.waitForIdle()
            compose.onNodeWithText(text(DsR.string.ds_access_asking_title)).assertExists()
            compose.onNodeWithText(text(DsR.string.ds_access_root_action)).assertDoesNotExist()
        }

    @Test fun `choosing the status bar text with root granted asks nothing`() =
        runTest {
            val access = FakeAccess(RootAccess.Granted)
            access.state.update { it.copy(root = RootAccess.Granted) }
            val settings = InMemorySettingsRepository()
            val vm = StatusBarViewModel(settings, access)
            vm.setStyle(NotificationStyle.Text)
            assertEquals(0, access.asked)
            assertEquals(NotificationStyle.Text.key, settings.flow(SurfaceSettings.StatusShow).first())
            assertEquals(HookPosition.DEFAULT, settings.flow(SurfaceSettings.RootPosition).first())
            vm.refresh()
            assertEquals(0, access.asked)
        }

    private companion object {
        /** A pump that sends its active insulin. */
        val PUMP = PumpHere(user = true, source = app.mauri.sukrara.feature.settings.pump.PumpScenes.SOURCE)
    }
}

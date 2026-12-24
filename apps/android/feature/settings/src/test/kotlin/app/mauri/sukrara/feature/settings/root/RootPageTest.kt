// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.root

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import app.mauri.sukrara.core.data.settings.NotificationStyleSettings
import app.mauri.sukrara.core.data.settings.RootSettings
import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.model.LockLook
import app.mauri.sukrara.core.model.ModuleState
import app.mauri.sukrara.core.model.NotificationIcon
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.RootAccess
import app.mauri.sukrara.core.model.SystemAccessPort
import app.mauri.sukrara.core.model.SystemAccessState
import app.mauri.sukrara.core.model.UseRoot
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.advanced.AdvancedActions
import app.mauri.sukrara.feature.settings.advanced.AdvancedContent
import app.mauri.sukrara.feature.settings.advanced.AdvancedState
import app.mauri.sukrara.feature.settings.lock.LockScreenContent
import app.mauri.sukrara.feature.settings.lock.LockWidgetUi
import app.mauri.sukrara.feature.settings.statusbar.AndroidNotification
import app.mauri.sukrara.feature.settings.statusbar.NotificationPageActions
import app.mauri.sukrara.feature.settings.statusbar.NotificationPagePrefs
import app.mauri.sukrara.feature.settings.statusbar.StatusBarContent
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings › Advanced › Root: the one switch over what needs root, what it stops, and the ways to the page. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rGB-w411dp-h2600dp")
class RootPageTest {
    @get:Rule val compose = createComposeRule()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private class FakeAccess(
        first: SystemAccessState,
        private val answer: RootAccess,
    ) : SystemAccessPort {
        override val state = MutableStateFlow(first)
        var asked = 0

        override suspend fun checkRoot() {
            asked++
            state.update { it.copy(root = answer) }
        }

        override fun refresh() = Unit

        override suspend fun restartSystemUi(): String? = null

        override suspend fun requestScope(): String? = null
    }

    private val none = SystemAccessState(module = ModuleState.Missing)
    private val magisk = none.copy(rootSeen = true)

    private val switch get() = compose.onNode(isToggleable() and hasText("Use root"))

    @Test fun `not chosen, it is on for who uses root with Sukrara already, and off for everyone else`() {
        assertFalse(UseRoot.Auto.isOn(none, text = false))
        assertFalse("rooted, never given to Sukrara", UseRoot.Auto.isOn(magisk, text = false))
        assertFalse("LSPosed not asked yet", UseRoot.Auto.isOn(SystemAccessState(), text = false))
        assertTrue(UseRoot.Auto.isOn(none, text = true))
        assertTrue(UseRoot.Auto.isOn(none.copy(root = RootAccess.Granted), text = false))
        for (m in listOf(ModuleState.NoScope, ModuleState.Restart, ModuleState.Update, ModuleState.Active)) {
            assertTrue("$m", UseRoot.Auto.isOn(SystemAccessState(module = m), text = false))
        }
        assertFalse(UseRoot.Off.isOn(SystemAccessState(RootAccess.Granted, module = ModuleState.Active), text = true))
        assertTrue(UseRoot.On.isOn(none, text = false))
    }

    @Test fun `off stops the text and the lock screen widget, on brings back what was chosen`() =
        runTest {
            val settings = InMemorySettingsRepository()
            NotificationStyleSettings.set(settings, NotificationStyle.Text)
            assertEquals("choosing the text asks for root", UseRoot.On.key, settings.flow(RootSettings.Use).first())
            assertTrue(RootSettings.lockWidget(settings).first())
            RootSettings.set(settings, false)
            assertEquals(NotificationStyle.DEFAULT, NotificationStyleSettings.flow(settings).first())
            assertFalse(RootSettings.lockWidget(settings).first())
            assertFalse(RootSettings.lockHide(settings).first())
            RootSettings.set(settings, true)
            assertEquals(NotificationStyle.Text, NotificationStyleSettings.flow(settings).first())
            assertTrue(RootSettings.lockWidget(settings).first())
        }

    @Test fun `root given turns it on for good, unless it was turned off`() =
        runTest {
            val settings = InMemorySettingsRepository()
            RootSettings.given(settings)
            assertEquals(UseRoot.On.key, settings.flow(RootSettings.Use).first())
            RootSettings.set(settings, false)
            RootSettings.given(settings)
            assertEquals(UseRoot.Off.key, settings.flow(RootSettings.Use).first())
        }

    @Test fun `turning it on asks for root, off asks nothing`() =
        runTest {
            val settings = InMemorySettingsRepository()
            val access = FakeAccess(magisk, RootAccess.Granted)
            val vm = RootViewModel(settings, access)
            compose.setContent {
                SukraraTheme(dynamic = false) {
                    val ui by vm.ui.collectAsState()
                    ui?.let { RootContent(it, RootActions(setOn = vm::setOn), {}) }
                }
            }
            switch.assertIsOff()
            compose.onNodeWithText("Found", substring = true).assertExists()
            switch.performClick()
            compose.waitForIdle()
            assertEquals(1, access.asked)
            switch.assertIsOn()
            compose.onNodeWithText("Sukrara can use it", substring = true).assertExists()
            switch.performClick()
            compose.waitForIdle()
            assertEquals(1, access.asked)
            assertEquals(UseRoot.Off.key, settings.flow(RootSettings.Use).first())
        }

    @Test fun `without root it says so, and what uses it still opens`() {
        var opened = 0
        compose.setContent {
            SukraraTheme(
                dynamic = false,
            ) { RootContent(RootUi(true, none.copy(root = RootAccess.Missing)), RootActions(openLock = { opened++ }), {}) }
        }
        // the card with the way out, and the reason over what uses it
        compose.onNodeWithText("Root needed").assertExists()
        compose.onAllNodesWithText("Needs root")[0].assertExists()
        compose.onNodeWithText("Lock screen widget").performScrollTo().performClick()
        assertEquals(1, opened)
    }

    /** #371: before Android 14 root can do nothing for Sukrara, so nothing asks for it and every page says what it needs. */
    @Test
    @Config(sdk = [33])
    fun `on Android 13 root is greyed with the version it needs, on its page and on the lock screen's`() {
        var asked = 0
        var lock by mutableStateOf(false)
        val rooted = none.copy(root = RootAccess.Granted, module = ModuleState.NoScope)
        compose.setContent {
            SukraraTheme(dynamic = false) {
                if (lock) {
                    LockScreenContent(20.0, {}, {}, LockWidgetUi(true, LockLook(), rooted), openRoot = { asked++ })
                } else {
                    RootContent(RootUi(true, rooted), RootActions(setOn = { asked++ }, checkRoot = { asked++ }), {})
                }
            }
        }
        switch.assertIsNotEnabled()
        compose.onNodeWithText("Use root").performTouchInput { click() }
        // written on the switch, read by TalkBack on what is below it
        compose.onAllNodesWithText("Needs Android 14 or newer")[0].assertExists()
        lock = true
        compose.waitForIdle()
        compose.onNode(isToggleable() and hasText("Lock screen widget")).assertIsNotEnabled()
        compose.onAllNodesWithText("Needs Android 14 or newer")[0].assertExists()
        assertEquals(0, asked)
    }

    @Test fun `on the lock screen page everything of the widget is greyed and a tap opens Root`() {
        var root = 0
        compose.setContent {
            SukraraTheme(dynamic = false) {
                LockScreenContent(20.0, {}, {}, LockWidgetUi(true, LockLook(), none, useRoot = false), openRoot = { root++ })
            }
        }
        compose.onNode(isToggleable() and hasText("Lock screen widget")).assertIsNotEnabled()
        compose.onNodeWithText("Lock screen widget").performTouchInput { click() }
        compose.onNodeWithText("Hide the glucose notification").performTouchInput { click() }
        compose.onNode(isSelectable() and hasText("Card")).performScrollTo().performTouchInput { click() }
        assertEquals(3, root)
        // it closes the treatment dialog the notification opens too: no root in it
        compose.onNodeWithText("Time to save").performScrollTo().performClick()
        assertEquals(3, root)
    }

    @Test fun `on the status bar page the text and its place open Root while it is off`() {
        var root = 0
        var other = 0
        compose.setContent {
            SukraraTheme(dynamic = false) {
                StatusBarContent(
                    NotificationPagePrefs(
                        NotificationStyle.Chip,
                        NotificationIcon.DEFAULT,
                        lockScreen = true,
                        colorize = false,
                        position = SurfaceSettings.RootPosition.default,
                        rootColor = true,
                        alertsInside = true,
                        useRoot = false,
                    ),
                    AndroidNotification(liveUpdates = true, shown = true),
                    magisk,
                    false,
                    null,
                    NotificationPageActions(setStyle = { other++ }, openPlacement = { other++ }, openRoot = { root++ }),
                ) {}
            }
        }
        compose.onNode(isSelectable() and hasText("Status bar text")).assertIsNotEnabled().performTouchInput { click() }
        compose.onNodeWithText("Placement").performScrollTo().performTouchInput { click() }
        compose.onNodeWithText("Colour by range").performScrollTo().performTouchInput { click() }
        assertEquals(3 to 0, root to other)
        compose.onAllNodesWithText("Needs root").assertCountEquals(0)
        compose.onAllNodesWithText("Turn on Use root")[0].assertExists()
    }

    @Test fun `Advanced leads to Root and to Help and feedback`() {
        val opened = mutableListOf<String>()
        compose.setContent {
            SukraraTheme(dynamic = false) {
                AdvancedContent(AdvancedState(), AdvancedActions(openRoot = { opened += "root" }, openHelp = { opened += "help" })) {}
            }
        }
        compose.onNodeWithText("Root").performScrollTo().performClick()
        compose.onNodeWithText("Help and feedback").performScrollTo().performClick()
        assertEquals(listOf("root", "help"), opened)
    }
}

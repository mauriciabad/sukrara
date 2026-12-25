// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Application
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Intent
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.AlarmUp
import app.mauri.sukrara.core.model.AlarmsNow
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.feature.home.alarm.AlarmGlucose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The two ways off an alarm's page that leave the alert up: *Close* stops the sound (the owner, 24 December), back doesn't. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class AlarmCloseTest {
    @get:Rule val compose = createEmptyComposeRule()

    class Screen : AlarmActivity() {
        override val ports =
            object : Ports {
                override suspend fun alerts() = flowOf(AlarmsNow(listOf(AlarmUp("low", "Low", treatment = true))))

                override fun glucose(): Flow<AlarmGlucose> = emptyFlow()

                override suspend fun firstLength() = 30

                override fun lockSeconds() = 10

                override fun mute(
                    kind: String,
                    minutes: Int,
                ) = Unit

                override fun unmute(kind: String) = Unit

                override fun close() {
                    closed++
                }
            }
    }

    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before fun setUp() {
        closed = 0
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, Screen::class.java))
    }

    private fun opened(block: (Screen) -> Unit) =
        ActivityScenario.launch<Screen>(Intent(app, Screen::class.java).setAction(NavTargets.ACTION_ALARM)).use { scenario ->
            compose.waitForIdle()
            lateinit var screen: Screen
            scenario.onActivity { screen = it }
            block(screen)
        }

    @Test fun `Close stops the sound and goes`() =
        opened { screen ->
            compose.onNodeWithText("Close").performClick()
            compose.waitForIdle()
            assertEquals(1, closed)
            assertTrue(screen.isFinishing)
        }

    /** A swipe from the edge is what a pocket does too. */
    @Test fun `back goes, and the sound goes on`() =
        opened { screen ->
            screen.onBackPressedDispatcher.onBackPressed()
            compose.waitForIdle()
            assertEquals(0, closed)
            assertTrue(screen.isFinishing)
        }

    private companion object {
        /** How often *Close* stopped the sound. */
        var closed = 0
    }
}

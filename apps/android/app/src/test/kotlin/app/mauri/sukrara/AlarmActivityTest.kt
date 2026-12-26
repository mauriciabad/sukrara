// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Application
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Intent
import android.os.Looper
import android.os.PowerManager
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.AlarmUp
import app.mauri.sukrara.core.model.AlarmsNow
import app.mauri.sukrara.core.model.AlertQuietReason
import app.mauri.sukrara.core.model.AlertQuietSide
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.feature.home.alarm.AlarmGlucose
import app.mauri.sukrara.feature.home.alarm.AlarmPage
import app.mauri.sukrara.monitor.alerts.AlarmPageFront
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.onEach
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/** An alarm's page over the lock screen (#368): when it goes by itself, when it stays, and what it opens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36], application = Application::class)
class AlarmActivityTest {
    class Screen : AlarmActivity() {
        override val ports =
            object : Ports {
                override suspend fun alerts() = if (running) state.onEach { check(it != fails) } else null

                override fun glucose(): Flow<AlarmGlucose> = emptyFlow()

                override suspend fun firstLength() = 30

                override fun lockSeconds() = 10

                override fun mute(
                    kind: String,
                    minutes: Int,
                ) = Unit

                override fun unmute(kind: String) = Unit

                override fun close() = Unit
            }
    }

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val keyguard = shadowOf(app.getSystemService(KeyguardManager::class.java))
    private val power = shadowOf(app.getSystemService(PowerManager::class.java))
    private val low = AlarmUp("low", "Low", treatment = true)

    @Before fun setUp() {
        running = true
        fails = null
        state.value = AlarmsNow(listOf(low))
        keyguard.setKeyguardLocked(true)
        power.turnScreenOn(true)
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, Screen::class.java))
    }

    private fun idle(ms: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun ring(title: String = "Low") =
        Intent(app, Screen::class.java).setAction(NavTargets.ACTION_ALARM).putExtra(NavTargets.EXTRA_ALARM_TITLE, title)

    private fun opened(block: (ActivityScenario<Screen>, Screen) -> Unit) =
        ActivityScenario.launch<Screen>(ring()).use { scenario ->
            idle(100)
            lateinit var screen: Screen
            scenario.onActivity { screen = it }
            block(scenario, screen)
        }

    @Test fun `while the alert is up it stays`() =
        opened { _, screen ->
            assertEquals(AlarmPage.Up(low), screen.shown.page)
            idle(60_000)
            assertFalse(screen.isFinishing)
        }

    @Test fun `over, it says so for a moment and goes`() =
        opened { _, screen ->
            state.value = AlarmsNow(calm = true)
            idle(1_000)
            assertEquals(AlarmPage.Over(low), screen.shown.page)
            assertFalse("a person looking at it sees why", screen.isFinishing)
            idle(AlarmActivity.GOODBYE_MS + 500L)
            assertTrue(screen.isFinishing)
        }

    @Test fun `muted from anywhere, it says until when and goes, its dialog too`() =
        opened { _, screen ->
            screen.shown.muting = "low"
            val until = Instant.parse("2026-01-15T03:30:00Z")
            val quiet = AlertQuietSide("low", true, AlertQuietReason.Muted, until, relaxMin = 0, canRemindLess = false)
            state.value = AlarmsNow(quiet = listOf(quiet))
            idle(500)
            assertEquals(AlarmPage.Quiet(low, quiet), screen.shown.page)
            assertEquals(null, screen.shown.muting)
            idle(AlarmActivity.GOODBYE_MS + 500L)
            assertTrue(screen.isFinishing)
        }

    /** What rings then shows here, not over it ([AlarmPageFront]): only while the person sees the page. */
    @Test fun `it says that it is in front only while it is`() {
        AlarmPageFront.set(false)
        opened { scenario, screen ->
            assertTrue(AlarmPageFront.inFront())
            scenario.moveToState(Lifecycle.State.STARTED)
            assertFalse("the treatment dialog over it", AlarmPageFront.inFront())
            scenario.moveToState(Lifecycle.State.RESUMED)
            assertTrue(AlarmPageFront.inFront())
            screen.lengths("low")
            assertFalse("the lengths over it", AlarmPageFront.inFront())
            screen.lengths(null)
            assertTrue(AlarmPageFront.inFront())
            state.value = AlarmsNow(calm = true)
            idle(100)
            assertFalse("saying goodbye", AlarmPageFront.inFront())
            state.value = AlarmsNow(listOf(low))
            idle(100)
            assertTrue("another ring", AlarmPageFront.inFront())
            screen.finish()
            assertFalse("closing", AlarmPageFront.inFront())
        }
        assertFalse(AlarmPageFront.inFront())
    }

    @Test fun `a worse alert takes the page and closes the lengths of the one before, a milder one doesn't`() =
        opened { _, screen ->
            val worse = AlarmUp("very_low", "Very low")
            screen.shown.muting = "low"
            state.value = AlarmsNow(listOf(worse))
            idle(100)
            assertEquals(AlarmPage.Up(worse), screen.shown.page)
            assertEquals(null, screen.shown.muting)
            assertTrue(AlarmPageFront.inFront())
            screen.shown.muting = "very_low"
            state.value = AlarmsNow(listOf(low))
            idle(100)
            assertEquals("still muting lows", "very_low", screen.shown.muting)
        }

    /** It opened Settings, where the app had been left. */
    @Test fun `Open Sukrara asks the app for the glucose`() {
        keyguard.setKeyguardLocked(false)
        opened { _, screen ->
            screen.openApp()
            val opened = shadowOf(app).nextStartedActivity
            assertEquals(NavTargets.ACTION_GLUCOSE, opened.action)
            assertEquals(MainActivity::class.java.name, opened.component?.className)
            assertTrue(screen.isFinishing)
        }
    }

    @Test fun `with the screen off it waits, and an alert that ends then takes it away at once`() =
        opened { scenario, screen ->
            power.turnScreenOn(false)
            scenario.moveToState(Lifecycle.State.CREATED)
            assertFalse("the next look at the phone finds it", screen.isFinishing)
            state.value = AlarmsNow(calm = true)
            idle(100)
            assertTrue(screen.isFinishing)
        }

    @Test fun `gone while glucose is as it was, it goes without a word`() =
        opened { _, screen ->
            state.value = AlarmsNow()
            idle(100)
            assertTrue(screen.isFinishing)
        }

    @Test fun `alerts that fail take only the page away`() =
        opened { _, screen ->
            fails = AlarmsNow(calm = true)
            state.value = AlarmsNow(calm = true)
            idle(100)
            assertTrue(screen.isFinishing)
        }

    @Test fun `under a call on the lock screen it waits`() =
        opened { scenario, screen ->
            scenario.moveToState(Lifecycle.State.CREATED)
            assertFalse(screen.isFinishing)
        }

    @Test fun `on an unlocked phone it goes with what comes in front`() =
        opened { scenario, screen ->
            keyguard.setKeyguardLocked(false)
            scenario.moveToState(Lifecycle.State.CREATED)
            assertTrue(screen.isFinishing)
        }

    @Test fun `an alert already gone when it opens, or no alerts running, leaves nothing up`() {
        state.value = AlarmsNow(calm = true)
        opened { _, screen ->
            assertEquals("the ring's own words meanwhile", AlarmPage.Opening("Low"), screen.shown.page)
            idle(AlarmActivity.OPENING_MS + 500)
            assertTrue(screen.isFinishing)
        }
        running = false
        ActivityScenario.launch<Screen>(ring()).use {
            idle(100)
            assertEquals(Lifecycle.State.DESTROYED, it.state)
        }
    }

    @Test fun `turned, it keeps what it showed`() =
        opened { scenario, _ ->
            state.value = AlarmsNow(calm = true)
            idle(100)
            scenario.recreate()
            scenario.onActivity { assertEquals(AlarmPage.Over(low), it.shown.page) }
        }

    private companion object {
        var running = true
        var fails: AlarmsNow? = null
        val state = MutableStateFlow(AlarmsNow())
    }
}

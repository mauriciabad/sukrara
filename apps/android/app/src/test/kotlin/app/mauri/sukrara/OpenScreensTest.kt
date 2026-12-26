// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Application
import android.content.ComponentName
import android.os.Bundle
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.diag.CrashRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

/**
 * A failure no longer ends the process (#315), so a screen that fails must never stay up with the glucose it last drew:
 * it starts over with what is true now, or closes. Never a crash either, again and again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class OpenScreensTest {
    /** Where a screen can fail. */
    enum class Fails { Drawing, Effect, EffectInBackground, ViewModel }

    class Values : ViewModel() {
        val shown =
            glucose
                .map { it.also { if (fails == Fails.ViewModel && it == 45 && left-- > 0) error("view model") } }
                .stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    }

    class Screen : ComponentActivity() {
        private val values: Values by viewModels()

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent {
                val v by values.shown.collectAsState()
                val scope = rememberCoroutineScope()
                if (fails == Fails.Drawing && v == 45 && left-- > 0) error("drawing")
                LaunchedEffect(v) {
                    if (fails == Fails.Effect && v == 45 && left-- > 0) error("effect")
                    if (fails == Fails.EffectInBackground && v == 45 && left-- > 0) scope.launch(Dispatchers.Default) { error("effect") }
                }
                Text("$v")
                SideEffect { drawn = v }
            }
        }
    }

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val before = Thread.getDefaultUncaughtExceptionHandler()
    private val killed = mutableListOf<Throwable>()

    /** The failures the screens have been told of, from any thread. */
    private val told = AtomicInteger()

    @Before
    fun install() {
        glucose.value = 90
        drawn = null
        Thread.setDefaultUncaughtExceptionHandler { _, e -> killed += e }
        val screens = OpenScreens(app)
        app.registerActivityLifecycleCallbacks(screens)
        CrashRecord.install(
            app,
            "test",
            outlived = { onMain ->
                screens.failed(onMain)
                told.incrementAndGet()
            },
        )
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, Screen::class.java))
    }

    @After
    fun uninstall() {
        Thread.setDefaultUncaughtExceptionHandler(before)
        // coroutines-test keeps each failure that no scope took, these on purpose too, and fails the next runTest for it, whichever class
        // has that: this one takes them
        runCatching { runTest { } }
    }

    /** A second of the main thread, where everything but [Fails.EffectInBackground]'s failure itself happens. */
    private fun settle() = repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)) }

    /** A failure on another thread comes when that thread gets to run: what the screens do about it counts from there. */
    private fun awaitFailure(f: Fails) {
        val until = System.nanoTime() + 30_000_000_000
        while (told.get() == 0) {
            check(System.nanoTime() < until) { "$f: nobody was told" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5))
            Thread.sleep(1)
        }
    }

    private fun open(
        f: Fails,
        times: Int,
    ): ActivityScenario<Screen> {
        // long after the one before
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(5))
        fails = f
        left = times
        glucose.value = 90
        drawn = null
        ShadowToast.reset()
        return ActivityScenario.launch(Screen::class.java).also {
            settle()
            assertEquals("$f", 90, drawn)
            told.set(0)
            glucose.value = 45
            if (times > 0) awaitFailure(f)
            settle()
        }
    }

    private fun assertClosed(
        f: Fails,
        screen: ActivityScenario<Screen>,
    ) {
        screen.onActivity { assertTrue("$f: closed", it.isFinishing) }
        assertEquals("$f", app.getString(R.string.app_screen_failed), ShadowToast.getTextOfLatestToast())
        assertEquals("the process and its alarms stay up", emptyList<Throwable>(), killed)
    }

    @Test
    fun `a screen that no longer draws closes and says so`() {
        for (f in listOf(Fails.Drawing, Fails.Effect, Fails.EffectInBackground)) {
            open(f, times = Int.MAX_VALUE).use { assertClosed(f, it) }
        }
    }

    @Test
    fun `a screen whose reader failed starts over with what is true now`() {
        open(Fails.ViewModel, times = 1).use {
            assertEquals(45, drawn)
            glucose.value = 40
            settle()
            assertEquals(40, drawn)
            assertEquals(null, ShadowToast.getLatestToast())
        }
        assertEquals(emptyList<Throwable>(), killed)
        assertTrue("survived: main thread" in CrashRecord.read(app))
    }

    @Test
    fun `a screen whose reader keeps failing closes, it doesn't loop`() {
        open(Fails.ViewModel, times = Int.MAX_VALUE).use { assertClosed(Fails.ViewModel, it) }
        assertEquals(2, Int.MAX_VALUE - left)
    }

    @Test
    fun `work that fails in the background leaves the open screen alone`() {
        open(Fails.Drawing, times = 0).use { screen ->
            var first: Screen? = null
            screen.onActivity { first = it }
            runBlocking { CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { error("background") }.join() }
            settle()
            screen.onActivity { assertSame(first, it) }
        }
    }

    private companion object {
        val glucose = MutableStateFlow(90)
        var fails = Fails.Drawing
        var left = 0
        var drawn: Int? = null
    }
}

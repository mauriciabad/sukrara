// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Application
import android.content.ComponentName
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A person who opens Sukrara because something looks wrong gets monitoring back at once, every time (#315). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class OpenedAgainTest {
    /** What `MainActivity.onResume` does. */
    class Screen : ComponentActivity() {
        override fun onResume() {
            super.onResume()
            onceOnScreen({ ready.await() }) { starts++ }
        }
    }

    @Before
    fun setUp() {
        ready = CompletableDeferred()
        starts = 0
        val app: Application = ApplicationProvider.getApplicationContext()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, Screen::class.java))
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun `each opening starts monitoring, also with the app ready already`() {
        ready.complete(Unit)
        ActivityScenario.launch(Screen::class.java).use { screen ->
            idle()
            assertEquals(1, starts)
            screen.moveToState(Lifecycle.State.CREATED)
            screen.moveToState(Lifecycle.State.RESUMED)
            idle()
            assertEquals("opened again", 2, starts)
        }
    }

    @Test
    fun `left before the app was ready, it waits until it is back on screen`() {
        ActivityScenario.launch(Screen::class.java).use { screen ->
            screen.moveToState(Lifecycle.State.CREATED)
            ready.complete(Unit)
            idle()
            // Android refuses a start from the background, and "Monitoring stopped" would show
            assertEquals(0, starts)
            screen.moveToState(Lifecycle.State.RESUMED)
            idle()
            assertEquals(true, starts >= 1)
        }
    }

    private companion object {
        var ready = CompletableDeferred<Unit>()
        var starts = 0
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.OpenedByPersonActivity.Companion.byItself
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Only a person who opens Sukrara answers an alarm (SPEC §4, #372). A phone without a screen lock, with Sukrara left in front, resumes
 * it by itself as the alarm wakes the screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36], application = Application::class)
class OpenedByPersonTest {
    /** What `MainActivity` is, but for what an answer does. */
    class Screen : OpenedByPersonActivity() {
        lateinit var button: Button

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContentView(Button(this).also { button = it })
        }

        override fun opened() {
            answers++
        }

        fun again(intent: Intent) = onNewIntent(intent)
    }

    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        answers = 0
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, Screen::class.java))
    }

    private fun intent() = Intent(app, Screen::class.java)

    private fun opened(
        intent: Intent = intent(),
        block: ActivityScenario<Screen>.() -> Unit,
    ) = ActivityScenario.launch<Screen>(intent).use { it.block() }

    /** The screen off, and on again by itself: no lock screen in between. */
    private fun ActivityScenario<Screen>.wakes() {
        moveToState(Lifecycle.State.CREATED)
        moveToState(Lifecycle.State.RESUMED)
    }

    private fun motion(
        action: Int,
        source: Int = InputDevice.SOURCE_TOUCHSCREEN,
    ): MotionEvent {
        val now = SystemClock.uptimeMillis()
        return MotionEvent.obtain(now, now, action, 5f, 5f, 0).also { it.source = source }
    }

    private fun Screen.touch() {
        dispatchTouchEvent(motion(MotionEvent.ACTION_DOWN))
        dispatchTouchEvent(motion(MotionEvent.ACTION_UP))
    }

    private fun Screen.key(code: Int) {
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    @Test fun `it is what Sukrara's own screen is`() =
        assertTrue(OpenedByPersonActivity::class.java.isAssignableFrom(MainActivity::class.java))

    @Test fun `the icon or a tap on a notification answers, once`() =
        opened {
            assertEquals(1, answers)
            onActivity { it.touch() }
            assertEquals("an alarm that starts under a finger isn't cut short", 1, answers)
            // open already, somewhere behind
            moveToState(Lifecycle.State.CREATED)
            onActivity { it.again(intent()) }
            moveToState(Lifecycle.State.RESUMED)
            assertEquals(2, answers)
            onActivity { it.touch() }
            assertEquals(2, answers)
        }

    @Test fun `a screen that wakes by itself never answers, and the first touch does`() =
        opened {
            wakes()
            assertEquals("the alarm woke it", 1, answers)
            // the alarm's page opens over it, and closes
            moveToState(Lifecycle.State.STARTED)
            moveToState(Lifecycle.State.RESUMED)
            assertEquals(1, answers)
            onActivity { it.touch() }
            assertEquals("somebody is there", 2, answers)
            onActivity { it.touch() }
            assertEquals(2, answers)
            wakes()
            assertEquals(2, answers)
        }

    @Test fun `made again by Android it never answers`() =
        opened {
            // turned, unfolded, the dark theme by the clock, or restored after its process ended
            recreate()
            assertEquals(1, answers)
            onActivity { it.touch() }
            assertEquals(2, answers)
        }

    @Test fun `opened by Sukrara itself it waits for a touch`() =
        opened(intent().byItself()) {
            assertEquals("a sensor the phone lies against", 0, answers)
            moveToState(Lifecycle.State.STARTED)
            onActivity { it.again(intent().byItself()) }
            moveToState(Lifecycle.State.RESUMED)
            assertEquals(0, answers)
            onActivity { it.touch() }
            assertEquals(1, answers)
        }

    @Test fun `TalkBack, a switch and a keyboard are touches`() {
        shadowOf(app.getSystemService(AccessibilityManager::class.java)).setEnabled(true)
        val ways =
            mapOf<String, (Screen) -> Unit>(
                "a finger that explores" to { it.dispatchGenericMotionEvent(motion(MotionEvent.ACTION_HOVER_ENTER)) },
                "a double tap of TalkBack, a switch" to { it.button.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null) },
                "a keyboard" to { it.key(KeyEvent.KEYCODE_TAB) },
                "a mouse's wheel" to { it.dispatchGenericMotionEvent(motion(MotionEvent.ACTION_SCROLL, InputDevice.SOURCE_MOUSE)) },
            )
        for ((name, way) in ways) {
            answers = 0
            opened {
                wakes()
                onActivity(way)
                assertEquals(name, 2, answers)
            }
        }
    }

    @Test fun `what comes without a person is no touch`() {
        shadowOf(app.getSystemService(AccessibilityManager::class.java)).setEnabled(true)
        val ways =
            mapOf<String, (Screen) -> Unit>(
                "a mouse that lies there" to {
                    it.dispatchGenericMotionEvent(motion(MotionEvent.ACTION_HOVER_ENTER, InputDevice.SOURCE_MOUSE))
                },
                "TalkBack's own focus as the screen shows" to {
                    it.button.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
                },
                "the volume, in a pocket" to { it.key(KeyEvent.KEYCODE_VOLUME_DOWN) },
                "headphones" to { it.key(KeyEvent.KEYCODE_HEADSETHOOK) },
                "Android's word that something opens over it" to { it.onUserInteraction() },
            )
        for ((name, way) in ways) {
            answers = 0
            opened {
                wakes()
                onActivity(way)
                assertEquals(name, 1, answers)
            }
        }
    }

    private companion object {
        var answers = 0
    }
}

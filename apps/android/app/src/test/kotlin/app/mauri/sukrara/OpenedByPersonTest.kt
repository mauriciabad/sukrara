// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Looper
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
import app.mauri.sukrara.OpenedByPersonActivity.Companion.isByItself
import app.mauri.sukrara.OpenedByPersonActivity.Companion.isByPerson
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.monitor.notify.AppActivities
import app.mauri.sukrara.pen.PenNotices
import app.mauri.sukrara.widgets.WidgetTap
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant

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

        override val carMayTap get() = car

        /** As `MainActivity` and the alerts do: a late opening doesn't answer what has begun since. */
        override fun opened(at: Instant?): Boolean {
            if (at != null && begun?.isBefore(at) == false) return false
            answers++
            rings = false
            return true
        }

        fun again(intent: Intent) = onNewIntent(intent)
    }

    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        answers = 0
        car.value = false
        rings = false
        begun = null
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

    /** What Android Auto sends for a tap on the card, and the phone's launcher for the icon: the same (measured, docs/58). */
    private fun launcher() =
        intent()
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(app.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** What a person does on the phone's screen. */
    private val touches =
        mapOf<String, (Screen) -> Unit>(
            "a finger" to { it.touch() },
            "a key" to { it.key(KeyEvent.KEYCODE_TAB) },
            "a click of TalkBack" to { it.button.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null) },
        )

    /** Opened by the launcher's intent, with an alert that rings or none: anew, and again while it was behind or in front. */
    private fun everyWay(
        may: Boolean?,
        alarm: Boolean = true,
        block: ActivityScenario<Screen>.(how: String) -> Unit,
    ) {
        fun before() {
            car.value = may
            answers = 0
            rings = alarm
            begun = null
        }
        before()
        opened(launcher()) { block("new") }
        for (from in listOf(Lifecycle.State.CREATED, Lifecycle.State.STARTED)) {
            car.value = true
            opened(launcher()) {
                moveToState(from)
                before()
                onActivity { it.again(launcher()) }
                moveToState(Lifecycle.State.RESUMED)
                block("again, from $from")
            }
        }
    }

    private fun carIs(may: Boolean?) {
        car.value = may
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun `in a car opening Sukrara never answers, and the first touch, key or click of TalkBack does`() {
        shadowOf(app.getSystemService(AccessibilityManager::class.java)).setEnabled(true)
        for ((touch, does) in touches) {
            for (alarm in listOf(true, false)) {
                everyWay(may = true, alarm) { how ->
                    assertEquals("$how: a tap in the car", 0, answers)
                    assertEquals("$how: it rings on", alarm, rings)
                    carIs(false)
                    assertEquals("$how: the car goes, but it was a car's all the same", 0, answers)
                    onActivity(does)
                    assertEquals("$how, $touch", 1, answers)
                    assertFalse("$how, $touch", rings)
                    onActivity(does)
                    assertEquals("$how, $touch: only the first", 1, answers)
                }
            }
        }
    }

    @Test fun `without a car it answers at once, as ever`() {
        for (alarm in listOf(true, false)) {
            everyWay(may = false, alarm) { how ->
                assertEquals(how, 1, answers)
                assertFalse(how, rings)
                onActivity { it.touch() }
                assertEquals(how, 1, answers)
            }
        }
    }

    @Test fun `not known yet, and then there is a car, it waits for a touch`() {
        shadowOf(app.getSystemService(AccessibilityManager::class.java)).setEnabled(true)
        for ((touch, does) in touches) {
            everyWay(may = null) { how ->
                assertEquals(how, 0, answers)
                carIs(true)
                assertEquals("$how: the car's own tap started the process", 0, answers)
                assertTrue(how, rings)
                carIs(false)
                assertEquals("$how: nor later", 0, answers)
                onActivity(does)
                assertEquals("$how, $touch", 1, answers)
            }
        }
    }

    @Test fun `not known yet, and then there is no car, the opening answers after all, once`() {
        for (alarm in listOf(true, false)) {
            everyWay(may = null, alarm) { how ->
                assertEquals(how, 0, answers)
                assertEquals(how, alarm, rings)
                carIs(false)
                assertEquals(how, 1, answers)
                assertFalse(how, rings)
                onActivity { it.touch() }
                assertEquals("$how: an alarm that starts under a finger isn't cut short", 1, answers)
            }
        }
    }

    @Test fun `an opening known late answers no alert that began meanwhile, and a touch does`() =
        everyWay(may = null, alarm = false) { how ->
            rings = true
            begun = Instant.now().plusSeconds(1)
            carIs(false)
            assertEquals(how, 0, answers)
            assertTrue(how, rings)
            onActivity { it.touch() }
            assertEquals(how, 1, answers)
        }

    @Test fun `an opening known late counts only while Sukrara is still in front`() =
        everyWay(may = null) { how ->
            // the alarm's page opens over it and closes, or the screen goes off and the alarm wakes it
            moveToState(Lifecycle.State.STARTED)
            moveToState(Lifecycle.State.RESUMED)
            carIs(false)
            assertEquals(how, 0, answers)
            assertTrue(how, rings)
            onActivity { it.touch() }
            assertEquals(how, 1, answers)
        }

    @Test fun `a touch before it is known answers, and the opening doesn't once more`() =
        everyWay(may = null) { how ->
            onActivity { it.touch() }
            assertEquals(how, 1, answers)
            carIs(false)
            assertEquals(how, 1, answers)
        }

    @Test fun `a tap on something of Sukrara's own answers in a car too, and one it sends by itself never`() {
        for (may in listOf(true, null)) {
            car.value = may
            answers = 0
            opened(launcher().putExtra(NavTargets.EXTRA_BY_PERSON, true)) {
                assertEquals("$may", 1, answers)
                moveToState(Lifecycle.State.STARTED)
                onActivity { it.again(launcher().putExtra(NavTargets.EXTRA_BY_PERSON, true)) }
                moveToState(Lifecycle.State.RESUMED)
                assertEquals("$may", 2, answers)
                moveToState(Lifecycle.State.STARTED)
                onActivity { it.again(launcher().byItself()) }
                moveToState(Lifecycle.State.RESUMED)
                carIs(false)
                assertEquals("a sensor the phone lies against", 2, answers)
            }
        }
    }

    @Test fun `Sukrara's own notifications, widgets and buttons say that a person tapped them, the launcher's intent doesn't`() {
        val own =
            mapOf(
                "a notification, an alarm's page" to AppActivities.launch(app),
                "a notification's button" to AppActivities.launch(app).setAction(NavTargets.ACTION_GLUCOSE),
                "a widget" to WidgetTap.intent(app, WidgetTap.OpenApp),
                "a pen's notification" to PenNotices.home(app),
                "a pen's page" to PenNotices.penPage(app, "1"),
            )
        for ((what, intent) in own) {
            assertTrue(what, intent.isByPerson)
            assertFalse(what, intent.isByItself)
        }
        val plain = app.packageManager.getLaunchIntentForPackage(app.packageName)
        assertEquals(MainActivity::class.java.name, plain?.component?.className)
        assertFalse("what Android Auto sends", plain.isByPerson)
        assertTrue("and to the letter what an alert's notification has, but for the mark", AppActivities.launch(app).filterEquals(plain))
    }

    private companion object {
        var answers = 0
        val car = MutableStateFlow<Boolean?>(false)

        /** An alarm rings on the phone, until it is answered. */
        var rings = false

        /** When the last alert began. */
        var begun: Instant? = null
    }
}

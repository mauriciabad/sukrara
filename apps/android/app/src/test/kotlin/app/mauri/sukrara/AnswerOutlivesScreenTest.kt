// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.debug.SyntheticSource
import app.mauri.sukrara.monitor.alerts.AlertRuntime
import app.mauri.sukrara.monitor.notify.AppActivities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant

/**
 * An answer to a very low counts although its screen goes before the alerts' turn comes (another ring is being proven, a post
 * hangs, the saved alerts are read): the phone was turned, and the screen made again doesn't answer a second time (#372). Without
 * it the followers are told that nobody answered. The real app and its graph, with the made-up sensor.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36], application = App::class)
class AnswerOutlivesScreenTest {
    /** Android Auto's side of `CarConnection`. */
    class Auto : ContentProvider() {
        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            args: Array<out String>?,
            sort: String?,
        ): Cursor {
            check(onScreen != FAILS) { "an Android Auto that fails" }
            return MatrixCursor(arrayOf("CarConnectionState")).apply { addRow(arrayOf(onScreen)) }
        }

        override fun getType(uri: Uri): String? = null

        override fun insert(
            uri: Uri,
            values: ContentValues?,
        ): Uri? = null

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            args: Array<out String>?,
        ) = 0

        override fun delete(
            uri: Uri,
            selection: String?,
            args: Array<out String>?,
        ) = 0
    }

    private val app: App = ApplicationProvider.getApplicationContext()
    private val running = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var front: ActivityController<MainActivity>? = null

    /** The wait for an answer, as saved. */
    private fun waiting(): JSONObject? =
        File(app.createDeviceProtectedStorageContext().filesDir, "state/alert_state.json")
            .takeIf { it.exists() }
            ?.let { runCatching { JSONObject(it.readText()) }.getOrNull() }
            ?.optJSONObject("machine")
            ?.optJSONObject("escalation")
            ?.takeIf { it.optString("id").isNotEmpty() }

    private fun answered() = waiting()?.optBoolean("answered") == true

    private fun until(what: () -> Boolean) = until(seconds = 15, what)

    private fun until(
        seconds: Long,
        what: () -> Boolean,
    ): Boolean {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            if (what()) return true
            Thread.sleep(20)
        }
        return false
    }

    /** The wearer at 45 mg/dL, and the very low has rung. */
    @Before fun veryLowIsUp() {
        onScreen = 0
        SyntheticSource.set(
            app,
            on = true,
            frozen = false,
            shift = SyntheticSource.shiftFor(Instant.now(), SyntheticSource.TROUGH_MINUTE),
            endsAt = null,
        )
        val graph = app.graph
        runBlocking { graph.source.update { SourceRecord.of(SourceSpec.YourSensor) } }
        assertTrue("ready", until { graph.unlocked.value && graph.ready.isCompleted })
        running.launch { graph.monitor.hubImpl.attach(requireNotNull(graph.monitor.source(SourceSpec.YourSensor))) }
        graph.alerts.attach(running)
        assertTrue("a very low waits for an answer", until { waiting() != null })
        assertFalse(answered())
    }

    @After fun tearDown() {
        // left in front it stays so for the next test class of this process: `StartGuard` counts the screens in front
        front?.pause()?.stop()?.destroy()
        running.cancel()
        app.graph.end()
    }

    private fun <A : Activity> turnedAtOnce(
        screen: Class<A>,
        intent: Intent,
    ) {
        // whatever else has the alerts' turn just then
        val turn =
            AlertRuntime::class.java
                .getDeclaredField("mutex")
                .apply { isAccessible = true }
                .get(app.graph.alerts.runtime) as Mutex
        runBlocking { turn.lock() }
        Robolectric.buildActivity(screen, intent).create().destroy()
        turn.unlock()
        assertTrue("the answer of ${screen.simpleName} counts", until(::answered))
    }

    @Test fun `a tap on the alert`() = turnedAtOnce(MainActivity::class.java, AppActivities.launch(app))

    /** What the phone's icon sends, and Android Auto for a tap on the music's card in the car. */
    private fun launcher() = requireNotNull(app.packageManager.getLaunchIntentForPackage(app.packageName))

    private fun opened(intent: Intent) {
        Robolectric.buildActivity(MainActivity::class.java, intent).create().destroy()
    }

    private fun carSays(state: Int) {
        onScreen = state
        app.sendBroadcast(Intent("androidx.car.app.connection.action.CAR_CONNECTION_UPDATED"))
    }

    private fun mayTap() = app.graph.car.port.carMayTap.value

    /** Opened by its icon and in front, while Android Auto can't say whether a car is there; [meanwhile], and then there is none. */
    private fun openedBeforeItIsKnown(meanwhile: () -> Unit = {}): MainActivity {
        Robolectric.setupContentProvider(Auto::class.java, "androidx.car.app.connection")
        assertTrue(until { mayTap() == false })
        carSays(FAILS)
        assertTrue("not known", until { mayTap() == null })
        val screen =
            Robolectric
                .buildActivity(MainActivity::class.java, launcher())
                .create()
                .start()
                .resume()
        front = screen
        assertFalse("not yet", until(seconds = 1, ::answered))
        meanwhile()
        carSays(0)
        assertTrue("no car", until { mayTap() == false })
        return screen.get()
    }

    @Test fun `known late to be a person's, the opening is an answer`() {
        openedBeforeItIsKnown()
        assertTrue(until(::answered))
    }

    @Test fun `known late, it is none once another alert has begun, and a touch is`() {
        val screen =
            openedBeforeItIsKnown {
                AlertRuntime::class.java
                    .getDeclaredField("begunAt")
                    .apply { isAccessible = true }
                    .set(app.graph.alerts.runtime, Instant.now())
            }
        assertFalse("nobody has seen that one", until(seconds = 2, ::answered))
        val now = SystemClock.uptimeMillis()
        screen.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 5f, 5f, 0))
        assertTrue("somebody is there", until(::answered))
    }

    /** SPEC §4 "The car's screen is not the phone", through everything between Android Auto's word and the alerts. */
    @Test fun `opened by its icon it is an answer, but not while a car may have done it`() {
        assertTrue("no car", until { mayTap() == false })
        Robolectric.setupContentProvider(Auto::class.java, "androidx.car.app.connection")
        carSays(PROJECTION)
        assertTrue("in the car", until { mayTap() == true })
        opened(launcher())
        assertFalse("a tap in the car", until(seconds = 2, ::answered))
        // the car has only just gone
        carSays(0)
        assertTrue(until { !app.graph.car.port.state.value.connected })
        opened(launcher())
        assertFalse("its last tap", until(seconds = 2, ::answered))
        opened(AppActivities.launch(app))
        assertTrue("a tap on the alert, on the phone", until(::answered))
    }

    @Test fun `without a car its icon is an answer`() {
        assertTrue("no car", until { app.graph.car.port.carMayTap.value == false })
        opened(launcher())
        assertTrue(until(::answered))
    }

    /** The page's own way to the alerts. An answer there would keep the followers from being told (#377). */
    @Test fun `Close on the alarm's page is none`() {
        val alerts = app.graph.alerts.runtime
        AlarmActivity.Ports.of(app.graph).close()
        val log = app.graph.data.diagLog
        assertTrue("it has come to the alerts", until { "an alarm's page: closed" in runBlocking { log.snapshot() } })
        // they do one thing at a time: by then *Close* is done
        var up: Boolean? = null
        running.launch { up = alerts.alertUp() }
        assertTrue(until { up != null })
        assertTrue("the very low stays", up == true)
        assertFalse("nobody has answered", answered())
    }

    @Test fun `the lengths of Mute`() =
        turnedAtOnce(
            MuteAlertActivity::class.java,
            Intent(app, MuteAlertActivity::class.java).putExtra(NavTargets.EXTRA_ALERT_KIND, AlertKind.VERY_LOW.wire),
        )

    private companion object {
        /** On a car's screen, in `CarConnection`'s words. */
        const val PROJECTION = 2
        const val FAILS = -1

        /** What [Auto] says. */
        @Volatile var onScreen = 0
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Activity
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.debug.SyntheticSource
import app.mauri.sukrara.monitor.alerts.AlertRuntime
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
    private val app: App = ApplicationProvider.getApplicationContext()
    private val running = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The wait for an answer, as saved. */
    private fun waiting(): JSONObject? =
        File(app.createDeviceProtectedStorageContext().filesDir, "state/alert_state.json")
            .takeIf { it.exists() }
            ?.let { runCatching { JSONObject(it.readText()) }.getOrNull() }
            ?.optJSONObject("machine")
            ?.optJSONObject("escalation")
            ?.takeIf { it.optString("id").isNotEmpty() }

    private fun answered() = waiting()?.optBoolean("answered") == true

    private fun until(what: () -> Boolean): Boolean {
        val end = System.nanoTime() + 15_000_000_000L
        while (System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            if (what()) return true
            Thread.sleep(20)
        }
        return false
    }

    /** The wearer at 45 mg/dL, and the very low has rung. */
    @Before fun veryLowIsUp() {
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

    @Test fun `a tap on the alert`() = turnedAtOnce(MainActivity::class.java, Intent(app, MainActivity::class.java))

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
}

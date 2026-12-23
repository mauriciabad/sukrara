// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor

import android.app.AlarmManager
import android.app.Application
import android.content.Intent
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.monitor.alerts.AlertsModule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The alarm that wakes the alert check is used up: ended before the check is done, the app is woken again in a minute. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = AlertCheckAgainTest.Host::class)
class AlertCheckAgainTest {
    /** Alerts don't run here, once [decided]; until then the app still reads its storage. */
    class Host :
        Application(),
        AlertsHost {
        val decided = CompletableDeferred<Unit>()

        override suspend fun awaitAlerts(): AlertsModule? {
            decided.await()
            return null
        }

        override val alertsNow: AlertsModule? = null
    }

    private val host: Host = ApplicationProvider.getApplicationContext()
    private val alarms = shadowOf(host.getSystemService(AlarmManager::class.java))

    private suspend fun until(count: Int) = withTimeout(5_000) { while (alarms.scheduledAlarms.size != count) delay(20) }

    @Test fun `an app that Android ends while it still reads has an alarm a minute away, and a finished check leaves none`() =
        runBlocking {
            AlertCheckReceiver().onReceive(host, Intent(AlertCheckReceiver.ACTION_CHECK))
            until(1)
            assertEquals(60.0, (alarms.scheduledAlarms.single().triggerAtMs - SystemClock.elapsedRealtime()) / 1000.0, 5.0)
            host.decided.complete(Unit)
            until(0)
        }

    @Test fun `a check that is cut off keeps its alarm`() =
        runTest {
            val again = mutableListOf<Boolean>()
            afterAlertCheck({ checkOrAgain({ again += it }) { awaitCancellation() } }) {}
            assertEquals(listOf(true), again)
            checkOrAgain({ again += it }) {}
            assertEquals(listOf(true, true, false), again)
        }
}

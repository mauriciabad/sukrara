// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.debug.SyntheticSource
import app.mauri.sukrara.monitor.MonitoringService
import app.mauri.sukrara.monitor.notify.NotificationIds
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * #370 on the app's own graph and service, a made-up sensor whose next reading is minutes away: with *Glucose on the lock
 * screen* off, the value goes as the screen goes off and is back after the unlock. Only what the service hears of the screen
 * and the unlock can do either.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36], application = WarmupNotificationTest.Host::class)
class KeptOffLockScreenTest {
    private val host: WarmupNotificationTest.Host = ApplicationProvider.getApplicationContext()
    private val posts = shadowOf(host.getSystemService(NotificationManager::class.java))
    private val keyguard = shadowOf(host.getSystemService(KeyguardManager::class.java))
    private val power = shadowOf(host.getSystemService(PowerManager::class.java))

    @After
    fun tearDown() = host.graph.end()

    private fun shown(): Notification? = posts.getNotification(NotificationIds.GLUCOSE)

    private fun title() = shown()?.extras?.getCharSequence(Notification.EXTRA_TITLE).toString()

    private fun hasValue() = VALUE.toString() in title()

    /**
     * The service hears of the screen on the main thread, which is this test's. Android's clock moves on only here: the
     * notification's posts are a second apart by it.
     */
    private suspend fun step() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        delay(20)
    }

    /** Longer than the second look after the screen comes on or an unlock (1.5 s). */
    private suspend fun aWhile(check: () -> Unit = {}) =
        repeat(100) {
            step()
            check()
        }

    private suspend fun await(
        what: String,
        there: () -> Boolean,
    ) = assertTrue("$what: ${title()}", withTimeoutOrNull(20_000) { while (!there()) step() } != null)

    /** The service with a value in its notification, and nothing left that posts it again by itself. */
    private suspend fun monitoring() {
        shadowOf(host.getSystemService(BluetoothManager::class.java).adapter).setEnabled(true)
        val graph = host.graph
        SyntheticSource.set(host, on = true, frozen = false, shift = 0, endsAt = null, every = 15, hours = 1, level = VALUE)
        graph.monitorReady.start()
        graph.ready.start()
        graph.ready.await()
        graph.data.settings.set(SurfaceSettings.LockScreen, false)
        graph.source.update { SourceRecord.of(SourceSpec.YourSensor) }
        Robolectric.buildService(MonitoringService::class.java).create()
        await("a value, private") { hasValue() && shown()?.visibility == Notification.VISIBILITY_PRIVATE }
        var before: Notification?
        do {
            before = shown()
            aWhile()
        } while (shown() !== before)
    }

    /** The phone is locked with its screen off, then its lock screen is lit (Robolectric tells of the screen itself). */
    private suspend fun lockedAndLit() {
        keyguard.setKeyguardLocked(true)
        power.turnScreenOn(false)
        await("the screen is off") { !hasValue() }
        power.turnScreenOn(true)
        aWhile { assertFalse("on the lock screen: ${title()}", hasValue()) }
    }

    /** System UI tells of it, which on a phone reaches only an exported receiver; Robolectric gives it to any. */
    private fun unlockIsTold() {
        val waiting = shadowOf(host).registeredReceivers.filter { it.intentFilter.hasAction(Intent.ACTION_USER_PRESENT) }
        assertTrue("${waiting.size} wait for the unlock", waiting.isNotEmpty())
        for (r in waiting) assertTrue("${r.broadcastReceiver}", r.flags and Context.RECEIVER_EXPORTED != 0)
        host.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
    }

    @Test
    fun `the value goes with the screen and is back with the unlock`() =
        runBlocking {
            monitoring()
            lockedAndLit()
            keyguard.setKeyguardLocked(false)
            unlockIsTold()
            await("unlocked") { hasValue() }
        }

    /** Android's lock takes a moment to end: the post that the unlock brings can still find the phone locked. */
    @Test
    fun `it is back also when Android still says locked as it tells of the unlock`() =
        runBlocking {
            monitoring()
            // a machine so busy that the second look comes first proves nothing: tried again
            assumeTrue((1..5).any { unlockedLate() })
            await("unlocked") { hasValue() }
        }

    /** The lock ends once the unlock has brought its post; whether that was well before the second look. */
    private suspend fun unlockedLate(): Boolean {
        lockedAndLit()
        val before = shown()
        val told = System.nanoTime()
        unlockIsTold()
        await("the unlock's own post") { shown() !== before }
        assertFalse("still locked: ${title()}", hasValue())
        keyguard.setKeyguardLocked(false)
        return Duration.ofNanos(System.nanoTime() - told) < Duration.ofSeconds(1)
    }

    private companion object {
        const val VALUE = 124
    }
}

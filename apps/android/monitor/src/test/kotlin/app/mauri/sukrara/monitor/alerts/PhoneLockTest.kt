// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36])
class PhoneLockTest {
    @Test
    fun theLockRuleIsLockedUnlessTheScreenIsOnWithoutTheLockScreen() {
        assertTrue("screen off", PhoneLock.locked(interactive = false, keyguard = false))
        assertTrue("the lock screen up", PhoneLock.locked(interactive = true, keyguard = true))
        assertFalse("in the person's hand", PhoneLock.locked(interactive = true, keyguard = false))
    }

    /** Robolectric gives every receiver every broadcast; a phone gives System UI's, the unlock, only to an exported one. */
    @Test
    fun anUnlockIsHeard() =
        runTest {
            val app: Application = ApplicationProvider.getApplicationContext()
            val keyguard = shadowOf(app.getSystemService(KeyguardManager::class.java))
            keyguard.setKeyguardLocked(true)
            val seen = mutableListOf<Boolean>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { PhoneLock(app).locked.collect { seen += it } }
            val receiver = shadowOf(app).registeredReceivers.single { it.intentFilter.hasAction(Intent.ACTION_USER_PRESENT) }
            assertTrue(receiver.flags and Context.RECEIVER_EXPORTED != 0)
            keyguard.setKeyguardLocked(false)
            app.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
            shadowOf(app.mainLooper).idle()
            runCurrent()
            assertEquals(listOf(true, false), seen)
        }

    /** The message can come while Android still says that the phone is locked. */
    @Test
    fun anUnlockThatAndroidSaysLateIsHeard() =
        runTest {
            val app: Application = ApplicationProvider.getApplicationContext()
            val keyguard = shadowOf(app.getSystemService(KeyguardManager::class.java))
            keyguard.setKeyguardLocked(true)
            val seen = mutableListOf<Boolean>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { PhoneLock(app).locked.collect { seen += it } }
            app.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
            shadowOf(app.mainLooper).idle()
            runCurrent()
            assertEquals(listOf(true), seen)
            keyguard.setKeyguardLocked(false)
            advanceTimeBy(PhoneLock.UNLOCK_SETTLE_MS + 1)
            assertEquals(listOf(true, false), seen)
        }
}

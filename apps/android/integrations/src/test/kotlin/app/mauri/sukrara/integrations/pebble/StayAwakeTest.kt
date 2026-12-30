// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class StayAwakeTest {
    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun thePhoneIsHeldAwakeUntilClosedAndNeverForLong() {
        val one = stayAwake(context)
        val lock = ShadowPowerManager.getLatestWakeLock()
        val other = stayAwake(context)
        assertTrue(lock.isHeld)
        one.close()
        assertFalse(lock.isHeld)
        assertTrue("each its own", ShadowPowerManager.getLatestWakeLock().isHeld)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(31))
        assertFalse("nobody closed it", ShadowPowerManager.getLatestWakeLock().isHeld)
        other.close()
        one.close()
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.notify

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.monitor.pumpcare.AndroidSetCarePresenter
import app.mauri.sukrara.monitor.pumpcare.SetNotice
import app.mauri.sukrara.monitor.sensorend.AndroidSensorEndPresenter
import app.mauri.sukrara.monitor.sensorend.SensorNotice
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowNotificationManager
import java.util.concurrent.TimeUnit

/**
 * A notice that is taken back while it is being posted stays away: a post holds no lock ([SoundGap], #367), so *Changed now*, or
 * readings that come back after *Sensor ended*, may land in the middle of it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [NoticeTakenBackTest.BusyAndroid::class])
class NoticeTakenBackTest {
    /** Runs [during] while Android takes a post. */
    @Implements(NotificationManager::class)
    class BusyAndroid : ShadowNotificationManager() {
        @Implementation
        public override fun notify(
            tag: String?,
            id: Int,
            notification: Notification,
        ) {
            taken += id
            during(id)
            super.notify(tag, id, notification)
        }
    }

    private val ctx: Application = ApplicationProvider.getApplicationContext()
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val set = AndroidSetCarePresenter(ctx)
    private val sensor = AndroidSensorEndPresenter(ctx)

    @Before fun setUp() {
        ctx.applicationInfo.icon = android.R.drawable.star_on
        Channels.create(ctx)
    }

    @After fun tearDown() {
        during = {}
        taken.clear()
    }

    private fun up() = nm.activeNotifications.map { it.id }

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(5, TimeUnit.SECONDS)

    private fun post(build: () -> Notification.Builder) =
        NotificationGroups.post(ctx, NotificationIds.SET_NO_DAYS, Channels.PUMP_CARE, build)

    private fun plain() = Notification.Builder(ctx, Channels.PUMP_CARE).setSmallIcon(android.R.drawable.star_on)

    @Test fun `while it is written, it is never posted`() {
        post { plain().also { NotificationGroups.cancel(ctx, NotificationIds.SET_NO_DAYS, NotificationGroups.Group.INFO) } }
        settle()
        assertEquals(emptyList<Int>(), taken)
    }

    @Test fun `while Android takes it, it goes again and so does its group's summary`() {
        during = { if (it == NotificationIds.SET_NO_DAYS) set.cancel(SetNotice.NO_DAYS) }
        set.askSet()
        settle()
        assertTrue("$taken", NotificationIds.SET_NO_DAYS in taken)
        assertEquals(emptyList<Int>(), up())
    }

    @Test fun `while it waits its turn to sound, it never comes`() {
        set.askSet()
        set.cancel(SetNotice.NO_DAYS)
        settle()
        assertEquals(emptyList<Int>(), taken)
    }

    @Test fun `sensor ended, as the readings come back`() {
        during = { if (it == NotificationIds.SENSOR_ENDED) sensor.cancel(SensorNotice.ENDED) }
        sensor.ended()
        settle()
        assertTrue("$taken", NotificationIds.SENSOR_ENDED in taken)
        assertEquals(emptyList<Int>(), up())
    }

    @Test fun `one posted anew meanwhile comes in its turn`() {
        var again = true
        post {
            if (again) {
                again = false
                post { plain().setContentTitle("new") }
            }
            plain().setContentTitle("old")
        }
        settle()
        val shown = nm.activeNotifications.single { it.id == NotificationIds.SET_NO_DAYS }.notification
        assertEquals("new", shown.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
    }

    private companion object {
        var during: (Int) -> Unit = {}
        val taken = mutableListOf<Int>()
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.NotificationIds
import app.mauri.sukrara.monitor.notify.fullScreenAllowed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** *Sensor ended* on a phone that doesn't read your own glucose (SPEC §10), as Android gets it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36])
class SensorEndedNotificationTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val nm = app.getSystemService(NotificationManager::class.java)
    private val notifier = AlertNotifier(app)

    @Before fun setUp() {
        // a library test has no launcher icon; the notifier uses the app's
        app.applicationInfo.icon = android.R.drawable.star_on
    }

    private fun posted(): Notification? = nm.activeNotifications.firstOrNull { it.id == NotificationIds.SENSOR_ENDED_THERE }?.notification

    @Test fun `it says whose sensor ended, on no data's channel, with nothing to press, until a swipe`() {
        AlertChannels.ensure(app)
        // the glucose notification says it too, silently: this one stays all the same
        nm.notify(
            NotificationIds.GLUCOSE,
            Notification.Builder(app, Channels.GLUCOSE).setSmallIcon(android.R.drawable.star_on).build(),
        )
        notifier.showSensorEnded("Ana", sure = true, alarm = false, silent = false)
        val n = posted()!!
        assertEquals("Sensor ended", n.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("No readings until a new sensor starts.", n.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals("Ana", n.extras.getCharSequence(Notification.EXTRA_SUB_TEXT).toString())
        assertEquals(AlertChannels.id(app, AlertKind.NO_DATA, alarm = false), n.channelId)
        assertEquals("it sounds", Notification.GROUP_ALERT_ALL, n.groupAlertBehavior)
        assertNull("no Replace sensor: it is started where it is read", n.actions)
        assertNotNull("a swipe is told", n.deleteIntent)
        assertEquals("it stays", 0, n.timeoutAfter)
        assertNull(n.fullScreenIntent)
        notifier.clearSensorEnded()
        assertNull(posted())
    }

    /** A parent asleep wakes as with no data: alarm volume, the person's Do Not Disturb choice, full screen. */
    @Test fun `like an alarm where no data is, and without sound where it is off`() {
        notifier.showSensorEnded(null, sure = true, alarm = true, silent = false)
        val loud = posted()!!
        assertEquals(AlertChannels.id(app, AlertKind.NO_DATA, alarm = true), loud.channelId)
        assertEquals(nm.fullScreenAllowed, loud.fullScreenIntent != null)
        notifier.showSensorEnded(null, sure = true, alarm = true, silent = true)
        assertEquals(Notification.GROUP_ALERT_SUMMARY, posted()!!.groupAlertBehavior)
        assertNull(posted()!!.fullScreenIntent)
        notifier.showSensorEnded(null, sure = true, alarm = null, silent = false)
        assertEquals(Channels.SENSOR, posted()!!.channelId)
        assertEquals(Notification.GROUP_ALERT_SUMMARY, posted()!!.groupAlertBehavior)
    }

    /** #370: as the page does, the event without whose it is. */
    @Test fun `with glucose kept off the lock screen a locked phone reads only that it ended`() {
        AlertNotifier(app, onLockScreen = { false }).showSensorEnded("Ana", sure = true, alarm = true, silent = false)
        val n = posted()!!
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
        assertEquals(
            "Sensor ended",
            n.publicVersion.extras
                .getCharSequence(Notification.EXTRA_TITLE)
                .toString(),
        )
        assertNull(n.publicVersion.extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
    }

    @Test fun `not sure, it claims nothing`() {
        notifier.showSensorEnded(null, sure = false, alarm = false, silent = false)
        assertEquals("No readings", posted()!!.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
    }
}

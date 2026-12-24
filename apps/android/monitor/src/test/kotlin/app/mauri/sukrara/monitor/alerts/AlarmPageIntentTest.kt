// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.monitor.notify.NotificationIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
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

/**
 * What the full-screen intent of each of the three notifications that have one opens (#368): the alarm's own page, never the
 * app, which can't show over the lock screen; and their tap still opens the app. On a phone where Android allows it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [AlarmPageIntentTest.FullScreenAllowed::class])
class AlarmPageIntentTest {
    @Implements(NotificationManager::class)
    class FullScreenAllowed : ShadowNotificationManager() {
        @Implementation
        fun canUseFullScreenIntent(): Boolean = true
    }

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val notifier = AlertNotifier(ctx)
    private val settings = AlertSettings().let { it.withRule(AlertKind.LOW, it.rule(AlertKind.LOW).copy(on = true, alarm = true)) }

    @Before fun setUp() {
        ctx.applicationInfo.icon = android.R.drawable.star_on
        AlertChannels.ensure(ctx)
    }

    private fun low() = Firing(AlertKind.LOW, "e-low", 1, AlertReading(t = 1_000, mgdl = 62, rate = -2.5), threshold = 70.0, at = 1_000)

    private fun posted(id: Int): Notification = nm.activeNotifications.single { it.id == id }.notification

    private fun check(
        n: Notification,
        kind: String,
        title: String,
    ) {
        val page = shadowOf(n.fullScreenIntent)
        val intent = page.savedIntent
        assertTrue(page.isActivityIntent)
        assertEquals(NavTargets.ACTION_ALARM, intent.action)
        assertEquals("only Sukrara's own page", ComponentName(ctx.packageName, NavTargets.ALARM_ACTIVITY), intent.component)
        assertEquals(kind, intent.getStringExtra(NavTargets.EXTRA_ALERT_KIND))
        assertEquals(title, intent.getStringExtra(NavTargets.EXTRA_ALARM_TITLE))
        assertTrue(page.flags and PendingIntent.FLAG_IMMUTABLE != 0)
        assertEquals("a tap opens the app", Intent.ACTION_MAIN, shadowOf(n.contentIntent).savedIntent.action)
    }

    @Test fun `an alert that rings like an alarm opens the alarm's page`() {
        notifier.show(low(), settings, silent = false, who = null, relaxedMin = 0)
        check(posted(AlertNotifier.idOf(AlertKind.LOW.group)), "low", "Low")
        notifier.show(low(), settings, silent = true, who = null, relaxedMin = 0)
        assertNull("an update opens nothing", posted(AlertNotifier.idOf(AlertKind.LOW.group)).fullScreenIntent)
    }

    @Test fun `so does the plain one that stands in for it`() {
        notifier.showPlain(low(), settings, silent = false, who = null)
        check(posted(AlertNotifier.idOf(AlertKind.LOW.group)), "low", "Low")
    }

    @Test fun `and a sensor that ended`() {
        notifier.showSensorEnded("Ana", sure = true, alarm = true, silent = false)
        check(posted(NotificationIds.SENSOR_ENDED_THERE), "sensor_ended", "Sensor ended")
    }

    @Test fun `two alarms never share one intent`() {
        notifier.show(low(), settings, silent = false, who = null, relaxedMin = 0)
        notifier.showSensorEnded("Ana", sure = true, alarm = true, silent = false)
        assertNotEquals(
            posted(AlertNotifier.idOf(AlertKind.LOW.group)).fullScreenIntent,
            posted(NotificationIds.SENSOR_ENDED_THERE).fullScreenIntent,
        )
    }

    /** #370: the value was there for whoever looks at the locked phone, for as long as the alarm rang. */
    @Test fun `with glucose kept off the lock screen a locked phone reads the alert's name only`() {
        for (hides in listOf<() -> Boolean>({ false }, { error("not read yet") })) {
            val off = AlertNotifier(ctx, onLockScreen = hides)
            val shows =
                listOf<(AlertNotifier) -> Unit>(
                    { it.show(low(), settings, silent = false, who = "Ana", relaxedMin = 0) },
                    { it.showPlain(low(), settings, silent = false, who = "Ana") },
                )
            for (show in shows) {
                show(notifier)
                val open = posted(AlertNotifier.idOf(AlertKind.LOW.group))
                assertEquals("on: as it was", Notification.VISIBILITY_PUBLIC, open.visibility)
                show(off)
                val n = posted(AlertNotifier.idOf(AlertKind.LOW.group))
                assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
                val locked = n.publicVersion.extras
                assertEquals("Low", locked.getCharSequence(Notification.EXTRA_TITLE).toString())
                assertEquals(
                    "no value, no name",
                    listOf(null, null, null),
                    listOf(Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT, Notification.EXTRA_SUB_TEXT).map(locked::getCharSequence),
                )
                assertTrue("the value once unlocked", "62" in n.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
                assertEquals(
                    "it rings and opens the page the same",
                    listOf(open.channelId, open.category, open.groupAlertBehavior, open.flags, open.fullScreenIntent),
                    listOf(n.channelId, n.category, n.groupAlertBehavior, n.flags, n.fullScreenIntent),
                )
            }
        }
    }

    @Test fun `the page says what the notification says, and offers a treatment where one can be logged`() {
        val log = AlertNotifier(ctx, canLog = { true })
        val up = AlertsUp.Alert(low(), settings, who = "Ana", relaxedMin = 0)
        val page = log.alarmUp(up, now = 1_030)
        assertEquals("Low", page.title)
        assertNull("the card shows the value", page.body)
        assertEquals("Ana", page.who)
        assertTrue(page.alarm && page.treatment && page.rangeSaid && page.mutes)
        assertEquals(false, notifier.alarmUp(up, now = 1_030).treatment)
        val ended = notifier.alarmUp(AlertsUp.Ended("Ana", sure = true, alarm = true))
        assertEquals("Sensor ended" to "No readings until a new sensor starts.", ended.title to ended.body)
        assertEquals(false, ended.mutes)
    }

    /** docs/56: the card on the page shows another number, or none, so the low that the Dexcom app shows is said in words. */
    @Test fun `a low that isn't the card's number is said in the page's own words`() {
        val unsure = low().copy(unsure = true)
        val still = low().copy(unsure = false, still = true)
        for (firing in listOf(unsure, still)) {
            val page = notifier.alarmUp(AlertsUp.Alert(firing, settings, who = null, relaxedMin = 0), now = 2_000)
            assertTrue(page.aside)
            assertTrue(page.body, "check with a meter" in page.body!!)
        }
    }
}

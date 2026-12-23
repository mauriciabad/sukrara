// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.sensorend

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.monitor.AlertCheckReceiver
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.NotificationGroups
import app.mauri.sukrara.monitor.notify.NotificationIds
import app.mauri.sukrara.monitor.notify.WarmupCountdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The two sensor countdowns as Android gets them (Robolectric, API 36.0: no promotion, the plain ongoing post). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SensorCountdownNotificationTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val presenter by lazy { AndroidSensorEndPresenter(ctx) }
    private val now = 1_800_000_000L

    @Before fun setUp() {
        ctx.applicationInfo.icon = android.R.drawable.star_on
        val main = ComponentName(ctx.packageName, "app.mauri.sukrara.MainActivity")
        val pm = shadowOf(ctx.packageManager)
        pm.addActivityIfNotPresent(main)
        pm.addIntentFilterForActivity(main, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        Channels.create(ctx) // as the app does: the silent countdown channel posts at once
    }

    private fun posted(notice: SensorNotice) = shadowOf(nm).getNotification(AndroidSensorEndPresenter.id(notice))

    /**
     * #156: a countdown and the glucose notification both ungrouped end up in Android's automatic bundle, so the
     * countdowns are in Sukrara's info group with its summary; the glucose notification stays the one ungrouped.
     */
    @Test fun `both countdowns are in the info group with its summary`() {
        presenter.countdown(end = now + 5 * 3600, hours = 8, now = now, promote = false)
        presenter.warmup(start = now - 600, warmupEnd = now + 3000, now = now, waiting = false)
        val info = NotificationGroups.Group.INFO
        assertEquals(info.key, posted(SensorNotice.COUNTDOWN).group)
        assertEquals(info.key, posted(SensorNotice.WARMUP).group)
        val summary = shadowOf(nm).getNotification(NotificationIds.INFO_SUMMARY)
        assertEquals(info.key, summary.group)
        assertTrue(shadowOf(nm).allNotifications.none { it.group == null })

        presenter.cancel(SensorNotice.COUNTDOWN)
        presenter.cancel(SensorNotice.WARMUP)
        // no child left: the summary goes too (alone it would count as ungrouped)
        assertFalse(shadowOf(nm).activeNotifications.any { it.id == NotificationIds.INFO_SUMMARY })
    }

    /** #344: one notification for the warm-up. Its own goes once the glucose notification has it, and comes where it can't. */
    @Test fun `the warm-up is in the glucose notification, a notification of its own only where that can't show it`() {
        var can = false
        val carried = mutableListOf<WarmupCountdown?>()
        val p =
            AndroidSensorEndPresenter(ctx) {
                carried += it
                can && it != null
            }

        fun own() = shadowOf(nm).activeNotifications.count { it.id != NotificationIds.GLUCOSE }

        fun warmup() = p.warmup(start = now - 600, warmupEnd = now + 3000, now = now, waiting = false)
        warmup()
        assertEquals("monitoring isn't running: its own and the group's summary", 2, own())
        can = true
        warmup()
        assertEquals(0, own())
        assertEquals(WarmupCountdown(now + 3000, 166), carried.last())
        p.warmup(start = now - 3660, warmupEnd = now - 60, now = now, waiting = true)
        assertEquals(1000, carried.last()?.perMille)
        assertEquals(0, own())
        // off in Android, wherever it shows
        nm.createNotificationChannel(NotificationChannel(Channels.SENSOR_COUNTDOWN, "c", NotificationManager.IMPORTANCE_NONE))
        val before = carried.size
        warmup()
        assertEquals(listOf(null), carried.drop(before))
        p.cancel(SensorNotice.WARMUP)
        assertEquals(null, carried.last())
    }

    /** #140: the end countdown's bar fills toward the end, and it goes by itself before it (never a timer below zero). */
    @Test fun `the end countdown fills toward the end and times out before it`() {
        val now = System.currentTimeMillis() / 1000
        val end = now + 6 * 3600
        presenter.countdown(end, hours = 8, now = now, promote = false)
        val n = posted(SensorNotice.COUNTDOWN)
        assertTrue("before the end: ${n.timeoutAfter}", n.timeoutAfter in 6 * 3600_000L - 60_000..6 * 3600_000L - 20_000)
        val style = Notification.Builder.recoverBuilder(ctx, n).style as Notification.ProgressStyle
        assertEquals(250, style.progress) // 2 h of 8 gone
    }

    /** #343: past the end the same notification has no timer, no end of its own and an indeterminate bar. */
    @Test fun `past the end the countdown's notification says since when, with an indeterminate bar`() {
        val now = System.currentTimeMillis() / 1000
        val end = now - 9 * 60
        presenter.countdown(now + 60, hours = 8, now = now, promote = false)
        presenter.pastEnd(end, now, promote = true)
        val n = posted(SensorNotice.COUNTDOWN)
        assertEquals(0L, n.timeoutAfter)
        assertFalse(n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertEquals(end * 1000, n.`when`)
        assertEquals("−9m", n.shortCriticalText)
        assertEquals("Readings can stop at any moment", n.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertTrue(
            n.extras
                .getCharSequence(Notification.EXTRA_TITLE)
                .toString()
                .startsWith("Sensor past its end since "),
        )
        assertTrue((Notification.Builder.recoverBuilder(ctx, n).style as Notification.ProgressStyle).isProgressIndeterminate)
        assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT != 0)
    }

    /**
     * #343: with the shade open the timer went on to −00:01, −00:02 until the past-end text came. Its last minute has none, so
     * whatever comes late leaves a title that is still right.
     */
    @Test fun `a countdown's last minute has no timer`() {
        fun timer(n: Notification) = n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)

        fun swipe(n: Notification) = shadowOf(n.deleteIntent).savedIntent.action
        val now = System.currentTimeMillis() / 1000
        presenter.countdown(now + 61, hours = 8, now = now, promote = true)
        val counting = posted(SensorNotice.COUNTDOWN)
        assertTrue(timer(counting))
        assertEquals(AlertCheckReceiver.ACTION_COUNTDOWN_DISMISSED, swipe(counting))
        presenter.countdown(now + 61, hours = 8, now = now + 1, promote = true)
        val last = posted(SensorNotice.COUNTDOWN)
        assertFalse(timer(last))
        assertEquals("nothing takes it away before the end's own text", 0L, last.timeoutAfter)
        assertEquals("so only a swipe does", AlertCheckReceiver.ACTION_PAST_END_DISMISSED, swipe(last))
        assertEquals("1m", last.shortCriticalText)

        presenter.warmup(start = now - 3539, warmupEnd = now + 61, now = now, waiting = false)
        assertTrue(timer(posted(SensorNotice.WARMUP)))
        presenter.warmup(start = now - 3539, warmupEnd = now + 61, now = now + 1, waiting = false)
        assertFalse(timer(posted(SensorNotice.WARMUP)))
        assertEquals("1m", posted(SensorNotice.WARMUP).shortCriticalText)
    }

    /** The glucose notification hears of the last minute even when its bar stands where it was. */
    @Test fun `the carried warm-up says when its timer goes`() {
        val carried = mutableListOf<WarmupCountdown?>()
        val p =
            AndroidSensorEndPresenter(ctx) {
                carried += it
                true
            }
        p.warmup(start = now - 3539, warmupEnd = now + 61, now = now, waiting = false)
        p.warmup(start = now - 3539, warmupEnd = now + 61, now = now + 1, waiting = false)
        assertEquals(listOf(true, false), carried.map { it?.timed })
    }

    @Test fun `the warm-up countdown has no timeout`() {
        presenter.warmup(start = now - 600, warmupEnd = now + 3000, now = now, waiting = false)
        assertEquals(0L, posted(SensorNotice.WARMUP).timeoutAfter)
    }
}

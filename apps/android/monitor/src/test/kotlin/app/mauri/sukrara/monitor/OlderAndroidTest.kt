// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.NotificationIcon
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.designsystem.platform.PhoneVersion
import app.mauri.sukrara.monitor.alerts.AlertChannels
import app.mauri.sukrara.monitor.alerts.AlertHaptics
import app.mauri.sukrara.monitor.alerts.AlertNotifier
import app.mauri.sukrara.monitor.notify.LiveNotificationContent
import app.mauri.sukrara.monitor.notify.NotificationPrefs
import app.mauri.sukrara.monitor.notify.WarmupCountdown
import app.mauri.sukrara.monitor.sensorend.AndroidSensorEndPresenter
import app.mauri.sukrara.monitor.sensorend.SensorNotice
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/**
 * What only an older phone gets (#371): the forms that stand in for Android 14's to 16's calls. Lint finds those calls, not
 * what stands in for them, so that runs here on Android 13.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OlderAndroidTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val now = Instant.parse("2026-01-15T12:00:00Z")

    @Before fun setUp() {
        ctx.applicationInfo.icon = android.R.drawable.star_on
        AlertChannels.ensure(ctx)
    }

    private fun build(
        prefs: NotificationPrefs,
        sensor: SensorState = SensorState.Active(null),
        mgdl: Int? = 138,
    ): Notification {
        val reading = mgdl?.let { Reading(now.minusSeconds(30), it, 1.2, SourceId.Libre3) }
        val state =
            GlucoseState.Initial.copy(
                spec = SourceSpec.YourSensor,
                latest = reading,
                recent = listOfNotNull(reading),
                sensor = sensor,
                monitoringStartedAt = now - Duration.ofHours(1),
            )
        return LiveNotification(ctx).build(LiveNotificationContent.from(state, now, LiveNotification::face, prefs), now)
    }

    @Test fun `every alert channel exists and vibrates in its own rhythm`() {
        for (kind in AlertKind.entries) {
            for (alarm in listOf(true, false)) {
                val channel = nm.getNotificationChannel(AlertChannels.id(ctx, kind, alarm))
                assertNotNull("$kind alarm=$alarm", channel)
                assertTrue(channel.shouldVibrate())
                assertArrayEquals(AlertHaptics.pattern(kind), channel.vibrationPattern)
                assertEquals(AlertChannels.soundUri(ctx, kind), channel.sound)
            }
        }
    }

    @Test fun `an alarm opens full screen, nothing to allow first`() {
        val low = AlertSettings().let { it.withRule(AlertKind.LOW, it.rule(AlertKind.LOW).copy(on = true, alarm = true)) }
        val firing = Firing(AlertKind.LOW, "e-low", 1, AlertReading(t = 1_000, mgdl = 62, rate = -2.5), threshold = 70.0, at = 1_000)
        AlertNotifier(ctx).show(firing, low, silent = false, who = null, relaxedMin = 0)
        val n = shadowOf(nm).getNotification(AlertNotifier.idOf(AlertKind.LOW.group))
        assertNotNull(n.fullScreenIntent)
        assertEquals(Notification.CATEGORY_ALARM, n.category)
    }

    @Test fun `the Live Update is a plain notification, first in the shade, with the value in its title`() {
        assertFalse(PhoneVersion.hasLiveUpdates)
        val n = build(NotificationPrefs(chip = true, icon = NotificationIcon.ValueTrend))
        assertTrue(n.extras.getBoolean(Notification.EXTRA_COLORIZED))
        assertTrue(
            n.extras
                .getCharSequence(Notification.EXTRA_TITLE)
                .toString()
                .contains("138"),
        )
    }

    /** Android 14 lets a person swipe an ongoing notification; before it the countdown's swipe needs one that isn't. */
    @Test fun `a sensor countdown of its own can be swiped away`() {
        val main = ComponentName(ctx.packageName, "app.mauri.sukrara.MainActivity")
        val pm = shadowOf(ctx.packageManager)
        pm.addActivityIfNotPresent(main)
        pm.addIntentFilterForActivity(main, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        AndroidSensorEndPresenter(ctx).countdown(end = now.epochSecond + 5 * 3600, hours = 8, now = now.epochSecond, promote = true)
        val n = shadowOf(nm).getNotification(AndroidSensorEndPresenter.id(SensorNotice.COUNTDOWN))
        assertEquals(0, n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_NO_CLEAR))
        assertNotNull(n.deleteIntent)
        assertEquals(1000, n.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
    }

    @Test fun `the warm-up shows the plain progress bar`() {
        val prefs =
            NotificationPrefs(
                chip = false,
                icon = NotificationIcon.ValueTrend,
                warmup = WarmupCountdown(now.epochSecond + 1800, 460),
            )
        val n = build(prefs, SensorState.WarmingUp(now.plusSeconds(1800)), mgdl = null)
        assertEquals(1000, n.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertEquals(460, n.extras.getInt(Notification.EXTRA_PROGRESS))
        assertTrue(n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
    }
}

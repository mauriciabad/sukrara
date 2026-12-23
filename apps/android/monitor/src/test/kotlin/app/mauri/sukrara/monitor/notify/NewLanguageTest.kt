// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.notify

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.monitor.pumpcare.AndroidSetCarePresenter
import app.mauri.sukrara.monitor.sensorend.AndroidSensorEndPresenter
import app.mauri.sukrara.monitor.sensorend.ReminderText
import app.mauri.sukrara.monitor.sensorend.SensorNotice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/** #343: the live update stayed English after Sukrara was set to Spanish. Every info notice goes through one place that says it again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en")
class NewLanguageTest {
    private val ctx: Application = ApplicationProvider.getApplicationContext()
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val sensor = AndroidSensorEndPresenter(ctx)
    private val set = AndroidSetCarePresenter(ctx)
    private val now = System.currentTimeMillis() / 1000

    @Before fun setUp() {
        ctx.applicationInfo.icon = android.R.drawable.star_on
        val main = ComponentName(ctx.packageName, "app.mauri.sukrara.MainActivity")
        val pm = shadowOf(ctx.packageManager)
        pm.addActivityIfNotPresent(main)
        pm.addIntentFilterForActivity(main, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        Channels.create(ctx)
    }

    private fun up(id: Int): Notification? = nm.activeNotifications.firstOrNull { it.id == id }?.notification

    private fun title(id: Int) =
        up(id)
            ?.extras
            ?.getCharSequence(Notification.EXTRA_TITLE)
            ?.toString()
            .orEmpty()

    /** What would sound waits its turn first ([SoundGap]). */
    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(5, TimeUnit.SECONDS)

    private fun spanish() {
        RuntimeEnvironment.setQualifiers("+es")
        NotificationGroups.retell(ctx)
    }

    @Test fun `every notice that is up says the same in the new language, without a sound`() {
        sensor.pastEnd(end = now - 9 * 60, now = now, promote = true)
        sensor.remind(end = now + 86_400, now = now, text = ReminderText.ENDS)
        set.remind(start = now - 3 * 86_400, type = null, pod = false, left = 0, name = null)
        settle()
        val live = AndroidSensorEndPresenter.id(SensorNotice.COUNTDOWN)
        val ids = listOf(live, NotificationIds.SENSOR, NotificationIds.SET_REMINDER)
        val english = ids.map(::title)
        val at = ids.map { up(it)!!.`when` }
        assertTrue(english.toString(), english.first().startsWith("Sensor past its end since "))

        spanish()
        val said = ids.map(::title)
        assertTrue(said.toString(), said.first().startsWith("Sensor en tiempo extra desde "))
        ids.indices.forEach { assertFalse("still ${english[it]}", said[it] == english[it] || said[it].isEmpty()) }
        assertEquals(
            "Las lecturas pueden parar en cualquier momento",
            up(live)!!.extras.getCharSequence(Notification.EXTRA_TEXT).toString(),
        )
        assertEquals("−9 min", up(live)!!.shortCriticalText)
        assertEquals("the time each had", at, ids.map { up(it)!!.`when` })
        ids.forEach { assertTrue("$it is silent", up(it)!!.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0) }
    }

    @Test fun `one swiped away, cancelled or still to come isn't brought up`() {
        sensor.pastEnd(end = now - 60, now = now, promote = false)
        set.remind(start = now - 3 * 86_400, type = null, pod = false, left = 0, name = null)
        sensor.remind(end = now + 86_400, now = now, text = ReminderText.ENDS)
        settle()
        nm.cancel(NotificationIds.SET_REMINDER) // a swipe
        sensor.cancel(SensorNotice.REMINDER)
        spanish()
        assertEquals(null, up(NotificationIds.SET_REMINDER))
        assertEquals(null, up(NotificationIds.SENSOR))
        // one that waits for its turn is worded as it is posted
        set.askSet()
        RuntimeEnvironment.setQualifiers("+en")
        settle()
        assertEquals(
            "en",
            ctx.resources.configuration.locales[0]
                .language,
        )
        assertEquals(ctx.getString(app.mauri.sukrara.monitor.R.string.set_no_days_title), title(NotificationIds.SET_NO_DAYS))
    }

    @Test fun `a timeout goes on, it doesn't start again`() {
        sensor.countdown(end = now + 3600, hours = 8, now = now, promote = false)
        val id = AndroidSensorEndPresenter.id(SensorNotice.COUNTDOWN)
        val before = up(id)!!.timeoutAfter
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.MINUTES)
        spanish()
        assertEquals(before - 60_000, up(id)!!.timeoutAfter)
        assertTrue(title(id), title(id).startsWith("El sensor termina a las "))
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.pm.PackageManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LinkUpdate
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.monitor.LiveNotification
import app.mauri.sukrara.monitor.alerts.AlertChannels
import app.mauri.sukrara.monitor.alerts.AlertNotifier
import app.mauri.sukrara.monitor.notify.LiveNotificationContent
import app.mauri.sukrara.monitor.notify.LiveNotificationContent.Target
import app.mauri.sukrara.monitor.pumpcare.AndroidSetCarePresenter
import app.mauri.sukrara.monitor.service.AndroidStoppedNotice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
import java.time.Duration
import java.time.Instant

/**
 * Whatever a notification of Sukrara's opens is there (#368): each intent as it is really posted, looked up as Android does
 * in the app's own merged manifest. An alarm's page was once checked from both sides apart, the intent in one test and the
 * manifest in another, and Android found nothing to open.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36], application = Application::class, shadows = [AlarmIntentsTest.FullScreenAllowed::class])
class AlarmIntentsTest {
    @Implements(NotificationManager::class)
    class FullScreenAllowed : ShadowNotificationManager() {
        @Implementation(minSdk = 34)
        fun canUseFullScreenIntent(): Boolean = true
    }

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val nm = app.getSystemService(NotificationManager::class.java)
    private val notifier = AlertNotifier(app, canLog = { true }, followUpdate = { LinkUpdate.ThisApp }, onLockScreen = { false })

    @Before fun setUp() = AlertChannels.ensure(app)

    private fun alarm(kind: AlertKind) = AlertSettings().let { it.withRule(kind, it.rule(kind).copy(on = true, alarm = true)) }

    private fun firing(kind: AlertKind) =
        Firing(kind, "e-${kind.wire}", 1, AlertReading(t = 1_000, mgdl = 50, rate = -2.0), threshold = 55.0, at = 1_000)

    /** The one notification up (its group's summary aside), which is then taken away. */
    private fun posted(): Notification {
        // a notice that sounds waits its turn after an alert's sound (SoundGap)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        val n = nm.activeNotifications.single { it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }.notification
        nm.cancelAll()
        return n
    }

    /** The activity Android opens for [pending], by its class; fails when it finds none. */
    private fun opens(
        what: String,
        pending: PendingIntent,
    ): String {
        val intent = shadowOf(pending).savedIntent
        val found =
            app.packageManager.resolveActivity(
                intent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
            )
        assertNotNull("$what: nothing opens $intent", found)
        return found!!.activityInfo.name
    }

    private fun check(
        what: String,
        n: Notification,
    ) {
        assertNotNull("$what has a tap", n.contentIntent)
        val all = listOfNotNull(n.contentIntent, n.deleteIntent, n.fullScreenIntent) + n.actions.orEmpty().map { it.actionIntent }
        for (pending in all) {
            val shadow = shadowOf(pending)
            val intent = shadow.savedIntent
            when {
                shadow.isActivityIntent -> {
                    opens(what, pending)
                }

                shadow.isBroadcastIntent -> {
                    val heard = app.packageManager.queryBroadcastReceivers(intent, PackageManager.ResolveInfoFlags.of(0))
                    assertTrue("$what: nothing hears $intent", heard.isNotEmpty())
                }

                else -> {
                    val runs = app.packageManager.resolveService(intent, PackageManager.ResolveInfoFlags.of(0))
                    assertNotNull("$what: nothing runs $intent", runs)
                }
            }
        }
    }

    private fun checkAlarm(
        what: String,
        n: Notification,
    ) {
        assertNotNull("$what opens full screen", n.fullScreenIntent)
        assertEquals(what, NavTargets.ALARM_ACTIVITY, opens(what, n.fullScreenIntent))
        assertEquals("$what: a tap opens the app", MainActivity::class.java.name, opens(what, n.contentIntent))
        check(what, n)
    }

    @Test fun `every alert that rings like an alarm finds its page, and its buttons what they do`() {
        for (kind in AlertKind.entries) {
            notifier.show(firing(kind), alarm(kind), silent = false, who = null, relaxedMin = 0)
            checkAlarm(kind.wire, posted())
            notifier.show(firing(kind), alarm(kind), silent = false, who = "Ana", relaxedMin = 15)
            checkAlarm("${kind.wire}, reminding less", posted())
            notifier.showPlain(firing(kind), alarm(kind), silent = false, who = null)
            checkAlarm("${kind.wire}, plain", posted())
        }
    }

    @Test fun `so does a sensor that ended`() {
        for (sure in listOf(true, false)) {
            notifier.showSensorEnded("Ana", sure, alarm = true, silent = false)
            checkAlarm("sensor ended", posted())
        }
    }

    @Test fun `the page is the alert's own, none changes another's`() {
        val pages =
            AlertKind.entries.map { kind ->
                notifier.show(firing(kind), alarm(kind), silent = false, who = null, relaxedMin = 0)
                kind.wire to posted().fullScreenIntent
            } +
                run {
                    notifier.showSensorEnded(null, sure = true, alarm = true, silent = false)
                    listOf("sensor_ended" to posted().fullScreenIntent)
                }
        assertEquals(pages.size, pages.map { it.second }.toSet().size)
        for ((kind, page) in pages) assertEquals(kind, shadowOf(page).savedIntent.getStringExtra(NavTargets.EXTRA_ALERT_KIND))
    }

    @Test fun `what else rings or reminds opens something too`() {
        notifier.showProblem(AlertKind.LOW.group, AlertKind.LOW, silent = false)
        check("couldn't show an alert", posted())
        for (kind in PumpAlertKind.entries) {
            notifier.showPump(kind, PumpAlarm(AlarmKind.entries.first(), t = 1_000), who = "Ana", silent = false)
            check("pump alarm ${kind.wire}", posted())
        }
        val care = AndroidSetCarePresenter(app)
        for ((what, show) in listOf("set" to care::askSet, "high" to { care.ask(silent = false) }, "clock" to { care.askClock(3_600) })) {
            show()
            check("pump care: $what", posted())
        }
        AndroidStoppedNotice(app).show()
        check("monitoring stopped", posted())
        AndroidStoppedNotice(app).lost()
        check("monitoring lost", posted())
    }

    @Test fun `and the glucose notification, whatever its tap does`() {
        val live = LiveNotification(app, serviceRunning = { true })
        try {
            val now = Instant.now()
            val content = LiveNotificationContent.from(GlucoseState.Initial, now, LiveNotification::face)
            for (tap in listOf(Target.OpenApp, Target.SensorSetup, Target.QuickTreatment(null), Target.QuickTreatment("low"))) {
                check("glucose, $tap", live.build(content.copy(tap = tap), now))
            }
        } finally {
            live.close()
        }
    }
}

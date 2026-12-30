// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.monitor.notify.GlucoseAlert
import app.mauri.sukrara.monitor.notify.NotificationGroups
import app.mauri.sukrara.monitor.notify.NotificationIds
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
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread

/**
 * Android takes posts and removals in on a thread of its own, one after the other, and that thread may be late: until then it doesn't
 * list a post, and a group's summary that is taken away takes along what the group has by then, also what isn't up yet
 * (`NotificationManagerService`: `EnqueueNotificationRunnable`, `CancelNotificationRunnable`, `cancelGroupChildrenLocked`; Android 13
 * to 16). This one takes them in when the test says so; how often a real one is late is measured on an emulator (docs/36 §9.4, #427).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36], shadows = [AlertsWhileAndroidIsLateTest.LateAndroid::class])
class AlertsWhileAndroidIsLateTest {
    @Implements(NotificationManager::class)
    class LateAndroid : ShadowNotificationManager() {
        @Implementation
        public override fun notify(tag: String?, id: Int, notification: Notification) {
            inbox += { super@LateAndroid.notify(tag, id, notification) }
        }

        @Implementation
        public override fun cancel(tag: String?, id: Int) {
            if (id == NotificationIds.ALERTS_SUMMARY) summaryGoes()
            inbox += {
                val group = getNotification(tag, id)?.takeIf { it.flags and Notification.FLAG_GROUP_SUMMARY != 0 }?.group
                super@LateAndroid.cancel(tag, id)
                val children = if (group == null) emptyList() else activeNotifications.filter { it.notification.group == group }
                for (child in children) super@LateAndroid.cancel(child.tag, child.id)
            }
        }
    }

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val t0 = 1_760_000_040L
    private val low = AlertNotifier.idOf(AlertGroup.LEVEL)
    private val falling = AlertNotifier.idOf(AlertGroup.RATE)

    @Before fun setUp() = forget()

    @After fun tearDown() = forget()

    private fun forget() {
        inbox.clear()
        summaryGoes = {}
    }

    private fun androidTakesThemIn() = generateSequence { inbox.poll() }.forEach { it() }

    private fun up() = nm.activeNotifications.map { it.id }.toSet()

    private fun ring(kind: AlertKind, mgdl: Int, on: AlertPresenter) =
        on.show(
            Firing(kind, "e-${kind.wire}", 1, AlertReading(t = t0, mgdl = mgdl, rate = -2.5), threshold = 70.0, at = t0),
            AlertSettings(),
            silent = false,
            who = null,
            relaxedMin = 0,
            now = t0,
        )

    /** As the app comes: the alerts in the glucose notification, an alarm's ring also a notification of its own that opens full screen. */
    private fun asItComes() =
        GlucoseAlertPresenter(
            AlertNotifier(ctx),
            NoCard,
            watch = { false },
            canFullScreen = { true },
            onPage = { false },
            later = { _, _ -> },
        )

    private object NoCard : GlucoseAlertSink {
        override fun alert(alert: GlucoseAlert?, how: GlucoseAlertSink.Post) = Unit

        override fun showing() = true
    }

    @Test fun `the very low that ends no data keeps its alarm`() {
        val presenter = asItComes()
        ring(AlertKind.NO_DATA, 90, presenter)
        androidTakesThemIn()
        ring(AlertKind.VERY_LOW, 50, presenter)
        presenter.clear(AlertGroup.NO_DATA)
        androidTakesThemIn()
        assertEquals(setOf(NotificationIds.ALERTS_SUMMARY, low), up())
    }

    @Test fun `falling fast doesn't take the very low's alarm of the same moment away`() {
        val presenter = asItComes()
        ring(AlertKind.VERY_LOW, 50, presenter)
        ring(AlertKind.FALLING_FAST, 50, presenter)
        androidTakesThemIn()
        assertTrue("${up()}", low in up())
    }

    /** Where a watch's app reads the notifications every ring is taken away and posted anew (#417). */
    @Test fun `for a watch that reads them, two alerts of one moment are both up, each time they ring`() {
        readersOn(ctx, PEBBLE_APP)
        val notifier = AlertNotifier(ctx)
        repeat(3) {
            ring(AlertKind.LOW, 62, notifier)
            ring(AlertKind.FALLING_FAST, 62, notifier)
            androidTakesThemIn()
            assertEquals(setOf(NotificationIds.ALERTS_SUMMARY, low, falling), up())
            ShadowSystemClock.advanceBy(Duration.ofMinutes(5))
        }
    }

    @Test fun `with separate alert notifications, the low that ends no data stays up`() {
        val notifier = AlertNotifier(ctx)
        ring(AlertKind.NO_DATA, 90, notifier)
        androidTakesThemIn()
        ring(AlertKind.LOW, 62, notifier)
        notifier.clear(AlertGroup.NO_DATA)
        androidTakesThemIn()
        assertEquals(setOf(NotificationIds.ALERTS_SUMMARY, low), up())
    }

    /** A phone that is out of breath: on the bench a busy one needed seconds for less. */
    @Test fun `also when Android is seconds late`() {
        val notifier = AlertNotifier(ctx)
        ring(AlertKind.NO_DATA, 90, notifier)
        androidTakesThemIn()
        ring(AlertKind.LOW, 62, notifier)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(6))
        notifier.clear(AlertGroup.NO_DATA)
        androidTakesThemIn()
        assertEquals(setOf(NotificationIds.ALERTS_SUMMARY, low), up())
    }

    /** The swipe's broadcast and an alarm's end tidy up on other threads than the one that rings. */
    @Test fun `an alert that rings while the summary goes comes after it`() {
        val notifier = AlertNotifier(ctx)
        ring(AlertKind.NO_DATA, 90, notifier)
        androidTakesThemIn()
        nm.cancel(AlertNotifier.idOf(AlertGroup.NO_DATA)) // swiped away
        androidTakesThemIn()
        ShadowSystemClock.advanceBy(Duration.ofMinutes(1))
        var ringing: Thread? = null
        summaryGoes = {
            ringing = thread { ring(AlertKind.LOW, 62, notifier) }
            // time enough for it to be handed over, unless it waits
            Thread.sleep(300)
        }
        NotificationGroups.tidy(ctx, NotificationGroups.Group.ALERTS)
        checkNotNull(ringing) { "the summary stayed" }.join()
        androidTakesThemIn()
        assertEquals(setOf(NotificationIds.ALERTS_SUMMARY, low), up())
    }

    @Test fun `two alerts that end in one moment leave no empty group`() {
        val notifier = AlertNotifier(ctx)
        ring(AlertKind.LOW, 62, notifier)
        ring(AlertKind.FALLING_FAST, 62, notifier)
        androidTakesThemIn()
        assertEquals(setOf(NotificationIds.ALERTS_SUMMARY, low, falling), up())
        notifier.clear(AlertGroup.LEVEL)
        notifier.clear(AlertGroup.RATE)
        androidTakesThemIn()
        assertEquals(emptySet<Int>(), up())
    }

    /** Tapped, or on a channel that is off: nobody tells. */
    @Test fun `an alert that went by itself leaves no empty group for long`() {
        val notifier = AlertNotifier(ctx)
        ring(AlertKind.NO_DATA, 90, notifier)
        ring(AlertKind.LOW, 62, notifier)
        androidTakesThemIn()
        nm.cancel(low)
        androidTakesThemIn()
        notifier.clear(AlertGroup.NO_DATA)
        androidTakesThemIn()
        assertEquals(setOf(NotificationIds.ALERTS_SUMMARY), up())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        androidTakesThemIn()
        assertEquals(emptySet<Int>(), up())
    }

    private companion object {
        val inbox = ConcurrentLinkedQueue<() -> Unit>()

        @Volatile var summaryGoes: () -> Unit = {}
    }
}

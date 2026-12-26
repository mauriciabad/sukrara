// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.model.LinkUpdate
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.monitor.AlertActionReceiver
import app.mauri.sukrara.monitor.R
import app.mauri.sukrara.monitor.notify.NotificationGroups
import app.mauri.sukrara.monitor.notify.NotificationIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * The alert notification as Android gets it (#82), beside the channel / category rules of
 * [AlertNotificationAttributesTest]: every alert is a child of the one alerts group, whose summary never alerts and
 * lives exactly as long as a child does; the actions (Mute with typed and one-tap lengths as a direct reply, Remind less /
 * as usual, Unmute, Change time) reach the non-exported receiver with the right action and kind, and only the direct
 * reply's intent is mutable; a low-side alert (and its muted card) offers *Log carbs* first where this phone can add
 * entries, an activity PendingIntent to the quick treatment dialog; a muted card is silent and counts down to its end.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36])
class AlertNotificationShapeTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val settings =
        AlertSettings().let { it.withRule(AlertKind.FALLING_FAST, it.rule(AlertKind.FALLING_FAST).copy(on = true, alarm = false)) }
    private val now = 1_000L

    @Before fun setUp() {
        AlertChannels.ensure(ctx)
    }

    private fun fire(
        kind: AlertKind,
        mgdl: Int,
    ) = Firing(kind, "e-${kind.wire}", 1, AlertReading(t = now, mgdl = mgdl, rate = -2.5), threshold = 70.0, at = now)

    private fun active(id: Int): Notification? = nm.activeNotifications.firstOrNull { it.id == id }?.notification

    private fun posted(group: AlertGroup): Notification = active(AlertNotifier.idOf(group)).also(::assertNotNull)!!

    private fun summary(): Notification? = active(NotificationIds.ALERTS_SUMMARY)

    private fun label(id: Int) = ctx.getString(id)

    /** The receiver action a notification action's broadcast carries, its kind, and whether the system may add to it. */
    private fun target(pi: PendingIntent): Triple<String?, String?, Boolean> {
        val shadow = shadowOf(pi)
        assertTrue("actions go to the app's own receiver", shadow.isBroadcast)
        val intent = shadow.savedIntent
        assertEquals(AlertActionReceiver::class.java.name, intent.component?.className)
        return Triple(intent.action, intent.getStringExtra(AlertActionReceiver.KIND), shadow.flags and PendingIntent.FLAG_MUTABLE != 0)
    }

    private fun Notification.action(label: String): Notification.Action =
        actions.orEmpty().firstOrNull { it.title.toString() == label }
            ?: throw AssertionError("no '$label' action in ${actions.orEmpty().map { it.title }}")

    @Test fun `an alert is a child of the alerts group, after a summary that never alerts`() {
        AlertNotifier(ctx).show(fire(AlertKind.LOW, 62), settings, silent = false, who = null, relaxedMin = 0)

        val child = posted(AlertGroup.LEVEL)
        assertEquals(NotificationGroups.Group.ALERTS.key, child.group)
        assertEquals("a ringing alert rings as a child", Notification.GROUP_ALERT_ALL, child.groupAlertBehavior)
        assertEquals(Notification.VISIBILITY_PUBLIC, child.visibility)
        assertNotNull("a tap opens the app", child.contentIntent)
        assertEquals("Sukrara's drop, not the launcher icon: that is a disc in the status bar", DROP, child.smallIcon.resId)

        val s = summary()
        assertNotNull("the group's summary is posted with its first child", s)
        assertEquals(NotificationGroups.Group.ALERTS.key, s!!.group)
        assertTrue(s.flags and Notification.FLAG_GROUP_SUMMARY != 0)
        assertEquals(Notification.GROUP_ALERT_CHILDREN, s.groupAlertBehavior)
        assertTrue(s.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertEquals(DROP, s.smallIcon.resId)
    }

    @Test fun `the summary stays while one alert is left and goes with the last one`() {
        val notifier = AlertNotifier(ctx)
        notifier.show(fire(AlertKind.LOW, 62), settings, silent = false, who = null, relaxedMin = 0)
        notifier.show(fire(AlertKind.FALLING_FAST, 62), settings, silent = false, who = null, relaxedMin = 0)
        assertEquals("one summary for both", 1, nm.activeNotifications.count { it.id == NotificationIds.ALERTS_SUMMARY })

        notifier.clear(AlertGroup.LEVEL)
        assertNull(active(AlertNotifier.idOf(AlertGroup.LEVEL)))
        assertNotNull("one child left: the summary stays", summary())

        notifier.clear(AlertGroup.RATE)
        assertNull("no child left: a summary alone would be bundled with anything", summary())
    }

    @Test fun `a swiped-away alert takes the summary with it (its delete intent tidies the group)`() {
        AlertNotifier(ctx).show(fire(AlertKind.LOW, 62), settings, silent = false, who = null, relaxedMin = 0)
        val child = posted(AlertGroup.LEVEL)
        assertEquals(Triple(AlertActionReceiver.TIDY, "low", false), target(child.deleteIntent))

        nm.cancel(AlertNotifier.idOf(AlertGroup.LEVEL)) // the swipe
        NotificationGroups.tidy(ctx, NotificationGroups.Group.ALERTS) // what TIDY does
        // swiped the moment it came: only once Android surely has taken it in (#427)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        assertNull(summary())
    }

    @Test fun `Mute is a direct reply with one-tap lengths and a typed one, and only its intent is mutable`() {
        AlertNotifier(ctx).show(fire(AlertKind.LOW, 62), settings, silent = false, who = null, relaxedMin = 0)
        val mute = posted(AlertGroup.LEVEL).action(label(R.string.alert_action_mute))

        val input = mute.remoteInputs.single()
        assertEquals(AlertActionReceiver.TYPED, input.resultKey)
        assertTrue("a length of one's own can be typed", input.allowFreeFormInput)
        assertEquals("a chip sends at once", RemoteInput.EDIT_CHOICES_BEFORE_SENDING_DISABLED, input.editChoicesBeforeSending)
        assertEquals(settings.muteChoices().distinct().size, input.choices.size)
        assertEquals(Triple(AlertActionReceiver.MUTE, "low", true), target(mute.actionIntent))
    }

    @Test fun `Remind less only where it slows the alert down, Remind as usual once relaxed`() {
        val notifier = AlertNotifier(ctx)
        // low repeats every 5 min, slower than nothing: Remind less (every 30 min) helps
        notifier.show(fire(AlertKind.LOW, 62), settings, silent = false, who = null, relaxedMin = 0)
        val low = posted(AlertGroup.LEVEL)
        assertEquals(
            listOf(label(R.string.alert_action_remind_less), label(R.string.alert_action_mute)),
            low.actions.map { it.title.toString() },
        )
        assertEquals(
            Triple(AlertActionReceiver.REMIND_LESS, "low", false),
            target(low.action(label(R.string.alert_action_remind_less)).actionIntent),
        )

        // already relaxed: the way back
        notifier.show(fire(AlertKind.LOW, 62), settings, silent = false, who = null, relaxedMin = 30)
        val relaxed = posted(AlertGroup.LEVEL)
        assertEquals(
            listOf(label(R.string.alert_action_remind_usual), label(R.string.alert_action_mute)),
            relaxed.actions.map { it.title.toString() },
        )
        assertEquals(
            Triple(AlertActionReceiver.REMIND_AS_USUAL, "low", false),
            target(relaxed.action(label(R.string.alert_action_remind_usual)).actionIntent),
        )

        // no data repeats every 60 min: relaxing to 30 would make it louder, so only Mute
        notifier.show(fire(AlertKind.NO_DATA, 0), settings, silent = false, who = null, relaxedMin = 0)
        assertEquals(listOf(label(R.string.alert_action_mute)), posted(AlertGroup.NO_DATA).actions.map { it.title.toString() })
    }

    @Test fun `a muted card is silent, counts down to its end and offers only Unmute`() {
        val until = now + 30 * 60
        AlertNotifier(ctx).showMuted(AlertGroup.LEVEL, Side.LOW, AlertKind.LOW, until, settings, now)
        val muted = posted(AlertGroup.LEVEL)

        assertEquals(NotificationGroups.Group.ALERTS.key, muted.group)
        assertEquals("silent: defers to the summary, which never alerts", Notification.GROUP_ALERT_SUMMARY, muted.groupAlertBehavior)
        assertTrue(muted.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertTrue(muted.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertTrue(muted.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertEquals(until * 1000, muted.`when`)
        assertEquals("gone when the mute ends", 30 * 60 * 1000L, muted.timeoutAfter)
        assertNull("never full screen", muted.fullScreenIntent)

        assertEquals(
            Triple(AlertActionReceiver.UNMUTE, "low", false),
            target(muted.action(label(R.string.alert_action_unmute)).actionIntent),
        )
        assertEquals("the person unmutes and mutes again: no Change time", listOf(label(R.string.alert_action_unmute)), muted.titles())
    }

    private fun Notification.titles() = actions.orEmpty().map { it.title.toString() }

    @Test fun `an alert offers Treatment first where this phone can add entries, on Carbs for a low`() {
        val notifier = AlertNotifier(ctx, canLog = { true })
        val log = label(R.string.alert_action_treatment)
        notifier.show(fire(AlertKind.LOW, 62), settings, silent = false, who = null, relaxedMin = 0)
        val low = posted(AlertGroup.LEVEL)
        assertEquals(listOf(log, label(R.string.alert_action_remind_less), label(R.string.alert_action_mute)), low.titles())
        assertTrue("never an ellipsis in an action (the owner, 2026-11-14)", low.titles().none { it.contains('…') || it.contains("...") })

        // straight to the quick treatment dialog (an activity: no trampoline), immutable, the alert named (THE kinds' order
        // counts it as ringing: Carbs focused, KindOrderTest), no focus of its own
        val pi = shadowOf(low.action(log).actionIntent)
        assertTrue("opens the dialog itself", pi.isActivity)
        assertTrue(pi.flags and PendingIntent.FLAG_IMMUTABLE != 0)
        val intent = pi.savedIntent
        assertEquals(NavTargets.ACTION_QUICK_TREATMENT, intent.action)
        assertEquals(ctx.packageName, intent.`package`)
        assertEquals("an answer to this alert (#39)", "low", intent.getStringExtra(NavTargets.EXTRA_ALERT_KIND))

        // very low and falling fast too (carbs answer them), first as well
        notifier.show(fire(AlertKind.VERY_LOW, 50), settings, silent = false, who = null, relaxedMin = 0)
        assertEquals(log, posted(AlertGroup.LEVEL).titles().first())
        notifier.show(fire(AlertKind.FALLING_FAST, 120), settings, silent = false, who = null, relaxedMin = 0)
        val falling = posted(AlertGroup.RATE)
        assertEquals(log, falling.titles().first())
        assertEquals("falling_fast", shadowOf(falling.action(log).actionIntent).savedIntent.getStringExtra(NavTargets.EXTRA_ALERT_KIND))

        // the highs too; no data never: nothing logged answers it
        notifier.show(fire(AlertKind.HIGH, 220), settings, silent = false, who = null, relaxedMin = 0)
        val high = posted(AlertGroup.LEVEL)
        assertEquals(log, high.titles().first())
        assertEquals("high", shadowOf(high.action(log).actionIntent).savedIntent.getStringExtra(NavTargets.EXTRA_ALERT_KIND))
        notifier.show(fire(AlertKind.NO_DATA, 0), settings, silent = false, who = null, relaxedMin = 0)
        assertFalse(log in posted(AlertGroup.NO_DATA).titles())

        // the muted note keeps it first, then only Unmute, on either side
        notifier.showMuted(AlertGroup.LEVEL, Side.LOW, AlertKind.LOW, now + 1800, settings, now)
        assertEquals(listOf(log, label(R.string.alert_action_unmute)), posted(AlertGroup.LEVEL).titles())
        notifier.showMuted(AlertGroup.LEVEL, Side.HIGH, AlertKind.HIGH, now + 1800, settings, now)
        assertEquals(listOf(log, label(R.string.alert_action_unmute)), posted(AlertGroup.LEVEL).titles())
    }

    @Test fun `a follower's no data names the app to update, with Update first when it is this one (docs 48)`() {
        var update: LinkUpdate? = LinkUpdate.ThisApp
        val notifier = AlertNotifier(ctx, canLog = { true }, followUpdate = { update })
        val button = label(R.string.alert_action_update)
        notifier.show(fire(AlertKind.NO_DATA, 0), settings, silent = false, who = "Ana", relaxedMin = 0)
        val mine = posted(AlertGroup.NO_DATA)
        assertEquals("No data · update Sukrara", mine.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(button, mine.titles().first())
        val pi = shadowOf(mine.action(button).actionIntent)
        assertTrue("opens Sukrara, which does what home's Update does", pi.isActivity)
        assertTrue(pi.flags and PendingIntent.FLAG_IMMUTABLE != 0)
        assertEquals(NavTargets.ACTION_UPDATE_SUKRARA, pi.savedIntent.action)

        // the wearer's is older: the words only, nothing to tap here
        update = LinkUpdate.Wearer
        notifier.show(fire(AlertKind.NO_DATA, 0), settings, silent = false, who = "Ana", relaxedMin = 0)
        val theirs = posted(AlertGroup.NO_DATA)
        assertEquals("No data · their Sukrara needs an update", theirs.extras.getString(Notification.EXTRA_TITLE))
        assertFalse(button in theirs.titles())

        // a level alert never: its own words and buttons
        update = LinkUpdate.ThisApp
        notifier.show(fire(AlertKind.LOW, 62), settings, silent = false, who = "Ana", relaxedMin = 0)
        assertFalse(button in posted(AlertGroup.LEVEL).titles())
    }

    @Test fun `Mute's chips are short and say their whole meaning to TalkBack`() {
        AlertNotifier(ctx).show(fire(AlertKind.LOW, 62), settings, silent = false, who = null, relaxedMin = 0)
        val chips =
            posted(AlertGroup.LEVEL)
                .action(label(R.string.alert_action_mute))
                .remoteInputs
                .single()
                .choices
        assertEquals(listOf("15m", "30m", "1h", "2h"), chips.map { it.toString() }.filter { it in setOf("15m", "30m", "1h", "2h") })
        val spoken =
            (chips.first() as android.text.Spanned)
                .getSpans(
                    0,
                    chips.first().length,
                    android.text.style.TtsSpan::class.java,
                ).single()
        assertTrue(
            spoken.args
                .getString(android.text.style.TtsSpan.ARG_TEXT)
                .orEmpty()
                .contains("min"),
        )
    }

    @Test fun `no Treatment where this phone can't add entries, nor on the plain alert`() {
        val log = label(R.string.alert_action_treatment)
        AlertNotifier(ctx, canLog = { false }).show(fire(AlertKind.LOW, 62), settings, silent = false, who = null, relaxedMin = 0)
        assertEquals(listOf(label(R.string.alert_action_remind_less), label(R.string.alert_action_mute)), posted(AlertGroup.LEVEL).titles())

        // a failing check is a no: the alert still posts
        AlertNotifier(
            ctx,
            canLog = { error("not ready") },
        ).show(fire(AlertKind.LOW, 62), settings, silent = false, who = null, relaxedMin = 0)
        assertFalse(log in posted(AlertGroup.LEVEL).titles())

        // the plain stand-in is built never to fail: Open Sukrara only
        AlertNotifier(ctx, canLog = { true }).showPlain(fire(AlertKind.LOW, 62), settings, silent = false, who = null)
        assertEquals(listOf(label(R.string.monitor_action_open_app)), posted(AlertGroup.LEVEL).titles())
    }

    @Test fun `a re-shown alert that doesn't ring defers to the summary and never goes full screen`() {
        val alarm = settings.withRule(AlertKind.LOW, settings.rule(AlertKind.LOW).copy(alarm = true))
        AlertNotifier(ctx).show(fire(AlertKind.LOW, 62), alarm, silent = true, who = null, relaxedMin = 0)
        val n = posted(AlertGroup.LEVEL)
        assertEquals(Notification.GROUP_ALERT_SUMMARY, n.groupAlertBehavior)
        assertNull(n.fullScreenIntent)
    }

    @Test fun `a test alert has no actions that could touch the alert runtime and times out`() {
        AlertNotifier(ctx).showTest(AlertKind.LOW, settings)
        val test = active(NotificationIds.ALERT_TEST)!!
        assertTrue(test.actions.isNullOrEmpty())
        assertEquals(AlertNotifier.TEST_TIMEOUT_MS, test.timeoutAfter)
        assertFalse("a test never replaces a real alert", nm.activeNotifications.any { it.id == AlertNotifier.idOf(AlertGroup.LEVEL) })
    }

    private companion object {
        val DROP = DsR.drawable.ds_ic_status_sukrara
    }
}

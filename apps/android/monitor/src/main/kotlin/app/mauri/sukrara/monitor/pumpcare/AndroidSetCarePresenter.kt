// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.pumpcare

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.core.model.pump.PumpSets
import app.mauri.sukrara.core.model.pump.RefillFirst
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.SetText
import app.mauri.sukrara.monitor.R
import app.mauri.sukrara.monitor.alerts.HighCheckPresenter
import app.mauri.sukrara.monitor.notify.AppActivities
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.NotificationGroups
import app.mauri.sukrara.monitor.notify.NotificationIds

/**
 * The set's reminder and the reservoir prompt: plain notifications on channel `pump.care` (default importance: one
 * sound, no heads-up) in the `info` group, never an alarm. The reminder's buttons: *Changed now*, *Snooze 1 h*,
 * *Turn off*; the prompt's: *Yes, now* and *No, only insulin* in [PumpSets.first]'s order. A tap opens Settings › Infusion set,
 * which has the same answers (the way without the notification). The unexplained-high checklist (contracts/alerts/SPEC.md
 * §9) on the same channel: *Set changed*, *Turn off*; its swipe tells the alert runtime (away for the rest of the high).
 * The new-time-zone prompt ([PumpClockPrompt]) too, silently: *Turn off*; its swipe keeps that mismatch quiet.
 */
class AndroidSetCarePresenter(
    private val ctx: Context,
) : SetCarePresenter,
    HighCheckPresenter {
    private val nm = ctx.getSystemService(NotificationManager::class.java)

    override fun remind(
        start: Long,
        type: String?,
        pod: Boolean,
        left: Int,
        name: String?,
    ) {
        post(NotificationIds.SET_REMINDER) {
            val r = ctx.resources
            val title =
                when {
                    left > 1 -> r.getQuantityString(if (pod) R.plurals.pod_reminder_in else R.plurals.set_reminder_in, left, left)
                    left == 1 -> ctx.getString(if (pod) R.string.pod_reminder_tomorrow else R.string.set_reminder_tomorrow)
                    left == 0 -> ctx.getString(if (pod) R.string.pod_reminder_today else R.string.set_reminder_today)
                    else -> r.getQuantityString(if (pod) R.plurals.pod_reminder_late else R.plurals.set_reminder_late, -left, -left)
                }
            // a custom set's name came with it
            val text = ctx.getString(R.string.set_reminder_text, name ?: SetText.name(r, type, emptyList()), ClockText.dayTime(start))
            builder()
                .setContentTitle(title)
                .setContentText(text)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(page(NavTargets.ACTION_INFUSION_SET, REQUEST_OPEN))
                .addAction(action(R.string.set_reminder_changed, SetCareReceiver.CHANGED, REQUEST_CHANGED))
                .addAction(action(R.string.set_reminder_snooze, SetCareReceiver.SNOOZE, REQUEST_SNOOZE))
                .addAction(action(R.string.set_reminder_off, SetCareReceiver.OFF, REQUEST_OFF))
                .setAutoCancel(true)
        }
    }

    override fun askSet() {
        post(NotificationIds.SET_NO_DAYS) {
            // a custom set's name came with it
            val text = ctx.getString(R.string.set_no_days_text)
            builder()
                .setContentTitle(ctx.getString(R.string.set_no_days_title))
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(page(NavTargets.ACTION_INFUSION_SET, REQUEST_OPEN_NO_DAYS))
                .setAutoCancel(true)
        }
    }

    override fun askRefill(
        refill: Long,
        first: RefillFirst,
        choose: Boolean,
    ) {
        post(NotificationIds.SET_REFILL) {
            val yes =
                if (choose) {
                    Notification.Action
                        .Builder(
                            null,
                            ctx.getString(R.string.refill_choose),
                            page(NavTargets.ACTION_INFUSION_SET, REQUEST_OPEN_REFILL),
                        ).build()
                } else {
                    action(R.string.refill_yes, SetCareReceiver.REFILL_SET, REQUEST_REFILL_SET, refill)
                }
            val no = action(R.string.refill_no, SetCareReceiver.REFILL_ONLY, REQUEST_REFILL_ONLY, refill)
            builder()
                .setContentTitle(ctx.getString(R.string.refill_title, ClockText.time(refill)))
                .setContentText(ctx.getString(R.string.refill_text))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(page(NavTargets.ACTION_INFUSION_SET, REQUEST_OPEN_REFILL))
                .addAction(if (first == RefillFirst.Site) yes else no)
                .addAction(if (first == RefillFirst.Site) no else yes)
                // no longer worth asking: it goes by itself (the page stops asking then too)
                .setTimeoutAfter(((refill + PumpSets.ASK_WITHIN_S) * 1000 - System.currentTimeMillis()).coerceAtLeast(1))
                .setAutoCancel(true)
        }
    }

    override fun detected(at: Long) {
        post(NotificationIds.SET_REFILL) {
            builder()
                .setContentTitle(ctx.getString(R.string.set_auto_title))
                .setContentText(ctx.getString(R.string.set_auto_text, ClockText.dayTime(at)))
                .setContentIntent(page(NavTargets.ACTION_INFUSION_SET, REQUEST_OPEN_REFILL))
                .setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
                .setOnlyAlertOnce(true)
                .setTimeoutAfter(PumpSets.ASK_WITHIN_S * 1000)
                .setAutoCancel(true)
        }
    }

    override fun ask(silent: Boolean) {
        post(NotificationIds.HIGH_CHECK) {
            builder()
                .setContentTitle(ctx.getString(R.string.high_check_title))
                .setContentText(ctx.getString(R.string.high_check_text))
                .setStyle(Notification.BigTextStyle().bigText(ctx.getString(R.string.high_check_list)))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(page(NavTargets.ACTION_INFUSION_SET, REQUEST_OPEN_CHECK))
                .setDeleteIntent(broadcast(SetCareReceiver.HIGH_CHECK_SEEN, REQUEST_CHECK_SEEN))
                .addAction(action(R.string.high_check_changed, SetCareReceiver.CHANGED, REQUEST_CHECK_CHANGED))
                .addAction(action(R.string.high_check_off, SetCareReceiver.HIGH_CHECK_OFF, REQUEST_CHECK_OFF))
                .setOnlyAlertOnce(silent)
                // without sound: a child of the info group that leaves alerting to the summary, which never alerts
                .apply { if (silent) setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY) }
        }
    }

    override fun askClock(apartS: Long) {
        post(NotificationIds.PUMP_CLOCK) {
            val r = ctx.resources
            val apart = CardWords.of(r).shortDuration(kotlin.math.abs(apartS))
            val title = ctx.getString(if (apartS > 0) R.string.pump_clock_behind else R.string.pump_clock_ahead, apart)
            builder()
                .setContentTitle(title)
                .setContentText(ctx.getString(R.string.pump_clock_text))
                .setStyle(Notification.BigTextStyle().bigText(ctx.getString(R.string.pump_clock_text)))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(page(NavTargets.ACTION_PUMP_PAGE, REQUEST_OPEN_CLOCK))
                .setDeleteIntent(broadcast(SetCareReceiver.CLOCK_SEEN, REQUEST_CLOCK_SEEN))
                .addAction(action(R.string.pump_clock_off, SetCareReceiver.CLOCK_OFF, REQUEST_CLOCK_OFF))
                // a silent hint (docs/50 "Silent hints"): in the shade, never a sound or a heads-up
                .setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
                .setOnlyAlertOnce(true)
        }
    }

    override fun clear() {
        NotificationGroups.cancel(ctx, NotificationIds.HIGH_CHECK, NotificationGroups.Group.INFO)
    }

    override fun cancel(notice: SetNotice) {
        val id =
            when (notice) {
                SetNotice.REMINDER -> NotificationIds.SET_REMINDER
                SetNotice.REFILL -> NotificationIds.SET_REFILL
                SetNotice.CLOCK -> NotificationIds.PUMP_CLOCK
                SetNotice.NO_DAYS -> NotificationIds.SET_NO_DAYS
            }
        // nothing posted by this process: a notification from before a restart may still show
        if (!NotificationGroups.holds(id) && runCatching { nm.activeNotifications.none { it.id == id } }.getOrDefault(false)) return
        NotificationGroups.cancel(ctx, id, NotificationGroups.Group.INFO)
    }

    private fun post(
        id: Int,
        build: () -> Notification.Builder,
    ) {
        runCatching { NotificationGroups.post(ctx, id, Channels.PUMP_CARE, build) }
            .onFailure { Log.w(TAG, "post $id: ${it.javaClass.simpleName}") }
    }

    @Volatile private var channelsReady = false

    private fun builder(): Notification.Builder {
        if (!channelsReady) {
            Channels.createCore(ctx) // idempotent; the alarm receiver may post before the app made them
            channelsReady = true
        }
        return Notification
            .Builder(ctx, Channels.PUMP_CARE)
            .setSmallIcon(app.mauri.sukrara.core.designsystem.R.drawable.ds_ic_status_sukrara)
    }

    private fun action(
        label: Int,
        what: String,
        request: Int,
        refill: Long? = null,
    ): Notification.Action = Notification.Action.Builder(null, ctx.getString(label), broadcast(what, request, refill)).build()

    private fun broadcast(
        what: String,
        request: Int,
        refill: Long? = null,
    ): PendingIntent =
        PendingIntent.getBroadcast(
            ctx,
            request,
            Intent(ctx, SetCareReceiver::class.java).setAction(what).apply {
                refill?.let { setIdentifier(it.toString()) }
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun page(
        action: String,
        request: Int,
    ): PendingIntent =
        PendingIntent.getActivity(
            ctx,
            request,
            AppActivities.launch(ctx).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    companion object {
        private const val TAG = "Sukrara.setCare"
        private const val REQUEST_OPEN = 50
        private const val REQUEST_CHANGED = 51
        private const val REQUEST_SNOOZE = 52
        private const val REQUEST_OFF = 53
        private const val REQUEST_REFILL_SET = 54
        private const val REQUEST_REFILL_ONLY = 55
        private const val REQUEST_OPEN_REFILL = 56
        private const val REQUEST_OPEN_CHECK = 57
        private const val REQUEST_CHECK_CHANGED = 58
        private const val REQUEST_CHECK_OFF = 59
        private const val REQUEST_CHECK_SEEN = 60
        private const val REQUEST_OPEN_CLOCK = 61
        private const val REQUEST_CLOCK_OFF = 62
        private const val REQUEST_CLOCK_SEEN = 63
        private const val REQUEST_OPEN_NO_DAYS = 64
    }
}

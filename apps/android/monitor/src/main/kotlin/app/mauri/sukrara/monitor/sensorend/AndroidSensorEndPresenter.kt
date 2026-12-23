// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.sensorend

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.Freshness
import app.mauri.sukrara.graph.SensorLife
import app.mauri.sukrara.monitor.AlertCheckReceiver
import app.mauri.sukrara.monitor.R
import app.mauri.sukrara.monitor.notify.AppActivities
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.NotificationGroups
import app.mauri.sukrara.monitor.notify.NotificationIds
import app.mauri.sukrara.monitor.notify.WarmupCarrier
import app.mauri.sukrara.monitor.notify.WarmupCountdown
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.concurrent.ConcurrentHashMap

/**
 * The sensor notices. Reminders, *Sensor ready* and *Sensor ended* are plain notifications on channel `sensor` in the
 * `info` group (never an alarm, never a Live Update: "upcoming calendar events" are not one). The countdowns are
 * ongoing ProgressStyle notifications on `sensor.countdowns`, in the `info` group too (#156: two ungrouped
 * notifications, a countdown and the glucose one, end up in Android's automatic bundle; only a group *summary* can't
 * be promoted), with the time left as a chronometer counting down (the chip's timer when promoted) and **no
 * buttons**: the way out is a swipe (the delete intent keeps it away for this sensor, as the Live Update guide asks)
 * or Settings › Sensor end. A countdown's last minute has no timer ([SensorEndPlan.UNTIMED]): its title stays right however
 * late the next post lands. Should the alarm for that minute be late too, the end countdown times out [TIMEOUT_BEFORE] s
 * before the end (`setTimeoutAfter`, #140); that timeout sends the delete intent too, which the notifier doesn't
 * take for a swipe then. A sensor that still sends at its end gets the past-end one in its place (#343): an indeterminate
 * bar, no timer, since when, and that readings can stop at any moment. The end countdown asks for promotion only while the glucose chip is off: the status
 * bar shows one chip, and the glucose value keeps it.
 *
 * The warm-up countdown is in the glucose notification ([WarmupCarrier], #344: "i should have only 1"); only where that one
 * can't show it (monitoring not running, or the glucose notification off in Android) is it a notification of its own.
 */
class AndroidSensorEndPresenter(
    private val ctx: Context,
    private val glucose: WarmupCarrier = WarmupCarrier { false },
) : SensorEndPresenter {
    private val nm = ctx.getSystemService(NotificationManager::class.java)

    /** What each notice last posted: an equal post is skipped (the hub updates every minute). */
    private val posted = ConcurrentHashMap<SensorNotice, List<Any?>>()

    override fun remind(
        end: Long,
        now: Long,
        text: ReminderText,
    ) {
        val body =
            when (text) {
                ReminderText.ENDS -> R.string.sensor_end_reminder_text
                ReminderText.SPARE -> R.string.sensor_end_spare_text
                ReminderText.TONIGHT -> R.string.sensor_end_tonight_text
            }
        info(
            SensorNotice.REMINDER,
            listOf(end, now, text),
        ) {
            val title =
                if (text == ReminderText.TONIGHT) ctx.getString(R.string.sensor_end_tonight, ClockText.time(end)) else endsText(end, now)
            builder(Channels.SENSOR)
                .setContentTitle(title)
                .setContentText(ctx.getString(body))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(openApp())
                .setAutoCancel(true)
        }
    }

    override fun countdown(
        end: Long,
        hours: Int,
        now: Long,
        promote: Boolean,
    ) {
        val bar = SensorEndPlan.endPerMille(end, hours, now)
        val timed = SensorEndPlan.timed(end, now)
        live(
            SensorNotice.COUNTDOWN,
            listOf(end, bar / 10, promote, timed),
            { ctx.getString(R.string.sensor_countdown_title, ClockText.time(end)) },
            until = end.takeIf { timed },
            perMille = bar,
            promote = promote,
            timeoutAt = (end - TIMEOUT_BEFORE).takeIf { timed },
            chip = ::lastMinute.takeUnless { timed },
        )
    }

    override fun pastEnd(
        end: Long,
        now: Long,
        promote: Boolean,
    ) {
        // since when as the card's badge says it ("−9m"): the chip's text
        fun label() = SensorLife.label(end, now, CardWords.of(ctx.resources))
        live(
            SensorNotice.COUNTDOWN,
            listOf(PAST_END, end, label(), promote),
            { ctx.getString(R.string.sensor_past_end_title, Freshness.timeText(end, now)) },
            until = null,
            perMille = null,
            promote = promote,
            chip = ::label,
            pastEnd = end,
        )
    }

    override fun warmup(
        start: Long,
        warmupEnd: Long,
        now: Long,
        waiting: Boolean,
    ) {
        val bar = if (waiting) 1000 else SensorEndPlan.warmupPerMille(start, warmupEnd, now)
        val timed = SensorEndPlan.timed(warmupEnd, now)
        // the countdowns' channel off in Android is the person's *no countdown*, wherever it shows
        if (!Channels.on(nm, Channels.SENSOR_COUNTDOWN)) return cancel(SensorNotice.WARMUP)
        if (glucose.carry(WarmupCountdown(warmupEnd, bar, timed))) return cancelOwn(SensorNotice.WARMUP)
        if (waiting) {
            live(
                SensorNotice.WARMUP,
                listOf(true),
                { ctx.getString(R.string.sensor_waiting_first_reading) },
                until = null,
                perMille = 1000,
                promote = true,
            )
        } else {
            live(
                SensorNotice.WARMUP,
                listOf(false, warmupEnd, bar / 20, timed),
                { ctx.getString(R.string.sensor_warmup_title, ClockText.time(warmupEnd)) },
                until = warmupEnd.takeIf { timed },
                perMille = bar,
                promote = true,
                chip = ::lastMinute.takeUnless { timed },
            )
        }
    }

    /** "1m": the chip in a countdown's last minute, in the timer's place. */
    private fun lastMinute(): String = CardWords.of(ctx.resources).shortDuration(SensorEndPlan.UNTIMED)

    override fun ready() =
        info(
            SensorNotice.READY,
            listOf(System.nanoTime()),
        ) {
            // good news, the warm-up countdown's follow-up: on its quiet channel, never a sound
            builder(Channels.SENSOR_COUNTDOWN)
                .setContentTitle(ctx.getString(R.string.sensor_ready_title))
                .setContentText(ctx.getString(R.string.sensor_ready_text))
                .setCategory(Notification.CATEGORY_STATUS)
                .setContentIntent(openApp())
                .setTimeoutAfter(READY_SHOWN_MS)
                .setAutoCancel(true)
        }

    override fun ended() {
        val replace = sensorSetup()
        // #226: the glucose notification says *Sensor ended* with *Replace sensor* too; this one rings and then leaves
        // it alone (one notice stays). Without the glucose notification (its channel off, swiped) it stays.
        val leaves = Channels.glucoseShown(nm)
        info(SensorNotice.ENDED, listOf(System.nanoTime())) {
            builder(Channels.SENSOR)
                .setContentTitle(ctx.getString(R.string.sensor_ended_title))
                .setContentText(ctx.getString(R.string.sensor_ended_text))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(replace)
                .addAction(Notification.Action.Builder(null, ctx.getString(R.string.monitor_action_replace_sensor), replace).build())
                .setAutoCancel(true)
                .apply { if (leaves) setTimeoutAfter(ENDED_SHOWN_MS) }
        }
    }

    override fun cancel(notice: SensorNotice) {
        if (notice == SensorNotice.WARMUP) glucose.carry(null)
        cancelOwn(notice)
    }

    private fun cancelOwn(notice: SensorNotice) {
        // nothing posted by this process: a notification from before a restart may still show
        val had = posted.remove(notice) != null
        if (!had && runCatching { nm.activeNotifications.none { it.id == id(notice) } }.getOrDefault(false)) return
        NotificationGroups.cancel(ctx, id(notice), NotificationGroups.Group.INFO)
    }

    /** "Sensor ends today at 14:30" / "tomorrow at 14:30" / "on Wednesday at 14:30". */
    private fun endsText(
        end: Long,
        now: Long,
    ): String {
        val zone = ZoneId.systemDefault()
        val at = ClockText.time(end)
        val locale = ctx.resources.configuration.locales[0]
        return when (val d = SensorEndPlan.dayOffset(end, now, zone)) {
            0L -> {
                ctx.getString(R.string.sensor_end_today, at)
            }

            1L -> {
                ctx.getString(R.string.sensor_end_tomorrow, at)
            }

            else -> {
                val day = Instant.ofEpochSecond(end).atZone(zone)
                val name =
                    if (d < 7) {
                        day.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
                    } else {
                        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(day)
                    }
                ctx.getString(R.string.sensor_end_on_day, name, at)
            }
        }
    }

    /** The notices whose last post has Android's timer (and its timeout); one from before a restart isn't known. */
    private val timers = ConcurrentHashMap<SensorNotice, Boolean>()

    /**
     * [until] = Android's timer counts down to it, null = no timer; [perMille] null = an indeterminate bar; [chip] = the
     * chip's text without a timer; [pastEnd] = the end that is behind (epoch s: the notification's own "9m ago").
     */
    private fun live(
        notice: SensorNotice,
        key: List<Any?>,
        title: () -> String,
        until: Long?,
        perMille: Int?,
        promote: Boolean,
        timeoutAt: Long? = null,
        chip: (() -> String)? = null,
        pastEnd: Long? = null,
    ) {
        if (posted[notice] == key) return
        // from a timer to none: a fresh post, so the timer and its timeout can't outlive it (Android 16 keeps a timeout whose
        // notification is updated without one)
        if (until == null && timers[notice] != false) nm.cancel(id(notice))

        fun build(): Notification.Builder {
            val style =
                Notification
                    .ProgressStyle()
                    .setProgressSegments(listOf(Notification.ProgressStyle.Segment(1000)))
                    .apply { if (perMille == null) setProgressIndeterminate(true) else setProgress(perMille) }
            val b =
                builder(Channels.SENSOR_COUNTDOWN)
                    .setSmallIcon(R.drawable.monitor_ic_timer)
                    // the title alone (#226): the timer and the bar say the rest
                    .setContentTitle(title())
                    .setStyle(style)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setCategory(Notification.CATEGORY_PROGRESS)
                    .setContentIntent(openApp())
                    .setDeleteIntent(
                        dismissed(
                            when {
                                notice == SensorNotice.WARMUP -> AlertCheckReceiver.ACTION_WARMUP_DISMISSED

                                // no timeout: only a swipe sends it
                                timeoutAt == null -> AlertCheckReceiver.ACTION_PAST_END_DISMISSED

                                else -> AlertCheckReceiver.ACTION_COUNTDOWN_DISMISSED
                            },
                        ),
                    )
            // until == null: no timer at all (a countdown is never left running past its end)
            if (until != null) {
                b
                    .setWhen(until * 1000)
                    .setShowWhen(true)
                    .setUsesChronometer(true)
                    .setChronometerCountDown(true)
            } else if (pastEnd != null) {
                b
                    .setContentText(ctx.getString(R.string.sensor_past_end_text))
                    .setWhen(pastEnd * 1000)
                    .setShowWhen(true)
            } else {
                b.setShowWhen(false)
            }
            chip?.let { b.setShortCriticalText(it()) }
            timeoutAt?.let { b.setTimeoutAfter((it * 1000 - System.currentTimeMillis()).coerceAtLeast(1)) }
            if (promote && canPromote()) runCatching { b.setRequestPromotedOngoing(true) }
            return b
        }
        // the countdown channel never sounds: posted at once, with the group's summary
        runCatching { NotificationGroups.post(ctx, id(notice), Channels.SENSOR_COUNTDOWN, ::build) }
            .onSuccess {
                posted[notice] = key
                timers[notice] = until != null
            }.onFailure { Log.w(TAG, "post $notice: ${it.javaClass.simpleName}") }
    }

    private fun info(
        notice: SensorNotice,
        key: List<Any?>,
        build: () -> Notification.Builder,
    ) {
        runCatching { NotificationGroups.post(ctx, id(notice), Channels.SENSOR, build) }
            .onSuccess { posted[notice] = key }
            .onFailure { Log.w(TAG, "post $notice: ${it.javaClass.simpleName}") }
    }

    @Volatile private var channelsReady = false

    private fun builder(channel: String): Notification.Builder {
        if (!channelsReady) {
            Channels.createCore(ctx) // idempotent; the alarm receiver may post before the app made them
            channelsReady = true
        }
        return Notification.Builder(ctx, channel).setSmallIcon(app.mauri.sukrara.core.designsystem.R.drawable.ds_ic_status_sukrara)
    }

    private fun canPromote() =
        Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1 &&
            runCatching { nm.canPostPromotedNotifications() }.getOrDefault(false)

    private fun openApp(): PendingIntent =
        PendingIntent.getActivity(
            ctx,
            REQUEST_OPEN,
            AppActivities.launch(ctx),
            PendingIntent.FLAG_IMMUTABLE,
        )

    private fun sensorSetup(): PendingIntent {
        // the app's non-exported trampoline: no other app can open the flow
        val setup =
            Intent(NavTargets.ACTION_SENSOR_SETUP)
                .setClassName(ctx.packageName, NavTargets.SENSOR_SETUP_ACTIVITY)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(ctx, REQUEST_SETUP, setup, PendingIntent.FLAG_IMMUTABLE)
    }

    /** [action] tells the countdowns apart (a different action = a different PendingIntent). */
    private fun dismissed(action: String): PendingIntent =
        PendingIntent.getBroadcast(
            ctx,
            REQUEST_DISMISSED,
            Intent(ctx, AlertCheckReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    companion object {
        private const val TAG = "Sukrara.sensorEnd"

        /** The end countdown's timeout, before its end (s): inside its last minute, with time for Android to be late. */
        private const val TIMEOUT_BEFORE = SensorEndPlan.UNTIMED / 2
        private const val READY_SHOWN_MS = 10 * 60_000L

        /** *Sensor ended* beside the glucose notification that says the same: long enough to be seen after its sound. */
        internal const val ENDED_SHOWN_MS = 60_000L
        private const val REQUEST_OPEN = 10
        private const val REQUEST_SETUP = 11
        private const val REQUEST_DISMISSED = 12

        /** The past-end notification in [posted]: another key than the countdown's, on the same id. */
        private const val PAST_END = "past end"

        fun id(notice: SensorNotice): Int =
            when (notice) {
                SensorNotice.REMINDER -> NotificationIds.SENSOR
                SensorNotice.COUNTDOWN -> NotificationIds.SENSOR_COUNTDOWN
                SensorNotice.ENDED -> NotificationIds.SENSOR_ENDED
                SensorNotice.WARMUP -> NotificationIds.SENSOR_WARMUP
                SensorNotice.READY -> NotificationIds.SENSOR_READY
            }
    }
}

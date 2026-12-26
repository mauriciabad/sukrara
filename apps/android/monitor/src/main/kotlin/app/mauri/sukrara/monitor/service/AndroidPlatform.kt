// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.service

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.ServiceStartNotAllowedException
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.monitor.AlertCheckReceiver
import app.mauri.sukrara.monitor.HealthCheckReceiver
import app.mauri.sukrara.monitor.MonitorReceiver
import app.mauri.sukrara.monitor.MonitoringService
import app.mauri.sukrara.monitor.R
import app.mauri.sukrara.monitor.SourceReadReceiver
import app.mauri.sukrara.monitor.alerts.AlertAlarm
import app.mauri.sukrara.monitor.lockedboot.LockedBootReceiver
import app.mauri.sukrara.monitor.notify.AppActivities
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.NotificationGroups
import app.mauri.sukrara.monitor.notify.NotificationIds
import app.mauri.sukrara.monitor.sensorend.SensorEndAlarm
import java.time.Duration
import java.time.Instant
import app.mauri.sukrara.core.graph.R as GraphR

private const val TAG = "Sukrara.monitor"

/** Starts [MonitoringService] in the foreground; false when Android refuses (background start, missing permission). */
class AndroidServiceLauncher(
    private val context: Context,
) : ServiceLauncher {
    override fun launch(): Boolean =
        try {
            context.startForegroundService(Intent(context, MonitoringService::class.java))
            true
        } catch (e: ServiceStartNotAllowedException) {
            Log.w(TAG, "start refused: ${e.javaClass.simpleName}")
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "start refused: ${e.javaClass.simpleName}")
            false
        }
}

/** "Monitoring stopped — tap to resume": the tap starts the service (a notification tap may start one). */
class AndroidStoppedNotice(
    private val context: Context,
) : StoppedNotice {
    override fun show() {
        val resume =
            PendingIntent.getForegroundService(
                context,
                0,
                Intent(context, MonitoringService::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        post(R.string.monitor_stopped_title, R.string.monitor_stopped_text, R.string.monitor_action_resume, resume)
    }

    override fun lost() {
        val open = PendingIntent.getActivity(context, 0, AppActivities.launch(context), PendingIntent.FLAG_IMMUTABLE)
        post(R.string.monitor_lost_title, R.string.monitor_lost_text, R.string.monitor_lost_action, open)
    }

    /**
     * *Sukrara isn't monitoring*: it crashes again and again ([page] = what to do about it). Posted by the crashing
     * process itself, so without [SoundGap]'s or any other part of the app.
     */
    fun keepsStopping(page: Intent) {
        val open = PendingIntent.getActivity(context, 1, page, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val text = context.getString(R.string.monitor_keeps_stopping_text)
        context.getSystemService(NotificationManager::class.java).notify(
            NotificationIds.KEEPS_STOPPING,
            Notification
                .Builder(context, Channels.STATUS)
                .setSmallIcon(GraphR.drawable.monitor_ic_no_readings)
                .setContentTitle(context.getString(R.string.monitor_lost_title))
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_ERROR)
                .setContentIntent(open)
                // once, not at every try in the background
                .setOnlyAlertOnce(true)
                // as the other notices here: never bundled with the glucose notification
                .setGroup(GROUP.key)
                .build(),
        )
    }

    fun cancelKeepsStopping() = NotificationGroups.cancel(context, NotificationIds.KEEPS_STOPPING, GROUP)

    private fun post(
        title: Int,
        text: Int,
        button: Int,
        tap: PendingIntent,
    ) {
        // at once, never waiting in SoundGap: Android is stopping the service, a waiting post could die with the process.
        // Its sound holds back an alert that comes within the second (it waits the rest instead of ringing muted). In the
        // info group: never ungrouped beside the glucose notification, Android would bundle the two (#156)
        NotificationGroups.postNow(context, NotificationIds.MONITORING_STOPPED, Channels.STATUS) {
            Notification
                .Builder(context, Channels.STATUS)
                .setSmallIcon(GraphR.drawable.monitor_ic_no_readings)
                .setContentTitle(context.getString(title))
                .setContentText(context.getString(text))
                .setStyle(Notification.BigTextStyle().bigText(context.getString(text)))
                .setCategory(Notification.CATEGORY_ERROR)
                .setContentIntent(tap)
                .addAction(Notification.Action.Builder(null, context.getString(button), tap).build())
                .setAutoCancel(true)
        }
    }

    override fun cancel() = NotificationGroups.cancel(context, NotificationIds.MONITORING_STOPPED, GROUP)

    private companion object {
        val GROUP = NotificationGroups.Group.INFO
    }
}

/**
 * THE monitor's alarms on AlarmManager: the health check, the freshness step and the alert checks ([alertCheck]), all
 * through [AlarmPolicy]. The health check and the freshness step log a refusal (they are retried on the next fire,
 * boot or reading); an alert check throws it, so the alert runtime counts and shows it.
 */
class AndroidAlarms(
    private val context: Context,
) : Alarms {
    private val am = context.getSystemService(AlarmManager::class.java)

    override fun scheduleHealthCheck(after: Duration) {
        runCatching {
            set(Wakeup.HealthCheck, SystemClock.elapsedRealtime() + after.toMillis(), monitorIntent(MonitorReceiver.ACTION_HEALTH_CHECK))
        }.onFailure { Log.w(TAG, "health check not scheduled: ${it.javaClass.simpleName}") }
    }

    override fun scheduleFreshnessStep(at: Instant?) {
        val pi = monitorIntent(MonitorReceiver.ACTION_FRESHNESS_STEP)
        runCatching {
            if (at == null) am.cancel(pi) else set(Wakeup.FreshnessStep, at.toEpochMilli(), pi)
        }.onFailure { Log.w(TAG, "freshness step not scheduled: ${it.javaClass.simpleName}") }
    }

    /**
     * One exact wake-up of [AlertCheckReceiver] at an epoch second the caller asks for; each call replaces the previous
     * one of [requestCode], null cancels it. On the elapsed clock, so a wall-clock change doesn't move it (TIME_SET
     * re-evaluates anyway). [requestCode]: [ALERT_CHECK] (the alert runtime) or [SENSOR_END_CHECK].
     */
    fun alertCheck(
        requestCode: Int,
        clock: Clock,
    ): AlertAlarm =
        AlertAlarm { at ->
            val pi = alertIntent(requestCode)
            if (at == null) {
                am.cancel(pi)
            } else {
                val inMs = ((at - clock.now().epochSecond) * 1000).coerceAtLeast(0)
                set(Wakeup.AlertCheck, SystemClock.elapsedRealtime() + inMs, pi)
            }
        }

    /**
     * The alert check that starts now may never end: Android can end the app while it reads what was saved, or the app takes
     * longer to start than a broadcast may, and the alarm that woke it is used up. So this one is set as it starts ([on]), a
     * minute away, and cancelled once the check is done.
     */
    fun checkAgain(on: Boolean) {
        val pi = alertIntent(ALERT_CHECK_AGAIN)
        runCatching {
            if (on) set(Wakeup.AlertCheck, SystemClock.elapsedRealtime() + CHECK_AGAIN_MS, pi) else am.cancel(pi)
        }.onFailure { Log.w(TAG, "alert check not scheduled again: ${it.javaClass.simpleName}") }
    }

    /**
     * THE one wake-up of [app.mauri.sukrara.core.model.wake.Wakes], [inMs] from now, replacing the last; null cancels it.
     * [SourceReadReceiver] runs what is due and keeps the phone awake until it ended.
     */
    fun sourceRead(inMs: Long?) {
        val pi =
            PendingIntent.getBroadcast(
                context,
                SOURCE_READ,
                Intent(context, SourceReadReceiver::class.java).setAction(SourceReadReceiver.ACTION_READ),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        runCatching {
            if (inMs == null) am.cancel(pi) else set(Wakeup.SourceRead, SystemClock.elapsedRealtime() + inMs, pi)
        }.onFailure { Log.w(TAG, "source read not scheduled: ${it.javaClass.simpleName}") }
    }

    /**
     * The alarm of the time before the first unlock ([LockedBootReceiver]: *No data* while Sukrara can't monitor), exact
     * and waking like an alert check. Set and cancelled only by that receiver, which is direct-boot aware.
     */
    fun lockedBoot(clock: Clock): AlertAlarm =
        AlertAlarm { at ->
            val pi =
                PendingIntent.getBroadcast(
                    context,
                    LOCKED_BOOT,
                    Intent(context, LockedBootReceiver::class.java).setAction(LockedBootReceiver.ACTION_RING),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            if (at == null) {
                am.cancel(pi)
            } else {
                val inMs = ((at - clock.now().epochSecond) * 1000).coerceAtLeast(0)
                set(Wakeup.AlertCheck, SystemClock.elapsedRealtime() + inMs, pi)
            }
        }

    /**
     * The sensor-end notifier's two alarms: the next event ([SENSOR_END_CHECK]: reminder, window start, end) exact and
     * waking like an alert check, and a countdown's progress tick before it ([SENSOR_END_TICK], non-waking
     * [Wakeup.SensorTick]). Two, so a tick a sleeping phone holds back never stands in for the end (#140).
     */
    fun sensorEnd(clock: Clock): SensorEndAlarm {
        val exact = alertCheck(SENSOR_END_CHECK, clock)
        return SensorEndAlarm { event, tick ->
            exact.set(event)
            val pi = alertIntent(SENSOR_END_TICK)
            runCatching {
                if (tick ==
                    null
                ) {
                    am.cancel(pi)
                } else {
                    set(Wakeup.SensorTick, clock.here(Instant.ofEpochSecond(tick)).toEpochMilli(), pi)
                }
            }.onFailure { Log.w(TAG, "sensor tick not scheduled: ${it.javaClass.simpleName}") }
        }
    }

    private fun set(
        wakeup: Wakeup,
        at: Long,
        pi: PendingIntent,
    ) {
        val canExact = am.canScheduleExactAlarms()
        if (!canExact) Log.w(TAG, "exact alarms refused: ${wakeup.name} inexact")
        when (AlarmPolicy.call(wakeup, canExact)) {
            AlarmCall.ExactWhileIdle -> am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            AlarmCall.InexactWhileIdle -> am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            AlarmCall.ExactRtc -> am.setExact(AlarmManager.RTC, at, pi)
            AlarmCall.WindowRtc -> am.setWindow(AlarmManager.RTC, at, Duration.ofMinutes(1).toMillis(), pi)
        }
    }

    private fun monitorIntent(action: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            action.hashCode(),
            Intent(context, HealthCheckReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun alertIntent(requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, AlertCheckReceiver::class.java).setAction(AlertCheckReceiver.ACTION_CHECK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    companion object {
        const val ALERT_CHECK = 1
        const val SENSOR_END_CHECK = 2
        const val LOCKED_BOOT = 3
        const val SENSOR_END_TICK = 4

        /** The set's reminders and the reservoir prompt's end (`pumpcare`). */
        const val SET_CARE_CHECK = 5

        const val SOURCE_READ = 6

        /** [checkAgain]: beside the checks' own alarms, which a finished check has set anew. */
        const val ALERT_CHECK_AGAIN = 7
        private const val CHECK_AGAIN_MS = 60_000L
    }
}

/** Bluetooth adapter power from `BluetoothAdapter.ACTION_STATE_CHANGED`'s state; null = in between (ignored). */
fun bluetoothPower(state: Int): Boolean? =
    when (state) {
        BluetoothAdapter.STATE_ON -> true
        BluetoothAdapter.STATE_OFF, BluetoothAdapter.STATE_TURNING_OFF -> false
        else -> null
    }

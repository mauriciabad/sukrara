// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor

import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertLimits
import app.mauri.sukrara.core.model.Durations
import app.mauri.sukrara.monitor.alerts.AlertsModule
import app.mauri.sukrara.monitor.notify.NotificationGroups
import app.mauri.sukrara.monitor.service.AndroidAlarms

/**
 * The Application implements this, so receivers, the service and the sound provider reach the one [AlertsModule].
 * Before the first unlock after a restart the alerts run only when this phone monitors then: the wearer reading their
 * own sensor (docs/30-direct-boot.md, #160); otherwise only the locked-boot notice and its *No data* alarm do.
 */
interface AlertsHost {
    /** The one alerts module, or null when alerts don't run in this process now; decides that first (reads the role). */
    suspend fun awaitAlerts(): AlertsModule?

    /** [awaitAlerts] without waiting: null while it isn't decided yet, too. */
    val alertsNow: AlertsModule?
}

/** The one [AlertsModule], or null before the first unlock when this phone doesn't monitor then. */
internal suspend fun Context.awaitAlertsModule(): AlertsModule? = (applicationContext as? AlertsHost)?.awaitAlerts()

/** The saved alerts checked now, and again in a minute should Android end the app before this is done. */
internal suspend fun Context.checkAlerts() = checkOrAgain(AndroidAlarms(this)::checkAgain) { awaitAlertsModule()?.check() }

/** [awaitAlertsModule] without waiting (System UI's binder thread). */
internal val Context.alertsModuleNow: AlertsModule?
    get() = (applicationContext as? AlertsHost)?.alertsNow

/**
 * The alert's buttons (non-exported; immutable PendingIntents except the direct reply's): *Mute* (a chip like "1h", a
 * typed length, or a watch's own *Mute 30 min*), *Remind less*, *Remind as usual*, *Unmute*, and the swipe's tidy-up (of the glucose notification
 * carrying the alert, or of a separate alert). They work from the lock screen without opening the app. A reply that isn't a length in range changes
 * nothing and shows the notification again, which also takes the reply's spinner away.
 */
class AlertActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val kind = intent.getStringExtra(KIND) ?: return
        runAsync("alert action") {
            val module = context.awaitAlertsModule() ?: return@runAsync
            val runtime = module.runtime
            when (intent.action) {
                MUTE -> {
                    val minutes = minutes(intent)
                    if (minutes != null) runtime.mute(kind, minutes) else runtime.reshow(kind)
                }

                REMIND_LESS -> {
                    runtime.remindLess(kind)
                }

                REMIND_AS_USUAL -> {
                    runtime.remindAsUsual(kind)
                }

                UNMUTE -> {
                    runtime.unmute(kind)
                }

                // a follower's pump alarm swiped away (SPEC §8): it stays away until its next ring; its group is
                // tidied up like a separate glucose alert's
                PUMP_SEEN -> {
                    runtime.pumpSeen(kind)
                    NotificationGroups.tidy(context, NotificationGroups.Group.ALERTS)
                }

                // *Sensor ended* swiped away on a phone that follows (SPEC §10)
                SENSOR_ENDED_SEEN -> {
                    runtime.sensorEndedSeen()
                    NotificationGroups.tidy(context, NotificationGroups.Group.ALERTS)
                }

                TIDY -> {
                    // a swipe is an answer on this phone (#39) and keeps the alert away until its next ring (#195);
                    // the glucose notification that carried it comes back at once without it (silently), a separate
                    // alert's group is tidied up
                    val firing = intent.getStringExtra(FIRING)
                    runtime.swiped(kind, firing)
                    runtime.acknowledge(kind, swipe = true)
                    runtime.dismissed(kind, firing)
                    if (!intent.getBooleanExtra(GLUCOSE, false)) NotificationGroups.tidy(context, NotificationGroups.Group.ALERTS)
                    // seen: the glucose notification drops it too (a full-screen ring's own notification swiped)
                    AlertKind.fromWire(kind)?.let { module.presenter.swiped(it, firing) }
                }
            }
        }
    }

    companion object {
        /** *Mute*'s length: the button's own (a watch's *Mute 30 min*), else the one picked or typed; null: none that counts. */
        internal fun minutes(intent: Intent): Int? {
            val named = intent.getIntExtra(MINUTES, 0).takeIf { intent.hasExtra(MINUTES) }
            val minutes = named ?: RemoteInput.getResultsFromIntent(intent)?.getCharSequence(TYPED)?.let { Durations.parse(it.toString()) }
            return minutes?.takeIf { it > 0 && AlertLimits.ACTION_MUTE.valid(it.toDouble()) }
        }

        const val MUTE = "app.mauri.sukrara.alert.MUTE"
        const val REMIND_LESS = "app.mauri.sukrara.alert.REMIND_LESS"
        const val REMIND_AS_USUAL = "app.mauri.sukrara.alert.REMIND_AS_USUAL"
        const val UNMUTE = "app.mauri.sukrara.alert.UNMUTE"
        const val TIDY = "app.mauri.sukrara.alert.TIDY"
        const val PUMP_SEEN = "app.mauri.sukrara.alert.PUMP_SEEN"
        const val SENSOR_ENDED_SEEN = "app.mauri.sukrara.alert.SENSOR_ENDED_SEEN"

        /** [KIND] of [SENSOR_ENDED_SEEN]: it is no alert's. */
        const val SENSOR_ENDED = "sensor_ended"
        val ACTIONS = listOf(MUTE, REMIND_LESS, REMIND_AS_USUAL, UNMUTE, TIDY, PUMP_SEEN)
        const val KIND = "kind"

        /** The swiped notification's firing (its delete intent's own): a swipe of an older one changes nothing. */
        const val FIRING = "firing"

        /** The swiped notification was the glucose notification carrying the alert (docs/36), not a separate alert. */
        const val GLUCOSE = "glucose"
        const val TYPED = "minutes"

        /** The length a button names itself (min). */
        const val MINUTES = "muteMin"
    }
}

/**
 * The alert checks' exact alarms (non-exported: only `AndroidAlarms.alertCheck` sets them). Evaluates from the saved
 * record **without** the monitoring service (no data still alerts on time when Android killed it), re-arms the next
 * alarm, checks the sensor end, then asks the starter to bring the service back (it shows "Monitoring stopped —
 * tap to resume" when Android refuses). Boot, app update and clock changes reach the same check through
 * [BootReceiver], which starts the service once.
 */
class AlertCheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val action = intent.action) {
            ACTION_CHECK -> {
                runAsync(action) {
                    afterAlertCheck({ context.checkAlerts() }) { context.awaitAlertsModule()?.restarter?.restart() }
                }
            }

            // a sensor countdown swiped away: kept away for this sensor
            ACTION_COUNTDOWN_DISMISSED, ACTION_WARMUP_DISMISSED, ACTION_PAST_END_DISMISSED -> {
                runAsync(action) {
                    try {
                        context.awaitAlertsModule()?.sensorEnd?.dismissed(
                            warmup = action == ACTION_WARMUP_DISMISSED,
                            pastEnd = action == ACTION_PAST_END_DISMISSED,
                        )
                    } finally {
                        // the warm-up's was the glucose notification (#344): it comes back at once, whatever failed, and
                        // without the countdown just swiped away
                        if (action == ACTION_WARMUP_DISMISSED && MonitoringService.isRunning) {
                            val monitor = context.monitorHost.monitor
                            monitor.notification.carry(null)
                            monitor.repost()
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_CHECK = "app.mauri.sukrara.alert.CHECK"
        const val ACTION_COUNTDOWN_DISMISSED = "app.mauri.sukrara.sensor.COUNTDOWN_DISMISSED"
        const val ACTION_WARMUP_DISMISSED = "app.mauri.sukrara.sensor.WARMUP_DISMISSED"
        const val ACTION_PAST_END_DISMISSED = "app.mauri.sukrara.sensor.PAST_END_DISMISSED"
    }
}

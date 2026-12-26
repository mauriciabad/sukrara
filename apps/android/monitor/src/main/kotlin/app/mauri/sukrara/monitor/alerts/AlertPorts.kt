// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.model.pump.PumpAlarm
import kotlinx.coroutines.flow.Flow

/*
 * What the alert runtime drives. The Android implementations are AlertNotifier, AndroidAlarms.alertCheck and the module's
 * wiring; tests use fakes, so no test ever posts a real notification or sets a real alarm.
 */

/**
 * The unexplained-high checklist's notification (contracts/alerts/SPEC.md §9): [ask] posts it ([silent]: no sound, a
 * restart's resume or her *Alert sources* quiet highs), [clear] takes it away.
 */
interface HighCheckPresenter {
    fun ask(silent: Boolean)

    fun clear()
}

/** Shows and removes alert notifications: one slot per [AlertGroup] (an alert, or its side's muted card). */
interface AlertPresenter {
    /**
     * Posts [firing] ([silent]: no sound: shown again after a restart, or its value updated, #195). [who] = the followed
     * person, or null; [relaxedMin] > 0: the side reminds less (offer *Remind as usual*). [now]: the value's look is
     * the reading's at this time (its time once late, struck from 5 min); by default the reading's own time (fresh).
     */
    fun show(
        firing: Firing,
        settings: AlertSettings,
        silent: Boolean,
        who: String?,
        relaxedMin: Int,
        now: Long = firing.reading?.t ?: firing.at,
    )

    /**
     * Whether [group]'s alert is still on screen: false once the person swiped or tapped it away (#195: an update
     * never brings it back).
     */
    fun isShowing(group: AlertGroup): Boolean = true

    /**
     * The alert as a plain notification, when [show] failed (0.14.1: strings [show] looks up by name were missing from
     * the release build, and no alert was posted): [firing]'s kind, its value with the unit and the arrow, [who], and
     * *Open Sukrara*, built only from resources the code names directly and plain values. On the alert's own channel
     * (its sound, vibration and Do Not Disturb behaviour), in the group's slot; no actions that need the alert's words.
     */
    fun showPlain(firing: Firing, settings: AlertSettings, silent: Boolean, who: String?)

    /**
     * The last resort when [showPlain] failed too: "Sukrara couldn't show an alert · Open Sukrara" on the `status`
     * channel (*Monitoring problems*), in [group]'s slot (a later alert replaces it, [clear] removes it). [kind]: the alert's.
     */
    fun showProblem(group: AlertGroup, kind: AlertKind, silent: Boolean)

    /** A ring is on its way, before anything else is asked of Android: the phone stays awake until it has sounded. */
    suspend fun awake() = Unit

    /** Right before an alert rings: waits (a second at most) until nothing of the app's can mute its sound. */
    suspend fun beforeRing() = Unit

    /**
     * Whether a ring that nobody heard in [slot] (an alert's group, a pump alarm's kind, *Sensor ended*) is tried again by itself. False
     * where it is known that nothing would come out and a try costs the person something: it stays due until this says otherwise.
     */
    fun triesAgain(slot: String): Boolean = true

    /**
     * Waits until the rings of one moment have sounded, those of [due] in any order, and sounds what Android didn't play:
     * how each came out ([RingProof]). Only then does a ring count as rung.
     */
    suspend fun prove(due: List<DueRing>): List<Rang> =
        due.map { if (it.posted) Rang(Rang.By.ANDROID, "rang") else Rang(Rang.By.NOBODY, "couldn't be shown") }

    /**
     * The person has just answered [slot]'s alert ([DueRing.slot], null: all of them): its ring stops, and one still on its way never
     * sounds. Told before the runtime takes the answer in, which waits while a ring is being proven; from any thread.
     */
    fun answered(slot: String?) = Unit

    /**
     * The person closed an alarm's page: [slot]'s ring stops as [answered] stops it, but one that nobody has heard yet is still due. The
     * slots of which this has to be said after they were taken for rung: Android's sound for them had only just begun ([RingProof.close]).
     */
    fun closed(slot: String): Set<String> = emptySet()

    /** Whether [slot]'s newest ring began only after that: it isn't the closed page's, and stays as it is ([RingProof.rangAfterClose]). */
    fun rangAfterClose(slot: String): Boolean = false

    /** Right before a post, when Android has returned from every earlier one: what lands from now on is new ([RingProof.landed]). */
    fun landed() = Unit

    /**
     * Android's own sound for [group] stops, and its alert shows again without one: a loud post that had been given up returned after
     * all, and it rang another way; or the person closed the alarm's page.
     */
    fun late(group: AlertGroup) = Unit

    /** Replaces the group's slot with "[side] alerts muted · until [until]" (count-down, Unmute, Change time). */
    fun showMuted(group: AlertGroup, side: Side, kind: AlertKind, until: Long, settings: AlertSettings, now: Long)

    /** [group]'s notification goes. Its sound of Sukrara's own is stopped by [answered], before: this may run late. */
    fun clear(group: AlertGroup)

    /**
     * A follower's pump alarm (SPEC §8): [kind]'s own notification on *Pump alarms*, worded by [cause] (the pump's alarm
     * its body names, began at its `t`), [who] the followed person; [silent]: shown again without sound. Never through
     * the glucose notification: it is about the pump, not the glucose value.
     */
    fun showPump(kind: PumpAlertKind, cause: PumpAlarm, who: String?, silent: Boolean) = Unit

    fun clearPump(kind: PumpAlertKind) = Unit

    /**
     * *Sensor ended* on a phone that doesn't read your own glucose (SPEC §10), sounding as no data does here, like an
     * [alarm] or not (null: no data is off, so without sound): [who] the followed person; [sure]: the sensor ended, false = only that no readings come past the last
     * end known; [silent]: shown again without sound.
     */
    fun showSensorEnded(who: String?, sure: Boolean, alarm: Boolean?, silent: Boolean) = Unit

    fun clearSensorEnded() = Unit
}

/**
 * A computer: it sleeps and has to ask its source (SPEC §1 "A source that must be asked"), and it is never the wearer's own phone,
 * whoever's glucose it shows. A phone has none.
 */
class SourceAsked(
    /** How long nothing could run since this was last called (s): asleep, or stopped by the system. */
    val slept: () -> Long,
    /** When the source last answered in this run, with a reading or without (epoch s); null = not yet. */
    val answeredAt: Flow<Long?>,
)

/** The one exact wake-up of the alert runtime: [AlertRuntime.tick] at [at] (epoch s); null = none needed. */
fun interface AlertAlarm {
    fun set(at: Long?)
}

/** Sends the wearer's `alert` events to the followers (publisher; a no-op until it is wired). */
fun interface AlertEventSink {
    fun publish(event: AlertEvent)

    /**
     * Whether anyone follows now (sharing runs with an active follower): the escalation's history line says the
     * followers were told only then (PROTOCOL-v2 "Leave").
     */
    fun listening(): Boolean = true
}

/**
 * Restarts the monitoring service after a check found it dead (`MonitorStarter`; it surfaces a denial).
 * Suspends until the start was tried, so the alarm's broadcast (and its foreground-service start exemption) is still
 * alive when it happens.
 */
fun interface MonitorRestarter {
    suspend fun restart()
}

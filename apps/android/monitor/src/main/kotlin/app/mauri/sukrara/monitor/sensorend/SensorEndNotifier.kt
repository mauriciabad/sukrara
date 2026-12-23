// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.sensorend

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.HiddenCountdowns
import app.mauri.sukrara.core.model.SensorEndConfig
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.graph.cardInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The sensor notices the notifier shows (each its own notification). */
enum class SensorNotice { REMINDER, COUNTDOWN, WARMUP, READY, ENDED }

/** What the sensor-end notifier shows (Android: [AndroidSensorEndPresenter]; tests: a fake). All times epoch s. */
interface SensorEndPresenter {
    fun remind(end: Long, now: Long, text: ReminderText)

    /** The end countdown; [promote] = ask for a Live Update (only while the glucose chip is off). */
    fun countdown(end: Long, hours: Int, now: Long, promote: Boolean)

    /** The warm-up countdown to [warmupEnd]; [waiting] = past it, "Almost ready" without a timer. */
    fun warmup(start: Long, warmupEnd: Long, now: Long, waiting: Boolean)

    fun ready()

    fun ended()

    fun cancel(notice: SensorNotice)
}

/**
 * The notifier's two alarms: [event] = the next moment that matters (exact, waking, on time), [tick] = a progress
 * refresh before it (non-waking); null cancels each.
 */
fun interface SensorEndAlarm {
    fun set(event: Long?, tick: Long?)
}

/** The settings the notifier plans with: Settings › Sensor end, the countdown hours, the glucose chip. */
data class SensorEndSettings(val config: SensorEndConfig, val countdownHours: Int, val chip: Boolean)

/**
 * Sensor-end reminders, the end and warm-up countdowns, *Sensor ready* and *Sensor ended* for the wearer
 * ([SensorEndPlan] has the rules). Every trigger recomputes what should show **now** and sets one alarm for the next
 * moment that matters, so a changed sensor, zone or setting never leaves a stale alarm:
 * - [update]: the hub's sensor and newest reading while the service runs, and every settings change;
 * - [gone]: the sensor isn't read any more, also with the service stopped;
 * - [check]: the alarm, boot, app update, time change (from the saved sensor alone: the hub may not know it yet);
 * - [unlocked]: an unlock that brings a reminder forward; [dismissed]: a countdown swiped away (kept away for it);
 * - [showAgain]: the person asked for the swiped countdowns back (home's *Show countdown*, #226).
 */
class SensorEndNotifier(
    private val store: StateStore<SensorEndMemory>,
    private val presenter: SensorEndPresenter,
    private val alarm: SensorEndAlarm,
    private val clock: Clock,
    private val settings: suspend () -> SensorEndSettings,
) {
    private val mutex = Mutex()

    /** What a swipe hid for this sensor (#226). The Live Update guide: never reposted by itself, only when asked. */
    val hidden: Flow<HiddenCountdowns> =
        store.data
            .map { m ->
                val worn = m.known && !m.parked
                HiddenCountdowns(end = worn && m.countdownDismissed, warmup = worn && m.warmupDismissed && m.firstReading == 0L)
            }.distinctUntilChanged()

    /**
     * *Show countdown* (#226: a countdown swiped away by mistake): both swiped countdowns come back for this sensor (and
     * the warm-up's *Sensor ready*), each only while its time runs.
     */
    suspend fun showAgain() {
        mutex.withLock { store.update { it.copy(countdownDismissed = false, warmupDismissed = false) } }
        check()
    }

    /**
     * The hub's [sensor] and the newest reading's time ([latestS]); [wearer] false (a follower, no role) clears
     * everything: only the phone that wears the sensor reminds. No sensor ([SensorState.None]: forgotten, or not read
     * yet after a restart or before the first unlock), or a new one whose dates its source doesn't say, takes every
     * notice down but keeps what was announced for the sensor, so the same sensor coming back never announces it again
     * (#102).
     */
    suspend fun update(
        wearer: Boolean,
        sensor: SensorState,
        latestS: Long?,
        s: SensorEndSettings,
    ) = mutex.withLock {
        val now = clock.now().epochSecond
        val before = store.data.first()
        if (!wearer) return@withLock forget(before)
        val info = sensor.cardInfo()
        // no sensor, or a new one with no dates yet (MiniMed only says that it warms up): the last one's notices go
        if (sensor == SensorState.None || (sensor is SensorState.WarmingUp && info == null)) return@withLock park(before)
        val mem =
            when {
                info != null -> {
                    val warmupEnd = info.warmupEndS ?: 0
                    SensorEndPlan.remember(before, info.startS, info.endS, warmupEnd, s.config.hashCode(), now, sensor.id())
                }

                // an end before the planned one: the sensor stopped early
                sensor == SensorState.Ended && before.known -> {
                    SensorEndPlan.remember(before, before.start, minOf(before.end, now), before.warmupEnd, s.config.hashCode(), now)
                }

                // Bluetooth off, a missing core, a step for the person: the planned sensor still holds (a parked one
                // waits for the sensor itself: Juggluco's first state says nothing about the sensor that was forgotten)
                before.known && !before.parked -> {
                    SensorEndPlan.remember(before, before.start, before.end, before.warmupEnd, s.config.hashCode(), now)
                }

                else -> {
                    return@withLock
                }
            }
        // a new sensor: the old one's notices go
        if (before.known && (mem.start != before.start || mem.id != before.id)) SensorNotice.entries.forEach(presenter::cancel)
        apply(mem, latestS?.takeIf { it >= mem.start }, s, now)
    }

    /**
     * The sensor planned for isn't read any more (forgotten, another source chosen, monitoring turned off), whether or not
     * the service runs to hear it from the hub: its notices go, as for no sensor in [update].
     */
    suspend fun gone() = mutex.withLock { park(store.data.first()) }

    /** Re-plans from the saved sensor now (alarm, boot, time change). */
    suspend fun check() =
        mutex.withLock {
            val before = store.data.first()
            if (!before.known || before.parked) return@withLock alarm.set(null, null)
            val s = settings()
            val now = clock.now().epochSecond
            apply(SensorEndPlan.remember(before, before.start, before.end, before.warmupEnd, s.config.hashCode(), now), null, s, now)
        }

    /** The phone was unlocked: recorded and re-planned only when it brings a reminder forward. */
    suspend fun unlocked() =
        mutex.withLock {
            val before = store.data.first()
            val s = settings()
            val now = clock.now().epochSecond
            if (!SensorEndPlan.unlockWanted(before, s.config, now, clock.zone)) return@withLock
            apply(before.copy(lastUnlock = now), null, s, now)
        }

    /**
     * A countdown was swiped away: not shown again for this sensor ([warmup] = the warm-up one, and no "ready"). The end
     * countdown also goes by itself at the end (its timeout sends the same intent): that is no swipe.
     */
    suspend fun dismissed(warmup: Boolean) =
        mutex.withLock {
            val now = clock.now().epochSecond
            val timedOut = !warmup && store.data.first().let { it.known && now >= it.end - SensorEndPlan.TICK_WINDOW }
            if (!timedOut) store.update { if (warmup) it.copy(warmupDismissed = true) else it.copy(countdownDismissed = true) }
            presenter.cancel(if (warmup) SensorNotice.WARMUP else SensorNotice.COUNTDOWN)
        }

    private suspend fun forget(before: SensorEndMemory) {
        SensorNotice.entries.forEach(presenter::cancel)
        if (before != SensorEndMemory()) store.update { SensorEndMemory() }
        alarm.set(null, null)
    }

    /** No sensor now: nothing shows or is planned, what was announced for the sensor stays ([SensorEndMemory.parked]). */
    private suspend fun park(before: SensorEndMemory) {
        SensorNotice.entries.forEach(presenter::cancel)
        if (before.known && !before.parked) store.update { it.copy(parked = true) }
        alarm.set(null, null)
    }

    /**
     * Shows what [SensorEndPlan.plan] says for [m0] at [now]. The memory is saved **before** anything is posted: a
     * process killed in between (an app update, Android) never announces the same step twice (#102).
     */
    private suspend fun apply(
        m0: SensorEndMemory,
        first: Long?,
        s: SensorEndSettings,
        now: Long,
    ) {
        val p = SensorEndPlan.plan(s.config, s.countdownHours, now, clock.zone, m0, first)
        var mem = m0
        if (p.warmup) mem = mem.copy(warmupShown = true)
        if (p.ready) mem = mem.copy(readyShown = true)
        // remembered: after a restart the warm-up must not come back before the next reading
        if (first != null && mem.firstReading == 0L) mem = mem.copy(firstReading = first)
        p.remind?.let { mem = mem.copy(lastReminder = it) }
        if (p.ended) mem = mem.copy(endedShown = true, lastEnded = now)
        store.update { mem }

        if (p.warmup) {
            presenter.warmup(mem.start, mem.warmupEnd, now, p.warmupWaiting)
        } else {
            // the first reading (or the give-up) ends it, whatever it shows
            presenter.cancel(SensorNotice.WARMUP)
        }
        if (p.ready) presenter.ready()
        if (p.showReminder) presenter.remind(mem.end, now, p.remindText)
        if (p.countdown) {
            presenter.countdown(
                mem.end,
                s.countdownHours,
                now,
                promote = !s.chip,
            )
        } else {
            presenter.cancel(SensorNotice.COUNTDOWN)
        }
        if (p.dropReminder) presenter.cancel(SensorNotice.REMINDER)
        if (p.ended) {
            presenter.cancel(SensorNotice.REMINDER)
            presenter.ended()
        }
        alarm.set(p.next, p.tick)
    }
}

/** The source's identity of the sensor (its serial), or null when the source doesn't know one. */
private fun SensorState.id(): String? =
    when (this) {
        is SensorState.WarmingUp -> id
        is SensorState.Active -> id
        else -> null
    }

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.sensorend

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.HiddenCountdowns
import app.mauri.sukrara.core.model.SensorEndConfig
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SensorTiming
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.graph.cardInfo
import app.mauri.sukrara.monitor.hub.GlucoseHubImpl
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The sensor notices the notifier shows (each its own notification). */
enum class SensorNotice { REMINDER, COUNTDOWN, WARMUP, READY, ENDED }

/** What the sensor-end notifier shows (Android: [AndroidSensorEndPresenter]; tests: a fake). All times epoch s. */
interface SensorEndPresenter {
    fun remind(end: Long, now: Long, text: ReminderText)

    /** The end countdown; [promote] = ask for a Live Update (only while the glucose chip is off). */
    fun countdown(end: Long, hours: Int, now: Long, promote: Boolean)

    /** Past its [end] and still sending: in the countdown's place, no timer; readings can stop at any moment (#343). */
    fun pastEnd(end: Long, now: Long, promote: Boolean)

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

    /** When this process began to listen: readings that stopped before it may only be on their way back. */
    private val since = clock.now().epochSecond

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
     * (#102). [shownUntilS]: until when the source's app still shows the last reading's number ([AlertUiState.shownUntil]; null = it
     * doesn't). It only puts off *Sensor ended*, and is saved for [check].
     */
    suspend fun update(
        wearer: Boolean,
        sensor: SensorState,
        latestS: Long?,
        s: SensorEndSettings,
        shownUntilS: Long? = null,
    ) = mutex.withLock {
        val now = clock.now().epochSecond
        val saved = store.data.first().at(now)
        if (!wearer) return@withLock forget(saved)
        val info = sensor.cardInfo()
        // no sensor, or a new one with no dates yet (MiniMed only says that it warms up): the last one's notices go
        if (sensor == SensorState.None || (sensor is SensorState.WarmingUp && info == null)) return@withLock park(saved)
        // one of no identity, and a source that gives neither that nor an end: the end planned for was worked out from MiniMed's
        // warm-up message (until 0.26), nobody said it (#344). A sensor with an id only waits for its source to say it again
        if (sensor is SensorState.Active && info == null && saved.known && !saved.parked && saved.id.isEmpty()) {
            return@withLock forget(saved)
        }
        // one well ahead of the clock is from before the clock was put back, and its source keeps saying it (#358): it is no news,
        // now or when the clock is right again. The hub leaves such readings out by the same limit
        val latest = latestS?.takeIf { it <= now + GlucoseHubImpl.FUTURE_TOLERANCE.seconds }
        val before = heard(saved, sensor, latest, now)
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
        val newest = latest?.takeIf { it >= mem.start }
        // its source has just started: the readings get as long as the hub gives them, never *Sensor ended* before
        val wait = (sensor as? SensorState.PastEnd)?.sourceStart?.let { it.epochSecond + SensorEndPlan.BACK_WAIT } ?: 0
        // its source has said since the start that the last number still shows: no reading is on its way back
        val heard = wait == 0L && shownUntilS != null
        // also for a sensor just met (a source chosen now): one already past its end may still send
        val met =
            mem.copy(
                lastReading = maxOf(mem.lastReading, newest ?: 0),
                waitUntil = if (heard) 0 else SensorEndPlan.waitUntil(mem.waitUntil, wait, now),
                shownUntil = shownUntilS ?: 0,
            )
        apply(met, newest, s, now)
    }

    /**
     * What [m] knows of its sensor's readings with the hub's [sensor] and the newest reading at [latestS] (#343). Readings
     * that come back after *Sensor ended* take it down, and it comes again when they stop again: no data is quiet by then
     * (contracts/alerts/SPEC.md §1), so it is what tells the person.
     */
    private fun heard(
        m: SensorEndMemory,
        sensor: SensorState,
        latestS: Long?,
        now: Long,
    ): SensorEndMemory {
        if (!m.known) return m
        val newest = latestS?.takeIf { it >= m.start } ?: 0
        val last = m.copy(lastReading = maxOf(m.lastReading, newest))
        // the hub's word: the source said it, or its readings had their time to come back after a start
        if (sensor == SensorState.Ended) return last.copy(stopped = true, waitUntil = 0)
        if (newest == 0L || now - newest > SensorTiming.STOPPED_AFTER_S) return last
        // only a newer reading says something of the sensor: not Bluetooth off after it ended, nor the stored one after a start
        if (newest <= m.lastReading) return last
        if (m.endedShown) presenter.cancel(SensorNotice.ENDED)
        return last.copy(stopped = false, waitUntil = 0, endedShown = false, lastEnded = 0)
    }

    /**
     * The sensor planned for isn't read any more (forgotten, another source chosen, monitoring turned off), whether or not
     * the service runs to hear it from the hub: its notices go, as for no sensor in [update].
     */
    suspend fun gone() = mutex.withLock { park(store.data.first()) }

    /** Re-plans from the saved sensor now (alarm, boot, time change). */
    suspend fun check() =
        mutex.withLock {
            val s = settings()
            val now = clock.now().epochSecond
            val before = store.data.first().at(now)
            if (!before.known || before.parked) return@withLock alarm.set(null, null)
            apply(SensorEndPlan.remember(before, before.start, before.end, before.warmupEnd, s.config.hashCode(), now), null, s, now)
        }

    /** The phone was unlocked: recorded and re-planned only when it brings a reminder forward. */
    suspend fun unlocked() =
        mutex.withLock {
            val s = settings()
            val now = clock.now().epochSecond
            val before = store.data.first().at(now)
            if (!SensorEndPlan.unlockWanted(before, s.config, now, clock.zone)) return@withLock
            apply(before.copy(lastUnlock = now), null, s, now)
        }

    /**
     * A countdown was swiped away: not shown again for this sensor ([warmup] = the warm-up one, and no "ready"; [pastEnd] =
     * the end's, past it or in its last minute). The end countdown also goes by itself in its last minute (its timeout sends
     * the same intent): that is no swipe, and what comes after it is shown.
     */
    suspend fun dismissed(
        warmup: Boolean,
        pastEnd: Boolean = false,
    ) {
        val timedOut =
            mutex.withLock {
                val now = clock.now().epochSecond
                val timedOut =
                    !warmup && !pastEnd && store.data.first().let { it.known && now >= it.end - SensorEndPlan.TICK_WINDOW }
                if (!timedOut) store.update { if (warmup) it.copy(warmupDismissed = true) else it.copy(countdownDismissed = true) }
                presenter.cancel(if (warmup) SensorNotice.WARMUP else SensorNotice.COUNTDOWN)
                timedOut
            }
        if (timedOut) check()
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
     * process killed in between (an app update, Android) never announces the same step twice (#102). Once saved, it is
     * posted: a check whose time is over ends after it (#361).
     */
    private suspend fun apply(
        m0: SensorEndMemory,
        first: Long?,
        s: SensorEndSettings,
        now: Long,
    ) {
        // the readings stopped while the app wasn't running (the phone was off at the end): time for them to come back
        val stop = maxOf(m0.end, m0.lastReading + SensorTiming.STOPPED_AFTER_S, m0.shownUntil)
        val missed = m0.over(now) && !m0.stopped && !m0.endedShown && m0.waitUntil == 0L && since > stop + SensorEndPlan.BACK_SLACK
        val m = if (missed) m0.copy(waitUntil = now + SensorEndPlan.BACK_WAIT) else m0
        val p = SensorEndPlan.plan(s.config, s.countdownHours, now, clock.zone, m, first)
        var mem = m
        if (p.warmup) mem = mem.copy(warmupShown = true)
        if (p.ready) mem = mem.copy(readyShown = true)
        // remembered: after a restart the warm-up must not come back before the next reading
        if (first != null && mem.firstReading == 0L) mem = mem.copy(firstReading = first)
        p.remind?.let { mem = mem.copy(lastReminder = it) }
        if (p.ended) mem = mem.copy(endedShown = true, lastEnded = now)
        withContext(NonCancellable) {
            store.update { mem }
            show(p, mem, s, now)
        }
    }

    private fun show(
        p: SensorEndPlan.Plan,
        mem: SensorEndMemory,
        s: SensorEndSettings,
        now: Long,
    ) {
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
        } else if (p.pastEnd) {
            presenter.pastEnd(mem.end, now, promote = !s.chip)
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
        is SensorState.PastEnd -> id
        else -> null
    }

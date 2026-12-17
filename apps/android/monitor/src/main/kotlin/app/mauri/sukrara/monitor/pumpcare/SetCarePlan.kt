// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.pumpcare

import app.mauri.sukrara.core.model.pump.PumpSets
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * What the set-care notifier remembers (typed DataStore `set_care`), all epoch seconds: the set it planned for
 * ([siteStart], [lifeDays], [type], [pod]; 0 = none; [gone] = not there now: the same set back goes on with its plan),
 * [since] (slots at or before it never fire: they passed before the planner knew them), [config] (the reminders'
 * settings the slots were planned with), [lastSlot] (the last slot shown or passed), [reminded] (when one last showed),
 * [snooze] (*Snooze* until; 0 = none), [wait] (a late reminder waiting for the night's end), the
 * reservoir prompt's [refillAsked] / [refillAnswered] (the refill each was about), the pump's last insulin [units] at
 * [unitsT] and the last [jump] they made (a refill of a source without refill events).
 */
@Serializable
data class SetCareMemory(
    val siteStart: Long = 0,
    val lifeDays: Int = 0,
    val type: String? = null,
    val pod: Boolean = false,
    val gone: Boolean = false,
    val since: Long = 0,
    val config: Int = 0,
    val lastSlot: Long = 0,
    val reminded: Long = 0,
    val snooze: Long = 0,
    val wait: Long = 0,
    val refillAsked: Long = 0,
    val refillAnswered: Long = 0,
    val units: Double? = null,
    val unitsT: Long = 0,
    val jump: Long = 0,
    /** The day (epoch day) whose set-and-sensor hint she closed on the Pump page (0 = none): it stays closed that day. */
    val sameDayClosed: Long = 0,
    /** The pump's clock as CareLink last placed it ([PumpClockNow]; null = not known) and when ([clockT]). */
    val clockOffset: Long? = null,
    val clockT: Long = 0,
    /** The new-time-zone prompt: the mismatch up now ("" = none), the one she swiped, and how far apart ([PumpClockPrompt]). */
    val clockAsked: String = "",
    val clockSeen: String = "",
    val clockApart: Long = 0,
    /** She was told that the reminders stopped ([SetNotice.NO_DAYS]): once, until a set with its days is on again. */
    val toldNoDays: Boolean = false,
) {
    /** The pump's clock as saved, for a check from the saved state alone. */
    val clock: PumpClockNow? get() = clockOffset?.let { PumpClockNow(it, clockT) }

    /** How far the pump's clock is behind this phone's while they don't match (the Pump page's line), else null. */
    val clockOff: Long? get() = clockApart.takeIf { it != 0L }

    val known: Boolean get() = siteStart > 0 && !gone

    /** As it can be at [now]: a clock that was ahead and is put right leaves nothing from after now to wait for. */
    fun until(now: Long): SetCareMemory =
        if (since <= now && lastSlot <= now && reminded <= now) {
            this
        } else {
            copy(
                since = minOf(since, now),
                lastSlot = minOf(lastSlot, now),
                reminded = reminded.takeIf { it <= now } ?: 0,
                snooze = 0,
                wait = 0,
            )
        }

    /** The refill asked about and not answered, still worth asking at [now] (the Pump page shows the same question). */
    fun pendingRefill(now: Long): Long? =
        refillAsked.takeIf {
            it > 0 &&
                it > refillAnswered &&
                now - it < PumpSets.ASK_WITHIN_S &&
                (!known || siteStart < it - PumpSets.WITH_REFILL_S)
        }
}

/**
 * The set reminders' timing (pure, JVM-tested; docs/50 "The infusion set"), over the slots
 * [app.mauri.sukrara.core.model.pump.SetReminderPlan.slots] gives:
 * - A slot shows at its time; one missed while the phone was off or asleep shows late, within [LATE_S], but a late one
 *   that would show in THE night ([nightFrom]–[nightTo], minutes; may wrap midnight) waits for its end. Of several
 *   missed only the latest; slots that passed before the planner knew them (a new set, edited reminders) never fire.
 * - Once it's late, one a day: after a missed one that came today, today's own stays quiet.
 * - *Snooze* brings it back [SNOOZE_S] later (a snooze ending in the night: at its end).
 * - One alarm: the next slot, snooze or wait.
 */
object SetCarePlan {
    const val SNOOZE_S = 3600L
    const val LATE_S = 16 * 3600L

    /**
     * A slot shown this soon after its time is on time, in the night too: Android may hold a sleeping phone's alarm back
     * until 9 to 15 minutes after the app's last one.
     */
    const val ON_TIME_S = 15 * 60L

    data class Plan(
        val remind: Boolean,
        val mem: SetCareMemory,
        val next: Long?,
    )

    fun plan(
        m: SetCareMemory,
        slots: List<Long>,
        now: Long,
        nightFrom: Int,
        nightTo: Int,
        zone: ZoneId,
        /** A slot that has nothing left to say now ([app.mauri.sukrara.core.model.pump.SetReminderPlan.had]). */
        had: (Long) -> Boolean = { false },
    ): Plan {
        var mem = m
        var remind = false
        val open = slots.filter { it > mem.since && it > mem.lastSlot }
        val passed = open.filter { it <= now }.maxOrNull()
        if (passed != null) {
            val late = now - passed > ON_TIME_S
            when {
                now - passed >= LATE_S || had(passed) -> {
                    mem = mem.copy(lastSlot = passed)
                }

                late && night(now, nightFrom, nightTo, zone) -> {
                    mem = mem.copy(wait = nightEnd(now, nightTo, zone))
                }

                else -> {
                    remind = true
                    mem = mem.copy(lastSlot = passed, reminded = now, snooze = 0, wait = 0)
                }
            }
        }
        if (!remind && mem.snooze in 1..now) {
            remind = true
            mem = mem.copy(snooze = 0, wait = 0)
        }
        if (!remind && mem.wait in 1..now) {
            // the wait ended: the slot it held shows now
            val held = slots.filter { it > mem.since && it > mem.lastSlot && it <= now }.maxOrNull()
            remind = held != null && now - held < LATE_S
            mem = mem.copy(wait = 0, lastSlot = held ?: mem.lastSlot, reminded = if (remind) now else mem.reminded)
        }
        val next =
            listOfNotNull(
                slots.firstOrNull { it > now && it > mem.lastSlot },
                mem.snooze.takeIf { it > now },
                mem.wait.takeIf { it > now },
            ).minOrNull()
        return Plan(remind, mem, next)
    }

    /** When *Snooze* at [now] brings the reminder back: an hour later, or the night's end if that falls in the night. */
    fun snoozeUntil(
        now: Long,
        nightFrom: Int,
        nightTo: Int,
        zone: ZoneId,
    ): Long {
        val t = now + SNOOZE_S
        return if (night(t, nightFrom, nightTo, zone)) nightEnd(t, nightTo, zone) else t
    }

    /** [t] is in THE night (start inclusive, end exclusive; equal = no night). */
    fun night(
        t: Long,
        from: Int,
        to: Int,
        zone: ZoneId,
    ): Boolean {
        if (from == to) return false
        val local = Instant.ofEpochSecond(t).atZone(zone).toLocalTime()
        val m = local.hour * 60 + local.minute
        return if (from < to) m in from until to else m >= from || m < to
    }

    /** The next end of the night after [t] (the wake-up time). */
    fun nightEnd(
        t: Long,
        to: Int,
        zone: ZoneId,
    ): Long {
        val local = LocalDateTime.ofInstant(Instant.ofEpochSecond(t), zone)
        var end = local.toLocalDate().atTime(LocalTime.ofSecondOfDay(to * 60L))
        if (!end.isAfter(local)) end = end.plusDays(1)
        return end.atZone(zone).toEpochSecond()
    }
}

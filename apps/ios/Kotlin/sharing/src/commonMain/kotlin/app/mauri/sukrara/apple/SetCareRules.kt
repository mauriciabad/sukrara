// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.SensorReminder
import app.mauri.sukrara.core.model.pump.SetReminderConfig
import app.mauri.sukrara.core.model.pump.SetReminderPlan
import app.mauri.sukrara.monitor.pumpcare.PumpClockNow
import app.mauri.sukrara.monitor.pumpcare.PumpClockPrompt
import app.mauri.sukrara.monitor.pumpcare.SetCarePlan
import java.time.ZoneId

/** A reminder of the set: [days] before the day its change is due, at [minute] of the day. */
class SetReminderTime(
    val days: Int,
    val minute: Int,
)

/** The pair of clocks told ([asked]), the one swiped away ([seen]), and how far the pump's is behind now ([apartS], 0 = they match). */
class ClockSaid(
    val asked: String,
    val seen: String,
    val apartS: Long,
)

/** Android's rules of when an infusion set's reminders come and when the pump's clock is worth a word, for Swift. */
object SetCareRules {
    /** The reminders around [now] of the set that went in at [start], soonest first, passed ones too (epoch s). */
    fun slots(
        start: Long,
        lifeDays: Int,
        reminders: List<SetReminderTime>,
        daily: Boolean,
        dayStartMin: Int,
        zone: String,
        now: Long,
        reminded: Long,
    ): List<Long> {
        val config = SetReminderConfig(on = true, reminders = reminders.map { SensorReminder(it.days, it.minute) }, daily = daily)
        return SetReminderPlan.slots(start, lifeDays, config, dayStartMin, ZoneId.of(zone), now, reminded)
    }

    fun snoozed(
        now: Long,
        nightFrom: Int,
        nightTo: Int,
        zone: String,
    ): Long = SetCarePlan.snoozeUntil(now, nightFrom, nightTo, ZoneId.of(zone))

    /** What is said of the clocks from now on. [pumpT] 0 = nobody tells the pump's clock. */
    fun clock(
        on: Boolean,
        pumpOffsetS: Long,
        pumpT: Long,
        phoneOffsetS: Long,
        now: Long,
        said: ClockSaid,
        atS: Long,
    ): ClockSaid {
        val pump = if (pumpT > 0) PumpClockNow(pumpOffsetS, pumpT) else null
        var asked = said.asked
        var seen = said.seen
        when (val step = PumpClockPrompt.step(on, pump, phoneOffsetS, now, asked, seen, atS)) {
            is PumpClockPrompt.Step.Ask -> {
                asked = step.key
                seen = ""
            }

            is PumpClockPrompt.Step.Clear -> {
                asked = ""
                if (step.forget) seen = ""
            }

            PumpClockPrompt.Step.Keep -> {
                Unit
            }
        }
        val apart = PumpClockPrompt.apart(on, pump, phoneOffsetS, now, atS)
        val key = pump?.let { PumpClockPrompt.key(it.offsetS, phoneOffsetS) }
        return ClockSaid(asked, seen, if (apart != null && (key == asked || key == seen)) apart else 0)
    }
}

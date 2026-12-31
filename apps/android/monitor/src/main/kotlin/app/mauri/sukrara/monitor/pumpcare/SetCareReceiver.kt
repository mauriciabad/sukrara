// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.pumpcare

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.mauri.sukrara.monitor.awaitAlertsModule
import app.mauri.sukrara.monitor.runAsync

/**
 * The set reminder's and the reservoir prompt's buttons (non-exported; immutable PendingIntents): *Changed now*,
 * *Snooze 1 h*, *Turn off*, *Yes, now*, *No, only insulin*; the unexplained-high checklist's *Set changed* (the same as
 * *Changed now*), *Turn off* and swipe. They work from the lock screen without opening the app.
 */
class SetCareReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val action = intent.action ?: return
        runAsync(action) {
            val alerts = context.awaitAlertsModule() ?: return@runAsync
            // the unexplained-high checklist (contracts/alerts/SPEC.md §9): its switch and its swipe
            when (action) {
                HIGH_CHECK_OFF -> {
                    alerts.highCheckOff()
                    return@runAsync
                }

                HIGH_CHECK_SEEN -> {
                    alerts.runtime.highCheckSeen()
                    return@runAsync
                }
            }
            val care = alerts.setCare ?: return@runAsync
            when (action) {
                CHANGED -> {
                    care.changedNow()
                }

                SNOOZE -> {
                    care.snooze()
                }

                OFF -> {
                    care.turnOff()
                }

                REFILL_SET, REFILL_ONLY -> {
                    val refill = intent.identifier?.toLongOrNull() ?: return@runAsync
                    care.answerRefill(setToo = action == REFILL_SET, expected = refill)
                }

                CLOCK_OFF -> {
                    care.clockOff()
                }

                CLOCK_SEEN -> {
                    care.clockSeen()
                }
            }
        }
    }

    companion object {
        const val CHANGED = "app.mauri.sukrara.set.CHANGED"
        const val SNOOZE = "app.mauri.sukrara.set.SNOOZE"
        const val OFF = "app.mauri.sukrara.set.OFF"
        const val REFILL_SET = "app.mauri.sukrara.set.REFILL_SET"
        const val REFILL_ONLY = "app.mauri.sukrara.set.REFILL_ONLY"
        const val HIGH_CHECK_OFF = "app.mauri.sukrara.set.HIGH_CHECK_OFF"
        const val HIGH_CHECK_SEEN = "app.mauri.sukrara.set.HIGH_CHECK_SEEN"
        const val CLOCK_OFF = "app.mauri.sukrara.set.CLOCK_OFF"
        const val CLOCK_SEEN = "app.mauri.sukrara.set.CLOCK_SEEN"
    }
}

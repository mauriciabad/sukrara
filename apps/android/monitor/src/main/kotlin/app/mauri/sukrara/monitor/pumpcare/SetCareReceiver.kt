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
 * *Snooze 1 h*, *Turn off*, *Yes, now*, *No, only insulin*. They work from the lock screen without opening the app.
 */
class SetCareReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val action = intent.action ?: return
        runAsync(action) {
            val care = context.awaitAlertsModule()?.setCare ?: return@runAsync
            when (action) {
                CHANGED -> care.changedNow()
                SNOOZE -> care.snooze()
                OFF -> care.turnOff()
                REFILL_SET -> care.answerRefill(setToo = true)
                REFILL_ONLY -> care.answerRefill(setToo = false)
            }
        }
    }

    companion object {
        const val CHANGED = "app.mauri.sukrara.set.CHANGED"
        const val SNOOZE = "app.mauri.sukrara.set.SNOOZE"
        const val OFF = "app.mauri.sukrara.set.OFF"
        const val REFILL_SET = "app.mauri.sukrara.set.REFILL_SET"
        const val REFILL_ONLY = "app.mauri.sukrara.set.REFILL_ONLY"
    }
}

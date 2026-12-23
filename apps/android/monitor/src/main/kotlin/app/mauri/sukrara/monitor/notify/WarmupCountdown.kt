// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.notify

/**
 * A new sensor's warm-up as its countdown shows it: [until] = its end (epoch s; past it, *Waiting for the first reading*),
 * [perMille] = the bar, [timed] = with Android's timer (never in its last minute: `SensorEndPlan.UNTIMED`).
 */
data class WarmupCountdown(
    val until: Long,
    val perMille: Int,
    val timed: Boolean = true,
)

/** Shows the warm-up countdown in the glucose notification, so the person has one notification, not two (#344). */
fun interface WarmupCarrier {
    /**
     * [countdown] to show, null = none any more. False: it can't (monitoring isn't running, or Android has the glucose
     * notification off), so the countdown is a notification of its own.
     */
    fun carry(countdown: WarmupCountdown?): Boolean
}

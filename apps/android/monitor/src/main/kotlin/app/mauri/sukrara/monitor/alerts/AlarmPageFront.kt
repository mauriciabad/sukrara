// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

/**
 * Whether an alarm's page (#368, `:app` `AlarmActivity`) is what the person sees now: resumed with an alert up on it, no
 * dialog over it, not saying goodbye. It turns to whatever rings like an alarm, so that ring needs no heads-up
 * ([AlertNotifier.show]); the ring itself never depends on it. Of the process, as the page and the alerts are: without a
 * page no heads-up is kept away.
 */
object AlarmPageFront {
    @Volatile private var front = false

    fun inFront(): Boolean = front

    /** The page shows an alert to the person, or no longer does. */
    fun set(inFront: Boolean) {
        front = inFront
    }
}

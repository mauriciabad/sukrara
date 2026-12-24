// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// Not for the repo (SideBySideDump.kt): the engine of `next`.
package app.mauri.sukrara.alerts

import kotlin.random.Random

internal object SbsSide {
    fun extra(f: Firing) = ""

    fun nothing(r: Random): AlertInput {
        r.nextBoolean()
        return AlertInput.Tick
    }

    /** It has no such word. */
    fun sensorIs(m: AlertMachine, t: Long) = Unit
}

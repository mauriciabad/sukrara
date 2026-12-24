// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// Not for the repo (SideBySideDump.kt): the engine with "the same number" and "a number of unknown age".
package app.mauri.sukrara.alerts

import app.mauri.sukrara.core.model.SensorPhase
import kotlin.random.Random

internal object SbsSide {
    /** Neither can happen with another source: said, so that it shows as a difference. */
    fun extra(f: Firing) = (if (f.waiting) "|WAITING" else "") + (if (f.unsure) "|UNSURE" else "") + (if (f.still) "|STILL" else "")

    fun nothing(r: Random): AlertInput = if (r.nextBoolean()) AlertInput.SameNumber(0) else AlertInput.Dated

    /** As the runtime, before each input: what the sensor is doing. Whatever it says, nothing changes for another source. */
    fun sensorIs(m: AlertMachine, t: Long) = m.engine.sensorIs(SensorPhase.entries[(t % 4).toInt()])
}

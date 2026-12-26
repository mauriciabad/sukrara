// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import app.mauri.sukrara.core.model.SourceKind

/**
 * Whether an answer to *Where should your alerts ring?* still counts (contracts/alerts/SPEC.md §2 "Alert sources"; the
 * Mac's the same). It was about one pump: with another one, none, or one whose data stopped, nobody knows that the pump
 * rings, so Sukrara rings as set.
 */
object PumpRings {
    /**
     * The [pump] in use that gets the glucose this phone shows too ([glucose]: where it comes from), so that it can ring for
     * it; null = none does. A sensor this phone reads itself ([SourceKind.Sensor]) belongs to this phone, and one a pump
     * reads to that pump (docs/28): only AAPS gets this phone's, from Sukrara.
     */
    fun hears(
        pump: PumpSystem?,
        glucose: SourceKind?,
    ): PumpSystem? = pump?.takeIf { glucose != SourceKind.Sensor || it == PumpSystem.Aaps }

    /**
     * [answeredFor] = the pump it was given about (a [PumpSystem.id]), [pump] = the one in use now for her own glucose, [read]
     * = what the hub reads at [now]. A pump Sukrara can't read ([PumpSystem.unread]) never had data to stop.
     */
    fun holds(
        answeredFor: String,
        pump: PumpSystem?,
        read: PumpState,
        now: Long,
    ): Boolean {
        if (pump == null || answeredFor != pump.id) return false
        if (pump.unread) return true
        return read.source?.let { PumpSystem.ofPump(it.id) } == pump && read.link(now) == PumpLink.Fresh
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

/**
 * Whether an answer to *Where should your alerts ring?* still counts (contracts/alerts/SPEC.md §2 "Alert sources"; the
 * Mac's the same). It was about one pump: with another one, none, or one whose data stopped, nobody knows that the pump
 * rings, so Sukrara rings as set.
 */
object PumpRings {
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

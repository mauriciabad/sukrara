// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.graph.PumpCard

/**
 * A pump is used by the person whose glucose shows and the hub has nothing of it: it may correct highs by itself, so no surface
 * says *Take insulin* (contracts/alerts/SPEC.md §2 "Automatic doses").
 */
object PumpUnheard {
    /**
     * [used] = the pump in use, [signs] = what says that there is one while none was chosen ([PumpSigns.counts]), [spec] = whose
     * glucose shows, [read] = what the hub has, [log] = the treatments of the last month: followed, a set change in it or a pump
     * nobody said is theirs is enough.
     */
    fun of(
        used: PumpSystem?,
        signs: PumpSigns?,
        spec: SourceSpec?,
        read: PumpState,
        log: List<Treatment>,
    ): Boolean {
        val theirs = spec?.owner == false && (read.withheld.isNotEmpty() || PumpCard.siteEntries(log).any { !it.deleted })
        return (read.source == null || read.status == null) && (used != null || signs != null || theirs)
    }
}

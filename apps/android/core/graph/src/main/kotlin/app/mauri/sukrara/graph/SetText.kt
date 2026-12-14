// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.content.res.Resources
import app.mauri.sukrara.core.graph.R
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.pump.PumpSets

/** The set's words (docs/50 "The infusion set"): a type's name, and a *Set changed* entry's "Extended, 7 days". */
object SetText {
    /** [type]'s name (contracts/pump/sets.json ids); an unknown id: *Set changed*'s noun. */
    fun name(
        res: Resources,
        type: String?,
    ): String =
        res.getString(
            when (type) {
                "set3" -> R.string.pump_set_set3
                "set2" -> R.string.pump_set_set2
                "extended" -> R.string.pump_set_extended
                "tubeless" -> R.string.pump_set_tubeless
                "pod" -> R.string.pump_set_pod
                "patch" -> R.string.pump_set_patch
                "patch7" -> R.string.pump_set_patch7
                PumpSets.OWN -> R.string.pump_set_own
                else -> R.string.pump_set_changed
            },
        )

    /** "Extended, 7 days" ([days] = its length when it went in, else the type's at [ownDays]). */
    fun named(
        res: Resources,
        type: String?,
        days: Int?,
        ownDays: Int,
    ): String {
        val d = days ?: PumpSets.days(type, ownDays) ?: return name(res, type)
        return res.getQuantityString(R.plurals.pump_set_named, d, name(res, type), d)
    }

    /** A *Set changed* entry's line: "Set changed · Extended, 7 days" (the type when it says one). */
    fun entry(
        res: Resources,
        site: SiteSet?,
        ownDays: Int = 3,
    ): String {
        val head = res.getString(R.string.pump_set_changed)
        val type = site?.type ?: return head
        return "$head · ${named(res, type, site.days, ownDays)}"
    }
}

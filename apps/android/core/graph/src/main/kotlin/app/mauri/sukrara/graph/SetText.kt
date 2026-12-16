// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.content.res.Resources
import androidx.compose.runtime.staticCompositionLocalOf
import app.mauri.sukrara.core.graph.R
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpSets
import app.mauri.sukrara.core.model.pump.SetKind
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** *My infusion sets* for the words below a screen: only her own list knows a custom set's name and look. */
val LocalMySets = staticCompositionLocalOf<List<MySet>> { emptyList() }

/**
 * The set's words (docs/50 "The infusion set"): its name, what kind it is, and a *Set changed* entry's "Extended, 7 days".
 * `mine` = *My infusion sets*, always asked for: only her own list knows a custom set's name, and a call without it would
 * call hers *Infusion set*.
 */
object SetText {
    /** A set's name: the one on the box, a custom one's from [mine]; an id this phone doesn't know: *Infusion set*. */
    fun name(
        res: Resources,
        id: String?,
        mine: List<MySet>,
    ): String = known(id, mine) ?: res.getString(R.string.pump_infusion_set)

    private fun known(
        id: String?,
        mine: List<MySet>,
    ): String? = PumpSets.set(id)?.name ?: mine.firstOrNull { it.id == id }?.name

    /** The day a set is due ([epochDay]): "Wed 23 Dec". */
    fun dueDay(
        epochDay: Long,
        locale: Locale,
    ): String {
        val day = LocalDate.ofEpochDay(epochDay)
        return day.dayOfWeek.getDisplayName(TextStyle.SHORT, locale) + " " +
            "${day.dayOfMonth} ${day.month.getDisplayName(TextStyle.SHORT, locale)}"
    }

    /** "Extended, 7 days" ([days] = its length when it went in; null: the name alone). */
    fun named(
        res: Resources,
        id: String?,
        days: Int?,
        mine: List<MySet>,
    ): String {
        val name = name(res, id, mine)
        return if (days == null) name else res.getQuantityString(R.plurals.pump_set_named, days, name, days)
    }

    /** "7 days". */
    fun days(
        res: Resources,
        days: Int,
    ): String = res.getQuantityString(R.plurals.pump_set_days, days, days)

    /** The days it has [left]: "5 days left", "change today", "2 days late". */
    fun left(
        res: Resources,
        left: Int,
    ): String =
        when {
            left > 0 -> res.getQuantityString(R.plurals.pump_days_left, left, left)
            left == 0 -> res.getString(R.string.pump_due_today)
            else -> res.getQuantityString(R.plurals.pump_days_late, -left, -left)
        }

    /** A *Set changed* entry's line: "Set changed · Extended, 7 days"; a set this phone can't name: "Set changed · 4 days". */
    fun entry(
        res: Resources,
        site: SiteSet?,
        mine: List<MySet>,
    ): String {
        val days = site?.days
        val what = if (known(site?.type, mine) != null) named(res, site?.type, days, mine) else days?.let { days(res, it) }
        return listOfNotNull(res.getString(R.string.pump_set_changed), what).joinToString(" · ")
    }

    /** What tells a set apart in a list: "Straight", "Steel needle", "No tube". */
    fun kind(
        res: Resources,
        kind: SetKind,
    ): String =
        res.getString(
            when (kind) {
                SetKind.Straight -> R.string.pump_set_kind_straight
                SetKind.Angled -> R.string.pump_set_kind_angled
                SetKind.Steel -> R.string.pump_set_kind_steel
                SetKind.Short -> R.string.pump_set_kind_short
                SetKind.ShortPatch -> R.string.pump_set_kind_short_patch
                SetKind.Tubeless, SetKind.Pod, SetKind.Patch -> R.string.pump_set_kind_tubeless
            },
        )

    /** The whole of it, on the set's page: "Straight, soft, with a tube". */
    fun type(
        res: Resources,
        kind: SetKind,
    ): String =
        res.getString(
            when (kind) {
                SetKind.Straight -> R.string.pump_set_type_straight
                SetKind.Angled -> R.string.pump_set_type_angled
                SetKind.Steel -> R.string.pump_set_type_steel
                SetKind.Short -> R.string.pump_set_type_short
                SetKind.ShortPatch -> R.string.pump_set_type_short_patch
                SetKind.Tubeless -> R.string.pump_set_type_tubeless
                SetKind.Pod -> R.string.pump_set_type_pod
                SetKind.Patch -> R.string.pump_set_type_patch
            },
        )
}

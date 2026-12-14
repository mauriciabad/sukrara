// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import kotlin.math.abs

/** *A new set is* (`pump.setNew`): the same type as last time, or always the default. */
enum class SetNew(
    val id: String,
) {
    Last("last"),
    Default("default"),
    ;

    companion object {
        fun of(id: String?): SetNew = entries.firstOrNull { it.id == id } ?: Last
    }
}

/** The reservoir-jump prompt's first button (`first` in contracts/pump/cases/sets.json). */
enum class RefillFirst(
    val id: String,
) {
    Site("site"),
    Reservoir("reservoir"),
}

/**
 * Her set settings (`pump.sets`, `pump.setNew`, `pump.setDefault`, `pump.setOwnDays`): [chosen] = the types she ticked
 * (empty = the maker's first), [default] = "" for her first.
 */
data class SetConfig(
    val chosen: List<String> = emptyList(),
    val rule: SetNew = SetNew.Last,
    val default: String = "",
    val ownDays: Int = 3,
)

/** A *Set changed* entry as the set's rules read it: [t] epoch s, its type and length (null = not said). */
data class SiteEntry(
    val t: Long,
    val type: String? = null,
    val days: Int? = null,
    val by: PartBy = PartBy.Person,
    val deleted: Boolean = false,
)

/**
 * What a new set change records for her now: her [types] (Sets I use: the type picker shows only with two or more),
 * the type [next] gives, and her own length ([ownDays]).
 */
data class SetChoice(
    val types: List<String>,
    val next: String,
    val ownDays: Int,
) {
    /** The length a change of [type] records. */
    fun days(type: String): Int = PumpSets.days(type, ownDays) ?: ownDays

    /** She is asked which type only with two or more. */
    val asks: Boolean get() = types.size > 1
}

/**
 * The set's rules (contracts/pump/sets.json, cases/sets.json; docs/50 "The infusion set"): the types Sets I use offers
 * per maker, the type a change records, the set the card counts from, and when to ask *New reservoir: new set too?*.
 */
object PumpSets {
    data class Type(
        val id: String,
        val look: SiteLook,
        /** null = her own length (`pump.setOwnDays`). */
        val days: Int?,
    )

    const val OWN = "own"

    val TYPES: List<Type> =
        listOf(
            Type("set3", SiteLook.Set, 3),
            Type("set2", SiteLook.Set, 2),
            Type("extended", SiteLook.Set, 7),
            Type("tubeless", SiteLook.Set, 7),
            Type("pod", SiteLook.Pod, 3),
            Type("patch", SiteLook.Pod, 3),
            Type("patch7", SiteLook.Pod, 7),
            Type(OWN, SiteLook.Set, null),
        )

    /** The maker's types by the model id's prefix, the first match (MiniMed Fit before MiniMed). */
    val MAKERS: List<Pair<String, List<String>>> =
        listOf(
            "minimed_fit" to listOf("patch7"),
            "minimed" to listOf("set3", "extended", "set2"),
            "omnipod" to listOf("pod"),
            "tandem_mobi" to listOf("set3", "tubeless", "set2"),
            "tandem" to listOf("set3", "set2"),
            "medtrum" to listOf("patch"),
            "accu_chek_solo" to listOf("set3"),
            "accu_chek" to listOf("set3", "set2"),
        )

    /** A day: 6 h either side of a part the pump reported makes a tap the same change. */
    const val SAME_CHANGE_S = 6 * 3600L

    /** A set started from the hour before a refill on went in with it. */
    const val WITH_REFILL_S = 3600L

    /** A refill this old is no longer asked about. */
    const val ASK_WITHIN_S = 12 * 3600L

    /** Units rising this much between two statuses are a refill (a source with no refill event). */
    const val JUMP_U = 10.0

    fun type(id: String?): Type? = TYPES.firstOrNull { it.id == id }

    /** Sets I use's row: the maker's types, then her own; no maker known: every type. */
    fun offered(model: String?): List<String> {
        val maker = model?.let { m -> MAKERS.firstOrNull { m.startsWith(it.first) }?.second }
        return maker?.plus(OWN) ?: TYPES.map { it.id }
    }

    /** The types she uses: [chosen] (unknown ids dropped, the catalog's order), or with none the maker's first. */
    fun mine(
        chosen: List<String>,
        model: String?,
    ): List<String> = TYPES.map { it.id }.filter { it in chosen }.ifEmpty { listOf(offered(model).first()) }

    /** A type's length in days ([OWN] = [ownDays]); null for an unknown type. */
    fun days(
        type: String?,
        ownDays: Int,
    ): Int? = type(type)?.let { it.days ?: ownDays }

    /** The type a new change records: her only type; else the rule ([SetNew]); her first when nothing fits. */
    fun next(
        mine: List<String>,
        rule: SetNew,
        default: String,
        last: String?,
    ): String {
        if (mine.size == 1) return mine.first()
        val fallback = default.takeIf { it in mine } ?: mine.first()
        return when (rule) {
            SetNew.Default -> fallback
            SetNew.Last -> last?.takeIf { it in mine } ?: fallback
        }
    }

    /** What a change records now for [config] on a pump of [model], after [entries] ([SetChoice]). */
    fun choice(
        config: SetConfig,
        model: String?,
        entries: List<SiteEntry>,
    ): SetChoice = SetChoice(mine(config.chosen, model), next(config, model, entries), config.ownDays)

    /** [next] for [config] on a pump of [model], after the newest of [entries]. */
    fun next(
        config: SetConfig,
        model: String?,
        entries: List<SiteEntry>,
    ): String =
        next(
            mine(config.chosen, model),
            config.rule,
            config.default,
            entries.filter { !it.deleted }.maxByOrNull { it.t }?.type,
        )

    /**
     * The set the card counts from at [now]: the newest of the source's site [parts] and her [entries]; an entry within
     * [SAME_CHANGE_S] of a part the pump reported is that change (the pump's time; her type and length when the entry
     * says a type). No type: [fallback]; no length: the type's ([ownDays] for her own).
     */
    fun site(
        parts: List<PumpPart>,
        entries: List<SiteEntry>,
        now: Long,
        fallback: String,
        ownDays: Int,
    ): PumpPart? {
        val sites = parts.filter { it.kind == PartKind.Site && it.start <= now }
        val mine = entries.filter { !it.deleted && it.t <= now }
        val part = sites.maxByOrNull { it.start }
        val entry = mine.maxByOrNull { it.t }
        val pumpNear: (Long) -> PumpPart? = { t ->
            sites.filter { it.by == PartBy.Pump && abs(it.start - t) <= SAME_CHANGE_S }.maxByOrNull { it.start }
        }
        val entryNear: (Long) -> SiteEntry? = { t -> mine.filter { abs(it.t - t) <= SAME_CHANGE_S }.maxByOrNull { it.t } }
        val (start, by, said) =
            when {
                part == null && entry == null -> {
                    return null
                }

                entry != null && (part == null || entry.t > part.start) -> {
                    val p = pumpNear(entry.t)
                    if (p != null) Triple(p.start, p.by, merge(p, entry)) else Triple(entry.t, entry.by, Said(entry.type, entry.days, null))
                }

                else -> {
                    val p = part!!
                    val e = if (p.by == PartBy.Pump) entryNear(p.start) else null
                    Triple(p.start, p.by, if (e != null) merge(p, e) else Said(p.type, p.lifeDays, p.look))
                }
            }
        val type = said.type ?: fallback
        val days = said.days ?: days(type, ownDays) ?: days(fallback, ownDays) ?: ownDays
        // the look of the type that was said, else the part's own (a pod that names no type), else the fallback's
        val look = type(said.type)?.look ?: said.look ?: type(type)?.look ?: SiteLook.Set
        return PumpPart(PartKind.Site, look, type, days, start, by)
    }

    private data class Said(
        val type: String?,
        val days: Int?,
        val look: SiteLook?,
    )

    private fun merge(
        p: PumpPart,
        e: SiteEntry,
    ): Said = if (e.type != null) Said(e.type, e.days, p.look) else Said(p.type, p.lifeDays, p.look)

    /**
     * Ask *New reservoir: new set too?* about the [refill] (epoch s) at [now]: newer than the one [asked] about, no
     * set started from the hour before it on ([site] = the set's start), and under 12 h old.
     */
    fun refillAsk(
        now: Long,
        refill: Long,
        site: Long?,
        asked: Long?,
    ): Boolean =
        (asked == null || refill > asked) &&
            (site == null || site < refill - WITH_REFILL_S) &&
            now - refill < ASK_WITHIN_S

    /** The prompt's first button: *Set changed too* on a set of 3 days or less, or with a day or less [left]. */
    fun first(
        typeDays: Int?,
        left: Int?,
    ): RefillFirst =
        if (typeDays == null || left == null || typeDays <= 3 || left <= 1) RefillFirst.Site else RefillFirst.Reservoir

    /** A source with no refill event: units rising by [JUMP_U] or more between two statuses. */
    fun jumped(
        before: Double?,
        after: Double?,
    ): Boolean = before != null && after != null && after - before >= JUMP_U
}

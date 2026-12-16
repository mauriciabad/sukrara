// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import java.util.Locale
import kotlin.math.abs

/** The reservoir-jump prompt's first button (`first` in contracts/pump/cases/sets.json). */
enum class RefillFirst(
    val id: String,
) {
    Site("site"),
    Reservoir("reservoir"),
}

/** How a set sits on the body, in the lists' words (contracts/pump/sets.json `kind`); [look] = its badge on the card. */
enum class SetKind(
    val look: SiteLook,
) {
    Straight(SiteLook.Set),
    Angled(SiteLook.Set),

    /** A steel needle that stays in. */
    Steel(SiteLook.Set),

    /** A 12 cm tube, for a Mobi worn on the body. */
    Short(SiteLook.Set),

    /** A patch pump beside its set (Kaleido). */
    ShortPatch(SiteLook.Set),

    /** No tube: the pump clips onto it and stays. */
    Tubeless(SiteLook.Set),

    /** No tube, thrown away whole. */
    Pod(SiteLook.Pod),

    /** No tube, a part of it is used again. */
    Patch(SiteLook.Pod),
}

/** [Ended]: no longer sold, only the search finds it; [Upcoming]: announced, in no list. */
enum class SetStatus { Current, Ended, Upcoming }

/** A set of the catalogue ([SetCatalog]): [days] as its maker says, [look] = its drawing, [pumps] = the model ids it fits. */
data class CatalogSet(
    val id: String,
    val brand: String,
    val name: String,
    val days: Int,
    val kind: SetKind,
    val look: String,
    val pumps: List<String>,
    val status: SetStatus,
)

/**
 * A set she uses (*My infusion sets*, `pump.sets`): [id] = the catalogue's, or a custom one's (`own-…`), what a *Set
 * changed* entry keeps as its type; [days] it lasts her. [name] and [look] only for a custom one.
 */
data class MySet(
    val id: String,
    val days: Int,
    val name: String? = null,
    val look: String? = null,
)

/** Her set settings: [sets] in her order; empty = none added yet. */
data class SetConfig(
    val sets: List<MySet> = emptyList(),
)

/**
 * A *Set changed* entry as the set's rules read it: [t] epoch s, its type and length (null = not said), [logged] = when
 * its version was written (epoch s; 0 = not said).
 */
data class SiteEntry(
    val t: Long,
    val type: String? = null,
    val days: Int? = null,
    val by: PartBy = PartBy.Person,
    val deleted: Boolean = false,
    val logged: Long = 0,
)

/** What the quick actions dialog's switch calls the set: *Set*, *Pod* or *Patch* ([PumpSets.word]). */
enum class SetWord(
    val id: String,
) {
    Set("set"),
    Pod("pod"),
    Patch("patch"),
}

/** The quick actions dialog's two sides (docs/FEATURES.md "Treatments"). */
enum class QuickSide(
    val id: String,
) {
    Treatment("treatment"),
    Set("set"),
}

/**
 * What a new set change records for her now: the [sets] to pick from (hers; with none, the ones the log says, newest
 * first: a follower's phone) and the one it starts with, [next] (null = no set known: the change has no length).
 */
data class SetChoice(
    val sets: List<MySet>,
    val next: String?,
) {
    /** The [sets]' ids. */
    val types: List<String> get() = sets.map { it.id }

    /** The length a change of [type] records; null = not known. */
    fun days(type: String?): Int? = sets.firstOrNull { it.id == type }?.days ?: PumpSets.set(type)?.days

    /** She is asked which set only with two or more. */
    val asks: Boolean get() = sets.size > 1
}

/**
 * The set's rules (contracts/pump/sets.json, cases/sets.json; docs/50 "The infusion set"): the catalogue, the set a change
 * records, the set the card counts from, and when to ask *New reservoir: new set too?*.
 */
object PumpSets {
    /** A custom set's id starts with it; the rest tells her custom sets apart. */
    const val OWN = "own"

    /** A day: 6 h either side of a part the pump reported makes a tap the same change. */
    const val SAME_CHANGE_S = 6 * 3600L

    /** A set started from the hour before a refill on went in with it. */
    const val WITH_REFILL_S = 3600L

    /** A refill this old is no longer asked about. */
    const val ASK_WITHIN_S = 12 * 3600L

    /** Units rising this much between two statuses are a refill (a source with no refill event). */
    const val JUMP_U = 10.0

    private val byId = SetCatalog.SETS.associateBy { it.id }

    /** The catalogue's set; null for a custom one or an id this version doesn't know. */
    fun set(id: String?): CatalogSet? = byId[id]

    fun custom(id: String): Boolean = id == OWN || id.startsWith("$OWN-")

    /** Whether a set for [pump] fits [model], a model id or a family's (`omnipod`: a source that can't tell which). */
    private fun fits(
        pump: String,
        model: String,
    ): Boolean = pump == model || pump.startsWith("${model}_")

    /** The sets on sale for a pump of [model] (*For your MiniMed 780G*); none = the pump isn't known. */
    fun forPump(model: String?): List<CatalogSet> =
        if (model == null) emptyList() else SetCatalog.SETS.filter { s -> s.status == SetStatus.Current && s.pumps.any { fits(it, model) } }

    /** The one set a pump of [model] can have (an Omnipod 5: its pod); null = several, or not known. */
    fun only(model: String?): CatalogSet? = forPump(model).singleOrNull()

    /** The sets on sale that aren't [forPump]'s, by brand in the catalogue's order (*Other brands*). */
    fun brands(model: String?): Map<String, List<CatalogSet>> {
        val hers = forPump(model).toSet()
        return SetCatalog.SETS.filter { it.status == SetStatus.Current && it !in hers }.groupBy { it.brand }
    }

    /** The search: every word of [text] in a set's brand or name (`quickset` finds *Quick-set*); ended ones last. */
    fun search(text: String): List<CatalogSet> {
        fun squash(s: String) = s.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
        val words = text.split(' ').map(::squash).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return SetCatalog.SETS
            .filter { s -> s.status != SetStatus.Upcoming && words.all { it in squash(s.brand) + " " + squash(s.name) } }
            .sortedBy { it.status == SetStatus.Ended }
    }

    /** The badge's icon for a set [id], a custom one by its drawing ([MySet.look]); null = an id nobody knows here. */
    fun look(
        id: String?,
        config: SetConfig = SetConfig(),
    ): SiteLook? {
        set(id)?.let { return it.kind.look }
        val drawing = config.sets.firstOrNull { it.id == id }?.look ?: return null
        return SetCatalog.SETS
            .firstOrNull { it.look == drawing }
            ?.kind
            ?.look
    }

    /** The sets her log says, newest first, each with the days it had last. */
    private fun logged(entries: List<SiteEntry>): List<MySet> =
        entries
            .filter { !it.deleted }
            .sortedByDescending { it.t }
            .mapNotNull { e -> e.type?.let { type -> e.days?.let { MySet(type, it) } } }
            .distinctBy { it.id }

    /** What a change records now for [config], after [entries]: the set used last if it's one of them, else the first. */
    fun choice(
        config: SetConfig,
        entries: List<SiteEntry>,
    ): SetChoice {
        val sets = config.sets.ifEmpty { logged(entries) }
        val last = entries.filter { !it.deleted }.maxByOrNull { it.t }?.type
        return SetChoice(sets, (sets.firstOrNull { it.id == last } ?: sets.firstOrNull())?.id)
    }

    /**
     * The set the card counts from at [now]: the newest of the source's site [parts] and her [entries]; an entry within
     * [SAME_CHANGE_S] of a part the pump reported is that change (the pump's time; her type and length when the entry
     * says a type). Who says no type has the one a change would record now ([choice]), if it is of the part's look. Its
     * days: the entry's own; a part's are hers for that set, else the part's, else the last ones logged or the maker's. No
     * type and no days: nothing to count to ([PumpPart.lifeDays] null).
     */
    fun site(
        parts: List<PumpPart>,
        entries: List<SiteEntry>,
        now: Long,
        config: SetConfig = SetConfig(),
    ): PumpPart? {
        val sites = parts.filter { it.kind == PartKind.Site && it.start <= now }
        val mine = entries.filter { !it.deleted && it.t <= now }
        val part = sites.maxByOrNull { it.start }
        val entry = mine.maxByOrNull { it.t }
        val same: (Long) -> PumpPart? = { t ->
            sites.filter { it.by == PartBy.Pump && abs(it.start - t) <= SAME_CHANGE_S }.maxByOrNull { it.start }
                ?: sites.firstOrNull { it.start == t }
        }
        val entryNear: (Long) -> SiteEntry? = { t -> mine.filter { abs(it.t - t) <= SAME_CHANGE_S }.maxByOrNull { it.t } }
        val (p, e) =
            when {
                part == null && entry == null -> return null
                entry != null && (part == null || entry.t >= part.start) -> same(entry.t) to entry
                else -> part to if (part!!.by == PartBy.Pump) entryNear(part.start) else null
            }
        val choice = choice(config, mine)
        val said = e?.type ?: p?.type
        val type = said ?: guess(p?.look, choice, config)
        val days =
            e?.days ?: run {
                val hers = config.sets.firstOrNull { it.id == type }?.days
                hers ?: p?.lifeDays?.takeIf { e?.type == null } ?: type?.let(choice::days)
            }
        // a pod that names no type keeps its look
        val look = look(said, config) ?: p?.look ?: look(type, config) ?: SiteLook.Set
        return PumpPart(PartKind.Site, look, type, days, p?.start ?: e!!.t, p?.by ?: e!!.by)
    }

    /** The set that went in when nobody said which: the next one of [choice], of the [look] the pump said. */
    private fun guess(
        look: SiteLook?,
        choice: SetChoice,
        config: SetConfig,
    ): String? = (listOfNotNull(choice.next) + choice.types).firstOrNull { look == null || look(it, config) == look }

    /**
     * [parts] as a follower gets them: the set she wears now with the type and days her own settings gave it ([site]),
     * because a follower's phone doesn't have them. Every device then counts to the same day.
     */
    fun told(
        parts: List<PumpPart>,
        entries: List<SiteEntry>,
        now: Long,
        config: SetConfig,
    ): List<PumpPart> {
        val worn = site(parts, entries, now, config) ?: return parts
        return parts.map { if (it.kind == PartKind.Site && it.start == worn.start && it.by == worn.by) worn else it }
    }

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

    /**
     * Which of [entries] the quick actions dialog's Set side corrects at [now] instead of logging a second change by
     * mistake: the newest one that went in by now, under [SAME_CHANGE_S] after it went in or was logged; null = a new
     * change.
     */
    fun correct(
        entries: List<SiteEntry>,
        now: Long,
    ): SiteEntry? =
        entries
            .filter { !it.deleted && it.t <= now }
            .maxByOrNull { it.t }
            ?.takeIf { now - maxOf(it.t, it.logged) < SAME_CHANGE_S }

    /**
     * The side the quick actions dialog opens on: *Set* only for a new reservoir nobody answered about ([refill]), with
     * no change to correct, glucose not [low], no alert [ringing], and not opened for a [treatment]. A due or late set
     * never opens it.
     */
    fun opens(
        refill: Boolean,
        correcting: Boolean,
        low: Boolean,
        ringing: Boolean,
        treatment: Boolean,
    ): QuickSide = if (refill && !correcting && !low && !ringing && !treatment) QuickSide.Set else QuickSide.Treatment

    /** What the switch calls the set: by the pump's [model], else by the [look] of what is on. */
    fun word(
        model: String?,
        look: SiteLook?,
    ): SetWord =
        when {
            model == null -> if (look == SiteLook.Pod) SetWord.Pod else SetWord.Set
            model.startsWith("omnipod") -> SetWord.Pod
            model.startsWith("medtrum") || model.startsWith("minimed_fit") -> SetWord.Patch
            else -> SetWord.Set
        }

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

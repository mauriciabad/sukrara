// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.keptReading
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpSets
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.graph.PumpCard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import kotlin.math.abs

/**
 * Saying the set changed (docs/50 "The infusion set": *Log change* on the reminder and the Infusion set page, *Add
 * treatment* › *Set changed*, a writer follower): what a change records now ([choice]) and the writes, each a *Set
 * changed* treatment through the log (synced, uploaded to Nightscout as `Site Change`), undone as a newer version.
 *
 * [choice] is null while nothing says she has a pump: no pump source attached, *I use an insulin pump* off and no
 * *Set changed* entry in the last [RECENT_S] (a follower whose wearer logs set changes gets it from those).
 *
 * The set she wears has one due day everywhere because its entry says it (contracts/treatments SPEC "Set changed
 * entries"). So what her list changes about that set is written into the entry: [lasts], [leaves], and an entry that
 * says no set once she has one ([complete]).
 */
class SetCare(
    private val log: TreatmentLog,
    private val pump: Flow<PumpState>,
    private val params: Flow<PumpParams>,
    user: Flow<Boolean>,
    private val recent: Flow<List<Treatment>>,
    scope: CoroutineScope,
    private val clock: Clock,
    private val canAdd: () -> Boolean,
) {
    private val known: Flow<SetChoice?> =
        combine(pump, params, user, recent) { p, c, u, r ->
            val entries = PumpCard.siteEntries(r)
            if (p.source == null && !u && entries.all { it.deleted }) null else PumpSets.choice(c.sets, entries)
        }

    val choice: StateFlow<SetChoice?> = known.keptReading("set care").stateIn(scope, SharingStarted.Eagerly, null)

    init {
        scope.launch {
            combine(known, recent) { c, r -> c to r }.keptReading("set care entry") { null to emptyList() }.collect { (c, r) ->
                if (c != null) complete(c, r)
            }
        }
    }

    /**
     * *Log change*, now or at [at]: a *Set changed* entry of the set [type] (null = the one [choice] picks), its length as
     * she has it now; with no set known it says neither. Null when this phone may not add entries or no pump is known.
     */
    suspend fun changed(
        at: Instant? = null,
        type: String? = null,
    ): Treatment? {
        if (!canAdd()) return null
        val c = choice.value ?: choice.first { it != null } ?: return null
        val t = type ?: c.next
        return add(SiteSet(t, c.days(t)), at)
    }

    private suspend fun add(
        site: SiteSet,
        at: Instant?,
    ): Treatment? = runCatching { log.add(listOf(NewEntry(TreatmentKind.SiteChange, 0.0, site = site)), at).single() }.getOrNull()

    /**
     * The newest change says no set (logged before she added one, or by a follower whose phone knew none): the wearer's
     * phone writes the one it counts with, so the followers count the same days. Nobody else's phone does.
     */
    private suspend fun complete(
        c: SetChoice,
        recent: List<Treatment>,
    ) {
        val entry = recent.newestSet(clock.now())?.takeIf { it.site?.days == null } ?: return
        val type = entry.site?.type ?: c.next
        val days = c.days(type) ?: return
        if (log.wearers()) runCatching { log.edit(entry.copy(site = SiteSet(type, days))) }
    }

    /**
     * *Days it lasts* of the set [id] is [days] now: the change she wears it since says so too, and its due day, its
     * reminders and the followers move together. False = she doesn't wear it, or the phone couldn't store it.
     */
    suspend fun lasts(
        id: String,
        days: Int,
    ): Boolean {
        val entry = recent.first().newestSet(clock.now())?.takeIf { it.site?.type == id } ?: return false
        if (entry.site?.days == days) return true
        return runCatching { log.edit(entry.copy(site = SiteSet(id, days))) }.getOrNull() != null
    }

    /**
     * The set [id] leaves her list while she may be wearing it: a change only the pump reported gets its own entry, with
     * the set and its days, as nothing else says them any more. Call it before the list changes.
     */
    suspend fun leaves(id: String) {
        val entries = recent.first()
        val now = clock.now().epochSecond
        val worn = PumpCard.site(pump.first(), now, params.first(), PumpCard.siteEntries(entries))?.takeIf { it.type == id } ?: return
        val said =
            entries.any {
                it.kind == TreatmentKind.SiteChange && !it.deleted && it.site?.type == id &&
                    abs(it.at.epochSecond - worn.start) <= PumpSets.SAME_CHANGE_S
            }
        if (!said && log.wearers()) add(SiteSet(id, worn.lifeDays), Instant.ofEpochSecond(worn.start))
    }

    /** Whether this phone may correct or delete [entry] (a follower: only its own). */
    suspend fun mayChange(entry: Treatment): Boolean = runCatching { log.mayChange(entry.id) }.getOrDefault(false)

    /** *Edit set change*: [entry] as made at [at] with a set of [type]; the same type keeps the length it was logged with. */
    suspend fun edit(
        entry: Treatment,
        at: Instant,
        type: String?,
    ): Treatment? {
        val site = if (type == null || type == entry.site?.type) entry.site else SiteSet(type, choice.value?.days(type))
        val changed = entry.copy(at = at, site = site, deleted = false)
        return runCatching { log.edit(changed) }.getOrNull()?.let { changed }
    }

    /** *Delete*, or *Undo* on a change just logged: a tombstone, synced: the set's clock goes back to the one before. */
    suspend fun undo(entry: Treatment): Boolean = runCatching { log.delete(entry.id) }.getOrNull() != null

    /** *Undo* after *Edit* or *Delete*: [entry] as it was. */
    suspend fun restore(entry: Treatment): Boolean = runCatching { log.undo(entry) }.getOrDefault(false)

    companion object {
        /** A *Set changed* entry this recent says she has a pump (a follower's view): a month. */
        const val RECENT_S = 31 * 86_400L
    }
}

/** The newest set change in the log at [now]. */
fun List<Treatment>.newestSet(now: Instant): Treatment? =
    filter { it.kind == TreatmentKind.SiteChange && !it.deleted && !it.at.isAfter(now) }.maxByOrNull { it.at }

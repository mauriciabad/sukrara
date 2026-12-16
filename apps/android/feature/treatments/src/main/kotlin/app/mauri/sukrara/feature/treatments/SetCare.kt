// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.keptReading
import app.mauri.sukrara.core.model.pump.PumpSets
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetConfig
import app.mauri.sukrara.graph.PumpCard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import java.time.Instant

/**
 * Saying the set changed (docs/50 "The infusion set": *Changed now* on the reminder, the Pump page, *Add treatment* ›
 * *Set changed*, a writer follower): what a change records now ([choice]) and the writes, each a *Set changed*
 * treatment through the log (synced, uploaded to Nightscout as `Site Change`), undone as a newer version.
 *
 * [choice] is null while nothing says she has a pump: no pump source attached, *I use an insulin pump* off and no
 * *Set changed* entry in the last [RECENT_S] (a follower whose wearer logs set changes gets it from those).
 */
class SetCare(
    private val log: TreatmentLog,
    pump: StateFlow<PumpState>,
    config: Flow<SetConfig>,
    user: Flow<Boolean>,
    recent: Flow<List<Treatment>>,
    scope: CoroutineScope,
    private val canAdd: () -> Boolean,
) {
    val choice: StateFlow<SetChoice?> =
        combine(pump, config, user, recent) { p, c, u, r ->
            val entries = PumpCard.siteEntries(r)
            val logged = entries.any { !it.deleted }
            if (p.source == null && !u && !logged) {
                null
            } else {
                PumpSets.choice(c, p.status?.model ?: p.source?.model, entries)
            }
        }.keptReading("set care").stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * *Changed now* (or at [at], a chip's *30 min ago*): a *Set changed* entry of [type] (null = the one [choice] picks),
     * its length as she has it now. Null when this phone may not add entries or no pump is known.
     */
    suspend fun changed(
        at: Instant? = null,
        type: String? = null,
    ): Treatment? {
        if (!canAdd()) return null
        val c = choice.value ?: choice.first { it != null } ?: return null
        val t = type ?: c.next
        return runCatching { log.add(listOf(NewEntry(TreatmentKind.SiteChange, 0.0, site = SiteSet(t, c.days(t)))), at).single() }
            .getOrNull()
    }

    /** *Change* on the confirmation: [entry] as a set of [type] (its length with it). */
    suspend fun retype(
        entry: Treatment,
        type: String,
    ): Treatment? {
        val c = choice.value ?: return null
        val changed = entry.copy(site = SiteSet(type, c.days(type)), deleted = false)
        return runCatching { log.edit(changed) }.getOrNull()?.let { changed }
    }

    /** *Undo*: the entry goes (a tombstone, synced: the set's clock goes back to the one before). */
    suspend fun undo(entry: Treatment): Boolean = runCatching { log.delete(entry.id) }.getOrNull() != null

    companion object {
        /** A *Set changed* entry this recent says she has a pump (a follower's view): a month. */
        const val RECENT_S = 31 * 86_400L
    }
}

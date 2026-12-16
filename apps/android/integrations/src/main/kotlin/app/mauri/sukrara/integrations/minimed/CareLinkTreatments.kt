// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.data.carelink.CareLinkTreatment
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.storage.HistoryImport
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.Instant

/**
 * The pump's manual boluses and meals from CareLink in THE treatments log (docs/51 D4, contracts/sources/outputs.json
 * `carelink-treatments`): each one as a read-only entry ([TreatmentRecord.fromPump]: *From your pump*, never edited,
 * swiped or sent back), by CareLink's id, so a re-read never doubles it; one CareLink no longer lists (its stamp rewritten
 * after the pump's clock was set by hand) is removed ([remove], docs/51 "Clocks"). Automatic doses never come (the channel drops
 * them: a logged rapid dose mutes highs for an hour). *Boluses and meals from the pump* off ([on]) hides them (deleted
 * versions, as any delete, so followers drop them too); on again brings back what CareLink still has and every imported
 * pump entry the switch hid (docs/52 D9).
 *
 * Imported first, live later (docs/52 D8): a live entry that is the same as an imported pump entry
 * ([HistoryImport.samePumpEntry]) replaces it: the imported copy is deleted (and is no pump entry any more, so the switch
 * never brings it back), the live one stored. Live first, imported later: the import path drops the copy.
 */
class CareLinkTreatments(
    /** What each CareLink answer brought new or changed. */
    private val fresh: Flow<List<CareLinkTreatment>>,
    /** Everything CareLink brought in the last days. */
    private val kept: Flow<Map<String, CareLinkTreatment>>,
    /** *Boluses and meals from the pump* (null = MiniMed isn't the source: nothing changes). */
    private val on: Flow<Boolean?>,
    private val treatments: TreatmentsRepository,
    private val clock: Clock,
    private val log: (String) -> Unit = {},
    /** The ids CareLink's answers no longer list (a stamp rewritten after the pump's clock was set, docs/51 "Clocks"). */
    private val gone: Flow<List<String>> = emptyFlow(),
) {
    fun start(scope: CoroutineScope) {
        scope.keep("carelink entries") {
            on.distinctUntilChanged().collectLatest { o ->
                when (o) {
                    true -> {
                        // the imported ones first, so a live entry that has an imported twin replaces it
                        unhideImported()
                        store(kept.first().values.toList())
                    }

                    false -> {
                        hide()
                    }

                    null -> {
                        Unit
                    }
                }
            }
        }
        scope.keep("carelink entries") {
            fresh.collect { list -> if (on.first() == true) store(list) }
        }
        scope.keep("carelink entries") {
            gone.collect { ids -> remove(ids) }
        }
    }

    /**
     * Removes the live pump entries [ids] (a deleted version, as followers get it): CareLink lists them no more, so a
     * copy an older build kept under a stamp CareLink rewrote goes too. Imported ones stay (their own rules).
     */
    suspend fun remove(ids: List<String>) {
        val now = clock.now()
        for (id in ids) {
            val r = treatments.get(id) ?: continue
            if (!r.fromPump || r.imported || r.treatment.deleted) continue
            treatments.upsertIfNewer(
                r.copy(treatment = r.treatment.copy(deleted = true, modifiedAt = maxOf(now, r.treatment.modifiedAt.plusMillis(1)))),
            )
        }
        if (ids.isNotEmpty()) log("carelink: ${ids.size} pump entries CareLink no longer lists")
    }

    /** Stores [list]: a new entry, or one whose dose changed (a bolus still running, then stopped), or one hidden. */
    suspend fun store(list: List<CareLinkTreatment>) {
        for (c in list) {
            val stored = treatments.get(c.id)
            if (stored != null && !stored.fromPump) continue
            if (stored == null) replaceImported(c)
            val t = stored?.treatment
            if (t != null && !t.deleted && t.amount == c.amount && t.at.epochSecond == c.t) continue
            // the first version carries the pump's own time (a re-read is the same version everywhere); a change is newer
            val modifiedAt = t?.let { maxOf(clock.now(), it.modifiedAt.plusMillis(1)) } ?: Instant.ofEpochSecond(c.t)
            treatments.upsertIfNewer(record(c, modifiedAt))
        }
        if (list.isNotEmpty()) log("carelink: ${list.size} pump entries")
    }

    /** D8: deletes the imported pump entries [c] is the same as (no longer a pump entry: the switch leaves it deleted). */
    private suspend fun replaceImported(c: CareLinkTreatment) {
        val live = record(c, Instant.ofEpochSecond(c.t))
        val at = live.treatment.at
        val reach = Duration.ofSeconds(HistoryImport.SAME_PUMP_ENTRY_S)
        for (t in treatments.between(at - reach, at + reach + Duration.ofSeconds(1)).first()) {
            val r = treatments.get(t.id) ?: continue
            if (!r.imported || !HistoryImport.samePumpEntry(r, live)) continue
            val gone = r.treatment.copy(deleted = true, modifiedAt = maxOf(clock.now(), r.treatment.modifiedAt.plusMillis(1)))
            treatments.upsertIfNewer(r.copy(treatment = gone, via = null))
            log("carelink: an imported pump entry replaced by CareLink's")
        }
    }

    /** D9: *Boluses and meals from the pump* on again brings back the imported pump entries the switch hid. */
    private suspend fun unhideImported() {
        val now = clock.now()
        for (r in treatments.changedSince(Instant.EPOCH)) {
            if (!r.fromPump || !r.imported || !r.treatment.deleted) continue
            treatments.upsertIfNewer(
                r.copy(treatment = r.treatment.copy(deleted = false, modifiedAt = maxOf(now, r.treatment.modifiedAt.plusMillis(1)))),
            )
        }
    }

    /** *Boluses and meals from the pump* off: every entry from the pump hidden (a delete, as followers get it). */
    private suspend fun hide() {
        val now = clock.now()
        for (r in treatments.changedSince(Instant.EPOCH)) {
            if (!r.fromPump || r.treatment.deleted) continue
            treatments.upsertIfNewer(
                r.copy(treatment = r.treatment.copy(deleted = true, modifiedAt = maxOf(now, r.treatment.modifiedAt.plusMillis(1)))),
            )
        }
    }

    companion object {
        fun record(
            c: CareLinkTreatment,
            modifiedAt: Instant,
        ) = TreatmentRecord(
            Treatment(
                id = c.id,
                kind = if (c.kind == CareLinkTreatment.Kind.Rapid) TreatmentKind.RapidInsulin else TreatmentKind.Carbs,
                amount = c.amount,
                at = Instant.ofEpochSecond(c.t),
                modifiedAt = modifiedAt,
                origin = TreatmentOrigin.Phone,
            ),
            via = TreatmentRecord.FROM_CARELINK,
        )
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.data.carelink.CareLinkDisplay
import app.mauri.sukrara.core.data.carelink.CareLinkTreatment
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.storage.HistoryImport
import app.mauri.sukrara.core.model.storage.ImportEntry
import app.mauri.sukrara.core.model.storage.PumpReport
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant

/**
 * What one CareLink answer says of the time it covers in full (epoch s): her boluses and meals there ([entries], as kept)
 * and the doses that are no entry ([others]: a type CareLink doesn't say she gave).
 */
data class CareLinkAnswer(
    val covers: LongRange,
    val entries: List<CareLinkTreatment>,
    val others: List<CareLinkTreatment> = emptyList(),
) {
    companion object {
        /** [d]'s, its entries as [kept] has them; null when it speaks for no span. */
        fun of(
            d: CareLinkDisplay,
            kept: Collection<CareLinkTreatment>,
        ): CareLinkAnswer? {
            val covers = d.covers ?: return null
            val others =
                d.boluses.filter { it.treatment == null }.map {
                    CareLinkTreatment(it.record, it.t, CareLinkTreatment.Kind.Rapid, it.delivered ?: it.programmed ?: 0.0)
                }
            return CareLinkAnswer(covers, kept.filter { it.t in covers }, others)
        }
    }
}

/**
 * The pump's manual boluses and meals from CareLink in THE treatments log (docs/51 D4, contracts/sources/outputs.json
 * `carelink-treatments`): each one as a read-only entry ([TreatmentRecord.fromPump]: *From your pump*, never edited,
 * swiped or sent back), by CareLink's id, so a re-read never doubles it; one CareLink no longer lists (its stamp rewritten
 * after the pump's clock was set by hand) is removed ([remove], docs/51 "Clocks"). Automatic doses never come (the channel drops
 * them: a logged rapid dose mutes highs for an hour). *Boluses and meals from the pump* off ([on]) hides them (deleted
 * versions, as any delete, so followers drop them too); on again brings back what CareLink still has and every imported
 * pump entry the switch hid (docs/52 D9).
 *
 * One bolus, one entry (docs/52 "Duplicates", #315): a live entry replaces the stored copy of it, paired one to one
 * ([HistoryImport.pairs]): an imported one, or one an earlier run of the channel stored under another id (its state lost,
 * the same stamps placed anew). An answer also speaks for all it covers ([mirror]): an imported copy of one of its
 * boluses at a time it lists none (an import placed by the phone's zone, the pump set to another) goes. A copy that went
 * is no pump entry any more, so neither the switch nor the next start brings it back. Live first, imported later: the
 * import path drops the copy.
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
    /** What each answer covers in full ([mirror]). */
    private val answers: Flow<CareLinkAnswer> = emptyFlow(),
) {
    /** Held while entries are stored or removed, many at a time. */
    private val writing = Mutex()

    /** Waits until what was being stored is: a delete after it deletes all of it, none is stored later. */
    suspend fun settle() = writing.withLock { }

    fun start(scope: CoroutineScope) {
        scope.keep("carelink entries") {
            on.distinctUntilChanged().collectLatest { o ->
                writing.withLock {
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
        }
        scope.keep("carelink entries") {
            fresh.collect { list -> writing.withLock { if (on.first() == true) store(list) } }
        }
        scope.keep("carelink entries") {
            gone.collect { ids -> writing.withLock { remove(ids) } }
        }
        scope.keep("carelink entries") {
            answers.collect { a -> writing.withLock { if (on.first() == true) mirror(a) } }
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
        val versions = ArrayList<TreatmentRecord>()
        for (c in list) {
            val stored = treatments.get(c.id)
            // the person's, or a copy a rule removed
            if (stored != null && !stored.fromPump) continue
            val t = stored?.treatment
            if (t != null && !t.deleted && t.amount == c.amount && t.at.epochSecond == c.t) continue
            // the first version carries the pump's own time (a re-read is the same version everywhere); a change is newer
            val modifiedAt = t?.let { maxOf(clock.now(), it.modifiedAt.plusMillis(1)) } ?: Instant.ofEpochSecond(c.t)
            versions += record(c, modifiedAt)
        }
        if (versions.isNotEmpty()) replaceCopies(versions, kept.first().keys + list.map { it.id })
        versions.forEach { treatments.upsertIfNewer(it) }
        if (list.isNotEmpty()) log("carelink: ${list.size} pump entries")
    }

    /** Removes the stored copies of [live] (the channel's entries): pump entries that aren't one of the channel's [own]. */
    private suspend fun replaceCopies(
        live: List<TreatmentRecord>,
        own: Set<String>,
    ) {
        val reach = Duration.ofSeconds(HistoryImport.SAME_PUMP_ENTRY_S + 1)
        val stored =
            treatments
                .records(live.minOf { it.treatment.at } - reach, live.maxOf { it.treatment.at } + reach)
                .filter { it.fromPump && it.treatment.id !in own }
        if (stored.isEmpty()) return
        val copies = HistoryImport.pairs(stored, live.map { ImportEntry(it) }).values
        copies.forEach { drop(it) }
        if (copies.isNotEmpty()) log("carelink: ${copies.size} stored copies replaced by CareLink's")
    }

    /**
     * Removes the stored pump entries [a] covers that are none of its boluses and meals but copies of one on another
     * clock ([HistoryImport.copies]): an import's, or one the channel stored before under an id it no longer has.
     */
    suspend fun mirror(a: CareLinkAnswer) {
        val from = Instant.ofEpochSecond(a.covers.first)
        val to = Instant.ofEpochSecond(a.covers.last)
        val own = a.entries.mapTo(HashSet()) { it.id }
        val stored = treatments.records(from, to).filter { it.fromPump && it.treatment.id !in own }
        if (stored.isEmpty()) return
        val batch = a.entries.map { ImportEntry(record(it, clock.now())) }
        val paired = HistoryImport.pairs(stored, batch).values.toSet()
        val others = a.others.map { ImportEntry(record(it, clock.now())) }
        val copies = HistoryImport.copies(stored.filter { it !in paired }, batch, PumpReport(listOf(from to to), others))
        copies.forEach { drop(it) }
        if (copies.isNotEmpty()) log("carelink: ${copies.size} copies on another clock removed")
    }

    /** Deletes [r] as a copy: no longer a pump entry, so the switch and the next start leave it deleted. */
    private suspend fun drop(r: TreatmentRecord) {
        val gone = r.treatment.copy(deleted = true, modifiedAt = maxOf(clock.now(), r.treatment.modifiedAt.plusMillis(1)))
        treatments.upsertIfNewer(r.copy(treatment = gone, via = null))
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

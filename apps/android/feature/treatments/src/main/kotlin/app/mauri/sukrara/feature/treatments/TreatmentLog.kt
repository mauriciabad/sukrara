// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PumpSets
import app.mauri.sukrara.core.model.storage.TreatmentDelivery
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.util.UUID

/**
 * The phone's writes to the treatment log: add, edit, delete and undo, each stored last-writer-wins in [repository]
 * and handed to [sync] so followers, the Mac and the wearer get the same version.
 *
 * Every write gets a `modifiedAt` strictly after the stored version's, so it always wins locally and on the other
 * devices; an undo is a new version too (a raw restore of the old one would lose against the deletion elsewhere).
 */
class TreatmentLog(
    private val repository: TreatmentsRepository,
    private val sync: TreatmentSync,
    private val clock: Clock,
    /** Whether the pump hub's bolus details name [id]: her pump's bolus, read-only wherever it came from (docs/50). */
    private val pumpBolus: (String) -> Boolean = { false },
    /** While the history of the person before a change of whose glucose can't be deleted, that change's moment (#402). */
    private val leftAt: suspend () -> Instant? = { null },
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    /** Thrown when this phone may not write (see [WriterScope]); the UI only offers writing when it may. */
    class NotAllowed : IllegalStateException("this phone can't add treatments")

    /** Some of one save's entries couldn't be stored ([left]); the others are ([stored]). */
    class NotStored(
        val stored: List<Treatment>,
        val left: List<NewEntry>,
        cause: Throwable,
    ) : Exception(cause)

    /**
     * Stores [entries] at [at] (null = now) as new treatments; returns them. Each on its own: one the phone refuses never
     * keeps the others out, and [NotStored] says which is which (only those may be offered again, or a dose counts twice). [id]: the one entry's id when another
     * device made it (Sukrara on the watch: contracts/treatments, the creating device makes the id), else new ones.
     * [via]: where it came from, kept with the record ([TreatmentRecord.FROM_WATCH]).
     */
    @Suppress("TooGenericExceptionCaught") // whatever kept it out, it isn't stored
    suspend fun add(
        entries: List<NewEntry>,
        at: Instant?,
        id: String? = null,
        via: String? = null,
    ): List<Treatment> {
        val writer = sync.writer.value ?: throw NotAllowed()
        require(id == null || entries.size == 1) { "one id for one entry" }
        val now = clock.now()
        val stored = mutableListOf<Treatment>()
        val left = mutableListOf<NewEntry>()
        var refused: Exception? = null
        for (entry in entries) {
            val treatment =
                Treatment(
                    id = id ?: newId(),
                    kind = entry.kind,
                    amount = entry.amount,
                    at = entry.at ?: at ?: now,
                    note = entry.note,
                    modifiedAt = now,
                    origin = TreatmentOrigin.Phone,
                    site = entry.site,
                )
            try {
                write(TreatmentRecord(treatment, creator = writer.key, author = writer.key, via = via, delivery = writer.delivery))
                stored += treatment
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                left += entry
                refused = e
            }
        }
        refused?.let { throw NotStored(stored, left, it) }
        return stored
    }

    /**
     * Replaces the stored treatment with [changed] (same id: amount, time or note edited); returns the version it
     * replaced, for undo, or null when it isn't stored or this phone may not change it.
     */
    suspend fun edit(changed: Treatment): Treatment? = rewrite(changed.id) { changed.copy(deleted = false) }

    /** Deletes [id] (kept as a tombstone for sync); returns the deleted version, for undo. */
    suspend fun delete(id: String): Treatment? = rewrite(id) { it.copy(deleted = true) }

    /** Whether this phone may edit or delete [id] (see [WriterScope.mayChange]); false when it isn't stored. */
    suspend fun mayChange(id: String): Boolean {
        val writer = sync.writer.value ?: return false
        val stored = repository.get(id) ?: return false
        // taken from the Nightscout source's site: changed there, never here (docs/44)
        // kept from a Sukrara link this phone left: the wearer's log, read-only (Appendix G finding 10)
        return !readOnly(stored) && WriterScope.mayChange(writer, stored.creator)
    }

    /**
     * Changed elsewhere, never here: the Nightscout site's, a left link's, her pump's (CareLink's, or the hub names it). And what the
     * person before left ([leftAt]): changed now it would count as logged since, stay, and go out as this person's.
     */
    private suspend fun readOnly(stored: TreatmentRecord): Boolean =
        stored.fromSite ||
            stored.fromLink ||
            stored.fromPump ||
            pumpBolus(stored.treatment.id) ||
            leftAt()?.let { stored.treatment.modifiedAt < it } == true

    /** Brings [previous] (what [edit] or [delete] returned) back as the newest version. */
    suspend fun undo(previous: Treatment): Boolean = rewrite(previous.id) { previous } != null

    /**
     * *Retry* on an entry nothing took ([TreatmentDelivery.Failed]): the same version is pending again and handed to
     * sharing at once. False when it isn't stored or not failed.
     */
    suspend fun retry(id: String): Boolean {
        val stored = repository.get(id)?.takeIf { it.delivery == TreatmentDelivery.Failed } ?: return false
        val again = stored.copy(delivery = TreatmentDelivery.Pending)
        repository.replace(again)
        sync.publish(again)
        return true
    }

    private suspend fun rewrite(
        id: String,
        change: (Treatment) -> Treatment,
    ): Treatment? {
        val writer = sync.writer.value ?: return null
        val stored = repository.get(id) ?: return null
        if (readOnly(stored) || !WriterScope.mayChange(writer, stored.creator)) return null
        val modifiedAt = maxOf(clock.now(), stored.treatment.modifiedAt.plusMillis(1))
        val next = change(stored.treatment).copy(id = id, modifiedAt = modifiedAt)
        write(stored.copy(treatment = next, author = writer.key, delivery = writer.delivery))
        return stored.treatment
    }

    /**
     * Stores the versions one pen change made on this phone, through [commit] (the pen ledger and these records in one
     * transaction): `modifiedAt` exactly as given (the pen engine tells its own writes from the user's edits by it),
     * the stored `creator` kept, `author` = this phone; then the stored ones go to sharing. Only the wearer writes
     * records (a change of the ledger alone has none).
     */
    suspend fun storeFromPen(
        records: List<TreatmentRecord>,
        commit: suspend (List<TreatmentRecord>) -> List<TreatmentRecord>,
    ) {
        if (records.isEmpty()) {
            commit(records)
            return
        }
        val writer = sync.writer.value ?: throw NotAllowed()
        if (writer.throughOutbox) throw NotAllowed()
        val mine =
            records.map { r ->
                val stored = repository.get(r.treatment.id)
                r.copy(creator = stored?.creator ?: writer.key, author = writer.key, delivery = writer.delivery)
            }
        for (r in commit(mine)) share(r)
    }

    /** A delayed report must never overwrite a correction or resurrect a deletion, even after a crash. */
    suspend fun detectedSet(at: Long, set: MySet): Boolean {
        val writer = sync.writer.value?.takeUnless { it.throughOutbox } ?: return false
        val now = clock.now()
        if (at > now.epochSecond || leftAt() != null) return false
        val time = Instant.ofEpochSecond(at)
        val entry =
            Treatment(
                id = UUID.nameUUIDFromBytes("sukrara-set|$at".encodeToByteArray()).toString(),
                kind = TreatmentKind.SiteChange,
                amount = 0.0,
                at = time,
                modifiedAt = now,
                origin = TreatmentOrigin.Phone,
                site = SiteSet(set.id, set.days),
            )
        val record = TreatmentRecord(entry, creator = writer.key, author = writer.key, delivery = writer.delivery)
        if (!repository.insertDetectedSet(record, time.minusSeconds(PumpSets.SAME_CHANGE_S))) return false
        share(record)
        return true
    }

    /** Whether the pen reader may write now (the wearer's phone, sharing or not). */
    fun penMayWrite(): Boolean = wearers()

    /** This phone has the wearer's own log, not a follower's way into it. */
    fun wearers(): Boolean = sync.writer.value?.throughOutbox == false

    private suspend fun write(record: TreatmentRecord) {
        if (repository.upsertIfNewer(record)) share(record)
    }

    @Suppress("TooGenericExceptionCaught") // it is stored: sharing it is tried again, by its delivery state
    private suspend fun share(record: TreatmentRecord) {
        try {
            sync.publish(record)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Survived.report("treatment sharing", e)
        }
    }

    private val TreatmentWriter.delivery get() = if (throughOutbox) TreatmentDelivery.Pending else TreatmentDelivery.Local
}

/**
 * Who may write what (followers the wearer allowed to add entries, contracts/protocol treatments): the wearer adds
 * and changes everything; a follower adds only through the outbox and changes only the entries it created.
 */
object WriterScope {
    /**
     * Whether a phone on [spec] with [writer] (null = not allowed) offers Add treatment: a Sukrara stream through its
     * outbox (the wearer's log), every other source into this phone's own log.
     */
    fun canAdd(
        spec: SourceSpec?,
        writer: TreatmentWriter?,
    ): Boolean =
        when {
            spec == null -> false
            spec.stream -> writer != null && writer.throughOutbox
            else -> writer != null && !writer.throughOutbox
        }

    /** Whether [writer] may edit or delete an entry created by [creator] (null = the wearer's own, unshared). */
    fun mayChange(
        writer: TreatmentWriter,
        creator: String?,
    ): Boolean = !writer.throughOutbox || (writer.key != null && writer.key == creator)
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import app.mauri.sukrara.core.model.storage.ImportCount
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.supersedes
import kotlinx.coroutines.flow.Flow

/** An epoch hour and how many 5-minute stretches in it hold a reading. */
data class HourSlots(
    val hour: Long,
    val slots: Int,
)

/** A count with the first and last time in epoch ms (null when the count is 0). */
data class SpanRow(
    val count: Int,
    val oldest: Long?,
    val newest: Long?,
)

@Dao
interface ReadingDao {
    /** The card's window: everything from [from], oldest first, live. */
    @Query("SELECT * FROM readings WHERE t >= :from ORDER BY t")
    fun window(from: Long): Flow<List<ReadingEntity>>

    @Query("SELECT * FROM readings ORDER BY t DESC LIMIT 1")
    fun latest(): Flow<ReadingEntity?>

    /** Backfill / export range [from, to). */
    @Query("SELECT * FROM readings WHERE t >= :from AND t < :to ORDER BY t")
    suspend fun range(
        from: Long,
        to: Long,
    ): List<ReadingEntity>

    @Upsert
    suspend fun upsert(readings: List<ReadingEntity>)

    @Delete
    suspend fun delete(readings: List<ReadingEntity>)

    /**
     * Stores a batch by THE rank rule: [plan] gets every reading stored in [from, to] (the batch's span widened by the
     * rule's window) and says what to write and what it replaces; one transaction.
     */
    @Transaction
    suspend fun upsertRanked(
        from: Long,
        to: Long,
        plan: (stored: List<ReadingEntity>) -> Pair<List<ReadingEntity>, List<ReadingEntity>>,
    ) {
        val (write, remove) = plan(around(from, to))
        if (remove.isNotEmpty()) delete(remove)
        if (write.isNotEmpty()) upsert(write)
    }

    /** Every reading in [from, to], any source (the import path compares with all of them). */
    @Query("SELECT * FROM readings WHERE t >= :from AND t <= :to ORDER BY t")
    suspend fun around(
        from: Long,
        to: Long,
    ): List<ReadingEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNew(readings: List<ReadingEntity>)

    /**
     * The import path: [plan] chooses, from what is stored in [from, to], what of the batch to add and which stored
     * readings it corrects (removed first); one transaction.
     */
    @Transaction
    suspend fun importAround(
        from: Long,
        to: Long,
        plan: (stored: List<ReadingEntity>) -> Pair<List<ReadingEntity>, List<ReadingEntity>>,
    ): ImportCount {
        val (add, remove) = plan(around(from, to))
        if (remove.isNotEmpty()) delete(remove)
        if (add.isNotEmpty()) insertNew(add)
        return ImportCount(add.size, remove.size)
    }

    /** How many readings from [sources], their first and last time. */
    @Query("SELECT COUNT(*) AS count, MIN(t) AS oldest, MAX(t) AS newest FROM readings WHERE source IN (:sources)")
    suspend fun span(sources: List<String>): SpanRow

    /** The readings in [from, to): how many, the first and last time (a person change's loss, the export's preview). */
    @Query("SELECT COUNT(*) AS count, MIN(t) AS oldest, MAX(t) AS newest FROM readings WHERE t >= :from AND t < :to")
    suspend fun spanIn(
        from: Long,
        to: Long,
    ): SpanRow

    /** How many 5-minute stretches of [from, to) hold a reading (`GLUCOSE_SLOT_S`, epoch-aligned): their glucose time. */
    @Query("SELECT COUNT(DISTINCT t / 300000) FROM readings WHERE t >= :from AND t < :to")
    suspend fun slotsIn(
        from: Long,
        to: Long,
    ): Int

    /** Per epoch hour of [from, to): the 5-minute stretches holding a reading (the automatic history fill's measure). */
    @Query(
        "SELECT t / 3600000 AS hour, COUNT(DISTINCT t / 300000) AS slots FROM readings " +
            "WHERE t >= :from AND t < :to GROUP BY t / 3600000",
    )
    suspend fun slotsPerHour(
        from: Long,
        to: Long,
    ): List<HourSlots>

    /** The readings of these sources go, and only theirs (a link that is left). */
    @Query("DELETE FROM readings WHERE source IN (:sources)")
    suspend fun deleteOf(sources: List<String>): Int

    /** A person change: [most] of the previous person's readings go, of those before [before]; returns how many went. */
    @Query("DELETE FROM readings WHERE rowid IN (SELECT rowid FROM readings WHERE t < :before LIMIT :most)")
    suspend fun deletePart(
        before: Long,
        most: Int,
    ): Int
}

@Dao
interface SeenWrapDao {
    /** Records [id]; returns -1 when it was already seen (the first time is kept). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(wrap: SeenWrapEntity): Long

    @Query("SELECT EXISTS(SELECT 1 FROM seen_wraps WHERE id = :id)")
    suspend fun contains(id: String): Boolean

    /** [cutoff]: epoch seconds, as [SeenWrapEntity.at]. */
    @Query("DELETE FROM seen_wraps WHERE at < :cutoff")
    suspend fun deleteBefore(cutoff: Long): Int
}

@Dao
interface RejectDao {
    @Insert
    suspend fun insert(reject: RejectEntity)

    @Query("SELECT * FROM rejects ORDER BY at DESC LIMIT :limit")
    fun recent(limit: Int): Flow<List<RejectEntity>>

    @Query("DELETE FROM rejects WHERE at < :cutoff")
    suspend fun deleteBefore(cutoff: Long): Int
}

/** Neither imported history nor the log of a link this phone left ([TreatmentRecord.imported], [TreatmentRecord.fromLink]). */
private const val NOT_BROUGHT = "imported_from IS NULL AND (via IS NULL OR via != '${TreatmentRecord.FROM_LINK}')"

/** Logged on this phone or on its watch: nobody else's entry, whatever its time says. */
private const val LOGGED_HERE =
    "creator IS NULL AND imported_from IS NULL AND (via IS NULL OR via = '${TreatmentRecord.FROM_WATCH}')"

/** A followed Sukrara sent it: neither an online source, nor this phone's watch, nor a link that was left (its log was kept). */
private const val RECEIVED =
    "via IS NOT NULL AND via NOT IN ('${TreatmentRecord.FROM_NIGHTSCOUT}', '${TreatmentRecord.FROM_CARELINK}', " +
        "'${TreatmentRecord.FROM_WATCH}', '${TreatmentRecord.FROM_LINK}')"

@Dao
interface TreatmentDao {
    @Query("SELECT * FROM treatments WHERE deleted = 0 AND at >= :from AND at < :to ORDER BY at")
    fun between(
        from: Long,
        to: Long,
    ): Flow<List<TreatmentEntity>>

    @Query("SELECT * FROM treatments WHERE deleted = 0 AND at >= :from ORDER BY at")
    fun since(from: Long): Flow<List<TreatmentEntity>>

    @Query("SELECT * FROM treatments WHERE id = :id")
    suspend fun get(id: String): TreatmentEntity?

    @Query("SELECT * FROM treatments WHERE modified_at > :since ORDER BY modified_at")
    suspend fun changedSince(since: Long): List<TreatmentEntity>

    /** Those changed or dated after [since], and the [newest] last changed and last dated ones, neither imported nor a left link's. */
    @Query(
        "SELECT * FROM treatments WHERE modified_at > :since OR at > :since " +
            "OR id IN (SELECT id FROM treatments WHERE $NOT_BROUGHT ORDER BY modified_at DESC LIMIT :newest) " +
            "OR id IN (SELECT id FROM treatments WHERE $NOT_BROUGHT ORDER BY at DESC LIMIT :newest) ORDER BY modified_at",
    )
    suspend fun recent(
        since: Long,
        newest: Int,
    ): List<TreatmentEntity>

    @Upsert
    suspend fun upsert(treatment: TreatmentEntity)

    @Query("SELECT COUNT(*) AS count, MIN(at) AS oldest, MAX(at) AS newest FROM treatments WHERE deleted = 0 AND at >= :from AND at < :to")
    suspend fun span(
        from: Long,
        to: Long,
    ): SpanRow

    /** The not-deleted entries with `at` in [from, to), oldest first (the export, a part at a time). */
    @Query("SELECT * FROM treatments WHERE deleted = 0 AND at >= :from AND at < :to ORDER BY at")
    suspend fun records(
        from: Long,
        to: Long,
    ): List<TreatmentEntity>

    /** Changes nothing, and returns once what is being written is in: a read alone doesn't wait for it. */
    @Query("DELETE FROM treatments WHERE 0")
    suspend fun afterWrites()

    @Query("DELETE FROM treatments WHERE $RECEIVED")
    suspend fun deleteReceived(): Int

    @Query("SELECT EXISTS(SELECT 1 FROM treatments WHERE $RECEIVED)")
    suspend fun anyReceived(): Boolean

    @Query("DELETE FROM treatments")
    suspend fun deleteAll()

    /** [deleteAll] but for what was logged on this phone, or on its watch, since [since]. */
    @Query("DELETE FROM treatments WHERE NOT ($LOGGED_HERE AND modified_at >= :since)")
    suspend fun deleteAllBut(since: Long)

    /** Every entry with `at` in [from, to], tombstones included (the import path compares with all of them). */
    @Query("SELECT * FROM treatments WHERE at >= :from AND at <= :to")
    suspend fun around(
        from: Long,
        to: Long,
    ): List<TreatmentEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM treatments WHERE kind = :kind AND at >= :from)")
    suspend fun hasChangeSince(kind: String, from: Long): Boolean

    @Transaction
    suspend fun insertDetectedSet(entry: TreatmentEntity, from: Long): Boolean {
        if (get(entry.id) != null || hasChangeSince(entry.kind, from)) return false
        upsert(entry)
        return true
    }

    @Query("SELECT * FROM treatments WHERE id IN (:ids)")
    suspend fun byIds(ids: List<String>): List<TreatmentEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNew(treatments: List<TreatmentEntity>)

    /**
     * The import path: [plan] chooses, from what is stored in [from, to] and under [ids], what of the batch to add and
     * the new versions of stored entries it corrects; one transaction.
     */
    @Transaction
    suspend fun importAround(
        from: Long,
        to: Long,
        ids: List<String>,
        plan: (stored: List<TreatmentEntity>) -> Pair<List<TreatmentEntity>, List<TreatmentEntity>>,
    ): ImportCount {
        val stored = (around(from, to) + ids.distinct().chunked(SQL_VARIABLES).flatMap { byIds(it) }).distinctBy { it.id }
        val (add, change) = plan(stored)
        if (add.isNotEmpty()) insertNew(add)
        for (c in change) upsert(c)
        return ImportCount(add.size, change.size)
    }

    /** The contract's merge ([supersedes]): stores [treatment] only if it is newer by `(u, o)` than the stored version. */
    @Transaction
    suspend fun upsertIfNewer(treatment: TreatmentEntity): Boolean {
        val stored = get(treatment.id)
        val had = stored?.toRecord()
        val next = treatment.toRecord()
        if (had != null && next != null && !next.treatment.supersedes(had.treatment)) return false
        upsert(treatment)
        return true
    }
}

@Dao
interface OutboxDao {
    @Query("SELECT * FROM outbox WHERE sent_at IS NULL ORDER BY created_at")
    fun pending(): Flow<List<OutboxEntity>>

    @Upsert
    suspend fun put(entry: OutboxEntity)

    @Query("UPDATE outbox SET sent_at = :at WHERE id = :id AND version = :version")
    suspend fun markSent(
        id: String,
        version: Long,
        at: Long,
    ): Int

    @Query("DELETE FROM outbox WHERE sent_at IS NOT NULL AND sent_at < :cutoff")
    suspend fun deleteSentBefore(cutoff: Long): Int
}

@Dao
interface PenLedgerDao {
    @Query("SELECT json FROM pen_ledger WHERE id = 0")
    suspend fun ledger(): String?

    @Upsert
    suspend fun put(ledger: PenLedgerEntity)

    /** Insulin and pen entries, tombstones included (the pen engine's view of the log; carbs and notes never matter). */
    @Query("SELECT * FROM treatments WHERE kind IN ('RapidInsulin', 'LongInsulin') OR pen_json IS NOT NULL")
    suspend fun insulin(): List<TreatmentEntity>

    @Query("SELECT modified_at FROM treatments WHERE id = :id")
    suspend fun modifiedAt(id: String): Long?

    @Upsert
    suspend fun upsertTreatment(treatment: TreatmentEntity)

    /**
     * One pen change: the ledger and every one of [treatments] newer than the stored version (last writer wins, as
     * [TreatmentDao.upsertIfNewer]), all or nothing. Returns the ids it stored.
     */
    @Transaction
    suspend fun commit(
        ledger: PenLedgerEntity,
        treatments: List<TreatmentEntity>,
    ): List<String> {
        val stored =
            treatments.filter { t ->
                val had = modifiedAt(t.id)
                (had == null || had < t.modifiedAt).also { newer -> if (newer) upsertTreatment(t) }
            }
        put(ledger)
        return stored.map { it.id }
    }
}

/** Bound parameters per query, under SQLite's 999. */
internal const val SQL_VARIABLES = 900

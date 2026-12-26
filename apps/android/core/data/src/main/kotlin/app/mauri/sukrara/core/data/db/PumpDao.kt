// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert

/** One source's rows as stored, oldest first: the stores' unit of reading ([PumpDao.rows], [PumpDao.window]). */
data class PumpRowsEntity(
    val status: PumpStatusEntity,
    val iob: List<PumpIobEntity>,
    val doses: List<AutoDoseEntity>,
    val intervals: List<DeliveryEntity>,
    val modes: List<PumpModeEntity>,
    val parts: List<PumpPartEntity>,
    val alarms: List<PumpAlarmEntity>,
    val boluses: List<PumpBolusEntity> = emptyList(),
)

/** The pump stores (`pump.db`): keys, merges and deletes as contracts/pump/cases/store.json says. */
@Dao
interface PumpDao {
    @Query("SELECT * FROM pump_status WHERE source = :source")
    suspend fun status(source: String): PumpStatusEntity?

    @Query("SELECT * FROM pump_status WHERE attached = 1 ORDER BY source")
    suspend fun attached(): List<PumpStatusEntity>

    @Upsert
    suspend fun putStatus(status: PumpStatusEntity)

    @Query("UPDATE pump_status SET attached = 0 WHERE source = :source")
    suspend fun detach(source: String)

    @Upsert
    suspend fun putIob(rows: List<PumpIobEntity>)

    @Upsert
    suspend fun putDoses(rows: List<AutoDoseEntity>)

    @Upsert
    suspend fun putIntervals(rows: List<DeliveryEntity>)

    @Upsert
    suspend fun putModes(rows: List<PumpModeEntity>)

    @Upsert
    suspend fun putParts(rows: List<PumpPartEntity>)

    @Upsert
    suspend fun putAlarms(rows: List<PumpAlarmEntity>)

    @Upsert
    suspend fun putBoluses(rows: List<PumpBolusEntity>)

    @Query("DELETE FROM auto_dose WHERE source = :source AND t >= :from AND t <= :to")
    suspend fun clearDoses(
        source: String,
        from: Long,
        to: Long,
    )

    @Query("DELETE FROM delivery WHERE source = :source AND start >= :from AND start <= :to")
    suspend fun clearIntervals(
        source: String,
        from: Long,
        to: Long,
    )

    @Query("DELETE FROM pump_bolus WHERE source = :source AND t >= :from AND t <= :to")
    suspend fun clearBoluses(
        source: String,
        from: Long,
        to: Long,
    )

    @Query("DELETE FROM iob WHERE source = :source AND t >= :from AND t <= :to")
    suspend fun clearIob(
        source: String,
        from: Long,
        to: Long,
    )

    @Query("DELETE FROM mode WHERE source = :source AND start >= :from AND start <= :to")
    suspend fun clearModes(
        source: String,
        from: Long,
        to: Long,
    )

    @Query("DELETE FROM pump_part WHERE source = :source AND start >= :from AND start <= :to")
    suspend fun clearParts(
        source: String,
        from: Long,
        to: Long,
    )

    @Query("DELETE FROM pump_alarm WHERE source = :source AND t >= :from AND t <= :to")
    suspend fun clearAlarms(
        source: String,
        from: Long,
        to: Long,
    )

    /**
     * One update, all or nothing: the source's row ([PumpRowsEntity.status], its status already merged), then the span
     * [covers] clears (its doses, intervals and bolus details the batch lacks go; [all], an imported history's: every
     * row), then every row upserted by its key.
     */
    @Transaction
    suspend fun store(
        rows: PumpRowsEntity,
        covers: LongRange?,
        all: Boolean = false,
    ) {
        putStatus(rows.status)
        val s = rows.status.source
        if (covers != null) {
            clearDoses(s, covers.first, covers.last)
            clearIntervals(s, covers.first, covers.last)
            clearBoluses(s, covers.first, covers.last)
            if (all) {
                clearIob(s, covers.first, covers.last)
                clearModes(s, covers.first, covers.last)
                clearParts(s, covers.first, covers.last)
                clearAlarms(s, covers.first, covers.last)
            }
        }
        if (rows.iob.isNotEmpty()) putIob(rows.iob)
        if (rows.doses.isNotEmpty()) putDoses(rows.doses)
        if (rows.intervals.isNotEmpty()) putIntervals(rows.intervals)
        if (rows.modes.isNotEmpty()) putModes(rows.modes)
        if (rows.parts.isNotEmpty()) putParts(rows.parts)
        if (rows.alarms.isNotEmpty()) putAlarms(rows.alarms)
        if (rows.boluses.isNotEmpty()) putBoluses(rows.boluses)
    }

    @Query("SELECT * FROM iob WHERE source = :source AND t >= :from ORDER BY t")
    suspend fun iob(
        source: String,
        from: Long,
    ): List<PumpIobEntity>

    @Query("SELECT * FROM auto_dose WHERE source = :source AND t >= :from ORDER BY t, bolus")
    suspend fun doses(
        source: String,
        from: Long,
    ): List<AutoDoseEntity>

    /** Intervals still running at [from] or later ([now] stands in for a running one's end). */
    @Query("SELECT * FROM delivery WHERE source = :source AND COALESCE(end_at, :now) >= :from ORDER BY start")
    suspend fun intervals(
        source: String,
        from: Long,
        now: Long,
    ): List<DeliveryEntity>

    @Query("SELECT * FROM mode WHERE source = :source AND COALESCE(end_at, :now) >= :from ORDER BY start, id")
    suspend fun modes(
        source: String,
        from: Long,
        now: Long,
    ): List<PumpModeEntity>

    /** Parts started from [from] on, and each kind's newest session whenever it started. */
    @Query(
        "SELECT * FROM pump_part AS p WHERE source = :source AND (start >= :from OR start = " +
            "(SELECT MAX(start) FROM pump_part WHERE source = p.source AND kind = p.kind)) ORDER BY start, kind",
    )
    suspend fun parts(
        source: String,
        from: Long,
    ): List<PumpPartEntity>

    @Query("SELECT * FROM pump_alarm WHERE source = :source AND COALESCE(cleared, :now) >= :from ORDER BY t, kind")
    suspend fun alarms(
        source: String,
        from: Long,
        now: Long,
    ): List<PumpAlarmEntity>

    @Query("SELECT * FROM pump_bolus WHERE source = :source AND t >= :from ORDER BY t, record")
    suspend fun boluses(
        source: String,
        from: Long,
    ): List<PumpBolusEntity>

    /** What the hub keeps of [source] at [now] (PumpFeed.window): rows from [from] = now − 15 days. */
    @Transaction
    suspend fun window(
        source: String,
        from: Long,
        now: Long,
    ): PumpRowsEntity? {
        val status = status(source) ?: return null
        return PumpRowsEntity(
            status,
            iob(source, from),
            doses(source, from),
            intervals(source, from, now),
            modes(source, from, now),
            parts(source, from),
            alarms(source, from, now),
            boluses(source, from),
        )
    }

    /** Every row of [source], no age limit. */
    @Transaction
    suspend fun rows(source: String): PumpRowsEntity? = window(source, Long.MIN_VALUE, Long.MIN_VALUE)

    @Query("DELETE FROM pump_status")
    suspend fun deleteStatus()

    @Query("DELETE FROM iob")
    suspend fun deleteIob()

    @Query("DELETE FROM auto_dose")
    suspend fun deleteDoses()

    @Query("DELETE FROM delivery")
    suspend fun deleteIntervals()

    @Query("DELETE FROM mode")
    suspend fun deleteModes()

    @Query("DELETE FROM pump_part")
    suspend fun deleteParts()

    @Query("DELETE FROM pump_alarm")
    suspend fun deleteAlarms()

    @Query("DELETE FROM pump_bolus")
    suspend fun deleteBoluses()

    @Query("DELETE FROM pump_status WHERE source = :source")
    suspend fun deleteStatus(source: String)

    @Query("DELETE FROM iob WHERE source = :source")
    suspend fun deleteIob(source: String)

    @Query("DELETE FROM auto_dose WHERE source = :source")
    suspend fun deleteDoses(source: String)

    @Query("DELETE FROM delivery WHERE source = :source")
    suspend fun deleteIntervals(source: String)

    @Query("DELETE FROM mode WHERE source = :source")
    suspend fun deleteModes(source: String)

    @Query("DELETE FROM pump_part WHERE source = :source")
    suspend fun deleteParts(source: String)

    @Query("DELETE FROM pump_alarm WHERE source = :source")
    suspend fun deleteAlarms(source: String)

    @Query("DELETE FROM pump_bolus WHERE source = :source")
    suspend fun deleteBoluses(source: String)

    @Query("UPDATE OR IGNORE pump_status SET source = :to, attached = 0 WHERE source = :from")
    suspend fun moveStatus(
        from: String,
        to: String,
    )

    @Query("UPDATE OR IGNORE iob SET source = :to WHERE source = :from")
    suspend fun moveIob(
        from: String,
        to: String,
    )

    @Query("UPDATE OR IGNORE auto_dose SET source = :to WHERE source = :from")
    suspend fun moveDoses(
        from: String,
        to: String,
    )

    @Query("UPDATE OR IGNORE delivery SET source = :to WHERE source = :from")
    suspend fun moveIntervals(
        from: String,
        to: String,
    )

    @Query("UPDATE OR IGNORE mode SET source = :to WHERE source = :from")
    suspend fun moveModes(
        from: String,
        to: String,
    )

    @Query("UPDATE OR IGNORE pump_part SET source = :to WHERE source = :from")
    suspend fun moveParts(
        from: String,
        to: String,
    )

    @Query("UPDATE OR IGNORE pump_alarm SET source = :to WHERE source = :from")
    suspend fun moveAlarms(
        from: String,
        to: String,
    )

    @Query("UPDATE OR IGNORE pump_bolus SET source = :to WHERE source = :from")
    suspend fun moveBoluses(
        from: String,
        to: String,
    )

    /**
     * The same person's pump under another source: its rows and status go on as [to]'s, in one transaction. What [to] has
     * itself is newer and stays (the move may come after its first reads).
     */
    @Transaction
    suspend fun move(
        from: String,
        to: String,
    ) {
        moveStatus(from, to)
        moveIob(from, to)
        moveDoses(from, to)
        moveIntervals(from, to)
        moveModes(from, to)
        moveParts(from, to)
        moveAlarms(from, to)
        moveBoluses(from, to)
        // what [to] had already
        deleteSource(from)
    }

    /** Another person's pump read by [source]: its rows and status go, in one transaction. */
    @Transaction
    suspend fun deleteSource(source: String) {
        deleteStatus(source)
        deleteIob(source)
        deleteDoses(source)
        deleteIntervals(source)
        deleteModes(source)
        deleteParts(source)
        deleteAlarms(source)
        deleteBoluses(source)
    }

    /** A change of whose glucose: every table emptied, in one transaction. */
    @Transaction
    suspend fun deleteAll() {
        deleteStatus()
        deleteIob()
        deleteDoses()
        deleteIntervals()
        deleteModes()
        deleteParts()
        deleteAlarms()
        deleteBoluses()
    }
}

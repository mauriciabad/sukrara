// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.db

import app.mauri.sukrara.core.data.readings.EarlierClock
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingRank
import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.HistoryImport
import app.mauri.sukrara.core.model.storage.HistoryImportStore
import app.mauri.sukrara.core.model.storage.ImportCount
import app.mauri.sukrara.core.model.storage.ImportEntry
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.model.storage.PenLedgerRepository
import app.mauri.sukrara.core.model.storage.PumpReport
import app.mauri.sukrara.core.model.storage.ReadingImport
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.StoredSpan
import app.mauri.sukrara.core.model.storage.ThisImport
import app.mauri.sukrara.core.model.storage.TreatmentDelivery
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant

/**
 * Readings in Room: the current person's (a person change deletes them all). Every store goes through THE rank rule
 * ([ReadingRank]): one reading per measurement, whichever sources brought it, behind the kept history's [fence] (a
 * source change for the same person, a link left with its history: contracts/sources/link.json `fence`).
 */
class RoomReadingsRepository(
    private val live: LiveDao<ReadingDao>,
    /** What was set aside of this database: it goes with a person's readings ([DamagedDatabase.emptied]). */
    private val damaged: DamagedDatabase<*>? = null,
    /** A stored reading of the clock from before it was set back (`EarlierClock`): never a new one's measurement (#355). */
    private val earlier: (Reading) -> Boolean = { false },
    private val fence: suspend () -> Instant? = { null },
) : ReadingsRepository {
    /** On one database for good. */
    constructor(dao: ReadingDao, earlier: (Reading) -> Boolean = { false }, fence: suspend () -> Instant? = { null }) :
        this(LiveDao.of(dao), null, earlier, fence)

    private val dao get() = live.now

    override fun window(from: Instant): Flow<List<Reading>> =
        live.flow(emptyList()) { it.window(from.toEpochMilli()) }.map { rows -> rows.map { it.toReading() } }

    override fun latest(): Flow<Reading?> = live.flow(null) { it.latest() }.map { it?.toReading() }

    override suspend fun range(
        from: Instant,
        to: Instant,
    ): List<Reading> = dao.range(from.toEpochMilli(), to.toEpochMilli()).map { it.toReading() }

    override suspend fun spanOf(sources: Set<SourceId>): StoredSpan =
        if (sources.isEmpty()) StoredSpan.EMPTY else dao.span(sources.map { it.id }).toSpan()

    override suspend fun span(
        from: Instant?,
        to: Instant?,
    ): StoredSpan {
        val a = from?.toEpochMilli() ?: Long.MIN_VALUE
        val b = to?.toEpochMilli() ?: Long.MAX_VALUE
        return dao.spanIn(a, b).toSpan().copy(slots = dao.slotsIn(a, b))
    }

    override suspend fun deleteAll(): Int = damaged.emptying { dao.deleteAll() }

    override suspend fun upsert(readings: List<Reading>) {
        if (readings.isEmpty()) return
        val window = ReadingRank.REACH.toMillis()
        val kept = fence()
        dao.upsertRanked(readings.minOf { it.t.toEpochMilli() } - window, readings.maxOf { it.t.toEpochMilli() } + window) { stored ->
            val plan = ReadingRank.plan(stored.map { it.toReading() }.filterNot(earlier), readings, kept)
            plan.upsert.map { it.toEntity() } to plan.remove.map { it.toEntity() }
        }
    }
}

class RoomTreatmentsRepository(
    private val live: LiveDao<TreatmentDao>,
    /** As [RoomReadingsRepository]'s. */
    private val damaged: DamagedDatabase<*>? = null,
) : TreatmentsRepository {
    /** On one database for good. */
    constructor(dao: TreatmentDao) : this(LiveDao.of(dao))

    private val dao get() = live.now

    override fun between(
        from: Instant,
        to: Instant,
    ): Flow<List<Treatment>> =
        live.flow(emptyList()) { it.between(from.toEpochMilli(), to.toEpochMilli()) }.map { rows ->
            rows.mapNotNull { it.toRecord()?.treatment }
        }

    override fun since(from: Instant): Flow<List<Treatment>> =
        live.flow(emptyList()) { it.since(from.toEpochMilli()) }.map { rows -> rows.mapNotNull { it.toRecord()?.treatment } }

    override suspend fun get(id: String): TreatmentRecord? = dao.get(id)?.toRecord()

    override suspend fun upsertIfNewer(record: TreatmentRecord): Boolean = dao.upsertIfNewer(record.toEntity())

    override suspend fun changedSince(since: Instant): List<TreatmentRecord> =
        dao.changedSince(since.toEpochMilli()).mapNotNull {
            it.toRecord()
        }

    override suspend fun replace(record: TreatmentRecord) = dao.upsert(record.toEntity())

    override suspend fun span(
        from: Instant?,
        to: Instant?,
    ): StoredSpan = dao.span(from?.toEpochMilli() ?: Long.MIN_VALUE, to?.toEpochMilli() ?: Long.MAX_VALUE).toSpan()

    override suspend fun records(
        from: Instant,
        to: Instant,
    ): List<TreatmentRecord> = dao.records(from.toEpochMilli(), to.toEpochMilli()).mapNotNull { it.toRecord() }

    override suspend fun deleteAll() = damaged.emptying { dao.deleteAll() }
}

/**
 * THE import path in Room ([HistoryImportStore]): each batch is compared with everything stored around it (any source;
 * entries also by id, tombstones included) and stored in one transaction, by [HistoryImport]'s rules.
 */
class RoomHistoryImport(
    private val liveReadings: LiveDao<ReadingDao>,
    private val liveTreatments: LiveDao<TreatmentDao>,
    /** When a corrected entry's new version was made, and the time a clock set back is judged by. */
    private val now: () -> Instant = Instant::now,
    /** What was set aside of this database: a deleted import's rows never come back from it ([DamagedDatabase.without]). */
    private val damaged: DamagedDatabase<*>? = null,
    /** A stored reading of the clock from before it was set back (`EarlierClock`): not the source's last one now (#355). */
    private val earlier: (Reading) -> Boolean = { false },
) : HistoryImportStore {
    /** On one database for good. */
    constructor(readings: ReadingDao, treatments: TreatmentDao) : this(LiveDao.of(readings), LiveDao.of(treatments))

    private val readings get() = liveReadings.now
    private val treatments get() = liveTreatments.now

    override suspend fun importReadings(
        batch: List<Reading>,
        report: Boolean,
        ours: ThisImport?,
    ): ImportCount {
        if (batch.isEmpty()) return ImportCount(0)
        val reach = ReadingRank.REACH.toMillis()
        val from = batch.minOf { it.t.toEpochMilli() } - reach
        val to = batch.maxOf { it.t.toEpochMilli() } + reach
        var plan = ReadingImport(emptyList())
        val count =
            readings.importAround(from, to) { stored ->
                plan = HistoryImport.readings(stored.map { it.toReading() }, batch, report, ours)
                plan.add.map { it.toEntity() } to plan.remove.map { it.toEntity() }
            }
        ours?.stored(plan.add)
        return count.copy(spare = plan.spare)
    }

    override suspend fun imported(source: ImportSource): StoredSpan = readings.span(listOf(source.readings.id)).toSpan()

    override suspend fun deleteImported(source: ImportSource): Int {
        val id = source.readings.id
        return if (damaged == null) deleteAll(id) else damaged.without(id) { deleteAll(id) }
    }

    private suspend fun deleteAll(source: String): Int {
        var deleted = 0
        while (true) {
            val n = readings.deleteSome(source, DELETE_AT_ONCE)
            if (n == 0) return deleted
            deleted += n
        }
    }

    override suspend fun importTreatments(
        batch: List<ImportEntry>,
        report: PumpReport?,
    ): ImportCount {
        if (batch.isEmpty()) return ImportCount(0)
        val reach = HistoryImport.reach(batch) * 1000
        val from = batch.minOf { it.treatment.at.toEpochMilli() } - reach
        val to = batch.maxOf { (it.until ?: it.treatment.at).toEpochMilli() } + reach
        return treatments.importAround(from, to, batch.map { it.treatment.id }) { stored ->
            val plan = HistoryImport.treatments(stored.mapNotNull { it.toRecord() }, batch, report, now())
            plan.add.map { it.toEntity() } to plan.change.map { it.toEntity() }
        }
    }

    override suspend fun storedReadings(
        from: Instant,
        to: Instant,
    ): List<Reading> = readings.range(from.toEpochMilli(), to.toEpochMilli()).map { it.toReading() }

    override suspend fun newestLive(): Instant? {
        val imported = SourceId.Imported.map { it.id }
        var until = (now() + EarlierClock.AHEAD).toEpochMilli()
        // one of the clock from before says nothing about now: the one before it
        while (true) {
            val r = readings.newestExcept(imported, until)?.toReading() ?: break
            if (!earlier(r)) return r.t
            until = r.t.toEpochMilli() - 1
        }
        return if (readings.newestExcept(imported, Long.MAX_VALUE) == null) null else HistoryImportStore.LONG_AGO
    }

    override suspend fun slotsPerHour(
        from: Instant,
        to: Instant,
    ): Map<Long, Int> = readings.slotsPerHour(from.toEpochMilli(), to.toEpochMilli()).associate { it.hour to it.slots }

    private companion object {
        /** Readings deleted in one transaction. */
        const val DELETE_AT_ONCE = 5_000
    }
}

internal fun SpanRow.toSpan() = StoredSpan(count, oldest?.let(Instant::ofEpochMilli), newest?.let(Instant::ofEpochMilli))

/** The pen ledger and the pen's view of the log ([PenLedgerDao]): one transaction per pen change. */
class RoomPenLedgerRepository(private val live: LiveDao<PenLedgerDao>) : PenLedgerRepository {
    /** On one database for good. */
    constructor(dao: PenLedgerDao) : this(LiveDao.of(dao))

    private val dao get() = live.now

    override suspend fun ledger(): String? = dao.ledger()

    override suspend fun insulin(): List<TreatmentRecord> = dao.insulin().mapNotNull { it.toRecord() }

    override suspend fun commit(
        ledger: String,
        records: List<TreatmentRecord>,
    ): List<TreatmentRecord> {
        val stored = dao.commit(PenLedgerEntity(json = ledger), records.map { it.toEntity() }).toSet()
        return records.filter { it.treatment.id in stored }
    }
}

internal fun ReadingEntity.toReading() = Reading(Instant.ofEpochMilli(t), mgdl, rate, SourceId(source))

internal fun Reading.toEntity() = ReadingEntity(t.toEpochMilli(), source.id, mgdl, sensorRate)

internal fun TreatmentRecord.toEntity() =
    TreatmentEntity(
        id = treatment.id,
        kind = treatment.kind.name,
        amount = treatment.amount,
        at = treatment.at.toEpochMilli(),
        note = treatment.note,
        modifiedAt = treatment.modifiedAt.toEpochMilli(),
        deleted = treatment.deleted,
        origin = treatment.origin.name,
        creator = creator,
        author = author,
        via = via,
        receivedAt = receivedAt?.toEpochMilli(),
        delivery = delivery.name,
        // a Set changed entry's type and length ride the extras column the pen keys use (no schema change: docs/54 A3)
        penJson = treatment.site?.let(::siteJson) ?: penJson,
        importedFrom = importedFrom?.id,
    )

/** null = an entry of a kind this version doesn't know: left out, one row never keeps every start from reading the log (#315). */
internal fun TreatmentEntity.toRecord(): TreatmentRecord? {
    val known = TreatmentKind.entries.firstOrNull { it.name == kind } ?: return null
    return TreatmentRecord(
        treatment =
            Treatment(
                id = id,
                kind = known,
                amount = amount,
                at = Instant.ofEpochMilli(at),
                note = note,
                modifiedAt = Instant.ofEpochMilli(modifiedAt),
                deleted = deleted,
                origin = TreatmentOrigin.entries.firstOrNull { it.name == origin } ?: TreatmentOrigin.Phone,
                site = if (kind == TreatmentKind.SiteChange.name) site(penJson) else null,
            ),
        creator = creator,
        author = author,
        via = via,
        receivedAt = receivedAt?.let(Instant::ofEpochMilli),
        delivery = TreatmentDelivery.entries.firstOrNull { it.name == delivery } ?: TreatmentDelivery.Local,
        penJson = penJson.takeIf { kind != TreatmentKind.SiteChange.name },
        importedFrom = ImportSource.of(importedFrom),
    )
}

/** A *Set changed* entry's `st` / `sd` as the `pen_json` column keeps them. */
private fun siteJson(s: SiteSet): String =
    buildJsonObject {
        s.type?.let { put("st", it) }
        s.days?.let { put("sd", it) }
    }.toString()

private fun site(json: String?): SiteSet {
    val o = json?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() } ?: return SiteSet()
    return SiteSet(o["st"]?.jsonPrimitive?.contentOrNull, o["sd"]?.jsonPrimitive?.intOrNull)
}

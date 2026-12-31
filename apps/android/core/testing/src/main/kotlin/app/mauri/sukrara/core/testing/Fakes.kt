// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.testing

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.DispatcherProvider
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingRank
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.storage.GLUCOSE_SLOT_S
import app.mauri.sukrara.core.model.storage.HistoryImport
import app.mauri.sukrara.core.model.storage.HistoryImportStore
import app.mauri.sukrara.core.model.storage.ImportCount
import app.mauri.sukrara.core.model.storage.ImportEntry
import app.mauri.sukrara.core.model.storage.PumpReport
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.core.model.storage.SettingSpec
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.StoredSpan
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.core.model.supersedes
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap

/** A clock tests move by hand; the zone is settable to test travel and DST. */
class FakeClock(
    var instant: Instant = Instant.parse("2026-01-15T12:00:00Z"),
    override var zone: ZoneId = ZoneOffset.UTC,
) : Clock {
    override fun now(): Instant = instant

    fun advance(by: Duration) {
        instant += by
    }
}

/** Every dispatcher is the same test dispatcher, so `runTest` controls all of them. */
class TestDispatchers(val dispatcher: TestDispatcher = StandardTestDispatcher()) : DispatcherProvider {
    override val main: CoroutineDispatcher get() = dispatcher
    override val default: CoroutineDispatcher get() = dispatcher
    override val io: CoroutineDispatcher get() = dispatcher
}

class InMemorySettingsRepository : SettingsRepository {
    private val values = MutableStateFlow<Map<String, Any?>>(emptyMap())

    @Suppress("UNCHECKED_CAST")
    override fun <T> flow(spec: SettingSpec<T>): Flow<T> =
        values.map { if (spec.key in it) it[spec.key] as T else spec.default }

    override suspend fun <T> set(
        spec: SettingSpec<T>,
        value: T,
    ) {
        values.update { it + (spec.key to value) }
    }

    @Suppress("UNCHECKED_CAST")
    override suspend fun <T> update(
        spec: SettingSpec<T>,
        transform: (T) -> T,
    ) {
        values.update { it + (spec.key to transform(if (spec.key in it) it[spec.key] as T else spec.default)) }
    }
}

class InMemoryStateStore<T>(initial: T) : StateStore<T> {
    private val state = MutableStateFlow(initial)
    override val data: Flow<T> = state

    override suspend fun update(transform: (T) -> T) {
        state.update(transform)
    }
}

class InMemorySecureStore : SecureStore {
    private val entries = ConcurrentHashMap<String, ByteArray>()

    override suspend fun read(name: String): ByteArray? = entries[name]?.copyOf()

    override suspend fun write(
        name: String,
        bytes: ByteArray,
    ) {
        entries[name] = bytes.copyOf()
    }

    override suspend fun delete(name: String) {
        entries.remove(name)
    }
}

class InMemoryReadingsRepository : ReadingsRepository {
    private val readings = MutableStateFlow<List<Reading>>(emptyList())

    /** The kept history's fence, as Room's ([ReadingRank.plan]); null = none. */
    var fence: Instant? = null

    /** The readings of the clock from before it was set back, as Room's; none by default. */
    var earlier: (Reading) -> Boolean = { false }

    override fun window(from: Instant): Flow<List<Reading>> = readings.map { all -> all.filter { it.t >= from } }

    override fun latest(): Flow<Reading?> = readings.map { it.lastOrNull() }

    override suspend fun range(
        from: Instant,
        to: Instant,
    ): List<Reading> = readings.value.filter { it.t >= from && it.t < to }

    override suspend fun upsert(readings: List<Reading>) {
        // as in Room: THE rank rule, one reading per measurement
        this.readings.update { current ->
            val plan = ReadingRank.plan(current.filterNot(earlier), readings, fence)
            val gone = plan.remove.map { it.t to it.source }.toSet()
            (current.filterNot { (it.t to it.source) in gone } + plan.upsert).associateBy { it.t to it.source }.values.sortedBy { it.t }
        }
    }

    /** Everything stored, any source (the import fake reads it). */
    val all: List<Reading> get() = readings.value

    /** Adds [new] as they are (the import fake, after [HistoryImport.readings] chose them). */
    fun addImported(new: List<Reading>) = readings.update { current -> (current + new).sortedBy { it.t } }

    /** Removes [old] (the import fake: a pump's report corrected them). */
    fun removeImported(old: List<Reading>) = readings.update { current -> current - old.toSet() }

    override suspend fun spanOf(sources: Set<SourceId>): StoredSpan =
        readings.value
            .filter { it.source in sources }
            .map { it.t }
            .let { StoredSpan(it.size, it.minOrNull(), it.maxOrNull()) }

    override suspend fun span(
        from: Instant?,
        to: Instant?,
    ): StoredSpan =
        readings.value.map { it.t }.filter { (from == null || it >= from) && (to == null || it < to) }.let { t ->
            StoredSpan(t.size, t.minOrNull(), t.maxOrNull(), t.map { Math.floorDiv(it.epochSecond, GLUCOSE_SLOT_S) }.distinct().size)
        }

    override suspend fun deleteAll(before: Instant?): Int {
        val had = readings.value.size
        readings.update { all -> if (before == null) emptyList() else all.filter { it.t >= before } }
        return had - readings.value.size
    }
}

class InMemoryTreatmentsRepository : TreatmentsRepository {
    private val records = MutableStateFlow<Map<String, TreatmentRecord>>(emptyMap())

    override fun between(
        from: Instant,
        to: Instant,
    ): Flow<List<Treatment>> =
        records.map { all ->
            all.values
                .map { it.treatment }
                .filter { !it.deleted && it.at >= from && it.at < to }
                .sortedBy { it.at }
        }

    override fun since(from: Instant): Flow<List<Treatment>> =
        records.map { all ->
            all.values
                .map { it.treatment }
                .filter { !it.deleted && it.at >= from }
                .sortedBy { it.at }
        }

    override suspend fun get(id: String): TreatmentRecord? = records.value[id]

    override suspend fun insertDetectedSet(record: TreatmentRecord, from: Instant): Boolean {
        while (true) {
            val current = records.value
            if (record.treatment.id in current ||
                current.values.any { it.treatment.kind == record.treatment.kind && it.treatment.at >= from }
            ) {
                return false
            }
            if (records.compareAndSet(current, current + (record.treatment.id to record))) return true
        }
    }

    override suspend fun upsertIfNewer(record: TreatmentRecord): Boolean {
        val stored = records.value[record.treatment.id]
        if (stored != null && !record.treatment.supersedes(stored.treatment)) return false
        records.update { it + (record.treatment.id to record) }
        return true
    }

    override suspend fun changedSince(since: Instant): List<TreatmentRecord> =
        records.value.values
            .filter { it.treatment.modifiedAt > since }
            .sortedBy { it.treatment.modifiedAt }

    override suspend fun recent(
        since: Instant,
        newest: Int,
    ): List<TreatmentRecord> {
        val logged = records.value.values.filterNot { it.imported || it.fromLink }
        val changed = logged.sortedByDescending { it.treatment.modifiedAt }.take(newest)
        val dated = logged.sortedByDescending { it.treatment.at }.take(newest)
        return records.value.values
            .filter { it.treatment.modifiedAt > since || it.treatment.at > since || it in changed || it in dated }
            .sortedBy { it.treatment.modifiedAt }
    }

    override suspend fun replace(record: TreatmentRecord) = records.update { it + (record.treatment.id to record) }

    override suspend fun span(
        from: Instant?,
        to: Instant?,
    ): StoredSpan =
        records.value.values
            .map { it.treatment }
            .filter { !it.deleted && (from == null || it.at >= from) && (to == null || it.at < to) }
            .map { it.at }
            .let { StoredSpan(it.size, it.minOrNull(), it.maxOrNull()) }

    override suspend fun records(
        from: Instant,
        to: Instant,
    ): List<TreatmentRecord> =
        records.value.values
            .filter { !it.treatment.deleted && it.treatment.at >= from && it.treatment.at < to }
            .sortedBy { it.treatment.at }

    /** As Room's: with [before], what was logged here since then stays. */
    override suspend fun deleteAll(before: Instant?) =
        records.update { all ->
            all.filterValues { r ->
                before != null && r.treatment.modifiedAt >= before && r.creator == null && !r.imported && (r.via == null || r.fromWatch)
            }
        }

    /** Everything stored, tombstones included (the import fake reads it). */
    val all: List<TreatmentRecord> get() = records.value.values.toList()

    fun addImported(new: List<TreatmentRecord>) = records.update { it + new.associateBy { r -> r.treatment.id } }
}

/** [HistoryImportStore] over the in-memory stores, by the same [HistoryImport] rules as Room. */
class InMemoryHistoryImport(
    private val readings: InMemoryReadingsRepository,
    private val treatments: InMemoryTreatmentsRepository,
    private val now: () -> Instant = { Instant.EPOCH },
) : HistoryImportStore {
    override suspend fun importReadings(
        batch: List<Reading>,
        report: Boolean,
    ): ImportCount {
        val plan = HistoryImport.readings(readings.all, batch, report)
        readings.removeImported(plan.remove)
        readings.addImported(plan.add)
        return ImportCount(plan.add.size, plan.remove.size)
    }

    override suspend fun importTreatments(
        batch: List<ImportEntry>,
        report: PumpReport?,
    ): ImportCount {
        val plan = HistoryImport.treatments(treatments.all, batch, report, now())
        treatments.addImported(plan.add + plan.change)
        return ImportCount(plan.add.size, plan.change.size)
    }

    override suspend fun storedReadings(
        from: Instant,
        to: Instant,
    ): List<Reading> = readings.all.filter { it.t >= from && it.t < to }
}

/** Imports [batch] as one device's entries (tests that build records). */
suspend fun HistoryImportStore.importRecords(batch: List<TreatmentRecord>): Int = importTreatments(batch.map { ImportEntry(it) }).added

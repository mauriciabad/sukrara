// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingTrend
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TrendFrom
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.StoredSpan
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.suspendCancellableCoroutine
import java.time.Instant
import kotlin.coroutines.resume

/**
 * What the uploads read of the iPhone's own files, which Swift keeps. Every question names the history it is about: one that isn't
 * open any more has nothing, so nobody's glucose or doses ever go out as another person's (#402). Imported ones aren't among them:
 * wherever they came from has them.
 */
interface Histories {
    /** Readings in [from, to), epoch ms, oldest first, each as the card shows it. */
    fun readings(history: String, from: Long, to: Long, answer: (List<KeptReading>) -> Unit)

    /** Entries changed since then (epoch ms), deleted ones too. */
    fun entries(history: String, since: Long, answer: (List<KeptEntry>) -> Unit)
}

/** [rate]: the sensor's own, mg/dL a minute. [trend] and [band]: THE trend at it (contracts/trend); null = none. */
class KeptReading(val at: Long, val mgdl: Int, val rate: Double?, val trend: Double?, val band: Int)

/** [via]: who else gave it, a site (`nightscout`) or a pump (`carelink`); null = it was logged in Sukrara. */
class KeptEntry(val entry: Entry, val via: String?)

/** Whose glucose is open on this iPhone, and from where; the uploads' `SourceSpec` and the only way to the files. */
internal class Whose(private val swift: Histories) {
    private class Open(val id: String, val spec: SourceSpec, val reader: SourceId)

    private val open = MutableStateFlow<Open?>(null)

    /** null = nobody's: nothing goes up. */
    val role: Flow<SourceSpec?> = open.map { it?.spec }.distinctUntilChanged()
    val now: SourceSpec? get() = open.value?.spec

    /** [kind]: its name in contracts/sources; [reader]: whose readings they are there (`libre3`, `librelinkup` …). A pair that can't be is nobody's. */
    fun opens(history: String?, isYours: Boolean, kind: String, reader: String) {
        val person = if (isYours) Person.Yours else Person.Theirs
        val of = SourceKind.entries.firstOrNull { it.id == kind && person in it.persons }
        open.value = if (history == null || of == null) null else Open(history, SourceSpec(person, of), SourceId(reader))
    }

    /** The answer, unless it came after the history had changed. */
    private suspend fun <T> asked(none: T, ask: (Open, (T) -> Unit) -> Unit): T {
        val of = open.value ?: return none
        val answer = suspendCancellableCoroutine { c -> ask(of) { if (c.isActive) c.resume(it) } }
        return if (open.value?.id == of.id) answer else none
    }

    val readings: ReadingsRepository =
        object : ReadingsRepository {
            override suspend fun range(from: Instant, to: Instant): List<Reading> {
                val reader = open.value?.reader ?: return emptyList()
                return asked(emptyList<KeptReading>()) { of, answer -> swift.readings(of.id, from.toEpochMilli(), to.toEpochMilli(), answer) }.map { r ->
                    Reading(Instant.ofEpochMilli(r.at), r.mgdl, r.rate, reader, r.trend?.let { ReadingTrend(it, r.band, TrendFrom.Readings, null) })
                }
            }

            // the uploads ask none of these: the files are Swift's
            override fun window(from: Instant): Flow<List<Reading>> = emptyFlow()

            override fun latest(): Flow<Reading?> = emptyFlow()

            override suspend fun upsert(readings: List<Reading>) = no()

            override suspend fun spanOf(sources: Set<SourceId>): StoredSpan = no()

            override suspend fun span(from: Instant?, to: Instant?): StoredSpan = no()

            override suspend fun deleteAll(before: Instant?): Int = no()
        }

    val treatments: TreatmentsRepository =
        object : TreatmentsRepository {
            override suspend fun changedSince(since: Instant): List<TreatmentRecord> =
                asked(emptyList<KeptEntry>()) { of, answer -> swift.entries(of.id, since.toEpochMilli(), answer) }
                    .mapNotNull { e -> SwiftLog.record(e.entry)?.copy(via = e.via) }

            override fun between(from: Instant, to: Instant): Flow<List<Treatment>> = emptyFlow()

            override fun since(from: Instant): Flow<List<Treatment>> = emptyFlow()

            override suspend fun get(id: String): TreatmentRecord? = no()

            override suspend fun upsertIfNewer(record: TreatmentRecord): Boolean = no()

            override suspend fun recent(since: Instant, newest: Int): List<TreatmentRecord> = no()

            override suspend fun replace(record: TreatmentRecord) = no()

            override suspend fun span(from: Instant?, to: Instant?): StoredSpan = no()

            override suspend fun records(from: Instant, to: Instant): List<TreatmentRecord> = no()

            override suspend fun deleteAll(before: Instant?) = no()
        }

    private fun no(): Nothing = error("Swift's")
}

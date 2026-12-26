// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingRank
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
import app.mauri.sukrara.core.model.storage.UploadHold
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

/**
 * [via]: who else gave it, a site (`nightscout`) or a pump (`carelink`); null = it was logged in Sukrara. [isHeld]: a pen's, whose read
 * isn't over: doses may join or leave it yet, so it waits, as Android's does.
 */
class KeptEntry(val entry: Entry, val via: String?, val isHeld: Boolean)

/**
 * What this iPhone read of the same person before the open history: with every other source a history of its own begins here, where
 * Android goes on with the one it has. What still waits in it goes up all the same. [kind], [reader]: as [Whose.opens]; [until]: when the
 * next one was opened (epoch s); [site]: the Nightscout site it came from, "" = from none.
 */
class Earlier(val history: String, val kind: String, val reader: String, val until: Long, val site: String)

/**
 * Whose glucose is open on this iPhone, and from where; the uploads' `SourceSpec` and the only way to the files. [cameFrom]: what is sent
 * now came from there ([Earlier]), and doesn't go back.
 */
internal class Whose(private val swift: Histories, private val cameFrom: suspend (Earlier) -> Boolean = { false }) {
    private class Open(val id: String, val spec: SourceSpec, val reader: SourceId, val before: List<Earlier>)

    private val open = MutableStateFlow<Open?>(null)

    /** null = nobody's: nothing goes up. */
    val role: Flow<SourceSpec?> = open.map { it?.spec }.distinctUntilChanged()
    val now: SourceSpec? get() = open.value?.spec

    /** Its id. */
    val history: Flow<String?> = open.map { it?.id }.distinctUntilChanged()

    /**
     * [kind]: its name in contracts/sources; [reader]: whose readings they are there (`libre3`, `librelinkup` …). A pair that can't be is
     * nobody's. [before]: one's own from before it, oldest first; a history that was gone back to stands there more than once.
     */
    fun opens(history: String?, isYours: Boolean, kind: String, reader: String, before: List<Earlier> = emptyList()) {
        val person = if (isYours) Person.Yours else Person.Theirs
        val of = SourceKind.entries.firstOrNull { it.id == kind && person in it.persons }
        val spec = of?.let { SourceSpec(person, it) }
        open.value =
            if (history == null || spec == null) null else Open(history, spec, SourceId(reader), if (spec.owner) before else emptyList())
    }

    /** The answer, unless it came after the history had changed. */
    private suspend fun <T> asked(of: Open, ask: ((List<T>) -> Unit) -> Unit): List<T> {
        val answer = suspendCancellableCoroutine { c -> ask { if (c.isActive) c.resume(it) } }
        return if (open.value === of) answer else emptyList()
    }

    private suspend fun Open.read(history: String, reader: SourceId, from: Instant, to: Instant): List<Reading> =
        if (from >= to) {
            emptyList()
        } else {
            asked<KeptReading>(this) { swift.readings(history, from.toEpochMilli(), to.toEpochMilli(), it) }.map { r ->
                Reading(Instant.ofEpochMilli(r.at), r.mgdl, r.rate, reader, r.trend?.let { ReadingTrend(it, r.band, TrendFrom.Readings, null) })
            }
        }

    /**
     * What was read first stays, and what the next source knows of that time only fills its gaps: as Android's one store would have it
     * ([ReadingRank]'s fence), so the same minutes never go up twice, once from each.
     */
    private fun List<Reading>.then(next: List<Reading>): List<Reading> {
        val fence = lastOrNull()?.t ?: return next
        val near = next.takeWhile { it.t <= fence + ReadingRank.REACH }
        if (near.isEmpty()) return this + next
        return (this + ReadingRank.plan(this, near, fence).upsert).sortedBy { it.t } + next.drop(near.size)
    }

    private val held = MutableStateFlow(emptySet<String>())

    /** Of the entries that were read last. */
    val hold = UploadHold { if (it.treatment.id in held.value) Long.MAX_VALUE else null }

    val readings: ReadingsRepository =
        object : ReadingsRepository {
            override suspend fun range(from: Instant, to: Instant): List<Reading> {
                val of = open.value ?: return emptyList()
                var all = emptyList<Reading>()
                // a history that comes again: from where it was left
                val left = mutableMapOf<String, Instant>()
                for (one in of.before) {
                    val until = Instant.ofEpochSecond(one.until)
                    if (until <= from || cameFrom(one)) continue
                    all = all.then(of.read(one.history, SourceId(one.reader), maxOf(from, left[one.history] ?: from), minOf(to, until)))
                    left[one.history] = until
                }
                return all.then(of.read(of.id, of.reader, maxOf(from, left[of.id] ?: from), to))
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
            override suspend fun changedSince(since: Instant): List<TreatmentRecord> {
                val of = open.value ?: return emptyList()
                val all = LinkedHashMap<String, TreatmentRecord>()
                val waits = mutableSetOf<String>()

                suspend fun add(history: String, isBack: Boolean) {
                    for (e in asked<KeptEntry>(of) { swift.entries(history, since.toEpochMilli(), it) }) {
                        val r = SwiftLog.record(e.entry)?.copy(via = e.via) ?: continue
                        if (isBack && r.fromSite) continue
                        // a site's entry may be in the logs of two histories: its newest version
                        if (all[r.treatment.id]?.let { it.treatment.modifiedAt > r.treatment.modifiedAt } == true) continue
                        all[r.treatment.id] = r
                        if (e.isHeld) waits += r.treatment.id else waits -= r.treatment.id
                    }
                }
                for ((history, last) in of.before.associateBy { it.history }) if (history != of.id) add(history, cameFrom(last))
                add(of.id, false)
                held.value = waits
                return all.values.toList()
            }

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

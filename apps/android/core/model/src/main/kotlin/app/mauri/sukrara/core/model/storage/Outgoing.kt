// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.storage

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.Treatment
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import java.time.Instant

/*
 * The stores as whoever sends them elsewhere reads them (uploads, the local servers, the watch, the export): empty while [open]
 * is false, that is while a change of whose glucose isn't finished and another person's history is still in them (#402). It is what
 * they are about to be, so nobody needs a rule of their own for it.
 *
 * A read asks after it read, never before: an upload that had begun gets nothing of what came in between. Writes pass through.
 */

/** The readings for whoever sends them elsewhere: none while [open] is false. */
fun ReadingsRepository.outgoing(open: Flow<Boolean>): ReadingsRepository = OutgoingReadings(this, open)

/** The treatments for whoever sends them elsewhere: none while [open] is false. */
fun TreatmentsRepository.outgoing(open: Flow<Boolean>): TreatmentsRepository = OutgoingTreatments(this, open)

/** [stored] while [this] is true, read anew each time it turns true; [none] while it isn't. */
@OptIn(ExperimentalCoroutinesApi::class)
private fun <T> Flow<Boolean>.whileOpen(
    none: T,
    stored: () -> Flow<T>,
): Flow<T> = distinctUntilChanged().flatMapLatest { if (it) stored() else flowOf(none) }

private suspend fun <T> Flow<Boolean>.after(
    none: T,
    read: suspend () -> T,
): T = read().let { if (first()) it else none }

private class OutgoingReadings(
    private val stored: ReadingsRepository,
    private val open: Flow<Boolean>,
) : ReadingsRepository by stored {
    override fun window(from: Instant): Flow<List<Reading>> = open.whileOpen(emptyList()) { stored.window(from) }

    override fun latest(): Flow<Reading?> = open.whileOpen(null) { stored.latest() }

    override suspend fun range(
        from: Instant,
        to: Instant,
    ): List<Reading> = open.after(emptyList()) { stored.range(from, to) }

    override suspend fun spanOf(sources: Set<SourceId>): StoredSpan = open.after(StoredSpan.EMPTY) { stored.spanOf(sources) }

    override suspend fun span(
        from: Instant?,
        to: Instant?,
    ): StoredSpan = open.after(StoredSpan.EMPTY) { stored.span(from, to) }
}

private class OutgoingTreatments(
    private val stored: TreatmentsRepository,
    private val open: Flow<Boolean>,
) : TreatmentsRepository by stored {
    override fun between(
        from: Instant,
        to: Instant,
    ): Flow<List<Treatment>> = open.whileOpen(emptyList()) { stored.between(from, to) }

    override fun since(from: Instant): Flow<List<Treatment>> = open.whileOpen(emptyList()) { stored.since(from) }

    override suspend fun get(id: String): TreatmentRecord? = open.after(null) { stored.get(id) }

    override suspend fun changedSince(since: Instant): List<TreatmentRecord> = open.after(emptyList()) { stored.changedSince(since) }

    override suspend fun recent(
        since: Instant,
        newest: Int,
    ): List<TreatmentRecord> = open.after(emptyList()) { stored.recent(since, newest) }

    override suspend fun span(
        from: Instant?,
        to: Instant?,
    ): StoredSpan = open.after(StoredSpan.EMPTY) { stored.span(from, to) }

    override suspend fun records(
        from: Instant,
        to: Instant,
    ): List<TreatmentRecord> = open.after(emptyList()) { stored.records(from, to) }
}

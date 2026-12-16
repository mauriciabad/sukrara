// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.hub

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingHistory
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.graph.stats.toPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import java.time.Duration
import java.time.Instant

/**
 * The stored history the person can browse and the multi-day slots count: the last [DAYS] of readings, oldest first,
 * and the [older] days before them up to [KEEP] (what a metric or the report over more than [DAYS] counts).
 *
 * The hub's live window stays small ([GlucoseHubImpl.WINDOW]); this adds the older part and keeps it: [stored] reads the
 * readings older than [SPLIT] from storage at most once per [RELOAD] of wall-clock time (one query of a few thousand
 * rows), [days] joins them with the hub's live [recent] readings, which every new reading updates. So a new reading never
 * re-reads the month.
 */
class GlucoseHistory(
    private val clock: Clock,
    private val readings: ReadingsRepository,
    private val recent: Flow<List<Reading>>,
    /** Stored history changed under it (Import history added readings): re-read at once. */
    private val changes: Flow<Unit> = emptyFlow(),
    /** The same readings without their trends (the [older] days: only counted, never drawn). */
    private val raw: ReadingsRepository = readings,
    /**
     * The stored history can be read: false from a start before the first unlock after a restart until the unlock (#160).
     * What was read before it opened is nothing, so it is read again the moment it opens.
     */
    private val open: StateFlow<Boolean> = MutableStateFlow(true),
) {
    /** One read of the stored days: the last [DAYS] before the live window, and the [older] days before them as points. */
    data class Stored(
        val readings: List<Reading>,
        val older: List<GlucosePoint>,
    )

    /**
     * The stored readings: [Stored.readings] of the last [DAYS] before the live window, [Stored.older] before them up to
     * [KEEP]. Checked on every live update and every [RELOAD] of uptime, re-read once [RELOAD] of wall-clock time has
     * passed (a sleeping phone's uptime runs slower than the clock: timing by `delay` alone would let the live window
     * move past the stored part's end).
     */
    val reads: Flow<Stored> =
        flow {
            var readAt: Instant? = null
            var readOpen = false
            var shown: Stored? = null
            merge(emptied(), ticks().map { false }, open.map { false }, changes.map { true }).collect { changed ->
                val now = clock.now()
                val last = readAt
                val opened = open.value
                val due = last == null || Duration.between(last, now) >= RELOAD || now.isBefore(last)
                if (changed || due || opened != readOpen) {
                    readOpen = opened
                    val month = range(readings, now - DAYS, now - SPLIT)
                    val older = range(raw, now - KEEP - Duration.ofHours(1), now - DAYS)?.map { it.toPoint() }
                    // a part that couldn't be read keeps what it showed, and the next live update tries again
                    readAt = if (month != null && older != null) now else null
                    val next = Stored(month ?: shown?.readings.orEmpty(), older ?: shown?.older.orEmpty())
                    shown = next
                    emit(next)
                }
            }
        }.distinctUntilChanged()

    /** [Stored.readings] of [reads]. */
    val stored: Flow<List<Reading>> = reads.map { it.readings }.distinctUntilChanged()

    /** [Stored.older] of [reads]: the stored days before [DAYS], as points. */
    val older: Flow<List<GlucosePoint>> = reads.map { it.older }.distinctUntilChanged()

    /** The last [DAYS] of readings, oldest first; a new list for every new reading. */
    val days: Flow<List<Reading>> = combine(stored, recent.distinctUntilChanged(), ReadingHistory::join)

    /**
     * Each live update: true when the live window had readings and has none now: they were deleted (a change of whose
     * glucose), so the stored days held here are the person's before and are read again at once.
     */
    private fun emptied(): Flow<Boolean> =
        flow {
            var had = false
            recent.collect { live ->
                emit(had && live.isEmpty())
                had = live.isNotEmpty()
            }
        }

    private fun ticks(): Flow<Unit> =
        flow {
            while (true) {
                emit(Unit)
                delay(RELOAD.toMillis())
            }
        }

    /** [from]..[to] of [repo]; null when it couldn't be read (a locked, busy or damaged database). */
    private suspend fun range(
        repo: ReadingsRepository,
        from: Instant,
        to: Instant,
    ): List<Reading>? =
        try {
            repo.range(from, to)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    companion object {
        /** How far back home scrolls (31 d: the longest zoom and the 30-day slot). */
        val DAYS: Duration = Duration.ofDays(31)

        /** The report's and a metric's longest period: read this far back (the history itself has no time limit, #302). */
        val KEEP: Duration = Duration.ofDays(90)

        /**
         * Where the stored part ends: inside the hub's live window by more than [RELOAD], so the two overlap until the
         * next reload (no reading falls between them).
         */
        val SPLIT: Duration = GlucoseHubImpl.WINDOW - Duration.ofHours(2)
        val RELOAD: Duration = Duration.ofHours(1)
    }
}

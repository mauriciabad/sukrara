// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.TrendUse
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.monitor.hub.GlucoseHistory
import app.mauri.sukrara.monitor.hub.GlucoseHubImpl
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import java.time.Duration
import java.time.Instant

/**
 * The readings for the window's graph and statistics: the last [FIRST] before `ready` ([first]), the older ones behind it, then each
 * new one ([follow]). What was sent no longer holds (another person's, a backfill, another way to work out the trend): a new history.
 */
class ReadingsOut(
    private val stored: ReadingsRepository,
    /** Without their trends: the days only counted, never drawn, as on Android. */
    private val raw: ReadingsRepository,
    private val clock: Clock,
    private val send: (ToWindow) -> Unit,
) {
    @Volatile private var history = 0

    /** The first number of whose history is going out: the same person's goes out anew too, with a number of its own. */
    @Volatile private var person = 1

    /** Whether [number] is one of whose history is going out; null = the window has taken none yet. */
    fun isTheirs(number: Int?): Boolean = if (number == null) history == 0 else number in person..history

    /** What was sent since [edge], by its time; of what is older only its [olderCount] is known. */
    private val sent = HashMap<Long, JsonArray>()
    private var from: Instant = Instant.EPOCH
    private var edge: Instant = Instant.EPOCH
    private var olderCount = 0
    private var use: TrendUse? = null

    /** [step] before each day read, so a slow disk is seen to go on. */
    suspend fun first(step: () -> Unit = {}) {
        val now = clock.now()
        history++
        sent.clear()
        from = now - GlucoseHistory.KEEP
        edge = now - GlucoseHubImpl.WINDOW
        olderCount = raw.span(from, edge).count
        send(Readings(history, emptyList()))
        days(now - FIRST, now + Duration.ofMinutes(10), stored, step)
    }

    private suspend fun older() {
        val now = clock.now()
        days(now - GlucoseHistory.DAYS, now - FIRST, stored) {}
        days(from, now - GlucoseHistory.DAYS, raw) {}
    }

    /** A day at a time, the oldest first. */
    private suspend fun days(
        from: Instant,
        to: Instant,
        of: ReadingsRepository,
        step: () -> Unit,
    ) {
        var at = from
        while (at < to) {
            step()
            val end = minOf(to, at + Duration.ofDays(1))
            val day = of.range(at, end)
            currentCoroutineContext().ensureActive()
            out(day)
            at = end
        }
    }

    private fun out(readings: List<Reading>) {
        val rows =
            readings.mapNotNull { r ->
                val t = r.t.epochSecond
                val row = JsonArray(listOf(JsonPrimitive(t), JsonPrimitive(r.mgdl), r.trend?.rate.json(), r.trend?.band.json()))
                row.takeIf { r.t < edge || sent.put(t, row) != row }
            }
        rows.chunked(LINE).forEach { send(Readings(history, it)) }
    }

    /**
     * [recent]: the hub's last day, with every reading that comes; [trends]: how their trend is worked out; [back]: rows of a damaged
     * database came back, which may all be older than a day. [histories]: whose readings these are, null while the person before's are
     * being deleted: what is on its way of theirs, the older days too, ends there, before a line of the new history.
     */
    suspend fun follow(
        recent: Flow<List<Reading>>,
        trends: Flow<TrendUse>,
        back: Flow<Unit>,
        histories: Flow<Int?>,
        sentOf: MutableStateFlow<Int?>,
    ) {
        histories.collectLatest { whose ->
            if (whose != null && whose != sentOf.value) {
                person = history + 1
                first()
            }
            sentOf.value = whose
            if (whose != null) goOn(recent, trends, back)
        }
    }

    private suspend fun goOn(
        recent: Flow<List<Reading>>,
        trends: Flow<TrendUse>,
        back: Flow<Unit>,
    ) {
        older()
        combine(recent, trends, back.onStart { emit(Unit) }) { live, how, _ -> live to how }.collect { (live, how) ->
            val here = live.mapTo(HashSet()) { it.t.epochSecond }
            val since = here.minOrNull() ?: Long.MIN_VALUE
            val gone = sent.keys.any { it > since && it !in here }
            val other = use != null && use != how
            use = how
            if (other || gone || raw.span(from, edge).count != olderCount) {
                first()
                older()
            }
            out(live)
            // what turned older than a few days is only counted from here on
            val now = clock.now()
            if (Duration.between(edge, now) > KEPT) {
                edge = now - GlucoseHubImpl.WINDOW
                sent.keys.removeAll { it < edge.epochSecond }
                olderCount = raw.span(from, edge).count
            }
        }
    }

    private fun Number?.json() = this?.let(::JsonPrimitive) ?: JsonNull

    private companion object {
        val FIRST: Duration = Duration.ofDays(14)
        val KEPT: Duration = Duration.ofDays(3)

        /** Rows in one message. */
        const val LINE = 2_000
    }
}

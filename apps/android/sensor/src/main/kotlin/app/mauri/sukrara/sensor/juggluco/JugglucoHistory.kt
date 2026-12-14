// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.juggluco

import app.mauri.sukrara.core.data.history.FillMemory
import app.mauri.sukrara.core.data.history.FillPlan
import app.mauri.sukrara.core.data.history.FillStatus
import app.mauri.sukrara.core.data.history.HistoryFill
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.storage.StateStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant

/** What Settings › Source shows of Juggluco's history: how far a read-back has got (null: none runs) and its state. */
data class JugglucoHistoryView(
    val pulling: Instant? = null,
    val fill: FillStatus = FillStatus.None,
)

/**
 * Everything Juggluco holds, brought back once by itself (#299, docs/52 "Everything by itself"): every sensor Juggluco
 * stored on this phone, from where the live day starts back to its first reading, through its web server's
 * Nightscout-shaped entries (no new setup: the address and API secret of the source). The rules are THE fill's
 * ([HistoryFill.plan], contracts/history/fill.json): once Juggluco answered, a read-back of everything starts, goes on
 * where it got to after the app ended (30 minutes after its start), a failure (1 h, 4 h, then daily) or a *Stop*
 * (sticks until the person continues it); once it reached Juggluco's first reading nothing more by itself (each
 * connection already reads the current sensor's life, and Juggluco keeps the rest). Juggluco's history is on this
 * phone: it reads whoever's glucose Juggluco has. A page of [JugglucoSource.HISTORY_PAGE] readings, [pagePause] between
 * pages; its place is kept a page behind what was handed on.
 */
class JugglucoHistory(
    private val store: StateStore<FillMemory>,
    private val clock: Clock,
    private val pagePause: Duration = PAGE_PAUSE,
    private val log: (String) -> Unit = {},
) {
    private val kicks = Channel<Unit>(Channel.CONFLATED)
    private val pulling = MutableStateFlow<Instant?>(null)
    private val connected = MutableStateFlow(false)

    @Volatile private var stopAsked = false

    /** The history row: the read-back's place while it runs, else the fill's state (none until Juggluco answered). */
    val view: Flow<JugglucoHistoryView> =
        combine(store.data, pulling, connected) { m, p, c ->
            JugglucoHistoryView(p, FillStatus.of(c, p != null, HistoryFill.memoryFor(m, ACCOUNT)))
        }.distinctUntilChanged()

    /** Juggluco answered ([on]) or stopped answering: a read-back may start after it answers. */
    internal fun connected(on: Boolean) {
        connected.value = on
        if (on) kicks.trySend(Unit)
    }

    /** *Bring back your history*: everything again, or on from where a stopped one got to ([HistoryFill.ask]). */
    suspend fun pull() {
        val now = clock.now()
        store.update { HistoryFill.ask(HistoryFill.memoryFor(it, ACCOUNT), now) }
        kicks.trySend(Unit)
    }

    /** *Stop* on a running read-back: it ends after its page and sticks. */
    fun stop() {
        stopAsked = true
    }

    /**
     * Runs while the Juggluco source runs: a read-back when [HistoryFill.plan] says so, after each connection, the
     * person's ask, and every [HistoryFill.MIN_GAP] (the back-off's end); readings go to [deliver].
     */
    internal suspend fun run(
        source: JugglucoSource,
        deliver: (List<Reading>) -> Unit,
    ) {
        try {
            while (true) {
                withTimeoutOrNull(HistoryFill.MIN_GAP.toMillis()) { kicks.receive() }
                if (!connected.value) continue
                // never the glucose's problem: the live reader runs beside it in the same scope
                try {
                    once(source, deliver)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("juggluco: history: ${e.javaClass.simpleName}")
                }
            }
        } finally {
            connected.value = false
            pulling.value = null
        }
    }

    private suspend fun once(
        source: JugglucoSource,
        deliver: (List<Reading>) -> Unit,
    ) {
        val now = clock.now()
        val stored = store.data.first()
        val memory = HistoryFill.memoryFor(stored, ACCOUNT)
        // the missing days of a source that keeps everything on the phone are its own connection's to read
        val plan = HistoryFill.plan(memory, own = true, now) as? FillPlan.Whole
        if (plan == null) {
            if (memory != stored) store.update { memory }
            return
        }
        val until = minOf(plan.until, now - HistoryFill.LIVE)
        store.update { HistoryFill.reached(HistoryFill.memoryFor(it, ACCOUNT), until).copy(triedAt = now.epochSecond) }
        log("juggluco: bringing back everything before ${until.atZone(clock.zone).toLocalDate()}")
        stopAsked = false
        pulling.value = until
        val outcome =
            try {
                readBack(source, until, deliver)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("juggluco: bringing back stopped: ${e.javaClass.simpleName}")
                Outcome.Failed
            } finally {
                pulling.value = null
            }
        store.update {
            val m = HistoryFill.memoryFor(it, ACCOUNT)
            when (outcome) {
                Outcome.Done -> HistoryFill.wholeDone(m)
                Outcome.Stopped -> m.copy(off = true)
                Outcome.Failed -> m.copy(failures = m.failures + 1, triedAt = now.epochSecond)
            }
        }
    }

    private enum class Outcome { Done, Stopped, Failed }

    /** Juggluco's pages before [until], newest first, to its first reading; its place kept a page behind. */
    private suspend fun readBack(
        source: JugglucoSource,
        until: Instant,
        deliver: (List<Reading>) -> Unit,
    ): Outcome {
        var upper = until
        var pages = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            if (stopAsked) return Outcome.Stopped
            if (pages++ > 0) {
                delay(pagePause.toMillis())
                if (stopAsked) return Outcome.Stopped
            }
            val (sent, readings) = source.historyPage(upper.toEpochMilli())
            if (readings.isNotEmpty()) deliver(readings)
            val oldest = readings.minOfOrNull { it.t }
            if (sent < JugglucoSource.HISTORY_PAGE || oldest == null || oldest >= upper) return Outcome.Done
            // the page read now may still be on its way to the store: the place kept is where it starts
            store.update { HistoryFill.reached(HistoryFill.memoryFor(it, ACCOUNT), upper) }
            upper = oldest
            pulling.value = oldest
        }
    }

    companion object {
        /** The account the memory is about: this phone's Juggluco (one per phone). */
        const val ACCOUNT = "juggluco"

        /** Between two pages (5,000 readings, about 17 days): Juggluco answers on this phone, the store takes its time. */
        val PAGE_PAUSE: Duration = Duration.ofSeconds(1)
    }
}

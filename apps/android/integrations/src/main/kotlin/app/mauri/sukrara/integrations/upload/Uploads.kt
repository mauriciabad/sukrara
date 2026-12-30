// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.upload

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.designsystem.errors.Trouble
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.time.Instant
import kotlin.random.Random

/*
 * The shape every "my data to a service I chose" upload shares:
 *
 * - No outbox. The phone's own stores (readings, the treatment log) are the queue. Each uploader keeps a small state of
 *   what the service already has (sent time ranges, the treatment versions it got) and every cycle plans
 *   `stores − state`. An outage, a reconnect backfill or late sensor history is simply "not sent yet".
 * - One loop per uploader ([UploadLoop]): a cycle every few minutes, or at once on a kick (a new reading, an edited
 *   entry, a changed setting).
 * - Backoff after a failed cycle ([UploadBackoff]); a refused credential stops until the person changes it.
 * - One status ([UploadStatus]) drawn the same way on every uploader's page.
 */

/** What an upload is doing, as its page and the Share with apps summary show it. */
sealed interface UploadStatus {
    /** Switched off (or this phone isn't the wearer). */
    data object Off : UploadStatus

    /** Switched on but not set up (no site / account yet). */
    data object Setup : UploadStatus

    /** The service refused the credential: nothing is sent until it's changed. */
    data object AuthFailed : UploadStatus

    /** The saved token can't be read on this phone any more (damaged): nothing is sent until it's entered again. */
    data object CredentialUnreadable : UploadStatus

    /** Waiting for the person's confirmation: [other] (another uploader) writes to the same place. */
    data class Paused(val other: String) : UploadStatus

    /** On and set up, nothing has gone up yet. */
    data object Waiting : UploadStatus

    data class Ok(val at: Instant, val count: Int) : UploadStatus

    /**
     * On, but what should have gone up since [since] hasn't, for longer than normal: [why] = the last reason, null =
     * none known (it is tried again by itself); [source] = the data comes from a source this upload can't send.
     */
    data class Behind(val since: Instant, val why: Trouble?, val source: SourceId? = null) : UploadStatus

    /**
     * The site is the Nightscout source: nothing of its glucose goes back to it (docs/44 "Data" rule 2), and treatments
     * already go both ways through Settings › Source.
     */
    data object SameAsSource : UploadStatus

    /**
     * LibreLinkUp is the source and doesn't say which Libre app uploads the glucose (or it is one Sukrara can't send
     * beside yet): a sign-in on that app's identity would stop its upload (docs/45), so this upload sends nothing at all
     * until LibreLinkUp says or Sukrara reads the sensor itself.
     */
    data object OfficialAppUploads : UploadStatus

    /**
     * LibreLinkUp stopped getting the official app's readings right after Sukrara signed in to LibreView at [since]
     * (docs/45): nothing goes up until the person signs that app out and in and taps *Send again*.
     */
    data class LibreAppStopped(val since: Instant) : UploadStatus

    /** The last cycle failed; it is tried again by itself ([why] in plain words; the detail is in the log). */
    data class Failing(val why: Trouble, val lastOk: Instant?) : UploadStatus
}

/** A cycle every [intervalMs] (read before each wait), or sooner on [kick]; a failing cycle is reported and the loop goes on. */
class UploadLoop(
    private val intervalMs: () -> Long,
    private val dispatcher: CoroutineDispatcher,
    private val onFailure: (Throwable) -> Unit,
    private val cycle: suspend () -> Unit,
) {
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var job: Job? = null

    fun kick() {
        wake.trySend(Unit)
    }

    /** Starts the loop once; later calls do nothing while it runs. */
    fun start(scope: CoroutineScope): Boolean =
        synchronized(wake) {
            if (job?.isActive == true) return@synchronized false
            job =
                scope.launch(dispatcher) {
                    while (true) {
                        once()
                        withTimeoutOrNull(intervalMs()) { wake.receive() }
                    }
                }
            true
        }

    /**
     * One cycle now, and another for as long as one asks for it by [kick] ([MOST_AT_ONCE] at most): for a phone that is awake
     * only for a moment at a time and has nobody to keep the loop (the iPhone), instead of [start].
     */
    suspend fun run() {
        var left = MOST_AT_ONCE
        do {
            wake.tryReceive()
            once()
        } while (--left > 0 && wake.tryReceive().isSuccess)
    }

    private suspend fun once() =
        try {
            cycle()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // out of memory too: the next round may fit
            onFailure(e)
        }

    fun stop() =
        synchronized(wake) {
            job?.cancel()
            job = null
        }

    private companion object {
        /** A sensor's whole life is 15 uploads. */
        const val MOST_AT_ONCE = 20
    }
}

object UploadBackoff {
    /** [baseMs] doubling per failure up to [capMs]; [jitter] spreads it by ±20 % (null: exact). */
    fun ms(
        failures: Int,
        baseMs: Long,
        capMs: Long,
        jitter: Random? = null,
    ): Long {
        if (failures <= 0) return 0
        val exact = minOf(capMs, baseMs shl minOf(failures - 1, 20))
        return jitter?.let { (exact * (0.8 + 0.4 * it.nextDouble())).toLong() } ?: exact
    }
}

/** A closed range of whole numbers (minutes), one item of [SentRanges]. */
@Serializable
data class Span(
    val first: Long,
    val last: Long,
)

/** A set of whole numbers (minutes) kept as sorted [Span]s: a day of minutes is one pair. */
object SentRanges {
    fun ranges(values: Collection<Long>): List<Span> {
        val out = ArrayList<Span>()
        for (s in values.sorted()) {
            val last = out.lastOrNull()
            if (last != null && s <= last.last + 1) out[out.size - 1] = last.copy(last = maxOf(last.last, s)) else out += Span(s, s)
        }
        return out
    }

    /** [ranges] without [values]: they go up again. */
    fun without(
        ranges: List<Span>,
        values: Collection<Long>,
    ): List<Span> = if (values.isEmpty()) ranges else ranges(expand(ranges).apply { removeAll(values.toSet()) })

    fun expand(ranges: List<Span>): java.util.TreeSet<Long> =
        java.util.TreeSet<Long>().also { s ->
            for (r in ranges) for (x in r.first..r.last) s += x
        }
}

/**
 * The newest readings as an uploader last looked at them, so one whose value is corrected under its time (MiniMed posts the
 * value from before a reconnect first, seconds before the new one) goes up again: what went up is remembered by its
 * minute alone. In memory: a correction comes within minutes.
 */
class CorrectedReadings {
    private var seen: Map<Long, Int> = emptyMap()

    /** Those of [now] that had another value the last time; then remembers [now]. */
    fun of(now: List<Reading>): List<Reading> {
        val before = seen
        val newest = now.sortedBy { it.t }.takeLast(KEPT)
        seen = newest.associate { it.t.epochSecond to it.mgdl }
        return newest.filter { r -> before[r.t.epochSecond].let { it != null && it != r.mgdl } }
    }

    private companion object {
        const val KEPT = 20
    }
}

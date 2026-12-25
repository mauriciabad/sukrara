// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import kotlin.concurrent.Volatile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/*
 * Background work that fails never takes the process down (#315). The alarms, the service, the widgets and every store's
 * reader live in one process: one unreadable store or one full disk used to end all of them, at every start again.
 * Work that must go on uses [keep], a reader of stored data [keptReading]; under everything else lies the net of the
 * process's uncaught handler (`:core:data` CrashRecord): a coroutine that fails ends alone.
 */

/** Where failures in the background are noted ([note]): the app's record keeps them (`:core:data` CrashRecord). */
object Survived {
    /** Set once at the process's start; until then (and in unit tests) failures are only survived. */
    @Volatile
    var note: (what: String, error: Throwable) -> Unit = { _, _ -> }

    /** Notes [error] in [what]; the noting itself never fails. */
    @Suppress("TooGenericExceptionCaught")
    fun report(
        what: String,
        error: Throwable,
    ) {
        try {
            note(what, error)
        } catch (_: Throwable) {
            // out of memory or disk while noting it: nothing more to do
        }
    }
}

/**
 * The kept work readings, alerts or followers depend on ([keep] with `vital`) that fails again and again: starting over
 * doesn't mend it, so the person has to know (home's *Alerts may not ring*, through the alert checklist). Empty = none.
 */
object Struggling {
    private val failing = MutableStateFlow<Set<String>>(emptySet())

    val now: StateFlow<Set<String>> = failing.asStateFlow()

    internal fun add(what: String) = failing.update { it + what }

    internal fun done(what: String) = failing.update { it - what }
}

/** Failures in a row after which vital work counts as [Struggling]: about 15 s of trying. */
private const val STRUGGLES = 3

/** Nothing starts over sooner, whatever it was given: work that fails at once must never keep the phone busy. */
private val LEAST = 1.seconds

/** Kept work that ran this long after a failure works again. */
private val SETTLED = 1.minutes

/**
 * Runs [block] for the scope's life: what a plain `launch` does, and again after a failure (a store that can't be read
 * now, an answer nothing expected), first after [first], then slower up to [most], at once quick again after it ran a
 * while. Each failure is noted under [what]. It starts over as at a process start, so only for work that may.
 *
 * [vital]: readings, alerts or followers depend on it. It never waits longer than half a minute, and while it keeps
 * failing the person is told ([Struggling]).
 */
@Suppress("TooGenericExceptionCaught") // also an OutOfMemoryError: it ends this work for now, not the alarms beside it
fun CoroutineScope.keep(
    what: String,
    context: CoroutineContext = EmptyCoroutineContext,
    vital: Boolean = false,
    first: Duration = 2.seconds,
    most: Duration = if (vital) 30.seconds else 5.minutes,
    block: suspend CoroutineScope.() -> Unit,
): Job =
    launch(context) {
        var wait = first.coerceAtLeast(LEAST)
        var failures = 0
        try {
            while (true) {
                try {
                    coroutineScope {
                        val settled =
                            if (failures == 0) {
                                null
                            } else {
                                launch {
                                    delay(SETTLED)
                                    failures = 0
                                    wait = first.coerceAtLeast(LEAST)
                                    Struggling.done(what)
                                }
                            }
                        coroutineScope(block)
                        settled?.cancel()
                    }
                    return@launch
                } catch (e: Throwable) {
                    // ended from outside: over. A cancellation from inside alone (a timeout that escaped) is a failure
                    if (e is CancellationException && !currentCoroutineContext().isActive) throw e
                    Survived.report(what, e)
                }
                failures++
                if (vital && failures >= STRUGGLES) Struggling.add(what)
                delay(wait)
                wait = minOf(wait * 2, most)
            }
        } finally {
            // it works, or nobody needs it any more
            if (failures > 0) Struggling.done(what)
        }
    }

/**
 * Runs [load] now; if it fails, again in [scope] until it works ([keep]), then [late] (what had to wait for it). For the
 * parts of a start: the next part never waits for a failed one, and none is skipped until the next start (#315).
 */
@Suppress("TooGenericExceptionCaught")
suspend fun orAgain(
    scope: CoroutineScope,
    what: String,
    load: suspend () -> Unit,
    vital: Boolean = false,
    late: suspend () -> Unit = {},
) {
    try {
        return load()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Survived.report(what, e)
    }
    scope.keep(what, vital = vital) {
        delay(AGAIN)
        load()
        late()
    }
}

/** How long a failed part of the start waits for its second try. */
private val AGAIN = 2.seconds

/**
 * [this], collected again [every] after a failure (noted under [what]): a reader of stored data never fails its
 * collectors, they keep the last value they had. [fallback] is emitted while no value came yet (null = none).
 */
fun <T> Flow<T>.keptReading(
    what: String,
    every: Duration = 15.seconds,
    fallback: (() -> T)? = null,
): Flow<T> =
    flow {
        var got = false
        emitAll(
            onEach { got = true }.retryWhen { cause, _ ->
                if (cause is CancellationException) return@retryWhen false
                Survived.report(what, cause)
                if (!got && fallback != null) emit(fallback())
                delay(every.coerceAtLeast(LEAST))
                true
            },
        )
    }

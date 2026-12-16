// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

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
 * Runs [block] for the scope's life: what a plain `launch` does, and again after a failure (a store that can't be read
 * now, an answer nothing expected), first after [first], then slower up to [most], at once quick again after it ran a
 * while. Each failure is noted under [what]. It starts over as at a process start, so only for work that may.
 */
@Suppress("TooGenericExceptionCaught") // also an OutOfMemoryError: it ends this work for now, not the alarms beside it
fun CoroutineScope.keep(
    what: String,
    context: CoroutineContext = EmptyCoroutineContext,
    first: Duration = 2.seconds,
    most: Duration = 5.minutes,
    block: suspend CoroutineScope.() -> Unit,
): Job =
    launch(context) {
        var wait = first
        while (true) {
            val began = TimeSource.Monotonic.markNow()
            try {
                coroutineScope(block)
                return@launch
            } catch (e: Throwable) {
                // ended from outside: over. A cancellation from inside alone (a timeout that escaped) is a failure
                if (e is CancellationException && !currentCoroutineContext().isActive) throw e
                Survived.report(what, e)
            }
            if (began.elapsedNow() > most) wait = first
            delay(wait)
            wait = minOf(wait * 2, most)
        }
    }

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
                delay(every)
                true
            },
        )
    }

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** A call into Android didn't return in time, or an earlier one still hasn't (#367). */
class AndroidHangs : Exception("Android doesn't answer")

/** Runs calls into Android's services, which never return while Android itself hangs. */
interface AndroidCalls {
    /** A call was given up and hasn't returned yet: the next ones fail at once instead of waiting too. */
    val stuck: Boolean

    /** [block]'s result, or [AndroidHangs] when it takes too long. [late] runs when it returns after all, before any other call. */
    suspend fun <T> run(
        late: () -> Unit = {},
        block: () -> T,
    ): T

    /** Right here, with no limit: tests, whose presenters are lists in memory. */
    object Direct : AndroidCalls {
        override val stuck = false

        override suspend fun <T> run(
            late: () -> Unit,
            block: () -> T,
        ): T = block()
    }
}

/**
 * [AndroidCalls] that waits [limitMs] at most. A thread that is inside a call can't be stopped, so each call has one of its own
 * and is left there when its time is over. The callers wait for each other (the alert runtime does one thing at a time), so
 * what [block] touches is never touched twice at once; after its time only [late] still runs.
 */
class TimedCalls(
    private val limitMs: Long,
    private val threads: Executor = shared,
) : AndroidCalls {
    @Volatile
    override var stuck = false
        private set

    override suspend fun <T> run(
        late: () -> Unit,
        block: () -> T,
    ): T {
        if (stuck) throw AndroidHangs()
        val lock = Any()
        val done = CompletableDeferred<Unit>()
        var result: Result<T>? = null
        var over = false
        threads.execute {
            val got = runCatching(block)
            val tooLate =
                synchronized(lock) {
                    result = got
                    over
                }
            done.complete(Unit)
            if (!tooLate) return@execute
            // put right first; until then no other call starts
            runCatching(late)
            stuck = false
        }
        withContext(NonCancellable + Dispatchers.Default) { withTimeoutOrNull(limitMs) { done.await() } }
        val got =
            synchronized(lock) {
                if (result == null) {
                    stuck = true
                    over = true
                }
                result
            }
        return (got ?: throw AndroidHangs()).getOrThrow()
    }

    internal companion object {
        /** Threads that end with the process and are used again: one more only while another is stuck. */
        val shared: Executor = Executors.newCachedThreadPool { Thread(it, "android call").apply { isDaemon = true } }
    }
}

/** [AndroidCalls.run], or [other] when Android doesn't answer or refuses. */
@Suppress("TooGenericExceptionCaught", "SwallowedException")
suspend fun <T> AndroidCalls.runOr(
    other: T,
    block: () -> T,
): T =
    try {
        run(block = block)
    } catch (e: Exception) {
        other
    }

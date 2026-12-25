// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.mapLatest
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * The calls of a source while it reads ([whileReading]). They end with it: another person's history never waits for a server that doesn't
 * answer. [gated]: **none goes out while it isn't the one chosen**.
 *
 * [answeredAt] keeps No data quiet past a sensor's known end, so only what whoever is read now answered counts: rows that nobody can read
 * are no answer, as they are none to the source itself, nor is what an account answered that isn't the one in use.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class Calls(
    from: OkHttpClient,
    private val now: () -> Long,
    private val gated: Boolean = true,
    /** Asks for the newest glucose there is. */
    private val newest: (Request) -> Boolean,
    /** The source itself can read that answer: readings, or that there are none. */
    private val readable: (String) -> Boolean,
) {
    /** [late]: told once what comes with it had its time, [LATE_MS]. */
    private class Answered(
        val at: Long?,
        val late: Boolean,
    )

    @Volatile private var open = !gated

    @Volatile private var reading = false

    /** How many calls of an account that isn't the one in use are under way ([ofAnother]). */
    private val others = AtomicInteger()
    private var whom: String? = null
    private val under = Dispatcher()
    private val answered = MutableStateFlow(Answered(null, late = false))

    /**
     * When whoever is read last answered (epoch s), with a reading or without; null = not yet. Told once its readings had the time to be
     * stored, or it would look like one that has none.
     */
    val answeredAt: Flow<Long?> =
        answered.mapLatest { a ->
            if (a.late) delay(LATE_MS)
            a.at
        }

    val http: OkHttpClient =
        from
            .newBuilder()
            .dispatcher(under)
            .addInterceptor { chain ->
                if (!open) throw IOException("it isn't read now")
                val r = chain.proceed(chain.request())
                val counts = reading && others.get() == 0 && r.isSuccessful && newest(chain.request())
                if (counts && readable(r.peekBody(Long.MAX_VALUE).string())) answered.value = Answered(now(), late = true)
                r
            }.build()

    suspend fun whileReading(): Nothing {
        open = true
        reading = true
        try {
            awaitCancellation()
        } finally {
            reading = false
            open = !gated
            stop()
        }
    }

    /** Runs [call], a try of an account that isn't read yet. */
    suspend fun <T> ofAnother(call: suspend () -> T): T {
        others.incrementAndGet()
        try {
            return call()
        } finally {
            others.decrementAndGet()
        }
    }

    /**
     * [next] is read from now on, null = nobody; nothing is under way. What another one answered says nothing of them. Told late too: by
     * then the source has started anew, and No data counts from there.
     */
    fun reads(next: String?) {
        if (next == whom) return
        whom = next
        if (answered.value.at != null) answered.value = Answered(null, late = true)
    }

    /** Another history is here: nothing was said of it yet, also when the same one is read on. */
    fun forget() {
        answered.value = Answered(null, late = false)
    }

    /** Ends those under way. */
    fun stop() = under.cancelAll()

    private companion object {
        const val LATE_MS = 1_000L
    }
}

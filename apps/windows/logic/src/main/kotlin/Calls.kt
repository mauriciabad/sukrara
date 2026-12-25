// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * The calls of a source while it reads ([whileReading]). They end with it: another person's history never waits for a server that doesn't
 * answer. [gated]: **none goes out while it isn't the one chosen**.
 */
class Calls(
    from: OkHttpClient,
    private val now: () -> Long,
    private val gated: Boolean = true,
    /** Asks for glucose: a list as its answer is the source's word, also an empty one ([answeredAt]). */
    private val glucose: (Request) -> Boolean,
) {
    @Volatile private var open = !gated
    private val under = Dispatcher()
    private val answered = MutableStateFlow<Long?>(null)

    /** When it last answered (epoch s), with a reading or without; null = not in this run. */
    val answeredAt: StateFlow<Long?> = answered

    val http: OkHttpClient =
        from
            .newBuilder()
            .dispatcher(under)
            .addInterceptor { chain ->
                if (!open) throw IOException("it isn't read now")
                val r = chain.proceed(chain.request())
                if (r.isSuccessful && glucose(chain.request()) && r.peekBody(LOOK).string().trimStart().startsWith("[")) answered.value = now()
                r
            }.build()

    suspend fun whileReading(): Nothing {
        open = true
        try {
            awaitCancellation()
        } finally {
            open = !gated
            stop()
        }
    }

    /** Ends those under way. */
    fun stop() = under.cancelAll()

    private companion object {
        const val LOOK = 64L
    }
}

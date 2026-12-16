// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import androidx.datastore.core.DataStore
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.keptReading
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * [disk] for readers and writers that must go on when the phone's storage doesn't (full, failing: #315): settings, the
 * alerts' state, when monitoring started. Without it one refused write ended the process the alarms run in.
 *
 * - A file that can't be read gives the last value read, else [fallback], and is read again every [retry].
 * - A change that can't be written applies in memory at once (every reader has it) and is written as soon as storage
 *   takes it. Changes made before the file could be read are applied to what it holds then, never written over it.
 * - Meanwhile [health] lists [name], so home says that nothing is being saved.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class KeptDataStore<T>(
    private val name: String,
    private val disk: DataStore<T>,
    private val fallback: T,
    private val health: StorageHealth,
    private val scope: CoroutineScope,
    private val retry: Duration = 15.seconds,
) : DataStore<T> {
    private class Value<T>(val value: T)

    /** What every reader has while the file lacks it; null = the file is the truth. */
    private val ahead = MutableStateFlow<Value<T>?>(null)

    /** The file's value as last read; null = never read. */
    @Volatile private var read: Value<T>? = null

    /** The changes the file lacks, in order. */
    private val waiting = ArrayDeque<suspend (T) -> T>()
    private val lock = Mutex()
    private var writer: Job? = null

    override val data: Flow<T> =
        ahead
            .flatMapLatest { a -> if (a != null) flowOf(a.value) else fromDisk }
            .distinctUntilChanged()

    private val fromDisk: Flow<T> get() =
        disk.data
            .onEach {
                read =
                    Value(
                        it,
                    )
            }.keptReading("store $name", retry) { read?.value ?: fallback }

    override suspend fun updateData(transform: suspend (t: T) -> T): T =
        lock.withLock {
            if (waiting.isEmpty()) {
                try {
                    return@withLock disk.updateData(transform).also { read = Value(it) }
                } catch (e: IOException) {
                    failed(e)
                }
            }
            val next = transform((ahead.value ?: read)?.value ?: fallback)
            if (read != null) {
                // the file's value is known and nobody else writes it: one value stands for every change since
                waiting.clear()
                waiting += { next }
            } else {
                if (waiting.size >= MOST) waiting.removeFirst()
                waiting += transform
            }
            ahead.value = Value(next)
            if (writer?.isActive != true) writer = scope.launch { write() }
            next
        }

    /** Writes what waits, until storage took it. */
    private suspend fun write() {
        while (true) {
            delay(retry)
            val done =
                lock.withLock {
                    try {
                        val all = waiting.toList()
                        val now = disk.updateData { all.fold(it) { v, change -> change(v) } }
                        read = Value(now)
                        waiting.clear()
                        ahead.value = null
                        writer = null
                        health.saved(name)
                        true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // whatever it is: what waits is in memory only, so it is tried again
                        failed(e)
                        false
                    }
                }
            if (done) return
        }
    }

    private fun failed(e: Exception) {
        health.failed(name, e)
        Survived.report("store $name", e)
    }

    private companion object {
        /** Changes kept while the file can't even be read. */
        const val MOST = 100
    }
}

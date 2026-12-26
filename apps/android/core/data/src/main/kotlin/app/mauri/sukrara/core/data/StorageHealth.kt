// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import androidx.sqlite.SQLiteException
import app.mauri.sukrara.core.model.StorageTrouble
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.IOException

/**
 * Whether what Sukrara saves reaches the phone's storage (#315). A store that can't write keeps its value in memory and
 * tries again ([KeptDataStore], `HubReadings`); until it can, it is listed here and home says so: what isn't saved is
 * lost at the next restart, and that is never silent.
 */
class StorageHealth(
    /** The space the app may still use on the storage it writes to. */
    private val free: () -> Long = { Long.MAX_VALUE },
) {
    private val failing = MutableStateFlow<Map<String, StorageTrouble>>(emptyMap())

    /** null = everything is saved. */
    val trouble: Flow<StorageTrouble?> = failing.map { it.values.minOrNull() }.distinctUntilChanged()

    fun failed(
        store: String,
        error: Throwable,
    ) {
        val full = isFull(error) || hasNoSpace(error) || runCatching { free() < LOW }.getOrDefault(false)
        failing.update { it + (store to if (full) StorageTrouble.Full else StorageTrouble.Failing) }
    }

    fun saved(store: String) = failing.update { it - store }

    companion object {
        /** Less than this and a failing write is a full phone's (a database needs some to write at all). */
        private const val LOW = 16L * 1024 * 1024

        /** The free space around [dir], which may not exist yet. */
        fun freeAt(dir: () -> File): () -> Long =
            { generateSequence(dir()) { it.parentFile }.firstOrNull { it.exists() }?.usableSpace ?: Long.MAX_VALUE }

        /** SQLITE_FULL (13): Android's own exception for it, or the bundled SQLite's code in the message (a desktop). */
        internal fun isFull(error: Throwable): Boolean =
            error is SQLiteException &&
                (error.javaClass.simpleName == "SQLiteFullException" || error.message?.startsWith("Error code: 13,") == true)

        private fun hasNoSpace(error: Throwable): Boolean =
            generateSequence(error) { it.cause?.takeIf { c -> c !== it } }
                .take(8)
                .any { it is IOException && it.message?.contains("ENOSPC") == true }
    }
}

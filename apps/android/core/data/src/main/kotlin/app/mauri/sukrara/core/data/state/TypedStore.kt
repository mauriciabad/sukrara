// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.state

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import app.mauri.sukrara.core.data.CorruptFile
import app.mauri.sukrara.core.data.CorruptionLog
import app.mauri.sukrara.core.data.KeptDataStore
import app.mauri.sukrara.core.data.StorageHealth
import app.mauri.sukrara.core.data.StoreKind
import app.mauri.sukrara.core.data.files.FileStore
import app.mauri.sukrara.core.data.reasonOf
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.storage.StateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * One typed state file (`files/state/<name>.json`): a DataStore with a kotlinx.serialization serializer.
 *
 * - Missing file: [data] starts at `initial`.
 * - Damaged file: it is copied to `<name>.json.corrupt-<epochMs>`, reported to the [CorruptionLog] and to this
 *   store's [corruption], and the store continues from `whenCorrupt` — a value the owning code chooses on purpose
 *   (there is no default), so it can tell "never set" from "lost" by watching [corruption].
 *
 * Built only through `DataModule.typedStore` (one instance per file, a DataStore rule). [open] is called before every
 * read and write: it throws while the file's storage is locked (credential-encrypted storage before the first unlock),
 * so a locked file is never read as missing; [fileOf] is only resolved then.
 */
class TypedStore<T> internal constructor(
    fileOf: () -> File,
    serializer: KSerializer<T>,
    initial: T,
    whenCorrupt: T,
    json: Json,
    private val log: CorruptionLog,
    private val clock: Clock,
    scope: CoroutineScope,
    private val open: () -> Unit = {},
    /** Told while this file can't be written; what it lacks is kept in memory meanwhile ([KeptDataStore]). */
    health: StorageHealth = StorageHealth(),
) : StateStore<T> {
    val file: File by lazy(fileOf)

    private val corrupted = MutableStateFlow<CorruptFile?>(null)

    /** Set when this store's file was found damaged in this process (the report the UI shows). */
    val corruption: StateFlow<CorruptFile?> = corrupted.asStateFlow()

    private val opened =
        lazy {
            KeptDataStore(
                name = file.name,
                disk =
                    DataStoreFactory.create(
                        serializer = JsonSerializer(serializer, initial, json),
                        corruptionHandler =
                            ReplaceFileCorruptionHandler { error ->
                                quarantine(error)
                                whenCorrupt
                            },
                        scope = scope,
                        produceFile = { file },
                    ),
                fallback = whenCorrupt,
                health = health,
                scope = scope,
            )
        }
    private val store: DataStore<T> get() = opened.value

    /** Whether every change is on the disk; what it refused so far is tried once more. */
    suspend fun saveNow(): Boolean = !opened.isInitialized() || opened.value.saveNow()

    override val data: Flow<T> =
        flow {
            open()
            emitAll(store.data)
        }

    override suspend fun update(transform: (T) -> T) {
        open()
        store.updateData { transform(it) }
    }

    private fun quarantine(error: CorruptionException) {
        val now = clock.now()
        // a full phone can't replace a damaged file either: it is read again and again, one copy and one report do
        if (corrupted.value != null) return
        // copy, not move: DataStore replaces the file itself right after this handler
        val kept = FileStore.setAside(file, now.toEpochMilli())
        val report = CorruptFile(StoreKind.File, store = file.name, quarantinedTo = kept, at = now, reason = reasonOf(error))
        corrupted.value = report
        log.report(report)
    }
}

/** kotlinx JSON <-> DataStore. Undecodable content is a [CorruptionException]; real I/O errors pass through. */
internal class JsonSerializer<T>(
    private val serializer: KSerializer<T>,
    override val defaultValue: T,
    private val json: Json,
) : Serializer<T> {
    override suspend fun readFrom(input: InputStream): T {
        val text = input.readBytes().decodeToString()
        return try {
            json.decodeFromString(serializer, text)
        } catch (e: SerializationException) {
            throw CorruptionException("undecodable ${serializer.descriptor.serialName}", e)
        } catch (e: IllegalArgumentException) {
            throw CorruptionException("invalid ${serializer.descriptor.serialName}", e)
        }
    }

    override suspend fun writeTo(
        t: T,
        output: OutputStream,
    ) {
        output.write(json.encodeToString(serializer, t).encodeToByteArray())
    }
}

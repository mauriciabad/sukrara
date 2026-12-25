// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.files

import app.mauri.sukrara.core.data.CorruptFile
import app.mauri.sukrara.core.data.CorruptionLog
import app.mauri.sukrara.core.data.StoreKind
import app.mauri.sukrara.core.data.reasonOf
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Survived
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** The result of reading a stored file. */
sealed interface FileLoad<out T> {
    data class Loaded<T>(val value: T) : FileLoad<T>

    data object Missing : FileLoad<Nothing>

    /**
     * The file couldn't be decoded. It stays in place (every later load says Corrupt again, never Missing) and a copy
     * was kept at [quarantinedTo] (null: the phone's storage had no room for it) and reported. Only a deliberate [FileStore.save] or [FileStore.delete] replaces it.
     */
    data class Corrupt(val quarantinedTo: File?, val reason: String) : FileLoad<Nothing>
}

/** Encodes and decodes one file's content. [decode] throws (anything but [IOException]) on damaged content. */
interface FileCodec<T> {
    fun encode(value: T): ByteArray

    fun decode(bytes: ByteArray): T
}

/**
 * One file written atomically (temp file, fsync, rename): a crash mid-write leaves the old file. A file that can't be
 * decoded is copied to `<name>.corrupt-<epochMs>` (once per process) and reported to [corruption]; it stays in place,
 * so it never reads as Missing and is never overwritten with empty data by accident.
 * Real I/O errors (disk full, permissions) are thrown as [IOException] and change nothing.
 */
class FileStore<T>(
    val file: File,
    private val codec: FileCodec<T>,
    private val corruption: CorruptionLog,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
) {
    private val lock = Mutex()
    private var quarantined: FileLoad.Corrupt? = null

    suspend fun load(): FileLoad<T> =
        withContext(io) {
            lock.withLock {
                if (!file.exists()) return@withLock FileLoad.Missing
                when (val decoded = decode(file.readBytes())) {
                    is Decoded.Ok -> FileLoad.Loaded(decoded.value)
                    is Decoded.Damaged -> quarantine(decoded.reason)
                }
            }
        }

    suspend fun save(value: T) =
        withContext(io) {
            lock.withLock {
                writeAtomically(file, codec.encode(value))
                quarantined = null
            }
        }

    suspend fun delete() =
        withContext(io) {
            lock.withLock {
                if (file.exists() && !file.delete()) throw IOException("can't delete ${file.name}")
                quarantined = null
            }
        }

    private sealed interface Decoded<out T> {
        data class Ok<T>(val value: T) : Decoded<T>

        data class Damaged(val reason: String) : Decoded<Nothing>
    }

    @Suppress("TooGenericExceptionCaught") // a decoder may throw any parse error; IOException is rethrown
    private fun decode(bytes: ByteArray): Decoded<T> =
        try {
            Decoded.Ok(codec.decode(bytes))
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            Decoded.Damaged(reasonOf(e))
        }

    private fun quarantine(reason: String): FileLoad.Corrupt {
        quarantined?.let { return it }
        val now = clock.now()
        val copy = setAside(file, now.toEpochMilli())
        corruption.report(CorruptFile(StoreKind.File, store = file.name, quarantinedTo = copy, at = now, reason = reason))
        return FileLoad.Corrupt(copy, reason).also { quarantined = it }
    }

    companion object {
        /** Marks a kept copy of a damaged file; `DataModule.ready` re-reports copies the person hasn't acknowledged. */
        const val QUARANTINE_MARK = ".corrupt-"

        /** Where a damaged [file]'s copy is kept: `<name>.corrupt-<epochMs>`. */
        fun quarantineTarget(
            file: File,
            epochMs: Long,
        ): File = File(file.parentFile, "${file.name}$QUARANTINE_MARK$epochMs")

        /**
         * Copies a damaged [file] aside; null when it is gone or there is no room for a copy (a full phone): what reads it
         * goes on either way, a copy that can't be made never keeps the app from starting (#315).
         */
        fun setAside(
            file: File,
            epochMs: Long,
        ): File? {
            if (!file.exists()) return null
            val target = quarantineTarget(file, epochMs)
            return try {
                file.copyTo(target, overwrite = true)
            } catch (e: IOException) {
                Survived.report("copy of a damaged ${file.name}", e)
                target.delete()
                null
            }
        }

        /** Writes [bytes] to a temp file next to [target], syncs it to disk and renames it over [target]. */
        fun writeAtomically(
            target: File,
            bytes: ByteArray,
        ) {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.tmp")
            FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            repeat(TRIES) { n ->
                if (n > 0) Thread.sleep(AGAIN_MS)
                try {
                    // File.renameTo doesn't replace a file on Windows
                    Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                    return
                } catch (_: IOException) {
                    // the next try
                }
            }
            tmp.delete()
            throw IOException("can't rename ${tmp.name} to ${target.name}")
        }

        /** Windows refuses while another program (a virus scanner) has the file open, for a moment; a phone never does. */
        private val TRIES = if (File.separatorChar == '\\') 20 else 1
        private const val AGAIN_MS = 50L
    }
}

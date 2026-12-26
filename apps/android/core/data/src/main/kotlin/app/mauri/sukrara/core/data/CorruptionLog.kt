// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import app.mauri.sukrara.core.data.db.DamagedDatabase
import app.mauri.sukrara.core.data.files.FileStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.time.Instant

/** What kind of store a damaged file belongs to: decides what the damage means for the person. */
enum class StoreKind {
    /** A settings store (DataStore preferences). */
    Settings,

    /** The readings / treatments database. */
    Database,

    /** A Keystore-encrypted secret. */
    Secret,

    /** A state or data file (`TypedStore`, [FileStore]). */
    File,
}

/** A stored file that couldn't be read. The damaged bytes are kept at [quarantinedTo] for the report. */
data class CorruptFile(
    val kind: StoreKind,
    /** Which store of [kind]: a file name, a settings store, a secret name. */
    val store: String,
    /** The kept copy of the damaged bytes; null when the damaged file was already gone. */
    val quarantinedTo: File?,
    val at: Instant,
    /** The decoder's error type ([reasonOf]), never its message: messages can quote the stored content. */
    val reason: String,
    /** The history only: how many of its rows were brought back from the damaged file; null = not known (yet). */
    val broughtBack: Int? = null,
)

/**
 * The report-safe reason for [error]: the class name of its root cause, never a message (kotlinx serialization and
 * DataStore messages can quote the damaged input, i.e. readings or keys).
 */
fun reasonOf(error: Throwable): String {
    var root = error
    while (true) root = root.cause?.takeIf { it !== root } ?: break
    return root.javaClass.name.substringAfterLast('.')
}

/** A directory [CorruptionLog.rescan] searches for kept copies, and the kind of store kept there. */
data class QuarantineRoot(
    val dir: File,
    val kind: StoreKind,
)

/**
 * Every corrupt file not yet acknowledged. `AppGraph.startupState` reads it and the home screen shows a visible
 * problem with "Copy report" while it is not empty: data loss is never silent. Reports survive the process: the kept
 * copies (`*.corrupt-<epochMs>`) are found again by [rescan] at every start until the person acknowledges them.
 */
class CorruptionLog {
    private val found = MutableStateFlow<List<CorruptFile>>(emptyList())
    val files: StateFlow<List<CorruptFile>> = found.asStateFlow()

    fun report(file: CorruptFile) {
        found.update { current ->
            if (file.quarantinedTo != null && current.any { it.quarantinedTo == file.quarantinedTo }) current else current + file
        }
    }

    /** [count] rows came back from the damaged file kept at [copy] ([CorruptFile.broughtBack]). */
    fun broughtBack(
        copy: File,
        count: Int,
    ) = found.update { all -> all.map { if (it.quarantinedTo == copy) it.copy(broughtBack = count) else it } }

    /**
     * Reports every kept copy under [roots] (a previous process found them; nobody acknowledged them yet). A copy under
     * several roots belongs to the deepest one (the secrets' dir sits inside the files dir).
     */
    fun rescan(roots: List<QuarantineRoot>) {
        roots
            .filter { it.dir.isDirectory }
            .flatMap { root -> root.dir.walkTopDown().filter { it.isFile && QUARANTINE_MARK in it.name && !isSide(it.name) } }
            .distinctBy { it.canonicalPath }
            .forEach { copy ->
                val kind =
                    roots
                        .filter { copy.canonicalPath.startsWith(it.dir.canonicalPath + File.separator) }
                        .maxBy { it.dir.canonicalPath.length }
                        .kind
                val name = copy.name.substringBefore(QUARANTINE_MARK)
                val store =
                    when (kind) {
                        StoreKind.Settings -> name.removeSuffix(".preferences_pb")
                        StoreKind.Secret -> name.removeSuffix(".bin")
                        else -> name
                    }
                val at = setAsideAt(copy)?.let(Instant::ofEpochMilli) ?: Instant.EPOCH
                report(CorruptFile(kind, store, copy, at, "found at start"))
            }
    }

    /** The person has seen and copied the report: the copy is renamed `*.seen-<epochMs>` (kept, not re-reported). */
    fun acknowledge(file: CorruptFile) {
        file.quarantinedTo?.let { copy ->
            for (f in listOf(copy) + SIDE.map { File(copy.path + it) }) {
                if (f.exists()) f.renameTo(File(f.parentFile, f.name.replace(QUARANTINE_MARK, SEEN_MARK)))
            }
        }
        found.update { it - file }
    }

    /** The kept [copy] is called [to] from here on. */
    fun renamed(
        copy: File,
        to: File,
    ) = found.update { all -> all.map { if (it.quarantinedTo == copy) it.copy(quarantinedTo = to) else it } }

    /** The kept [copy] was deleted with the person's data it held: there is nothing left to report. */
    fun gone(copy: File) = found.update { all -> all.filter { it.quarantinedTo != copy } }

    internal companion object {
        private const val QUARANTINE_MARK = FileStore.QUARANTINE_MARK
        const val SEEN_MARK = ".seen-"

        /** Ends the name of a damaged database's copy whose rows go back into the new one ([DamagedDatabase]). */
        const val OWED = "-owed"

        /** Before [OWED]: the link its rows came through was left ([DamagedDatabase.LINK_LEFT]), on a phone too full to note it in [WITHOUT]. */
        const val LEFT = "-left"

        /** Beside a damaged database's copy: its readable rows are back (its content: [WHOLE] and how many). */
        const val DONE = "-done"

        /**
         * Before the number in [DONE]: Sukrara really went through the whole copy. Without it the number is one of Android 0.25.0 to 0.28.4,
         * which took whatever failed for damage and passed it over: "0" when the copy only couldn't be opened, and often too few.
         */
        const val WHOLE = "+"

        /** Beside it, one a line: the pump sources whose rows must not come back, and [DamagedDatabase.LINK_LEFT]. */
        const val WITHOUT = "-without"

        /** What is kept beside a database's copy (SQLite's files, [DONE], [WITHOUT]): named with it, no problem of its own. */
        val SIDE = listOf("-wal", "-shm", "-journal", DONE, WITHOUT)

        fun isSide(name: String) = SIDE.any(name::endsWith)

        /** When [copy] was set aside (epoch ms), as its name says; null = it doesn't. */
        fun setAsideAt(copy: File): Long? =
            copy.name
                .substringAfter(QUARANTINE_MARK)
                .removeSuffix(OWED)
                .removeSuffix(LEFT)
                .toLongOrNull()
    }
}

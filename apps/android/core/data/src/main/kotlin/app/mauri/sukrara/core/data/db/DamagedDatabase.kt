// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.db

import androidx.room.RoomDatabase
import app.mauri.sukrara.core.data.CorruptFile
import app.mauri.sukrara.core.data.CorruptionLog
import app.mauri.sukrara.core.data.StoreKind
import app.mauri.sukrara.core.data.files.FileStore
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.keep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import java.io.File
import java.io.IOException

/**
 * What happens to one database's file when SQLite finds it damaged (#315): it is set aside, [live] opens a new one, and
 * every row that can still be read comes back into it ([DatabaseSalvage]), also after a restart in between.
 *
 * **Only the same person's rows come back.** A change of whose glucose empties the database, so everything set aside
 * before it goes with it: every delete runs through [emptied] (all of it: the copies are deleted) or [without] (one pump
 * source: the others' rows may still come back). A copy says by its name that its rows are owed ([CorruptionLog.OWED]).
 * One without it was left by 0.24.0 or earlier, which set files aside but never touched them at a change of person: nobody
 * knows whose it is, so it stays a file.
 */
class DamagedDatabase<T : RoomDatabase>(
    private val live: LiveDatabase<T>,
    /** The database's file (`databases/<name>.db`). */
    private val file: () -> File,
    private val tables: List<String>,
    private val corruption: CorruptionLog,
    private val clock: Clock,
    private val scope: CoroutineScope,
    /** Copies what a damaged file still holds ([app.mauri.sukrara.core.data.StoragePlace.salvage]). */
    private val salvage: suspend (File, RoomDatabase, List<String>, () -> Set<String>?) -> Int,
    /** Rows are back: how many (the log, who shows stored days). */
    private val broughtBack: (Int) -> Unit,
) {
    /** Guards everything below and the copies' files; never held while a database is used. */
    private val lock = Any()

    /** Copies being brought back now. */
    private val running = mutableSetOf<File>()

    /** Deletes under way: of everything, and of these sources. */
    private var emptying = 0
    private val leaving = mutableListOf<String>()

    /** Per copy whose rows are owed, the pump sources whose rows aren't; a copy that isn't here any more gets nothing back. */
    @Volatile
    private var owed = emptyMap<File, Set<String>>()

    /**
     * For one opened database ([LiveDatabase]'s build): its file is set aside once, however many of its readers run into
     * the same damage. By the second one a new database has the name already.
     */
    fun opener(): (File) -> Boolean {
        var done = false
        return { db ->
            synchronized(lock) {
                done || setAside(db).also { done = true }
            }
        }
    }

    /** Moves the damaged [db] aside (which needs no space); false when it can't be moved. */
    private fun setAside(db: File): Boolean {
        val now = clock.now()
        val kept =
            generateSequence(now.toEpochMilli()) { it + 1 }
                .map { File(FileStore.quarantineTarget(db, it).path + CorruptionLog.OWED) }
                .first { !it.exists() }
        val moved = db.renameTo(kept)
        // with the WAL, which holds the newest rows; the rest must not stay beside the new database either
        if (moved) for (side in SIDES) File(db.path + side).let { if (it.exists()) it.renameTo(File(kept.path + side)) }
        when {
            // damaged while it was being emptied: nothing in it is anybody's any more
            moved && emptying > 0 -> {
                delete(kept)
            }

            else -> {
                corruption.report(CorruptFile(StoreKind.Database, db.name, kept.takeIf { moved }, now, "sqlite corruption"))
                if (moved) {
                    for (source in leaving) leave(kept, source)
                    if (kept.exists()) bringBack(kept)
                }
            }
        }
        live.replaced()
        return moved
    }

    /** At start: goes on with the copies of earlier runs whose rows aren't all back. */
    fun goOn() =
        synchronized(lock) {
            for (kept in copies()) {
                val done = File(kept.path + CorruptionLog.DONE)
                if (done.exists()) {
                    done.readText().toIntOrNull()?.let { corruption.broughtBack(kept, it) }
                } else if (kept.name.endsWith(CorruptionLog.OWED)) {
                    bringBack(kept)
                }
            }
        }

    /** Another history has the database's name from here on: nothing more of this one's copies comes back until it is open again ([goOn]). */
    fun leave() = synchronized(lock) { owed = emptyMap() }

    /** With [lock]: brings back what [kept] still holds until it is done (a full phone can't take the rows now). */
    private fun bringBack(kept: File) {
        if (!running.add(kept)) return
        owed = owed + (kept to withoutOf(kept))
        scope.keep("salvage of ${file().name}") {
            // once the reader that found the damage let go of the old file
            delay(AFTER_MS)
            val rows = salvage(kept, live.now, tables) { owed[kept] }
            synchronized(lock) {
                running -= kept
                if (kept !in owed) return@keep
                owed = owed - kept
                corruption.broughtBack(kept, rows)
                runCatching { File(kept.path + CorruptionLog.DONE).writeText("$rows") }
            }
            broughtBack(rows)
        }
    }

    /**
     * Runs [delete], which empties the database for another person: nothing set aside before or while it runs comes back,
     * and the copies go too. What was brought back until then is deleted with the rest.
     */
    suspend fun <R> emptied(delete: suspend () -> R): R {
        synchronized(lock) {
            emptying++
            deleteCopies()
        }
        try {
            return whole(delete)
        } finally {
            synchronized(lock) { emptying-- }
        }
    }

    /** [emptied] for the rows of pump source [source] alone. */
    suspend fun <R> without(
        source: String,
        delete: suspend () -> R,
    ): R {
        synchronized(lock) {
            leaving += source
            for (kept in copies().filter { it.name.endsWith(CorruptionLog.OWED) }) leave(kept, source)
        }
        try {
            return whole(delete)
        } finally {
            synchronized(lock) { leaving -= source }
        }
    }

    /** [delete], once more if it is what found the damage: the database that took the place is new. */
    @Suppress("TooGenericExceptionCaught") // a database another reader just closed fails in many ways
    private suspend fun <R> whole(delete: suspend () -> R): R {
        val before = live.now
        return try {
            delete()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (live.now === before) throw e
            delete()
        }
    }

    /** With [lock]: [source]'s rows in [kept] aren't owed; when that can't be written down, none are. */
    private fun leave(
        kept: File,
        source: String,
    ) {
        try {
            File(kept.path + CorruptionLog.WITHOUT).appendText("$source\n")
            owed[kept]?.let { owed = owed + (kept to it + source) }
        } catch (e: IOException) {
            Survived.report("copy of a damaged ${file().name}", e)
            delete(kept)
        }
    }

    private fun withoutOf(kept: File): Set<String> =
        File(kept.path + CorruptionLog.WITHOUT).let { f ->
            if (f.exists()) f.readLines().filter { it.isNotEmpty() }.toSet() else emptySet()
        }

    /** Every file set aside from this database, of every version and also those the person has seen. */
    private fun copies(): List<File> {
        val db = file()
        val marks = listOf(FileStore.QUARANTINE_MARK, CorruptionLog.SEEN_MARK).map { db.name + it }
        return db.parentFile
            ?.listFiles { f -> marks.any(f.name::startsWith) && !CorruptionLog.isSide(f.name) }
            ?.toList()
            .orEmpty()
    }

    private fun deleteCopies() {
        owed = emptyMap()
        copies().forEach(::delete)
    }

    private fun delete(kept: File) {
        owed = owed - kept
        // first what says it is owed
        for (f in listOf(kept) + CorruptionLog.SIDE.map { File(kept.path + it) }) f.delete()
        corruption.gone(kept)
    }

    private companion object {
        const val AFTER_MS = 500L
        val SIDES = listOf("-wal", "-shm", "-journal")
    }
}

/** [DamagedDatabase.emptied] where there is one; a database given for good (tests) has no copies. */
internal suspend fun <R> DamagedDatabase<*>?.emptying(delete: suspend () -> R): R = if (this == null) delete() else emptied(delete)

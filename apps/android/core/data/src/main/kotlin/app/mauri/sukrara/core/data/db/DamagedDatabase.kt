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
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.pump.PumpPerson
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
 *
 * **Owed until Sukrara really went through the copy.** A salvage that fails is tried again after 2 s, then ever slower up to
 * every 5 minutes, and at each start ([keep]); only one that returns is *done* ([CorruptionLog.DONE]). It ends too when the
 * copy goes with the person's data.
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

    /** Copies being brought back now, by their first name ([named]). */
    private val running = mutableSetOf<File>()

    /** Deletes under way: of everything, and of these sources. */
    private var emptying = 0
    private val leaving = mutableListOf<String>()

    /** Per copy ([named]) whose rows are owed, the sources whose rows aren't; a copy that isn't here any more gets nothing back. */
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

    /**
     * A desktop's [db] is of another version of Sukrara's ([version], this one's is [own]): each version keeps its own file. The other's
     * is put aside under its version, and the one this version left comes back in its place, so an older Sukrara installed again finds the
     * history as it was before the update, and the newer one finds its own after that. Nothing is converted. It is named as a copy the
     * person has seen, so it goes when everything of theirs is deleted ([emptied]), and nothing reports it as damaged at each start.
     *
     * Before [db] is opened. False = the disk doesn't let it be put aside: opened now, it would be emptied.
     */
    fun exchange(
        db: File,
        version: Int,
        own: Int,
    ): Boolean {
        synchronized(lock) {
            fun of(v: Int) = File(db.path + CorruptionLog.SEEN_MARK + "v$v")
            val aside = of(version)
            // of an exchange that was cut: the file with the name is the newer one
            if (aside.exists()) delete(aside)
            if (!move(db, aside)) return false
            val back = of(own).exists() && move(of(own), db)
            corruption.report(CorruptFile(StoreKind.Database, db.name, aside, clock.now(), if (back) ITS_OWN_BACK else BEGINS_ANEW))
            return true
        }
    }

    /** The whole of a database that nobody has open: first what SQLite keeps beside it, which holds the newest rows. */
    private fun move(
        from: File,
        to: File,
    ): Boolean {
        val moved = mutableListOf<Pair<File, File>>()
        for (side in SIDES + "") {
            val (a, b) = File(from.path + side) to File(to.path + side)
            if (!a.exists()) continue
            if (!a.renameTo(b)) {
                for ((x, y) in moved) y.renameTo(x)
                return false
            }
            moved += a to b
        }
        return true
    }

    /** At start: goes on with the copies of earlier runs whose rows aren't all back. */
    fun goOn() =
        synchronized(lock) {
            for (kept in copies()) {
                try {
                    goOn(kept)
                } catch (e: IOException) {
                    // what is noted beside it can't be read now: at the next start, and the others go on
                    Survived.report("copy of a damaged ${file().name}", e)
                }
            }
        }

    private fun goOn(kept: File) {
        val done = File(kept.path + CorruptionLog.DONE)
        val said = if (done.exists()) done.readText() else null
        when {
            // blank: the disk was too full to note it
            !said.isNullOrBlank() && said != GAVE_UP -> {
                corruption.broughtBack(kept, said.toIntOrNull() ?: 0)
            }

            kept.name.endsWith(CorruptionLog.OWED) -> {
                // it may be months old: nothing says whether a link was left since, so what came through one stays in the file
                if (said != null) note(kept, THROUGH_A_LINK - withoutOf(kept))
                bringBack(kept)
            }
        }
    }

    /** Another history has the database's name from here on: nothing more of this one's copies comes back until it is open again ([goOn]). */
    fun leave() = synchronized(lock) { owed = emptyMap() }

    /** With [lock]: brings back what [kept] still holds until it is done (a full phone can't take the rows now). */
    private fun bringBack(kept: File) {
        val copy = named(kept)
        owed = owed + (copy to withoutOf(kept))
        if (!running.add(copy)) return
        scope.keep("salvage of ${file().name}") {
            // once the reader that found the damage let go of the old file
            delay(AFTER_MS)
            val now =
                synchronized(lock) {
                    val here = present(copy)
                    if (here == null) owed = owed - copy
                    if (copy !in owed) running -= copy
                    here?.takeIf { copy in owed }
                } ?: return@keep
            val rows = salvage(now, live.now, tables) { owed[copy] }
            synchronized(lock) {
                running -= copy
                if (copy !in owed) return@keep
                owed = owed - copy
                corruption.broughtBack(copy, rows)
                val done = File((present(copy) ?: copy).path + CorruptionLog.DONE)
                runCatching { done.writeText(if (rows == 0) CorruptionLog.NOTHING else "$rows") }
            }
            broughtBack(rows)
        }
    }

    /** [kept] by the name it was set aside under: the person's *Got it* renames it at any moment ([CorruptionLog.acknowledge]). */
    private fun named(kept: File) = File(kept.parentFile, kept.name.replace(CorruptionLog.SEEN_MARK, FileStore.QUARANTINE_MARK))

    /** The file [copy] ([named]) is now; null = it is gone. */
    private fun present(copy: File): File? =
        listOf(copy, File(copy.parentFile, copy.name.replace(FileStore.QUARANTINE_MARK, CorruptionLog.SEEN_MARK))).firstOrNull(File::exists)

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
    ): R = without(setOf(source), delete)

    /** [emptied] for the rows of [sources] alone. */
    suspend fun <R> without(
        sources: Set<String>,
        delete: suspend () -> R,
    ): R {
        synchronized(lock) {
            leaving += sources
            for (kept in copies().filter { it.name.endsWith(CorruptionLog.OWED) }) for (s in sources) leave(kept, s)
        }
        try {
            return whole(delete)
        } finally {
            synchronized(lock) { for (s in sources) leaving -= s }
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

    /** Beside [kept]: the rows of [sources] aren't owed. */
    private fun note(
        kept: File,
        sources: Set<String>,
    ) {
        if (sources.isNotEmpty()) File(kept.path + CorruptionLog.WITHOUT).appendText(sources.joinToString("") { "$it\n" })
    }

    /** With [lock]: [source]'s rows in [kept] aren't owed; when that can't be written down, none are, and it stays a file. */
    private fun leave(
        kept: File,
        source: String,
    ) {
        try {
            note(kept, setOf(source))
            val copy = named(kept)
            owed[copy]?.let { owed = owed + (copy to it + source) }
        } catch (e: IOException) {
            Survived.report("copy of a damaged ${file().name}", e)
            if (!notOwed(kept)) delete(kept)
        }
    }

    /** With [lock]: takes from [kept]'s name that its rows are owed, which needs no room on the disk. False = it can't be renamed. */
    private fun notOwed(kept: File): Boolean {
        owed = owed - named(kept)
        val file = File(kept.path.removeSuffix(CorruptionLog.OWED))
        val renamed = kept.renameTo(file)
        if (renamed) for (side in CorruptionLog.SIDE) File(kept.path + side).let { if (it.exists()) it.renameTo(File(file.path + side)) }
        return renamed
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
        owed = owed - named(kept)
        // first what says it is owed
        for (f in listOf(kept) + CorruptionLog.SIDE.map { File(kept.path + it) }) f.delete()
        corruption.gone(kept)
    }

    companion object {
        /** [exchange]'s reasons: nothing of this version was there; what this version had left is back. */
        const val BEGINS_ANEW = "another version's, a new one begins"
        const val ITS_OWN_BACK = "another version's, this one's own is back"

        /** The sources of what a followed Sukrara sent: its readings and its pump ([without]). */
        val THROUGH_A_LINK: Set<String> = SourceId.Relayed.mapTo(mutableSetOf()) { it.id } + PumpPerson.FOLLOWED

        /** What up to 0.28.1 noted beside a copy it couldn't open just then ([CorruptionLog.NOTHING]). */
        private const val GAVE_UP = "0"
        private const val AFTER_MS = 500L
        private val SIDES = listOf("-wal", "-shm", "-journal")
    }
}

/** [DamagedDatabase.emptied] where there is one; a database given for good (tests) has no copies. */
internal suspend fun <R> DamagedDatabase<*>?.emptying(delete: suspend () -> R): R = if (this == null) delete() else emptied(delete)

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.db

import androidx.room.RoomDatabase
import app.mauri.sukrara.core.data.CorruptFile
import app.mauri.sukrara.core.data.CorruptionLog
import app.mauri.sukrara.core.data.StorageHealth
import app.mauri.sukrara.core.data.StoreKind
import app.mauri.sukrara.core.data.files.FileStore
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.pump.PumpPerson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
 *
 * **One copy after the other, the newest first**: it is the history the person had last. Where an older one goes first all the same, the
 * later version of an entry stays ([DatabaseSalvage]).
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

    /** The copy whose turn it is ([waits]). */
    private val turn = Mutex()

    /** How often a copy couldn't be gone through in this run, for a reason of its own. */
    private val failed = mutableMapOf<File, Int>()

    /** Per copy ([named]) whose rows are owed, what is known of it ([withoutOf]); a copy that isn't here any more gets nothing back. */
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
                .first { present(it) == null }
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
                    for (what in leaving) leave(kept, what)
                    present(kept)?.let(::bringBack)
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
        val rows = said?.toIntOrNull() ?: 0
        if (said?.startsWith(CorruptionLog.WHOLE) == true) {
            corruption.broughtBack(kept, rows)
        } else if (kept.name.endsWith(CorruptionLog.OWED)) {
            // what is back already, until it is known how much more there is
            if (rows > 0) corruption.broughtBack(kept, rows)
            // nothing in it: the disk was too full to note it
            bringBack(kept, if (said == null) emptySet() else GIVEN_UP_SINCE)
        }
    }

    /** Another history has the database's name from here on: nothing more of this one's copies comes back until it is open again ([goOn]). */
    fun leave() = synchronized(lock) { owed = emptyMap() }

    /** With [lock]: brings back what [kept] still holds until it is done (a full phone can't take the rows now). [also]: as [withoutOf]. */
    private fun bringBack(
        kept: File,
        also: Set<String> = emptySet(),
    ) {
        val copy = named(kept)
        owed = owed + (copy to withoutOf(kept) + also)
        if (!running.add(copy)) return
        scope.keep("salvage of ${file().name}") {
            // once the reader that found the damage let go of the old file
            var wait = AFTER_MS
            do {
                delay(wait)
                wait = minOf(2 * wait, MOST_MS)
            } while (waits(copy))
            turn.withLock { goThrough(copy) }
        }
    }

    /**
     * A newer copy than [copy] is still to come back. One that failed for about a minute isn't waited for any longer (its storage may never
     * give it), unless the phone is full: that keeps every copy back, and the newest is still the first once there is room.
     */
    private fun waits(copy: File): Boolean =
        synchronized(lock) {
            copy in owed && owed.keys.any { setAsideAt(it) > setAsideAt(copy) && (failed[it] ?: 0) < WAITED_FOR }
        }

    private fun setAsideAt(copy: File) = CorruptionLog.setAsideAt(copy) ?: 0

    /** Brings back what [copy] ([named]) still holds; throws when it can't be said yet how much that is. */
    @Suppress("TooGenericExceptionCaught") // counted and thrown on
    private suspend fun goThrough(copy: File) {
        val now =
            synchronized(lock) {
                val here = present(copy)
                if (here == null) owed = owed - copy
                if (copy !in owed) running -= copy
                here?.takeIf { copy in owed }
            } ?: return
        val rows =
            try {
                salvage(now, live.now, tables) { owed[copy] }
            } catch (e: Throwable) {
                if (e !is CancellationException && !StorageHealth.isFull(e)) synchronized(lock) { failed[copy] = (failed[copy] ?: 0) + 1 }
                throw e
            }
        synchronized(lock) {
            running -= copy
            if (copy !in owed) return
            owed = owed - copy
            val here = present(copy) ?: copy
            corruption.broughtBack(here, rows)
            runCatching { File(here.path + CorruptionLog.DONE).writeText("${CorruptionLog.WHOLE}$rows") }
        }
        broughtBack(rows)
    }

    /**
     * [kept] by the name it was set aside under: the person's *Got it* renames it at any moment ([CorruptionLog.acknowledge]), and
     * so does a link that is left on a full phone ([leave]).
     */
    private fun named(kept: File) =
        File(
            kept.parentFile,
            kept.name
                .replace(
                    CorruptionLog.SEEN_MARK,
                    FileStore.QUARANTINE_MARK,
                ).replace(CorruptionLog.LEFT + CorruptionLog.OWED, CorruptionLog.OWED),
        )

    /** The file [copy] ([named]) is now; null = it is gone, or its rows aren't owed any more. */
    private fun present(copy: File): File? =
        listOf(copy, left(copy))
            .flatMap { listOf(it, File(it.parentFile, it.name.replace(FileStore.QUARANTINE_MARK, CorruptionLog.SEEN_MARK))) }
            .firstOrNull(File::exists)

    /** [kept], whose name says that the link its rows came through was left. */
    private fun left(kept: File) =
        File(kept.path.removeSuffix(CorruptionLog.OWED).removeSuffix(CorruptionLog.LEFT) + CorruptionLog.LEFT + CorruptionLog.OWED)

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

    /**
     * [emptied] for the rows of pump source [what] alone; or, with [LINK_LEFT], [delete] makes the log of a followed Sukrara that was
     * left read-only: what it had sent still comes back, in the same way.
     */
    suspend fun <R> without(
        what: String,
        delete: suspend () -> R,
    ): R {
        synchronized(lock) {
            leaving += what
            for (kept in copies()) if (kept.name.endsWith(CorruptionLog.OWED)) leave(kept, what)
        }
        try {
            return whole(delete)
        } finally {
            synchronized(lock) { leaving -= what }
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

    /**
     * With [lock]: writes [what] ([without]) down beside [kept]. Where that can't be written (a full phone), a link that was left goes into
     * the copy's name, which needs no room; and of a copy with a source that must not come back none is owed, and it stays a file.
     */
    private fun leave(
        kept: File,
        what: String,
    ) {
        val copy = named(kept)
        try {
            if (what !in withoutOf(kept)) File(kept.path + CorruptionLog.WITHOUT).appendText("$what\n")
        } catch (e: IOException) {
            Survived.report("copy of a damaged ${file().name}", e)
            if (what == LINK_LEFT) {
                rename(kept, left(kept))
            } else if (!notOwed(kept)) {
                delete(kept)
            }
        }
        owed[copy]?.let { owed = owed + (copy to it + what) }
    }

    /** With [lock]: takes from [kept]'s name that its rows are owed. False = it can't be renamed. */
    private fun notOwed(kept: File): Boolean {
        owed = owed - named(kept)
        return rename(kept, File(kept.path.removeSuffix(CorruptionLog.OWED)))
    }

    /** With [lock]: [kept] and what lies beside it have the name of [to] from here on, which needs no room on the disk. */
    private fun rename(
        kept: File,
        to: File,
    ): Boolean {
        if (!kept.renameTo(to)) return false
        for (side in CorruptionLog.SIDE) File(kept.path + side).let { if (it.exists()) it.renameTo(File(to.path + side)) }
        corruption.renamed(kept, to)
        return true
    }

    /** What is noted of [kept]: the sources whose rows aren't owed, and [LINK_LEFT]. */
    private fun withoutOf(kept: File): Set<String> {
        val f = File(kept.path + CorruptionLog.WITHOUT)
        val noted = if (f.exists()) f.readLines().filter { it.isNotEmpty() }.toSet() else emptySet()
        return if (kept == left(kept)) noted + LINK_LEFT else noted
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
        // somebody has it open and the system lets nobody delete it then (Windows): it stays, and never comes back
        if (kept.exists()) runCatching { File(kept.path + CorruptionLog.DONE).writeText("${CorruptionLog.WHOLE}0") }
        corruption.gone(kept)
    }

    companion object {
        /** [exchange]'s reasons: nothing of this version was there; what this version had left is back. */
        const val BEGINS_ANEW = "another version's, a new one begins"
        const val ITS_OWN_BACK = "another version's, this one's own is back"

        /**
         * Among the sources a copy comes back without ([without]), though it is none: the link its rows came through was left and the history
         * kept. All of them come back, the log as it stays then: read-only and never sent anywhere (`AppLink.keepHistory`).
         */
        const val LINK_LEFT = "link-left"

        /**
         * As [LINK_LEFT]: the copy is of an earlier run of an earlier version, and nobody knows what changed since. If the copy's readings came
         * through a link, it may have been left; and a pump that was read then may be another one now.
         */
        const val LONG_AGO = "long-ago"

        /**
         * What is known of a copy that 0.25.0 or later gave up on, or brought back in part ([CorruptionLog.WHOLE]): it is of the person this
         * phone shows, as every version since then deletes the copies too when it deletes a history (another person, a new follow, *Delete it*
         * after a follow). Only *Keep it* spares them. The pump of who was followed stays in the file: nothing shows it once they are left.
         */
        private val GIVEN_UP_SINCE = setOf(LONG_AGO, PumpPerson.FOLLOWED)

        /** Tries of a newer copy that an older one waits for: about a minute ([keep]'s waits). */
        private const val WAITED_FOR = 6

        /** The most that an older copy waits until it asks again whether it is its turn. */
        private const val MOST_MS = 60_000L
        private const val AFTER_MS = 500L
        private val SIDES = listOf("-wal", "-shm", "-journal")
    }
}

/** [DamagedDatabase.emptied] where there is one; a database given for good (tests) has no copies. */
internal suspend fun <R> DamagedDatabase<*>?.emptying(delete: suspend () -> R): R = if (this == null) delete() else emptied(delete)

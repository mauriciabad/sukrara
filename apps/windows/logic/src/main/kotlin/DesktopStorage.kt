// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.immediateTransaction
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import androidx.sqlite.SQLITE_DATA_BLOB
import androidx.sqlite.SQLITE_DATA_FLOAT
import androidx.sqlite.SQLITE_DATA_INTEGER
import androidx.sqlite.SQLITE_DATA_NULL
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteException
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.mauri.sukrara.core.data.StoragePlace
import app.mauri.sukrara.core.data.db.DamagedDatabase
import app.mauri.sukrara.core.data.db.PumpDatabase
import app.mauri.sukrara.core.data.db.SukraraDatabase
import app.mauri.sukrara.core.data.db.TreatmentEntity
import app.mauri.sukrara.core.data.db.toRecord
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.storage.TreatmentDelivery
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.supersedes
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.KClass

/**
 * A desktop's storage for [app.mauri.sukrara.core.data.DataModule]: everything under [dir], with the SQLite that comes with
 * Room, and the databases of the [history] that is open in a folder of its own ([Histories]). A database found damaged at its opening is set aside there and then, and its rows come back behind the start; damage found
 * later is noted beside it and ends the process ([restart]), because Windows doesn't move a file that is open: the next start sets
 * it aside, also when a look over the whole file doesn't show what a query ran into.
 */
class DesktopStorage(
    private val dir: File,
    private val restart: (why: String) -> Unit,
) : StoragePlace {
    private val sqlite = BundledSQLiteDriver()

    /** Called as a database is looked over at its opening: a big one on a slow disk is seen to go on. */
    @Volatile var step: () -> Unit = {}

    override val files get() = File(dir, "files")
    override val deviceFiles get() = files

    /** The history that is open: whose databases these are. */
    @Volatile var history: String = FIRST

    private fun folder(id: String) = File(dir, "histories/$id")

    /** The ids of all there are. */
    fun histories(): List<String> = File(dir, "histories").list().orEmpty().filter { folder(it).isDirectory }

    /** False = something of it couldn't go (Windows: a file that is still open). */
    fun delete(id: String): Boolean {
        require(id.isNotEmpty() && id != history) { "the history that is open" }
        return !folder(id).exists() || folder(id).deleteRecursively()
    }

    override fun database(name: String) = File(folder(history), name)

    /** A query found [name]'s file damaged ([restart]). */
    private fun noted(name: String) = File(folder(history), "damaged-$name")

    override fun <T : RoomDatabase> builder(
        type: KClass<T>,
        name: String,
        damaged: DamagedDatabase<T>,
        replaced: () -> Unit,
    ): RoomDatabase.Builder<T> {
        val file = database(name)
        file.parentFile.mkdirs()
        val noted = noted(name)
        if (file.exists() && (noted.exists() || !whole(file) || strange(file))) {
            val moved = damaged.opener()(file)
            // opened as another version's, it would be put aside with nothing of it coming back
            check(moved || !strange(file)) { "$name can't be set aside" }
        }
        noted.delete()
        val own = if (type == PumpDatabase::class) PumpDatabase.VERSION else SukraraDatabase.VERSION
        versionOf(file)?.takeIf { it != own }?.let { other ->
            // another program may have it open for a moment
            val parted = (1..TRIES).any { n -> damaged.exchange(file, other, own).also { if (!it && n < TRIES) Thread.sleep(AGAIN_MS) } }
            // Room would empty it. Started again it may go; and if it never does, that is said, and nothing of theirs is gone
            check(parted) { "$name of version $other can't be put aside" }
        }
        val builder =
            when (type) {
                SukraraDatabase::class -> Room.databaseBuilder<SukraraDatabase>(file.path)
                PumpDatabase::class -> Room.databaseBuilder<PumpDatabase>(file.path)
                else -> error("no database $type")
            }
        @Suppress("UNCHECKED_CAST")
        return (builder as RoomDatabase.Builder<T>)
            .setDriver(
                Noticing(sqlite) {
                    runCatching { noted.createNewFile() }
                    restart("$name is damaged")
                },
            )
            .addCallback(
                object : RoomDatabase.Callback() {
                    override fun onDestructiveMigration(connection: SQLiteConnection) = replaced()
                },
            )
    }

    private fun whole(file: File): Boolean =
        try {
            // SQLite looks it over in one go, without a word; read before, it is in memory, and only that part takes long
            for (part in listOf(file, File(file.path + "-wal"))) read(part)
            sqlite.open(file.path).use { c -> c.prepare("PRAGMA quick_check(1)").use { it.step() && it.getText(0) == "ok" } }
        } catch (e: SQLiteException) {
            !e.damage
        }

    /** The version of Sukrara's that [file] is of; null = there is none, or nothing is in it yet. */
    private fun versionOf(file: File): Int? {
        if (!file.exists()) return null
        return sqlite.open(file.path).use { c -> c.prepare("PRAGMA user_version").use { if (it.step()) it.getLong(0).toInt() else 0 } }.takeIf { it != 0 }
    }

    /** Its version is a number that no Sukrara has: those four bytes are damaged, which SQLite's own look doesn't see. */
    private fun strange(file: File) = versionOf(file)?.let { it !in VERSIONS } == true

    private fun read(file: File) {
        val buffer = ByteArray(1 shl 20)
        runCatching {
            if (file.exists()) {
                file.inputStream().use { from ->
                    do step() while (from.read(buffer) >= 0)
                }
            }
        }
        step()
    }

    override suspend fun open(db: RoomDatabase) = db.useReaderConnection { }

    override suspend fun salvage(
        damaged: File,
        into: RoomDatabase,
        tables: List<String>,
        without: () -> Set<String>?,
    ): Int {
        var rows = -1
        do {
            // the person's data was deleted meanwhile; opened, it would be there again, and empty
            if (!damaged.exists()) return maxOf(rows, 0)
            val before = rows
            val way = Way(damaged)
            // null = no database any more, by its first page
            val now = way.read { sqlite.open(damaged.path) }?.use { old -> tables.sumOf { table -> copy(old, into, table, way, without) } } ?: 0
            // all of it locked: a disk that is broken somewhere gives something
            if (way.refused && !way.gave) throw SQLiteException("Error code: $UNREAD, message: nothing of the copy can be read now")
            rows = maxOf(before, now)
            // whoever had a part of it locked may have let go since, with much passed over by then: done is only a look that gives no more than
            // the one before, while the first place it passed over still can't be read
        } while (way.refused && (rows > before || way.passed?.let { (table, at) -> canBeRead(damaged, table, at) } == true))
        unread -= damaged
        // on the disk before it counts as done: a PC that goes off now would lose the newest of them
        into.useWriterConnection { it.usePrepared("PRAGMA wal_checkpoint(PASSIVE)") { s -> s.step() } }
        return rows
    }

    /** One look through [copy], from its first row to its last. */
    private inner class Way(private val copy: File) {
        /** Some of it couldn't be read, and was passed over as if it were damaged; and some row could. */
        var refused = false
            private set
        var gave = false
            private set

        /** The first place that was passed over because it couldn't be read: a table, and the rowid it is after. */
        var passed: Pair<String, Long>? = null
            private set

        /** The row of [table] after rowid [at] is passed over, if it is because it couldn't be read. */
        fun passes(
            table: String,
            at: Long,
        ) {
            if (unreadable && passed == null) passed = table to at
        }

        /** What the last [read] ran into. */
        private var unreadable = false

        /** Where its readings came from, as far as they can be read: some that a followed Sukrara sent, some from anywhere else. */
        private var received = false
        private var others = false

        fun saw(table: String, rows: List<Map<String, Any?>>) {
            gave = true
            if (table == "readings") rows.forEach { if (it["source"] in RELAYED) received = true else others = true }
        }

        /** Whoever had it followed somebody. Also when its readings say nothing: then no entry goes out as this person's that may be another's. */
        val followed get() = received || !others

        /**
         * null = damaged there. A file that can't be opened just now says nothing of its rows: the whole of it is tried again ([DamagedDatabase]).
         * So is one that can't be read: another program may have a part of it locked, which Windows tells like a disk that is broken there. A disk
         * is still broken after [MOST_UNREAD] times, about a minute, and is stepped over ([refused]).
         */
        fun <T> read(block: () -> T): T? {
            unreadable = false
            return try {
                block()
            } catch (e: SQLiteException) {
                if (e.passing || e.code == UNREAD && unread.merge(copy, 1, Int::plus)!! <= MOST_UNREAD) throw e
                unreadable = e.code == UNREAD
                if (unreadable) refused = true
                null
            }
        }
    }

    /** How often a look through each copy ended in this run because a part of it couldn't be read. */
    private val unread = ConcurrentHashMap<File, Int>()

    private fun canBeRead(
        damaged: File,
        table: String,
        at: Long,
    ): Boolean =
        try {
            sqlite.open(damaged.path).use { rows(it, table, at, 1) != null }
        } catch (e: SQLiteException) {
            // somebody has all of it now: tried again
            if (e.passing) throw e
            false
        }

    /** Every row of [table] that can still be read, in rowid order; past a damaged page it goes on where it can be read again. */
    private suspend fun copy(
        old: SQLiteConnection,
        into: RoomDatabase,
        table: String,
        way: Way,
        without: () -> Set<String>?,
    ): Int {
        var at = Long.MIN_VALUE
        var size = BATCH
        var added = 0
        while (at < Long.MAX_VALUE) {
            val rows = way.read { rows(old, table, at, size) }
            when {
                rows == null && size > 1 -> size = 1
                rows == null -> {
                    way.passes(table, at)
                    at = beyond(at) { way.read { rows(old, table, it, 1) } != null }
                }
                rows.isEmpty() -> return added
                else -> {
                    way.saw(table, rows)
                    added += store(into, table, rows, way, without() ?: return added)
                    at = rows.last().getValue(ROWID) as Long
                    size = minOf(size * 2, BATCH)
                }
            }
        }
        return added
    }

    /**
     * The rowid from which a table can be read again, when the row after [at] can't be: in steps that double (the page of a tree's branch has
     * the way to thousands of rows), then back in halves to where the gap ends, as on Android. [Long.MAX_VALUE] = nowhere.
     */
    private fun beyond(
        at: Long,
        readable: (after: Long) -> Boolean,
    ): Long {
        fun goesOn(after: Long) = after == Long.MAX_VALUE || readable(after)

        fun next(
            from: Long,
            step: Long,
        ) = if (Long.MAX_VALUE - from > step) from + step else Long.MAX_VALUE
        var bad = maxOf(at, 0L)
        var step = STEP
        while (!goesOn(next(bad, step))) {
            bad = next(bad, step)
            step *= 2
        }
        var good = next(bad, step)
        while (good - bad > 1) (bad + (good - bad) / 2).let { if (goesOn(it)) good = it else bad = it }
        return good
    }

    /**
     * The next [size] rows of [table] after rowid [at]; null = they don't follow on it. From the row after [at] on, not from [at]: SQLite looks for
     * that one, which may be the last on a damaged page.
     *
     * A write that landed in the wrong place leaves a whole page there from elsewhere in the table, and read in order SQLite says nothing: rows
     * from before would be read again and again, and from rows further on it would go on behind them, past all that lies between.
     */
    private fun rows(old: SQLiteConnection, table: String, at: Long, size: Int): List<Map<String, Any?>>? {
        fun after(at: Long, size: Int) =
            old.prepare("SELECT rowid AS $ROWID, * FROM `$table` NOT INDEXED WHERE rowid >= ? ORDER BY rowid LIMIT ?").use { s ->
                s.bindLong(1, at + 1)
                s.bindLong(2, size.toLong())
                buildList { while (s.step()) add((0 until s.getColumnCount()).associate { s.getColumnName(it) to s.value(it) }) }
            }

        fun Map<String, Any?>.id() = getValue(ROWID) as Long
        val rows = after(at, size)
        // the first row may be 0 (Android's DatabaseSalvage.kt has the same line)
        var before = if (at < 0) -1L else at
        for (row in rows) {
            val id = row.id()
            if (id <= before) return null
            // rows that were deleted leave a gap too: looked for in the middle of it, the next one is this one then
            if (id - before > STEP && (after(before + (id - before) / 2, 1).firstOrNull()?.id() ?: id) < id) return null
            before = id
        }
        return rows
    }

    /** [rows] in the new database, all or none; how many of them it has now. */
    private suspend fun store(into: RoomDatabase, table: String, rows: List<Map<String, Any?>>, way: Way, left: Set<String>): Int {
        val longAgo = DamagedDatabase.LONG_AGO in left
        val linkLeft = DamagedDatabase.LINK_LEFT in left || longAgo && way.followed
        val owed = rows.map { it - ROWID }.filter { it["source"] !in left }
        val wanted =
            when {
                table == TREATMENTS && linkLeft -> owed.map(::afterTheLink)
                // a pump that was read then may be another one now; the one that is read says so again at each start
                table == "pump_status" && longAgo -> owed.map { it + ("attached" to 0L) }
                else -> owed
            }
        if (wanted.isEmpty()) return 0
        val names = wanted.first().keys
        val values = "INTO `$table` (${names.joinToString { "`$it`" }}) VALUES (${names.joinToString { "?" }})"
        into.useWriterConnection { t ->
            t.immediateTransaction {
                for (row in wanted) {
                    val there =
                        row.takeIf { table == TREATMENTS }?.let {
                            usePrepared("SELECT * FROM `$table` WHERE id = ?") { s ->
                                s.bind(1, it["id"])
                                if (s.step()) (0 until s.getColumnCount()).associate { i -> s.getColumnName(i) to s.value(i) } else null
                            }
                        }
                    // an older copy came back first: the later version of an entry stays, by the contract's merge, as everywhere
                    val later = there != null && entry(there)?.toRecord()?.let { entry(row)?.toRecord()?.treatment?.supersedes(it.treatment) } == true
                    usePrepared("INSERT OR ${if (later) "REPLACE" else "IGNORE"} $values") { s ->
                        names.forEachIndexed { i, n -> s.bind(i + 1, row[n]) }
                        s.step()
                    }
                }
            }
        }
        return wanted.size
    }

    /**
     * The entry [r] as it stays once the link is left ([Following.leave], `AppLink.keepHistory`): what was logged here and never reached them is
     * this person's own; what came through the link is theirs, read-only and never sent anywhere.
     */
    private fun afterTheLink(r: Map<String, Any?>): Map<String, Any?> {
        val via = r["via"]
        return when {
            r["delivery"] in UNSENT -> r + mapOf("creator" to null, "author" to null, "via" to null, "delivery" to TreatmentDelivery.Local.name)
            r["imported_from"] != null || via in READ_ONLY -> r
            // logged here while nobody was followed
            r["creator"] == null && (via == null || via == TreatmentRecord.FROM_WATCH) -> r
            else -> r + ("via" to TreatmentRecord.FROM_LINK)
        }
    }

    /** null = damaged in a way SQLite doesn't see. */
    private fun entry(r: Map<String, Any?>): TreatmentEntity? =
        TreatmentEntity(
            id = r["id"] as? String ?: return null,
            kind = r["kind"] as? String ?: return null,
            amount = (r["amount"] as? Number ?: return null).toDouble(),
            at = r["at"] as? Long ?: return null,
            note = r["note"] as? String ?: return null,
            modifiedAt = r["modified_at"] as? Long ?: return null,
            deleted = r["deleted"] != 0L,
            origin = r["origin"] as? String ?: return null,
            creator = r["creator"] as? String,
            author = r["author"] as? String,
            via = r["via"] as? String,
            receivedAt = r["received_at"] as? Long,
            delivery = r["delivery"] as? String ?: return null,
            penJson = r["pen_json"] as? String,
            importedFrom = r["imported_from"] as? String,
        )

    private fun SQLiteStatement.value(i: Int): Any? =
        when (getColumnType(i)) {
            SQLITE_DATA_NULL -> null
            SQLITE_DATA_INTEGER -> getLong(i)
            SQLITE_DATA_FLOAT -> getDouble(i)
            SQLITE_DATA_BLOB -> getBlob(i)
            else -> getText(i)
        }

    private fun SQLiteStatement.bind(i: Int, v: Any?) =
        when (v) {
            null -> bindNull(i)
            is Long -> bindLong(i, v)
            is Double -> bindDouble(i, v)
            is ByteArray -> bindBlob(i, v)
            else -> bindText(i, v.toString())
        }

    /** Windows' performance counter goes on through sleep. */
    override fun elapsedMs() = System.nanoTime() / 1_000_000

    companion object {
        const val FIRST = "1"
        private const val ROWID = "salvage_rowid"
        private const val TREATMENTS = "treatments"
        private val RELAYED = SourceId.Relayed.map { it.id }
        private val UNSENT = setOf(TreatmentDelivery.Pending.name, TreatmentDelivery.Failed.name)

        /** The senders of an entry that is read-only already. */
        private val READ_ONLY = setOf(TreatmentRecord.FROM_NIGHTSCOUT, TreatmentRecord.FROM_CARELINK, TreatmentRecord.FROM_LINK)

        /** SQLITE_IOERR. */
        private const val UNREAD = 10
        private const val MOST_UNREAD = 5

        /** The versions a database of Sukrara's may be of, later ones too. */
        private val VERSIONS = 1..999
        private const val BATCH = 200

        /** Two seconds for a program that has a database open. */
        private const val TRIES = 20
        private const val AGAIN_MS = 100L
        /** The first step over rows that can't be read (a page holds more), and the gap between two rows that is looked into. */
        private const val STEP = 32L
    }
}

/** SQLITE_CORRUPT or SQLITE_NOTADB, by the bundled SQLite's message. */
private val SQLiteException.damage get() = code in setOf(11, 26)

/** SQLITE_BUSY, SQLITE_LOCKED or SQLITE_CANTOPEN: somebody has the file for a moment, as a virus scanner does. */
private val SQLiteException.passing get() = code in setOf(5, 6, 14)

/**
 * The bundled SQLite says it in the message, with more in its upper bits, as which way of reading failed (266: a page of SQLITE_IOERR) or
 * that an index is what is damaged (779).
 */
private val SQLiteException.code get() = Regex("Error code: (\\d+)").matchAt(message.orEmpty(), 0)?.groupValues?.get(1)?.toInt()?.and(0xff)

/** [driver], telling [damaged] when any statement runs into a damaged page. */
internal class Noticing(private val driver: SQLiteDriver, private val damaged: () -> Unit) : SQLiteDriver {
    private fun <T> noticing(block: () -> T): T = try { block() } catch (e: SQLiteException) { if (e.damage) damaged(); throw e }

    override fun open(fileName: String): SQLiteConnection = OneAtATime(noticing { driver.open(fileName) })

    /**
     * [c], in which one thing runs at a time. The bundled SQLite takes no care of that, nor of a connection that is closed while a query is on
     * its way in it: it would go on in memory that is gone, and the process with the alerts ends. It happens as a history gives way to
     * another, for a query called off goes on until SQLite is done with it. Here the close waits for the step that runs, and whoever goes on
     * after it is told that the database is closed.
     */
    private inner class OneAtATime(private val c: SQLiteConnection) : SQLiteConnection {
        private val turn = Any()
        private val open = LinkedHashSet<Statement>()
        private var closed = false

        private fun <T> here(block: () -> T): T =
            synchronized(turn) {
                if (closed) throw SQLiteException("Error code: 21, message: the database is closed")
                noticing(block)
            }

        override fun prepare(sql: String): SQLiteStatement = here { Statement(c.prepare(sql)).also { open += it } }

        override fun inTransaction(): Boolean = here { c.inTransaction() }

        override fun close() =
            synchronized(turn) {
                if (!closed) {
                    closed = true
                    open.forEach { it.s.close() }
                    open.clear()
                    c.close()
                }
            }

        private inner class Statement(val s: SQLiteStatement) : SQLiteStatement {
            override fun bindBlob(index: Int, value: ByteArray) = here { s.bindBlob(index, value) }

            override fun bindDouble(index: Int, value: Double) = here { s.bindDouble(index, value) }

            override fun bindLong(index: Int, value: Long) = here { s.bindLong(index, value) }

            override fun bindText(index: Int, value: String) = here { s.bindText(index, value) }

            override fun bindNull(index: Int) = here { s.bindNull(index) }

            override fun getBlob(index: Int): ByteArray = here { s.getBlob(index) }

            override fun getDouble(index: Int): Double = here { s.getDouble(index) }

            override fun getLong(index: Int): Long = here { s.getLong(index) }

            override fun getText(index: Int): String = here { s.getText(index) }

            override fun isNull(index: Int): Boolean = here { s.isNull(index) }

            override fun getColumnCount(): Int = here { s.getColumnCount() }

            override fun getColumnName(index: Int): String = here { s.getColumnName(index) }

            override fun getColumnType(index: Int): Int = here { s.getColumnType(index) }

            override fun step(): Boolean = here { s.step() }

            override fun reset() = here { s.reset() }

            override fun clearBindings() = here { s.clearBindings() }

            // also after the connection, which closed it then
            override fun close() = synchronized(turn) { if (open.remove(this)) s.close() }
        }
    }
}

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
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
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
        // the person's data was deleted meanwhile; opened, it would be there again, and empty
        if (!damaged.exists()) return 0
        return sqlite.open(damaged.path).use { old -> tables.sumOf { table -> copy(old, into, table, without) } }
    }

    /** Every row of [table] that can still be read, in rowid order; past a damaged page it goes on a page's rows later. */
    private suspend fun copy(
        old: SQLiteConnection,
        into: RoomDatabase,
        table: String,
        without: () -> Set<String>?,
    ): Int {
        val last = readable { old.prepare("SELECT max(rowid) FROM `$table`").use { if (it.step()) it.getLong(0) else 0L } } ?: Long.MAX_VALUE
        var at = Long.MIN_VALUE
        var size = BATCH
        var step = STEP
        var added = 0
        while (at < last) {
            val rows = readable { rows(old, table, at, size) }
            when {
                rows == null && size > 1 -> size = 1
                rows == null && last == Long.MAX_VALUE && step > MOST_STEP -> return added
                rows == null -> {
                    at = maxOf(at, 0L) + step
                    step *= 2
                }
                rows.isEmpty() -> return added
                else -> {
                    added += store(into, table, rows, without() ?: return added)
                    at = rows.last().getValue(ROWID) as Long
                    step = STEP
                    size = minOf(size * 2, BATCH)
                }
            }
        }
        return added
    }

    private fun rows(old: SQLiteConnection, table: String, at: Long, size: Int): List<Map<String, Any?>> =
        old.prepare("SELECT rowid AS $ROWID, * FROM `$table` NOT INDEXED WHERE rowid > ? ORDER BY rowid LIMIT ?").use { s ->
            s.bindLong(1, at)
            s.bindLong(2, size.toLong())
            buildList { while (s.step()) add((0 until s.getColumnCount()).associate { s.getColumnName(it) to s.value(it) }) }
        }

    private suspend fun store(into: RoomDatabase, table: String, rows: List<Map<String, Any?>>, left: Set<String>): Int {
        val names = rows.first().keys - ROWID
        val sql = "INSERT OR IGNORE INTO `$table` (${names.joinToString { "`$it`" }}) VALUES (${names.joinToString { "?" }}) RETURNING 1"
        return into.useWriterConnection { t ->
            t.immediateTransaction {
                rows.filter { it["source"] !in left }.count { row ->
                    usePrepared(sql) { s ->
                        names.forEachIndexed { i, n -> s.bind(i + 1, row[n]) }
                        s.step()
                    }
                }
            }
        }
    }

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

    /**
     * null = damaged there. A file that can't be opened just now says nothing of its rows: the whole of it is tried again ([DamagedDatabase]).
     * So is one that can't be read: another program may have a part of it locked, which Windows tells like a disk that is broken there. A disk
     * is still broken after [MOST_UNREAD] times, about a minute, and is stepped over.
     */
    private fun <T> readable(block: () -> T): T? =
        try {
            block()
        } catch (e: SQLiteException) {
            if (e.passing || e.code == UNREAD && unread.getAndIncrement() < MOST_UNREAD) throw e
            null
        }

    /** How often a salvage of this run ended because a part of the file couldn't be read. */
    private val unread = AtomicInteger()

    /** Windows' performance counter goes on through sleep. */
    override fun elapsedMs() = System.nanoTime() / 1_000_000

    companion object {
        const val FIRST = "1"
        private const val ROWID = "salvage_rowid"

        /** SQLITE_IOERR. */
        private const val UNREAD = 10
        private const val MOST_UNREAD = 5

        /** The versions a database of Sukrara's may be of, later ones too. */
        private val VERSIONS = 1..999
        private const val BATCH = 200

        /** Two seconds for a program that has a database open. */
        private const val TRIES = 20
        private const val AGAIN_MS = 100L
        private const val STEP = 32L
        private const val MOST_STEP = 1L shl 24
    }
}

/** SQLITE_CORRUPT or SQLITE_NOTADB, by the bundled SQLite's message. */
private val SQLiteException.damage get() = code in setOf(11, 26)

/** SQLITE_BUSY, SQLITE_LOCKED or SQLITE_CANTOPEN: somebody has the file for a moment, as a virus scanner does. */
private val SQLiteException.passing get() = code in setOf(5, 6, 14)

private val SQLiteException.code get() = Regex("Error code: (\\d+),").matchAt(message.orEmpty(), 0)?.groupValues?.get(1)?.toInt()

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

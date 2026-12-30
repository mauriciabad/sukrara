// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.db

import android.content.ContentValues
import android.database.Cursor
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteBlobTooBigException
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteDiskIOException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingRank
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.storage.HistoryImport
import app.mauri.sukrara.core.model.storage.ImportEntry
import app.mauri.sukrara.core.model.storage.TreatmentDelivery
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.supersedes
import java.io.File
import java.util.NavigableMap
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap

/**
 * Brings back what a damaged database still holds (#315): damage is usually a few pages, and the rest of the person's
 * history is readable. Each table is read by its rowid, a few rows at a time, stepping over what can't be read; every row
 * read goes into the new database unless it is there already.
 *
 * **Only what SQLite calls damaged is passed over for good.** Any other failure may pass, so [into] throws it and is
 * called again ([DamagedDatabase]), going on where it was:
 * - One that says nothing about the file (it can't be opened, somebody holds it, no memory, a full phone, the new
 *   database can't take rows): for as long as it takes. A try costs one opening. A phone counts as full while less than
 *   [LEAVE_FREE] is free: the readings that arrive now need the last of it.
 * - One of a place in it (the storage doesn't give a page): the rows around it come back at once, the place is tried
 *   again, and after [TRIES] it is as good as damaged. Unless nothing at all could be read: that is the storage, not the copy.
 */
internal class DatabaseSalvage(
    /** The free space where a file is (a test's phone is full here). */
    private val free: (File) -> Long = { it.absoluteFile.parentFile?.usableSpace ?: Long.MAX_VALUE },
    /** Asks the copy (a test's storage refuses here). */
    private val ask: (SQLiteDatabase, String) -> Cursor = { db, sql -> db.rawQuery(sql, null) },
) {
    /** The rows of [table] after rowid [after], up to [to]. */
    private data class Part(
        val table: String,
        val after: Long = Long.MIN_VALUE,
        val to: Long = Long.MAX_VALUE,
    )

    /** How far a copy has come [into] a database. */
    private class Way(
        val into: RoomDatabase,
        tables: List<String>,
    ) {
        val parts = ArrayDeque(tables.map { Part(it) })

        /** Where the storage gave nothing in this try. */
        val refused = mutableListOf<Part>()

        /** What it said, since rows were last read; and of the last of [refused]. */
        var refusal: SQLiteException? = null
        var why: SQLiteException? = null
        var tries = 0

        /** The copy's rows that are in the new database now, whoever put them there. */
        var rows = 0

        /** The copy gave some row at all. */
        var gave = false

        /** Entries logged or imported since that already stand for one of the copy's. */
        val taken = mutableSetOf<String>()

        /** The copy's readings, as far as they could be read: some that a followed Sukrara sent, some from anywhere else. */
        private var received = false
        private var others = false

        fun saw(readings: List<ContentValues>) =
            readings.forEach { if (it.getAsString("source") in RELAYED) received = true else others = true }

        /**
         * The copy is of a phone that followed: what came with a sender came through that link, not from this phone's own followers. Also when
         * its readings say nothing: then no entry goes out as this person's that may be another's.
         */
        val followed get() = received || !others

        fun stop() {
            parts.clear()
            refused.clear()
        }

        /** [block]'s value; null = not from here: a damaged page, or ([refusal]) one the storage doesn't give now. */
        fun <T> read(block: () -> T): T? =
            try {
                block()
            } catch (_: SQLiteDatabaseCorruptException) {
                null
            } catch (_: SQLiteBlobTooBigException) {
                // a damaged length
                null
            } catch (_: IllegalStateException) {
                // damaged, found while the cursor's window was filled
                null
            } catch (e: SQLiteException) {
                if (e !is SQLiteDiskIOException && e.javaClass != SQLiteException::class.java) throw e
                refusal = e
                null
            }
    }

    private val ways = ConcurrentHashMap<File, Way>()

    /**
     * Every row of [damaged]'s [tables] that can still be read into [into]; how many of them are there now. Throws when that
     * can't be said yet: call it again. [damaged] stays. [without] is asked in each transaction: the sources whose rows are
     * left out, null = none is wanted any more (a delete that marks first and then deletes never leaves a row behind).
     */
    fun into(
        damaged: File,
        into: RoomDatabase,
        tables: List<String>,
        without: () -> Set<String>?,
    ): Int {
        askForRoom(damaged)
        val way = ways[damaged]?.takeIf { it.into === into } ?: Way(into, tables).also { ways[damaged] = it }
        val new = into.openHelper.writableDatabase
        open(damaged)?.use { goOn(damaged, it, new, way, without) }
        if (way.refused.isNotEmpty() && (++way.tries < TRIES || !way.gave)) {
            way.parts += way.refused
            way.refused.clear()
            throw SQLiteException("a part of the copy can't be read now", way.why)
        }
        // on the disk before it counts as done: a phone that goes off now would lose the newest of them
        new.query("PRAGMA wal_checkpoint(PASSIVE)").use { it.moveToFirst() }
        ways -= damaged
        return way.rows
    }

    /** The copy; null = SQLite says that it is no database (its first page is damaged). */
    private fun open(damaged: File): SQLiteDatabase? =
        try {
            SQLiteDatabase.openDatabase(damaged, HOW)
        } catch (_: SQLiteDatabaseCorruptException) {
            null
        }

    /** Less than [LEAVE_FREE] is free: nothing more now. */
    private fun askForRoom(damaged: File) {
        if (free(damaged) < LEAVE_FREE) throw SQLiteFullException("the last free space is for what comes in now")
    }

    private fun goOn(
        damaged: File,
        old: SQLiteDatabase,
        new: SupportSQLiteDatabase,
        way: Way,
        without: () -> Set<String>?,
    ) {
        while (true) {
            val part = way.parts.firstOrNull() ?: return
            if (lacks(old, way, part.table)) {
                way.parts.removeFirst()
                continue
            }
            var at = part.after
            var size = BATCH
            while (at < part.to) {
                val rows = way.read { rows(old, part, at, size) }
                if (part.table == READINGS && rows != null) way.saw(rows.map { it.second })
                when {
                    rows == null && size > 1 -> {
                        size = 1
                    }

                    rows == null -> {
                        val next = beyond(old, way, part, at)
                        if (way.refusal != null) {
                            way.refused += Part(part.table, at, next)
                            way.why = way.refusal
                        }
                        way.refusal = null
                        at = next
                    }

                    rows.isEmpty() || !fits(new, part.table, rows.first().second) -> {
                        at = part.to
                    }

                    else -> {
                        way.gave = true
                        askForRoom(damaged)
                        val stored = store(old, new, way, part.table, rows.map { it.second }, without) ?: return way.stop()
                        way.rows += stored
                        way.refusal = null
                        at = rows.last().first
                        size = minOf(size * 2, BATCH)
                    }
                }
                way.parts[0] = part.copy(after = at)
            }
            way.parts.removeFirst()
        }
    }

    /** The copy says that it has no [table]: an empty file, or one whose tables were all in a log that is gone. */
    private fun lacks(
        old: SQLiteDatabase,
        way: Way,
        table: String,
    ): Boolean =
        (way.read { ask(old, "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = '$table'").use { it.moveToFirst() } } == false)
            .also { way.refusal = null }

    /**
     * The rowid from which [part] can be read again, when the row after [at] can't be: in steps that double (the page of a
     * tree's branch has the way to thousands of rows), then back in halves to where the gap ends (#422). [Part.to] = nowhere.
     */
    private fun beyond(
        old: SQLiteDatabase,
        way: Way,
        part: Part,
        at: Long,
    ): Long {
        fun readable(after: Long) = after == part.to || way.read { rows(old, part, after, 1) } != null

        fun next(
            from: Long,
            step: Long,
        ) = if (part.to - from > step) from + step else part.to
        var bad = maxOf(at, 0L)
        var step = STEP
        while (!readable(next(bad, step))) {
            bad = next(bad, step)
            step *= 2
        }
        var good = next(bad, step)
        while (good - bad > 1) (bad + (good - bad) / 2).let { if (readable(it)) good = it else bad = it }
        return good
    }

    /**
     * The next [size] rows of [part] after rowid [at] with their rowids; null = they don't follow on it.
     *
     * A write that landed in the wrong place leaves a whole page there from elsewhere in the table, and read in order SQLite says
     * nothing: rows from before would be read again and again, and from rows further on it would go on behind them, past all that lies
     * between.
     */
    private fun rows(
        old: SQLiteDatabase,
        part: Part,
        at: Long,
        size: Int,
    ): List<Pair<Long, ContentValues>>? {
        val rows = after(old, part, at, size)
        // the first row may be 0: the pens' only one is
        var before = if (at < 0) -1L else at
        for ((id, _) in rows) {
            if (id <= before) return null
            // rows that were deleted leave a gap too: looked for in the middle of it, the next one is this one then
            if (id - before > STEP) {
                val next = after(old, part, before + (id - before) / 2, 1).firstOrNull()?.first
                if (next != null && next < id) return null
            }
            before = id
        }
        return rows
    }

    /**
     * What SQLite gives as the [size] rows of [part] after rowid [at]. NOT INDEXED: a damaged index hides no readable table. From the
     * row after [at] on, not from [at]: SQLite looks for that one, which may be the last on a damaged page.
     */
    private fun after(
        old: SQLiteDatabase,
        part: Part,
        at: Long,
        size: Int,
    ): List<Pair<Long, ContentValues>> =
        ask(
            old,
            "SELECT rowid AS $ROWID, * FROM `${part.table}` NOT INDEXED WHERE rowid >= ${at + 1} AND rowid <= ${part.to} ORDER BY rowid LIMIT $size",
        ).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to row(c, from = 1)) } }

    /** Whether [row] can go into [table]: another version's may have other columns, and nothing is converted between versions. */
    private fun fits(
        new: SupportSQLiteDatabase,
        table: String,
        row: ContentValues,
    ): Boolean = new.query("SELECT * FROM `$table` LIMIT 0").use { row.keySet().all(it.columnNames::contains) }

    /** [rows] in the new database, all or none; how many of them it has now, null = nobody wants them any more. */
    private fun store(
        old: SQLiteDatabase,
        new: SupportSQLiteDatabase,
        way: Way,
        table: String,
        rows: List<ContentValues>,
        without: () -> Set<String>?,
    ): Int? {
        val taking = mutableSetOf<String>()
        val wanted: List<ContentValues>
        new.beginTransaction()
        try {
            val left = without() ?: return null
            val longAgo = DamagedDatabase.LONG_AGO in left
            val linkLeft = DamagedDatabase.LINK_LEFT in left || (longAgo && way.followed)
            val owed = rows.filter { it.getAsString("source") !in left }
            wanted =
                when {
                    table == TREATMENTS && linkLeft -> owed.map(::afterTheLink)
                    table == PUMPS && longAgo -> owed.onEach { it.put("attached", 0) }
                    else -> owed
                }
            val fresh =
                when (table) {
                    READINGS -> readings(old, new, way, wanted)
                    TREATMENTS -> entries(old, new, way, wanted, taking)
                    else -> wanted
                }
            for (r in fresh) {
                val later = table == TREATMENTS && isLater(new, r)
                new.insert(table, if (later) SQLiteDatabase.CONFLICT_REPLACE else SQLiteDatabase.CONFLICT_IGNORE, r)
            }
            new.setTransactionSuccessful()
        } finally {
            new.endTransaction()
        }
        way.taken += taking
        return wanted.size
    }

    // ---- what a link that was left had sent

    /**
     * The entry [r] as it stays once the link is left (`AppLink.keepHistory`): what was logged here and never reached them is this phone's
     * own; what came through the link is theirs, read-only and never sent anywhere.
     */
    private fun afterTheLink(r: ContentValues): ContentValues {
        val via = r.getAsString("via")
        return when {
            r.getAsString("delivery") in UNSENT -> {
                ContentValues(r).apply {
                    for (c in listOf("creator", "author", "via")) putNull(c)
                    put("delivery", TreatmentDelivery.Local.name)
                }
            }

            r.getAsString("imported_from") != null || via in READ_ONLY -> {
                r
            }

            // logged here or on this phone's watch while nobody was followed
            r.getAsString("creator") == null && (via == null || via == TreatmentRecord.FROM_WATCH) -> {
                r
            }

            else -> {
                ContentValues(r).apply { put("via", TreatmentRecord.FROM_LINK) }
            }
        }
    }

    // ---- what came in since

    /**
     * [rows] without those the new history has from somewhere else by now: the person imported the days that were gone, or a
     * source sent them again. What it has stays; a copy's reading is left out when it is the same measurement
     * ([ReadingRank.same]) or lies in no gap, as in every import ([HistoryImport.readings]).
     */
    private fun readings(
        old: SQLiteDatabase,
        new: SupportSQLiteDatabase,
        way: Way,
        rows: List<ContentValues>,
    ): List<ContentValues> =
        stretches(rows, "t", ReadingRank.REACH.toMillis()).flatMap { (part, from, to) ->
            val sql = "SELECT t, source, mgdl FROM $READINGS WHERE t BETWEEN $from AND $to"
            val here = new.query(sql).use { all(it) }.mapNotNull(::reading)
            if (here.isEmpty()) return@flatMap part
            val had = way.read { ask(old, sql).use { all(it) } } ?: return@flatMap part
            val copied = had.mapNotNullTo(HashSet()) { r -> reading(r)?.let { it.t to it.source } }
            val since = TreeMap(here.filter { (it.t to it.source) !in copied }.groupBy { it.t.toEpochMilli() })
            if (since.isEmpty()) part else part.filterNot { r -> reading(r)?.let { isThere(it, since) } == true }
        }

    /** The entry [r] is a later version of one that is there: an older copy came back first. The contract's merge, as everywhere ([supersedes]). */
    private fun isLater(
        new: SupportSQLiteDatabase,
        r: ContentValues,
    ): Boolean {
        val later = entry(r)?.toRecord() ?: return false
        val there = new.query("SELECT * FROM $TREATMENTS WHERE id = ${DatabaseUtils.sqlEscapeString(later.treatment.id)}").use { all(it) }
        return there
            .firstOrNull()
            ?.let { entry(it) }
            ?.toRecord()
            ?.let { later.treatment.supersedes(it.treatment) } == true
    }

    private fun isThere(
        r: Reading,
        since: NavigableMap<Long, List<Reading>>,
    ): Boolean {
        val t = r.t.toEpochMilli()
        val slot = ReadingRank.SLOT.toMillis()
        val gap = ReadingRank.GAP.toMillis()

        fun other(near: NavigableMap<Long, List<Reading>>) = near.entries.firstOrNull { e -> e.value.any { it.source != r.source } }?.key
        if (since.subMap(t - slot, true, t + slot, true).values.any { at -> at.any { ReadingRank.same(it, r) } }) return true
        val before = other(since.subMap(t - gap, true, t, true).descendingMap()) ?: return false
        val after = other(since.subMap(t, true, t + gap, true)) ?: return false
        return after - before <= gap
    }

    /** As [readings], for the log: an entry imported or logged again since stands for one of the copy's, never for two ([HistoryImport.pairs]). */
    private fun entries(
        old: SQLiteDatabase,
        new: SupportSQLiteDatabase,
        way: Way,
        rows: List<ContentValues>,
        taking: MutableSet<String>,
    ): List<ContentValues> =
        stretches(rows, "at", HistoryImport.SAME_PUMP_ENTRY_S * 1000).flatMap { (part, from, to) ->
            fun has(id: String) = "SELECT 1 FROM $TREATMENTS WHERE id = ${DatabaseUtils.sqlEscapeString(id)}"
            val since =
                new
                    .query("SELECT * FROM $TREATMENTS WHERE at BETWEEN $from AND $to")
                    .use { all(it) }
                    .mapNotNull { entry(it)?.toRecord() }
                    .filter { it.treatment.id !in way.taken && it.treatment.id !in taking }
                    // can't be said: then it is the copy's, and no dose is left out for it
                    .filterNot { r -> way.read { ask(old, has(r.treatment.id)).use { it.moveToFirst() } } ?: true }
            if (since.isEmpty()) return@flatMap part
            val missing =
                part.mapNotNull { r ->
                    val e = entry(r)?.takeUnless { it.deleted || new.query(has(it.id)).use { c -> c.moveToFirst() } }
                    e?.toRecord()?.let { ImportEntry(it) to r }
                }
            val pairs = HistoryImport.pairs(since, missing.map { it.first })
            taking += pairs.values.map { it.treatment.id }
            val again = missing.filter { pairs[it.first] != null }.map { it.second }
            part.filterNot { r -> again.any { it === r } }
        }

    /** [rows] by their time in [column], parted where nothing is within [reach] of both sides; each with the time it reaches over. */
    private fun stretches(
        rows: List<ContentValues>,
        column: String,
        reach: Long,
    ): List<Triple<List<ContentValues>, Long, Long>> {
        val out = mutableListOf<MutableList<ContentValues>>()

        fun at(r: ContentValues) = r.getAsLong(column) ?: 0L
        for (r in rows.sortedBy(::at)) {
            if (out.isNotEmpty() && at(r) - at(out.last().last()) <= 2 * reach) out.last() += r else out += mutableListOf(r)
        }
        return out.map { Triple(it, at(it.first()) - reach, at(it.last()) + reach) }
    }

    // ---- rows

    private fun all(c: Cursor): List<ContentValues> = buildList { while (c.moveToNext()) add(row(c)) }

    private fun row(
        c: Cursor,
        from: Int = 0,
    ): ContentValues {
        val v = ContentValues(c.columnCount)
        for (i in from until c.columnCount) {
            val name = c.getColumnName(i)
            when (c.getType(i)) {
                Cursor.FIELD_TYPE_NULL -> v.putNull(name)
                Cursor.FIELD_TYPE_INTEGER -> v.put(name, c.getLong(i))
                Cursor.FIELD_TYPE_FLOAT -> v.put(name, c.getDouble(i))
                Cursor.FIELD_TYPE_BLOB -> v.put(name, c.getBlob(i))
                else -> v.put(name, c.getString(i))
            }
        }
        return v
    }

    /** null = damaged in a way SQLite doesn't see. */
    private fun reading(r: ContentValues): Reading? =
        ReadingEntity(
            t = r.getAsLong("t") ?: return null,
            source = r.getAsString("source") ?: return null,
            mgdl = r.getAsInteger("mgdl") ?: return null,
            rate = null,
        ).toReading()

    /** As [reading]. */
    private fun entry(r: ContentValues): TreatmentEntity? =
        TreatmentEntity(
            id = r.getAsString("id") ?: return null,
            kind = r.getAsString("kind") ?: return null,
            amount = r.getAsDouble("amount") ?: return null,
            at = r.getAsLong("at") ?: return null,
            note = r.getAsString("note") ?: return null,
            modifiedAt = r.getAsLong("modified_at") ?: return null,
            deleted = r.getAsLong("deleted") != 0L,
            origin = r.getAsString("origin") ?: return null,
            creator = r.getAsString("creator"),
            author = r.getAsString("author"),
            via = r.getAsString("via"),
            receivedAt = r.getAsLong("received_at"),
            delivery = r.getAsString("delivery") ?: return null,
            penJson = r.getAsString("pen_json"),
            importedFrom = r.getAsString("imported_from"),
        )

    private companion object {
        /**
         * With a handler of its own: Android's default one deletes a damaged file, and this is the only copy. Without the phone's
         * sorting, which Android keeps in a table of its own: that page damaged, it wouldn't open though every row can be read.
         */
        val HOW: SQLiteDatabase.OpenParams =
            SQLiteDatabase.OpenParams
                .Builder()
                .addOpenFlags(SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
                .setErrorHandler { }
                .build()

        /** A place the storage doesn't give is as good as damaged after so many tries: about a minute ([DamagedDatabase]'s waits). */
        const val TRIES = 6

        /** Bytes the rows never take: weeks of readings, and what the rest of the phone needs to go on. */
        const val LEAVE_FREE = 50L * 1024 * 1024

        /** Rows read and stored at once; a batch on a damaged page is read again one row at a time. */
        const val BATCH = 200

        /** The first step over rows that can't be read (a page holds more), and the gap between two rows that is looked into. */
        const val STEP = 32L
        const val ROWID = "salvage_rowid"
        const val READINGS = "readings"
        const val TREATMENTS = "treatments"

        /** Each pump source, and whether it is one that is read: those say so again at every start. */
        const val PUMPS = "pump_status"
        val RELAYED = SourceId.Relayed.map { it.id }
        val UNSENT = setOf(TreatmentDelivery.Pending.name, TreatmentDelivery.Failed.name)

        /** The senders of an entry that is read-only already. */
        val READ_ONLY = setOf(TreatmentRecord.FROM_NIGHTSCOUT, TreatmentRecord.FROM_CARELINK, TreatmentRecord.FROM_LINK)
    }
}

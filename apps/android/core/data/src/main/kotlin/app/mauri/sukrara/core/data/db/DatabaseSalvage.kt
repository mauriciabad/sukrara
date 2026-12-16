// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.db

import android.content.ContentValues
import android.database.Cursor
import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File

/**
 * Brings back what a damaged database still holds (#315): damage is usually a few pages, and the rest of the person's
 * history is readable. Each table is read by its rowid, a few rows at a time, stepping over what can't be read; every row
 * read goes into the new database unless it is there already.
 */
internal object DatabaseSalvage {
    /** Rows read and stored at once; a batch on a damaged page is read again one row at a time. */
    private const val BATCH = 200

    /** The first step over rows that can't be read (a page holds about this many); it doubles while they go on. */
    private const val STEP = 32L
    private const val MOST_STEP = 1L shl 24
    private const val ROWID = "salvage_rowid"

    /**
     * Every row of [damaged]'s [tables] that can still be read into [into]; how many were added. [damaged] stays.
     * [without] is asked in each transaction: the sources whose rows are left out, null = none is wanted any more (a
     * delete that marks first and then deletes never leaves a row behind).
     */
    fun into(
        damaged: File,
        into: SupportSQLiteDatabase,
        tables: List<String>,
        without: () -> Set<String>?,
    ): Int {
        // its own handler: Android's default one deletes a damaged file, and this is the only copy
        val params =
            SQLiteDatabase.OpenParams
                .Builder()
                .addOpenFlags(SQLiteDatabase.OPEN_READWRITE)
                .setErrorHandler { }
                .build()
        val old = runCatching { SQLiteDatabase.openDatabase(damaged, params) }.getOrNull() ?: return 0
        return old.use { tables.sumOf { table -> copy(it, into, table, without) } }
    }

    private fun copy(
        old: SQLiteDatabase,
        into: SupportSQLiteDatabase,
        table: String,
        without: () -> Set<String>?,
    ): Int {
        val last = read { old.rawQuery("SELECT max(rowid) FROM `$table`", null).use { if (it.moveToFirst()) it.getLong(0) else 0L } }
        // the end can't be read either: as far as rows keep coming
        val end = last ?: Long.MAX_VALUE
        var at = Long.MIN_VALUE
        var size = BATCH
        var step = STEP
        var added = 0
        while (at < end) {
            val rows = read { rows(old, table, at, size) }
            when {
                rows == null && size > 1 -> {
                    size = 1
                }

                rows == null -> {
                    if (last == null && step > MOST_STEP) return added
                    at = maxOf(at, 0L) + step
                    step *= 2
                }

                rows.isEmpty() -> {
                    return added
                }

                else -> {
                    added += store(into, table, rows.map { it.second }, without) ?: return added
                    at = rows.last().first
                    step = STEP
                    size = minOf(size * 2, BATCH)
                }
            }
        }
        return added
    }

    /** The next [size] rows after rowid [at] with their rowids. NOT INDEXED: a damaged index hides no readable table. */
    private fun rows(
        old: SQLiteDatabase,
        table: String,
        at: Long,
        size: Int,
    ): List<Pair<Long, ContentValues>> =
        old
            .rawQuery("SELECT rowid AS $ROWID, * FROM `$table` NOT INDEXED WHERE rowid > $at ORDER BY rowid LIMIT $size", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to row(c)) } }

    private fun store(
        into: SupportSQLiteDatabase,
        table: String,
        rows: List<ContentValues>,
        without: () -> Set<String>?,
    ): Int? {
        into.beginTransaction()
        try {
            val left = without() ?: return null
            val added =
                rows.filter { left.isEmpty() || it.getAsString("source") !in left }.count {
                    into.insert(table, SQLiteDatabase.CONFLICT_IGNORE, it) >=
                        0
                }
            into.setTransactionSuccessful()
            return added
        } finally {
            into.endTransaction()
        }
    }

    /** [block]'s value; null = a damaged page. */
    private fun <T> read(block: () -> T): T? =
        try {
            block()
        } catch (_: SQLException) {
            null
        } catch (_: IllegalStateException) {
            // the same, while the cursor's window was filled
            null
        }

    private fun row(c: Cursor): ContentValues {
        val v = ContentValues(c.columnCount)
        for (i in 1 until c.columnCount) {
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
}

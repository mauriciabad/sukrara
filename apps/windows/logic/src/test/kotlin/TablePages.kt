// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.io.File
import java.io.RandomAccessFile

/** The pages of [db]'s file that hold the rows of [table], in the rows' order: for tests that damage one of them. */
class TablePages(
    private val db: File,
    table: String,
) {
    private val root =
        BundledSQLiteDriver().open(db.path).use { c ->
            c.prepare("SELECT rootpage FROM sqlite_master WHERE type = 'table' AND name = '$table'").use {
                check(it.step()) { "no table $table" }
                it.getLong(0).toInt()
            }
        }

    val leaves: List<Int> = RandomAccessFile(db, "r").use { f -> below(f, root) }

    private fun below(f: RandomAccessFile, page: Int): List<Int> {
        val start = at(page)
        f.seek(start)
        if (f.read() == LEAF) return listOf(page)
        f.seek(start + 3)
        val count = f.readUnsignedShort()
        val left =
            (0 until count).map { i ->
                f.seek(start + 12 + 2 * i)
                val cell = f.readUnsignedShort()
                f.seek(start + cell)
                f.readInt()
            }
        f.seek(start + 8)
        return (left + f.readInt()).flatMap { below(f, it) }
    }

    /** How many rows [leaf] holds. */
    fun rows(leaf: Int): Int =
        RandomAccessFile(db, "r").use { f ->
            f.seek(at(leaf) + 3)
            f.readUnsignedShort()
        }

    fun read(page: Int): ByteArray =
        RandomAccessFile(db, "r").use { f ->
            f.seek(at(page))
            ByteArray(SIZE).also(f::readFully)
        }

    fun write(
        page: Int,
        bytes: ByteArray = ByteArray(SIZE) { 0x5a },
    ) = RandomAccessFile(db, "rw").use { f ->
        f.seek(at(page))
        f.write(bytes)
    }

    companion object {
        const val SIZE = 4_096
        private const val LEAF = 13

        fun at(page: Int) = (page - 1L) * SIZE
    }
}

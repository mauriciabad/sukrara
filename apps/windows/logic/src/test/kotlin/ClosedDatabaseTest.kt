// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import androidx.sqlite.SQLiteException
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * A database is closed while its readers are still at it, as one person's history gives way to another's: they are told, and the process goes
 * on. Without a turn for each, SQLite itself ends it (the heap is corrupt), and that is the process with the alerts.
 */
class ClosedDatabaseTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun closedUnderItsReaders() {
        val driver = Noticing(BundledSQLiteDriver()) { error("nothing is damaged") }
        val file = folder.newFile("made-up.db").path
        driver.open(file).use { c ->
            c.execSQL("CREATE TABLE made_up (t INTEGER PRIMARY KEY, mgdl INTEGER, said TEXT)")
            c.execSQL("WITH RECURSIVE n(x) AS (SELECT 1 UNION ALL SELECT x + 1 FROM n WHERE x < 5000) INSERT INTO made_up SELECT x, x % 300, 'a word' || x FROM n")
        }
        val told = ConcurrentLinkedQueue<String>()
        val rows = AtomicLong()
        repeat(150) { round ->
            // as Room has them: a connection for each reader
            val connections = List(3) { driver.open(file) }
            val readers =
                connections.map { c ->
                    thread {
                        try {
                            while (true) {
                                c.prepare("SELECT t, mgdl, said FROM made_up WHERE t > ?").use { s ->
                                    s.bindLong(1, 2_500)
                                    while (s.step()) if (s.getText(2).isNotEmpty() && s.getLong(1) >= 0) rows.incrementAndGet()
                                }
                            }
                        } catch (e: SQLiteException) {
                            told += e.message.orEmpty()
                        }
                    }
                }
            Thread.sleep(round % 12L)
            connections.forEach { it.close() }
            readers.forEach { it.join(20_000) }
            assertTrue("a reader goes on after the close", readers.none { it.isAlive })
            // closed is closed, and once more is nothing
            for (c in connections) {
                c.close()
                assertThrows(SQLiteException::class.java) { c.prepare("SELECT 1") }
            }
        }
        assertTrue("nobody read anything", rows.get() > 0)
        assertEquals("told so, each of them", setOf("Error code: 21, message: the database is closed"), told.toSet())
        assertEquals(450, told.size)
    }
}

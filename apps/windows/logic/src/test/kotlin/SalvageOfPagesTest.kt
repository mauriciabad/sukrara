// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteException
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import app.mauri.sukrara.core.data.DataModule
import app.mauri.sukrara.core.data.Retention
import app.mauri.sukrara.core.data.db.SukraraDatabase
import app.mauri.sukrara.core.model.DefaultDispatchers
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SystemClock
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.time.Instant
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What comes back out of a damaged history when SQLite sees nothing wrong with it, and when another program has some or all of it locked. */
class SalvageOfPagesTest {
    @get:Rule val folder = TemporaryFolder()

    private fun storage(dir: File) = DesktopStorage(dir) { error(it) }

    private fun data(dir: File, storage: DesktopStorage = storage(dir)) =
        DataModule(storage, "test", DefaultDispatchers, SystemClock, Retention(), DesktopSecretBox(File(dir, "keys"), KeyLock.None)) { true }

    private val first = Instant.now().epochSecond / 60 * 60 - ROWS * 60L

    /** A history of [ROWS] readings, one a minute from [first] on, that nobody has open. */
    private val whole: File by lazy {
        val dir = folder.newFolder()
        runBlocking {
            data(dir).run {
                readings.upsert((0 until ROWS).map { Reading(Instant.ofEpochSecond(first + it * 60), 100, null, SourceId.LibreLinkUp) })
                database.close()
            }
        }
        File(dir, "histories/1/${SukraraDatabase.FILE}")
    }

    private var made = 0

    private fun damaged(change: (File) -> Unit) = File(folder.root, "copy-${++made}.db").also { whole.copyTo(it); change(it) }

    /** The rows (0 = the oldest) that came back out of [copy]. */
    private fun back(copy: File): Set<Int> =
        runBlocking {
            val dir = folder.newFolder()
            val storage = storage(dir)
            data(dir, storage).run {
                withTimeout(60_000) { storage.salvage(copy, database, TABLES) { emptySet() } }
                rows().also { database.close() }
            }
        }

    private suspend fun DataModule.rows() =
        readings.range(Instant.EPOCH, Instant.now().plusSeconds(60)).map { ((it.t.epochSecond - first) / 60).toInt() }.toSet()

    /** The rows of each leaf, in order. */
    private fun TablePages.held(): List<IntRange> {
        var from = 0
        return leaves.map { leaf -> (from until from + rows(leaf)).also { from += rows(leaf) } }
    }

    /**
     * A write that landed in the wrong place: a page of the readings lies over another one of them. Only the rows that were there are gone, and it
     * ends: read in order, SQLite would go on from the wrong rows, past thousands of others, or round for ever.
     */
    @Test fun aPageOfTheTableInAnothersPlace() {
        val pages = TablePages(whole, "readings")
        val held = pages.held()
        val last = held.lastIndex
        assertTrue("${held.size} pages", last > 40)
        val random = Random(355)
        val some = List(24) { random.nextInt(last + 1) to random.nextInt(last + 1) }.filter { it.first != it.second }
        for ((from, over) in some + listOf(last to 0, 0 to last, last - 1 to last, last to last - 1, 20 to 21, 21 to 20, 1 to 0, 0 to 1)) {
            val copy = damaged { TablePages(it, "readings").write(pages.leaves[over], pages.read(pages.leaves[from])) }
            assertEquals("page $from over $over of ${held.size}", (0 until ROWS).toSet() - held[over].toSet(), back(copy))
        }
    }

    /** Rows that were deleted leave gaps that look like it, small ones and wide ones. */
    @Test fun gapsAreNoDamage() {
        val copy =
            damaged {
                BundledSQLiteDriver().open(it.path).use { c -> c.execSQL("DELETE FROM readings WHERE rowid <= 900 OR rowid % 7 = 0 OR rowid % 1000 > 600 OR rowid BETWEEN 3000 AND 5000") }
            }
        val there = (1..ROWS).filterNot { it <= 900 || it % 7 == 0 || it % 1_000 > 600 || it in 3_000..5_000 }.map { it - 1 }.toSet()
        assertEquals(there, back(copy))
    }

    /** A page that SQLite can't read costs the rows on it, and none beside them. */
    @Test fun aDamagedPageCostsItsRows() {
        val pages = TablePages(whole, "readings")
        val held = pages.held()
        for (over in listOf(0, 1, 30, held.lastIndex)) {
            val copy = damaged { TablePages(it, "readings").write(pages.leaves[over]) }
            assertEquals("page $over", (0 until ROWS).toSet() - held[over].toSet(), back(copy))
        }
    }

    /** The first page tells SQLite that it is a database: with it gone nothing can be read, and that is soon known. */
    @Test fun withoutItsFirstPageThereIsNothing() =
        runBlocking {
            val dir = folder.newFolder()
            val history = File(dir, "histories/1/${SukraraDatabase.FILE}")
            history.parentFile.mkdirs()
            whole.copyTo(history)
            RandomAccessFile(history, "rw").use { f -> f.write(ByteArray(TablePages.SIZE) { 0x5a }) }
            data(dir).run {
                assertEquals(emptySet<Int>(), rows())
                readings.upsert(listOf(Reading(Instant.ofEpochSecond(first), 100, null, SourceId.LibreLinkUp)))
                fun done() = history.parentFile.listFiles().orEmpty().firstOrNull { it.name.endsWith("-owed-done") }?.readText()
                withTimeout(20_000) { while (done() == null) delay(50) }
                assertEquals("+0", done())
                assertEquals(setOf(0), rows())
                database.close()
            }
        }

    /** SQLite says more than the kind of an error: what is damaged is so all the same, and what can't be read just now isn't. */
    @Test fun whatSQLiteSaysOfIt() {
        fun damages(said: String): Boolean {
            var damaged = false
            val driver =
                object : SQLiteDriver {
                    override fun open(fileName: String): SQLiteConnection = throw SQLiteException(said)
                }
            assertThrows(SQLiteException::class.java) { Noticing(driver) { damaged = true }.open("made-up") }
            return damaged
        }
        for (code in listOf(11, 26, 267, 523, 779)) {
            assertTrue("$code", damages("Error code: $code, message: made up"))
            assertTrue("$code", damages("Error code: $code"))
        }
        for (code in listOf(1, 5, 10, 13, 14, 266, 522)) assertFalse("$code", damages("Error code: $code, message: made up"))
        assertFalse(damages("made up"))
    }

    private fun locked(copy: File, from: Long = 0, size: Long = copy.length()) =
        FileChannel.open(copy.toPath(), StandardOpenOption.READ, StandardOpenOption.WRITE).apply { lock(from, size, false) }

    /**
     * A backup that has a copy locked for longer than the tries for a broken disk take: nothing of it could be read, which is no copy with nothing
     * in it. It is owed for as long as it takes, and what it took isn't counted for another copy.
     */
    @Test fun aCopyThatIsLockedIsNeverDoneWith() =
        runBlocking {
            assumeTrue(System.getProperty("os.name").startsWith("Windows"))
            val dir = folder.newFolder()
            val storage = storage(dir)
            data(dir, storage).run {
                suspend fun salvage(copy: File) = runCatching { storage.salvage(copy, database, TABLES) { emptySet() } }.getOrNull()
                val copy = damaged { }
                val another = damaged { }
                locked(copy).use { repeat(7) { assertEquals("try $it", null, salvage(copy)) } }
                val page = TablePages(whole, "readings").leaves[10]
                locked(another, TablePages.at(page), TablePages.SIZE.toLong()).use { assertEquals("the other one's first try", null, salvage(another)) }
                assertEquals(ROWS, salvage(another))
                assertEquals(ROWS, salvage(copy))
                database.close()
            }
        }

    /** The backup lets go in the middle of the look that would pass over what it has: what was passed over by then comes with the next look. */
    @Test fun lettingGoInTheMiddleOfALookLosesNothing() =
        runBlocking {
            assumeTrue(System.getProperty("os.name").startsWith("Windows"))
            val dir = folder.newFolder()
            val storage = storage(dir)
            data(dir, storage).run {
                suspend fun salvage(copy: File) = runCatching { storage.salvage(copy, database, TABLES) { emptySet() } }.getOrNull()
                val copy = damaged { }
                val pages = TablePages(copy, "readings").leaves
                // all but the first page: it is a database, and none of its rows can be read
                val lock = locked(copy, TablePages.at(2), copy.length())
                repeat(5) { assertEquals("try $it", null, salvage(copy)) }
                val backup = thread { Thread.sleep(4_000); lock.close() }
                assertEquals("${pages.size} pages", ROWS, salvage(copy))
                backup.join()
                assertEquals((0 until ROWS).toSet(), rows())
                database.close()
            }
        }

    /** It lets go at the very end of the last look, after what it had was passed over once more: that is seen, and looked at again. */
    @Test fun lettingGoAtTheEndOfTheLastLookLosesNothing() =
        runBlocking {
            assumeTrue(System.getProperty("os.name").startsWith("Windows"))
            val page = TablePages.at(TablePages(whole, "readings").leaves[10])

            /** How many batches come once the tries are over, and what is here then; the lock goes with batch [goes]. */
            suspend fun batches(goes: Int): Pair<Int, Set<Int>> {
                val dir = folder.newFolder()
                val storage = storage(dir)
                val copy = damaged { }
                var asked = 0
                return data(dir, storage).run {
                    locked(copy, page, TablePages.SIZE.toLong()).use { lock ->
                        while (runCatching { asked = 0; storage.salvage(copy, database, TABLES) { if (++asked == goes) lock.close(); emptySet() } }.isFailure) Unit
                    }
                    (asked to rows()).also { database.close() }
                }
            }
            val (all, without) = batches(goes = 0)
            assertTrue("$all batches, ${without.size} rows", all > 2 && without.size < ROWS)
            assertEquals((0 until ROWS).toSet(), batches(goes = all).second)
        }

    /** Deleted between two looks: nothing is made anew under its name. */
    @Test fun aCopyThatGoesStaysGone() =
        runBlocking {
            val dir = folder.newFolder()
            val storage = storage(dir)
            data(dir, storage).run {
                val copy = damaged { }
                assertTrue(copy.delete())
                assertEquals(0, storage.salvage(copy, database, TABLES) { emptySet() })
                assertFalse(copy.exists())
                database.close()
            }
        }

    /** A disk that is broken in one place, here the first of all: after some tries the rest comes back without it. */
    @Test fun aPlaceThatIsNeverReadIsPassedOver() =
        runBlocking {
            assumeTrue(System.getProperty("os.name").startsWith("Windows"))
            val pages = TablePages(whole, "readings")
            for (over in listOf(0, 10)) {
                val dir = folder.newFolder()
                val storage = storage(dir)
                data(dir, storage).run {
                    val copy = damaged { }
                    locked(copy, TablePages.at(pages.leaves[over]), TablePages.SIZE.toLong()).use {
                        val tries = (1..20).first { runCatching { storage.salvage(copy, database, TABLES) { emptySet() } }.isSuccess }
                        assertEquals("tries", 6, tries)
                    }
                    assertEquals("page $over", (0 until ROWS).toSet() - pages.held()[over].toSet(), rows())
                    database.close()
                }
            }
        }

    private companion object {
        const val ROWS = 9_000
        val TABLES = listOf("readings")
    }
}

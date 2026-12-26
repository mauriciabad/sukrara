// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseLockedException
import android.database.sqlite.SQLiteDiskIOException
import android.database.sqlite.SQLiteFullException
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.db.DatabaseSalvage
import app.mauri.sukrara.core.data.db.PumpDatabase
import app.mauri.sukrara.core.data.db.SukraraDatabase
import app.mauri.sukrara.core.model.DispatcherProvider
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpPerson
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.model.storage.TreatmentDelivery
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.FakeClock
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.RandomAccessFile
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * A damaged history's rows are owed until Sukrara really went through its copy: what only fails for a moment (the copy
 * can't be opened, is held, the storage doesn't give a page, the phone is full, Sukrara ended) is tried again, in the same
 * run and at the next start. What came in or was deleted meanwhile stays as it is.
 */
@RunWith(RobolectricTestRunner::class)
class SalvageTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val clock = FakeClock()
    private val file = context.getDatabasePath(SukraraDatabase.FILE)
    private val pumpFile = context.getDatabasePath(PumpDatabase.FILE)
    private val runs = mutableListOf<Run>()

    /** One run of the app, until [end]. */
    private inner class Run {
        private val threads = Executors.newFixedThreadPool(8)
        private val dispatcher = threads.asCoroutineDispatcher()
        val data =
            DataModule(
                context,
                "test",
                object : DispatcherProvider {
                    override val main = dispatcher
                    override val default = dispatcher
                    override val io = dispatcher
                },
                clock,
                secretBox = SoftwareSecretBox(),
            )

        init {
            runs += this
        }

        /** The process is gone, whatever it was at. */
        fun end() {
            if (threads.isShutdown) return
            threads.shutdownNow()
            threads.awaitTermination(30, TimeUnit.SECONDS)
            data.database.close()
            data.pumpDatabase.close()
        }

        suspend fun readings() = data.readings.range(Instant.EPOCH, clock.now().plusSeconds(3600))

        suspend fun entries() = data.treatments.changedSince(Instant.EPOCH).associateBy { it.treatment.id }

        suspend fun back() = withTimeout(40_000) { data.historyBroughtBack.first() }

        fun sql(vararg statements: String) = statements.forEach(data.database.openHelper.writableDatabase::execSQL)
    }

    @After
    fun close() = runs.forEach { it.end() }

    private fun ms(minutesAgo: Long) = clock.now().toEpochMilli() - minutesAgo * 60_000

    /** [count] readings, one each [every] minutes back from [from] minutes ago. */
    private fun readings(
        count: Int,
        source: String = "libre3",
        from: Long = 0,
        every: Long = 1,
    ) = "INSERT INTO readings (t, source, mgdl) WITH RECURSIVE n(i) AS (SELECT ${count - 1} UNION ALL SELECT i - 1 FROM n WHERE i > 0) " +
        "SELECT ${ms(from)} - i * ${every * 60_000}, '$source', 100 + i % 50 FROM n"

    private fun carbs(
        id: String,
        minutesAgo: Long,
        grams: Double,
    ) = Instant.ofEpochMilli(ms(minutesAgo)).let { at ->
        TreatmentRecord(Treatment(id, TreatmentKind.Carbs, grams, at, modifiedAt = at, origin = TreatmentOrigin.Phone))
    }

    /** A history filled by [fill], set aside as an earlier run left it, under [name]. */
    private fun copy(
        name: String = ".corrupt-1-owed",
        fill: suspend (Run) -> Unit,
    ): File =
        runBlocking {
            val run = Run()
            fill(run)
            for (db in listOfNotNull(run.data.database, run.data.pumpDatabase.takeIf { pumpFile.exists() })) {
                db.openHelper.writableDatabase
                    .query("PRAGMA wal_checkpoint(TRUNCATE)")
                    .use { it.moveToFirst() }
            }
            run.end()
            if (pumpFile.exists()) assertTrue(pumpFile.renameTo(File(pumpFile.path + name)))
            File(file.path + name).also { assertTrue(file.renameTo(it)) }
        }

    /** Nobody may open it, as when there are no file handles left. */
    private fun File.shut(yes: Boolean) {
        setReadable(!yes)
        setWritable(!yes)
    }

    private fun done(copy: File) = File(copy.path + "-done")

    private fun RoomDatabase.count(table: String) =
        openHelper.writableDatabase.query("SELECT count(*) FROM $table").use {
            it.moveToFirst()
            it.getInt(0)
        }

    /** The database takes no more than [pages] more, as on a full phone (SQLite says the same: SQLITE_FULL); null = there is room again. */
    private fun RoomDatabase.full(pages: Int?) =
        openHelper.writableDatabase.run {
            // in a transaction: on the connection that writes
            beginTransaction()
            try {
                val now =
                    query("PRAGMA page_count").use {
                        it.moveToFirst()
                        it.getInt(0)
                    }
                query("PRAGMA max_page_count = ${pages?.let { now + it } ?: 1_000_000}").use { it.moveToFirst() }
                setTransactionSuccessful()
            } finally {
                endTransaction()
            }
        }

    // ---- can't be opened

    @Test
    fun `a copy that can't be opened for a moment comes back in the same run`() =
        runBlocking {
            val copy = copy { it.sql(readings(1_000)) }
            copy.shut(true)
            val run = Run()
            run.data.ready()
            delay(TRIED)
            assertEquals(0, run.data.database.count("readings"))
            assertFalse("still owed", done(copy).exists())
            copy.shut(false)
            run.back()
            assertEquals(1_000, run.readings().size)
            assertEquals("+1000", done(copy).readText())
        }

    @Test
    fun `a copy that couldn't be opened in one run comes back at the next start`() =
        runBlocking {
            val copy = copy { it.sql(readings(1_000)) }
            copy.shut(true)
            Run().run {
                data.ready()
                delay(TRIED)
                end()
            }
            copy.shut(false)
            val run = Run()
            run.data.ready()
            run.back()
            assertEquals(1_000, run.readings().size)
        }

    // ---- held by somebody else

    private fun hold(copy: File) = SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READWRITE).apply { beginTransaction() }

    private fun SQLiteDatabase.letGo() {
        endTransaction()
        close()
    }

    @Test
    fun `a copy that is held as it is opened comes back in the same run`() =
        runBlocking {
            val copy = copy { it.sql(readings(1_000)) }
            val holder = hold(copy)
            val run = Run()
            run.data.ready()
            delay(TRIED + BUSY)
            holder.letGo()
            run.back()
            assertEquals(1_000, run.readings().size)
        }

    /** Somebody takes the copy after its first rows (made up: Android waits two minutes for them). [next]: tried again by the next run. */
    private fun heldInTheMiddle(next: Boolean) =
        runBlocking {
            val copy = copy { it.sql(readings(2_000)) }
            val run = Run()
            var held = false
            val salvage =
                DatabaseSalvage { db, sql ->
                    if (held && "rowid >=" in sql) throw SQLiteDatabaseLockedException("database is locked (code 5 SQLITE_BUSY)")
                    db.rawQuery(sql, null)
                }

            // each time after the first rows it stores
            fun salvage(): Result<Int> {
                held = false
                return runCatching { salvage.into(copy, run.data.database, listOf("readings")) { emptySet<String>().also { held = true } } }
            }
            assertTrue("not done", salvage().isFailure)
            assertTrue("what was read is there", run.data.database.count("readings") in 1 until 2_000)
            if (next) {
                run.end()
                val after = Run()
                after.data.ready()
                after.back()
                assertEquals(2_000, after.readings().size)
            } else {
                val tries = 1 + (1..20).first { salvage().isSuccess }
                assertEquals("each try goes on where the last one ended", 11, tries)
                assertEquals(2_000, run.readings().size)
            }
        }

    @Test
    fun `a copy that is held while it is read is read on in the same run`() = heldInTheMiddle(next = false)

    @Test
    fun `a copy that is held while it is read is read again at the next start`() = heldInTheMiddle(next = true)

    // ---- a page the storage doesn't give

    /** Storage that doesn't give the rows [from]..[to] while [on]. */
    private class Storage(
        val from: Long,
        val to: Long,
    ) {
        var on = true

        fun ask(
            db: SQLiteDatabase,
            sql: String,
        ): Cursor {
            val first =
                Regex("rowid >= (-?\\d+)")
                    .find(sql)
                    ?.groupValues
                    ?.get(1)
                    ?.toLong() ?: return db.rawQuery(sql, null)
            val most = Regex("LIMIT (\\d+)").find(sql)!!.groupValues[1].toLong()
            if (on && first <= to &&
                maxOf(first, 1) + most > from
            ) {
                throw SQLiteDiskIOException("disk I/O error (code 266 SQLITE_IOERR_READ)")
            }
            return db.rawQuery(sql, null)
        }
    }

    @Test
    fun `a place the storage doesn't give keeps nothing else back, and comes once it does`() =
        runBlocking {
            val copy = copy { it.sql(readings(3_000)) }
            val run = Run()
            val storage = Storage(1_001, 1_100)
            val salvage = DatabaseSalvage(ask = storage::ask)
            assertTrue(runCatching { salvage.into(copy, run.data.database, listOf("readings")) { emptySet() } }.isFailure)
            assertEquals("everything else is back at once", 2_900, run.readings().size)
            storage.on = false
            assertEquals(3_000, salvage.into(copy, run.data.database, listOf("readings")) { emptySet() })
            assertEquals(3_000, run.readings().size)
        }

    @Test
    fun `a place the storage didn't give in one run comes at the next start`() =
        runBlocking {
            val copy = copy { it.sql(readings(3_000)) }
            Run().run {
                assertTrue(
                    runCatching {
                        DatabaseSalvage(ask = Storage(1_001, 1_100)::ask).into(copy, data.database, listOf("readings")) { emptySet() }
                    }.isFailure,
                )
                end()
            }
            val run = Run()
            run.data.ready()
            run.back()
            assertEquals(3_000, run.readings().size)
            assertEquals("all it could read, also what was there already", "+3000", done(copy).readText())
        }

    @Test
    fun `a place the storage never gives is passed over after some tries`() =
        runBlocking {
            val copy = copy { it.sql(readings(3_000)) }
            val run = Run()
            val salvage = DatabaseSalvage(ask = Storage(1_001, 1_100)::ask)
            assertEquals(
                6,
                (1..20).first { runCatching { salvage.into(copy, run.data.database, listOf("readings")) { emptySet() } }.isSuccess },
            )
            assertEquals(2_900, run.readings().size)
        }

    @Test
    fun `storage that gives nothing at all is never taken for a copy with nothing in it`() =
        runBlocking {
            val copy = copy { it.sql(readings(3_000)) }
            val run = Run()
            val storage = Storage(0, Long.MAX_VALUE)
            val salvage = DatabaseSalvage(ask = storage::ask)
            repeat(20) { assertTrue(runCatching { salvage.into(copy, run.data.database, listOf("readings")) { emptySet() } }.isFailure) }
            storage.on = false
            assertEquals(3_000, salvage.into(copy, run.data.database, listOf("readings")) { emptySet() })
        }

    // ---- a full phone, an end in the middle

    @Test
    fun `a phone that is full while the rows come back gets the rest once there is room`() =
        runBlocking {
            val copy = copy { it.sql(readings(20_000)) }
            val run = Run()
            run.data.database.full(100)
            run.data.ready()
            delay(2 * TRIED)
            assertTrue("a part is there", run.data.database.count("readings") in 1 until 20_000)
            assertFalse("the rest is owed", done(copy).exists())
            run.data.database.full(null)
            run.back()
            assertEquals(20_000, run.readings().size)
            assertEquals("+20000", done(copy).readText())
        }

    @Test
    fun `a phone that was full while the rows came back gets the rest at the next start`() =
        runBlocking {
            val copy = copy { it.sql(readings(20_000)) }
            Run().run {
                data.database.full(100)
                data.ready()
                delay(2 * TRIED)
                end()
            }
            val run = Run()
            run.data.ready()
            run.back()
            assertEquals(20_000, run.readings().size)
            assertEquals("+20000", done(copy).readText())
        }

    @Test
    fun `the rows never take the last free space, which what comes in now needs`() =
        runBlocking {
            val copy = copy { it.sql(readings(1_000)) }
            val run = Run()
            // a megabyte goes each time it is asked for: before the first rows, and with every batch
            var free = 53L * 1024 * 1024
            val salvage = DatabaseSalvage(free = { free.also { free -= 1024 * 1024 } })

            fun salvage() = runCatching { salvage.into(copy, run.data.database, listOf("readings")) { emptySet() } }
            assertTrue("tried again later", salvage().exceptionOrNull() is SQLiteFullException)
            assertEquals("until 50 MB are left", 600, run.readings().size)
            assertTrue(salvage().isFailure)
            assertEquals(600, run.readings().size)
            free = 1L shl 30
            assertEquals(1_000, salvage().getOrThrow())
            assertEquals(1_000, run.readings().size)
        }

    @Test
    fun `a run that ended in the middle is gone on with, and what is said counts all of it`() =
        runBlocking {
            val copy = copy { it.sql(readings(20_000)) }
            Run().run {
                var asked = 0
                assertTrue(
                    runCatching {
                        AndroidStorage(context).salvage(copy, data.database, listOf("readings")) {
                            check(++asked < 30) { "the process is gone" }
                            emptySet()
                        }
                    }.isFailure,
                )
                assertEquals(29 * 200, data.database.count("readings"))
                end()
            }
            assertFalse(done(copy).exists())
            val run = Run()
            run.data.ready()
            run.back()
            assertEquals(20_000, run.readings().size)
            assertEquals(
                20_000,
                run.data.corruption.files.value
                    .single()
                    .broughtBack,
            )
        }

    // ---- Got it, while the rows are owed

    @Test
    fun `Got it while the rows are owed stops nothing, and is not asked again`() =
        runBlocking {
            val copy = copy { it.sql(readings(1_000)) }
            copy.shut(true)
            val run = Run()
            run.data.ready()
            delay(TRIED)
            run.data.corruption.acknowledge(
                run.data.corruption.files.value
                    .single(),
            )
            val seen = File(file.path + ".seen-1-owed")
            assertTrue(seen.exists())
            seen.shut(false)
            run.back()
            assertEquals(1_000, run.readings().size)
            assertEquals(listOf("sukrara.db.seen-1-owed", "sukrara.db.seen-1-owed-done"), copies())
            run.end()
            Run().run {
                data.ready()
                assertEquals(emptyList<CorruptFile>(), data.corruption.files.value)
            }
        }

    /** The copy has another name from then on, and is read on. */
    @Test
    fun `Got it while the rows are coming back stops nothing either`() =
        runBlocking {
            val copy = copy { it.sql(readings(40_000)) }
            val run = Run()
            var asked = 0
            val salvage =
                DatabaseSalvage { db, sql ->
                    // at the 20th batch
                    if ("rowid >=" in sql && ++asked == 20) copy.renameTo(File(file.path + ".seen-1-owed"))
                    db.rawQuery(sql, null)
                }
            assertEquals(40_000, salvage.into(copy, run.data.database, listOf("readings")) { emptySet() })
            assertEquals(40_000, run.readings().size)
        }

    private fun copies() =
        file.parentFile!!
            .list()!!
            .filter { ".corrupt-" in it || ".seen-" in it }
            .sorted()

    // ---- the phones where it happened already

    /**
     * What 0.25.0 to 0.28.4 left when the copy couldn't be opened: *done*, nothing brought back ([said]), and everything still in it. The
     * phone followed somebody then: every way to get rid of their history but *Keep it* deleted the copy too, so all of it is wanted.
     */
    private fun earlier(
        mark: String,
        said: String,
    ) = runBlocking {
        val copy =
            copy(".$mark-1-owed") { run ->
                run.sql(
                    readings(2_000, from = 1_000),
                    readings(50, "import-libreview", from = 10_000, every = 15),
                    readings(50, "relay", from = 20_000),
                )
                val theirs = carbs("theirs", 2_100, 30.0).copy(creator = "w", author = "w", via = "relay.example")
                val entries =
                    listOf(
                        carbs("mine", 2_000, 10.0),
                        carbs("second", 1_999, 10.0),
                        carbs("same", 1_900, 5.0),
                        carbs("gone", 1_800, 20.0),
                        theirs,
                    )
                entries.forEach { run.data.treatments.replace(it) }
            }
        done(copy).writeText(said)
        // the months since
        val since = Run()
        since.sql(readings(500), readings(20, "import-libreview", from = 1_100, every = 15))
        val before = since.readings().toSet()
        val meanwhile =
            listOf(
                // the first of two alike, imported again after they were gone
                carbs("import", 2_000, 10.0).copy(importedFrom = ImportSource.Tidepool),
                carbs("same", 1_900, 7.0),
                // imported again and deleted by the person
                carbs("gone-import", 1_800, 20.0)
                    .copy(importedFrom = ImportSource.Tidepool)
                    .let { it.copy(treatment = it.treatment.copy(deleted = true)) },
            )
        meanwhile.forEach { since.data.treatments.replace(it) }
        since.end()

        val run = Run()
        run.data.ready()
        run.back()
        val now = run.readings()
        assertTrue("what came in since stays as it is", now.toSet().containsAll(before))
        val own = now.filter { it.source == SourceId.Libre3 && it.t <= Instant.ofEpochMilli(ms(1_000)) }
        // each of the 20 imported since says four or five of its minutes
        assertTrue("its own minutes are back: ${own.size}", own.size in 1_900 until 1_920)
        val imported = before.filter { it.source.id == "import-libreview" }
        assertTrue("none twice", own.none { o -> imported.any { Duration.between(o.t, it.t).abs() <= Duration.ofMinutes(2) } })
        assertEquals("what it had imported itself", 70, now.count { it.source.id == "import-libreview" })
        assertEquals("and what a link had sent", 50, now.count { it.source == SourceId.Relay })
        val entries = run.entries()
        assertEquals(setOf("import", "second", "same", "gone-import", "theirs"), entries.keys)
        assertEquals("perhaps they were left since", TreatmentRecord.FROM_LINK, entries.getValue("theirs").via)
        assertEquals("this phone's own", null, entries.getValue("second").via)
        assertEquals("changed since", 7.0, entries.getValue("same").treatment.amount, 0.0)
        assertTrue(entries.getValue("gone-import").treatment.deleted)
        assertTrue(done(copy).readText().toInt() > 2_000)

        // once: what goes after that stays gone
        run.sql("DELETE FROM readings WHERE source = 'libre3' AND t <= ${ms(1_000)}")
        run.end()
        Run().run {
            data.ready()
            delay(2 * TRIED)
            assertEquals(620, readings().size)
        }
    }

    @Test
    fun `a copy that earlier versions gave up on comes back at the first start`() = earlier("corrupt", "0")

    @Test
    fun `also one the person was told of`() = earlier("seen", "0")

    @Test
    fun `also where the phone was too full to note it`() = earlier("corrupt", "")

    /** 0.25.0 to 0.28.4 took whatever failed for damage and stepped over more of it than there was: half a history could stay in the file. */
    @Test
    fun `a copy that earlier versions brought back in part gives the rest`() =
        runBlocking {
            val entries = listOf(carbs("kept", 400, 10.0), carbs("deleted since", 300, 10.0), carbs("left behind", 200, 10.0))
            val copy =
                copy {
                    it.sql(readings(3_000))
                    entries.forEach { e -> it.data.treatments.replace(e) }
                }
            done(copy).writeText("1002")
            Run().run {
                sql(readings(1_000))
                data.treatments.replace(entries[0])
                data.treatments.replace(
                    entries[1].let { it.copy(treatment = it.treatment.copy(deleted = true, modifiedAt = clock.now())) },
                )
                end()
            }
            val run = Run()
            run.data.ready()
            assertEquals(
                "what is known until then",
                1_002,
                run.data.corruption.files.value
                    .single()
                    .broughtBack,
            )
            run.back()
            assertEquals(3_000, run.readings().size)
            assertEquals(
                mapOf("kept" to false, "deleted since" to true, "left behind" to false),
                run.entries().mapValues {
                    it.value.treatment.deleted
                },
            )
            assertEquals("+3003", done(copy).readText())
        }

    /** The sources that are read attach themselves at each start; what the copy says of it is months old. */
    @Test
    fun `a pump that was changed since doesn't come back as one that is read`() =
        runBlocking {
            copy {
                it.sql(readings(10))
                it.data.pumpStore.attach(pump("minimed"))
            }
            val copy = File(pumpFile.path + ".corrupt-1-owed")
            done(copy).writeText("0")
            Run().run {
                data.pumpStore.attach(pump("medtrum"))
                end()
            }
            val run = Run()
            run.data.ready()
            withTimeout(20_000) { while (done(copy).readText() == "0") delay(20) }
            assertTrue("its rows are back", run.data.pumpStore.rows("minimed") != null)
            assertEquals(
                listOf("medtrum"),
                run.data.pumpStore
                    .attached()
                    .map { it.id },
            )
        }

    private fun pump(id: String) =
        PumpSourceInfo(id, "minimed_780g", PumpAlgorithm.Pump, PumpCaps(false, true, true, false, true, true), PumpRank.PhoneApp, 300, 0)

    @Test
    fun `everything a follower was sent comes back out of a copy that earlier versions gave up on`() =
        runBlocking {
            val sent =
                carbs("theirs", 500, 30.0).copy(creator = "w", author = "w", via = "relay.example", delivery = TreatmentDelivery.Delivered)
            val copy =
                copy {
                    it.sql(readings(3_000, "relay"), readings(100, "nearby", from = 4_000))
                    it.data.treatments.replace(sent)
                }
            done(copy).writeText("0")
            val run = Run()
            run.data.ready()
            run.back()
            assertEquals(3_100, run.readings().size)
            assertEquals(mapOf("theirs" to sent.copy(via = TreatmentRecord.FROM_LINK)), run.entries())
            assertEquals("+3101", done(copy).readText())
        }

    /** The readings are nearly all of the file, so the damaged page is one of theirs. */
    @Test
    fun `what followers logged comes back to the wearer as it was, out of a damaged copy given up on`() =
        runBlocking {
            val theirs =
                carbs("theirs", 500, 30.0).copy(creator = "f", author = "f", via = "relay.example", delivery = TreatmentDelivery.Delivered)
            val copy =
                copy {
                    it.sql(readings(3_000))
                    it.data.treatments.replace(theirs)
                }
            RandomAccessFile(copy, "rw").use { f ->
                // a leaf of the readings: no other table has as many rows on a page
                val page =
                    (copy.length() / PAGE / 2..copy.length() / PAGE).first { page ->
                        f.seek((page - 1) * PAGE)
                        f.read() == 0x0d && f.skipBytes(2) == 2 && f.readUnsignedShort() > 50
                    }
                f.damage(page.toInt())
            }
            done(copy).writeText("0")
            val run = Run()
            run.data.ready()
            run.back()
            assertTrue("a page is gone: ${run.readings().size}", run.readings().size in 2_500 until 3_000)
            assertEquals(mapOf("theirs" to theirs), run.entries())
        }

    @Test
    fun `a copy in which nothing can be read is gone through once more, and then never again`() =
        runBlocking {
            val copy = File(file.path + ".corrupt-1-owed")
            copy.parentFile!!.mkdirs()
            copy.writeBytes(ByteArray(8192) { (it * 31 % 251).toByte() })
            done(copy).writeText("0")
            Run().run {
                data.ready()
                back()
                end()
            }
            assertEquals("+0", done(copy).readText())
            done(copy).setLastModified(1_000_000)
            Run().run {
                data.ready()
                delay(TRIED)
                assertEquals(
                    0,
                    data.corruption.files.value
                        .single()
                        .broughtBack,
                )
            }
            assertEquals(1_000_000, done(copy).lastModified())
        }

    // ---- what is gone stays gone

    @Test
    fun `an entry deleted while the rest is owed stays deleted`() =
        runBlocking {
            val copy = copy { run -> repeat(300) { run.data.treatments.replace(carbs("t$it", it * 60L, 10.0)) } }
            Run().run {
                // a run that ended after the first ones
                var asked = 0
                runCatching {
                    AndroidStorage(context).salvage(copy, data.database, listOf("treatments")) {
                        check(++asked < 2)
                        emptySet()
                    }
                }
                assertEquals(200, data.database.count("treatments"))
                val t = data.treatments.get("t7")!!
                data.treatments.upsertIfNewer(t.copy(treatment = t.treatment.copy(deleted = true, modifiedAt = clock.now())))
                end()
            }
            val run = Run()
            run.data.ready()
            run.back()
            assertEquals(300, run.entries().size)
            assertEquals(
                listOf("t7"),
                run
                    .entries()
                    .values
                    .filter { it.treatment.deleted }
                    .map { it.treatment.id },
            )
        }

    /** *Stop following* with *Keep it*, also where nothing was there to ask about. */
    @Test
    fun `what a link that was left had sent comes back as theirs, kept and never sent on`() =
        runBlocking {
            val copy =
                copy { run ->
                    run.sql(readings(300), readings(100, "relay", from = 1_000), readings(100, "nearby", from = 2_000))
                    val sent =
                        carbs(
                            "theirs",
                            1_000,
                            30.0,
                        ).copy(creator = "w", author = "w", via = "relay.example", delivery = TreatmentDelivery.Delivered)
                    val mine = carbs("mine", 900, 20.0).copy(creator = "me", author = "me", delivery = TreatmentDelivery.Delivered)
                    val waits = carbs("waits", 800, 25.0).copy(creator = "me", author = "me", delivery = TreatmentDelivery.Pending)
                    val watch = mine.copy(treatment = carbs("watch", 700, 5.0).treatment, via = TreatmentRecord.FROM_WATCH)
                    val site = carbs("site", 600, 5.0).copy(via = TreatmentRecord.FROM_NIGHTSCOUT)
                    listOf(sent, mine, waits, watch, site, carbs("own", 100, 10.0)).forEach { run.data.treatments.replace(it) }
                    run.data.pumpStore.attach(pump(PumpPerson.FOLLOWED))
                    run.data.pumpStore.attach(pump("minimed"))
                }
            val pump = File(pumpFile.path + ".corrupt-1-owed")
            listOf(copy, pump).forEach { it.shut(true) }
            Run().run {
                data.ready()
                delay(TRIED)
                data.linkLeft { }
                end()
            }
            listOf(copy, pump).forEach { it.shut(false) }
            val run = Run()
            run.data.ready()
            run.back()
            withTimeout(20_000) { while (!done(copy).exists() || !done(pump).exists()) delay(20) }
            assertEquals(
                mapOf("libre3" to 300, "relay" to 100, "nearby" to 100),
                run.readings().groupingBy { it.source.id }.eachCount(),
            )
            val entries = run.entries()
            assertEquals(
                mapOf("theirs" to "link", "mine" to "link", "watch" to "link", "site" to "nightscout", "waits" to null, "own" to null),
                entries.mapValues { it.value.via },
            )
            assertEquals("who added it stays", "w", entries.getValue("theirs").creator)
            // logged here and never sent: this phone's own, as what is on screen at the leave
            assertEquals(carbs("waits", 800, 25.0), entries.getValue("waits"))
            assertEquals(carbs("own", 100, 10.0), entries.getValue("own"))
            assertEquals(
                listOf("minimed"),
                run.data.pumpStore
                    .attached()
                    .map { it.id },
            )
        }

    /** The phone is too full to note it beside the copy, and full phones are where rows are owed for long. */
    @Test
    fun `a link left on a full phone leaves the copy owed, and still brings theirs back as theirs`() =
        runBlocking {
            val sent = carbs("theirs", 500, 30.0).copy(creator = "w", author = "w", via = "relay.example")
            val copy =
                copy {
                    it.sql(readings(300), readings(100, "relay", from = 1_000))
                    listOf(sent, carbs("own", 400, 10.0)).forEach { e -> it.data.treatments.replace(e) }
                }
            copy.shut(true)
            val note = File(copy.path + "-without").apply { writeText("") }
            note.setWritable(false)
            Run().run {
                data.ready()
                delay(TRIED)
                data.linkLeft { }
                val file =
                    data.corruption.files.value
                        .single()
                        .quarantinedTo!!
                assertTrue("still owed: $file", file.exists() && file.name.endsWith("-owed"))
                file.shut(false)
                end()
            }
            val run = Run()
            run.data.ready()
            run.back()
            assertEquals(400, run.readings().size)
            assertEquals(mapOf("theirs" to "link", "own" to null), run.entries().mapValues { it.value.via })
            val told =
                run.data.corruption.files.value
                    .single()
            assertEquals(402, told.broughtBack)
            assertEquals(Instant.ofEpochMilli(1), told.at)
            run.data.corruption.acknowledge(told)
            assertTrue("and it is not told of again", copies().none { ".corrupt-" in it })
        }

    /** The look over their log, which makes it read-only, may be the first to read a damaged page. */
    @Test
    fun `a history found damaged as the link is left brings theirs back as theirs`() =
        runBlocking {
            val run = Run()
            run.sql(readings(300, "relay"))
            run.data.treatments.replace(carbs("theirs", 500, 30.0).copy(creator = "w", author = "w", via = "relay.example"))
            var times = 0
            run.data.linkLeft {
                if (++times == 1) {
                    run.data.database.foundDamaged()
                    error("damaged")
                }
            }
            run.back()
            assertEquals("once more on the new one", 2, times)
            assertEquals(300, run.readings().size)
            assertEquals(mapOf("theirs" to "link"), run.entries().mapValues { it.value.via })
        }

    @Test
    fun `a copy is kept for later when what is noted beside it can't be read`() =
        runBlocking {
            val copy = copy { it.sql(readings(300), readings(100, "relay", from = 1_000)) }
            done(copy).writeText("0")
            val note = File(copy.path + "-without").apply { mkdirs() }
            Run().run {
                data.ready()
                delay(TRIED)
                assertEquals(0, readings().size)
                end()
            }
            note.delete()
            val run = Run()
            run.data.ready()
            run.back()
            assertEquals(400, run.readings().size)
        }

    // ---- two copies

    @Test
    fun `an entry deleted in the newer of two copies doesn't come back out of the older one`() =
        runBlocking {
            val t = carbs("t7", 500, 10.0)
            copy(".corrupt-1-owed") { it.data.treatments.replace(t) }
            val newer =
                copy(".corrupt-2-owed") {
                    it.sql(readings(300))
                    it.data.treatments.replace(t.copy(treatment = t.treatment.copy(deleted = true, modifiedAt = clock.now())))
                }
            // the newer one takes longer
            newer.shut(true)
            val run = Run()
            run.data.ready()
            delay(TRIED)
            newer.shut(false)
            withTimeout(20_000) { while (copies().count { it.endsWith("-done") } < 2) delay(20) }
            assertTrue(
                run
                    .entries()
                    .getValue("t7")
                    .treatment.deleted,
            )
            assertEquals(300, run.readings().size)
        }

    /** A change of whose glucose, *Delete it* as a link is left. */
    @Test
    fun `everything deleted while the copy is owed takes the copy with it, also one given up on`() =
        runBlocking {
            for (said in listOf(null, "0")) {
                val copy = copy { it.sql(readings(1_000)) }
                copy.shut(true)
                said?.let(done(copy)::writeText)
                Run().run {
                    data.ready()
                    delay(TRIED)
                    data.readings.deleteAll()
                    data.treatments.deleteAll()
                    data.pumpStore.deleteAll()
                    assertEquals(emptyList<String>(), copies())
                    delay(3 * TRIED)
                    assertEquals(0, readings().size)
                    end()
                }
                Run().run {
                    data.ready()
                    delay(TRIED)
                    assertEquals(0, readings().size)
                    end()
                }
                file.delete()
                pumpFile.delete()
            }
        }

    /** The newer one couldn't be read for so long that the older one didn't wait any more, or the clock was set back between the two. */
    @Test
    fun `whichever of two copies comes first, the later version of an entry stays`() =
        runBlocking {
            fun TreatmentRecord.later(
                minutes: Long,
                change: (Treatment) -> Treatment,
            ) = copy(treatment = change(treatment).copy(modifiedAt = treatment.modifiedAt.plusSeconds(60 * minutes)))
            val deleted = carbs("deleted", 500, 10.0)
            val corrected = carbs("corrected", 400, 10.0)
            val since = carbs("corrected since", 300, 10.0)
            val older = copy(".corrupt-1-owed") { listOf(deleted, corrected, since).forEach { e -> it.data.treatments.replace(e) } }
            val newer =
                copy(".corrupt-2-owed") {
                    it.data.treatments.replace(deleted.later(5) { t -> t.copy(deleted = true) })
                    it.data.treatments.replace(corrected.later(5) { t -> t.copy(amount = 1.0) })
                    it.data.treatments.replace(since.later(5) { t -> t.copy(amount = 1.0) })
                }
            for (order in listOf(listOf(older, newer), listOf(newer, older))) {
                val run = Run()
                run.data.treatments.replace(since.later(10) { it.copy(amount = 2.0) })
                for (copy in order) AndroidStorage(context).salvage(copy, run.data.database, listOf("treatments")) { emptySet() }
                val now = run.entries().mapValues { it.value.treatment }
                assertTrue("$now", now.getValue("deleted").deleted)
                assertEquals(1.0, now.getValue("corrected").amount, 0.0)
                assertEquals(2.0, now.getValue("corrected since").amount, 0.0)
                run.end()
                context.deleteDatabase(SukraraDatabase.FILE)
            }
        }

    // ---- damage

    /** What SQLite says when a reader runs into a damaged page. */
    private fun RoomDatabase.foundDamaged() {
        val db = openHelper.writableDatabase
        val delegate =
            db.javaClass
                .getDeclaredField("delegate")
                .apply { isAccessible = true }
                .get(db)
        SQLiteDatabase::class.java
            .getDeclaredMethod("onCorruption")
            .apply { isAccessible = true }
            .invoke(delegate)
    }

    /** SQLite has a database's version there, and doesn't notice when it is damaged. */
    private fun File.version(bytes: Long) =
        RandomAccessFile(this, "rw").use {
            it.seek(60)
            it.writeInt(bytes.toInt())
        }

    @Test
    fun `a damaged version number costs nothing`() =
        runBlocking {
            // one byte or all of them; negative; the next number too, as Android puts no older Sukrara over a newer one
            for (bytes in listOf(0x5a5a5a5a, 0x80000003, 0x5a, null)) {
                Run().run {
                    sql(readings(300))
                    data.treatments.replace(carbs("t", 60, 10.0))
                    data.pumpStore.attach(pump("minimed"))
                    end()
                }
                file.version(bytes ?: (SukraraDatabase.VERSION + 1L))
                pumpFile.version(bytes ?: (PumpDatabase.VERSION + 1L))
                val run = Run()
                run.data.ready()
                run.data.pumpDatabase.openHelper.writableDatabase
                withTimeout(20_000) { while (copies().count { it.endsWith("-done") } < 2) delay(20) }
                assertEquals("version $bytes", 300, run.readings().size)
                assertEquals(setOf("t"), run.entries().keys)
                assertEquals(
                    listOf("minimed"),
                    run.data.pumpStore
                        .attached()
                        .map { it.id },
                )
                assertEquals("one of each, and it is said", 2, run.data.corruption.files.value.size)
                assertFalse("its days are not to be imported", run.data.databaseReplaced.value)
                run.end()
                file.parentFile!!.listFiles()!!.forEach(File::delete)
            }
        }

    @Test
    fun `a version number damaged to nothing leaves the history where it is`() =
        runBlocking {
            Run().run {
                sql(readings(300))
                end()
            }
            file.version(0)
            val run = Run()
            run.data.ready()
            assertEquals(300, run.readings().size)
            assertEquals(emptyList<String>(), copies())
            assertEquals(
                SukraraDatabase.VERSION,
                run.data.database.openHelper.writableDatabase.version,
            )
        }

    @Test
    fun `a copy with nothing in it ends the trying`() =
        runBlocking {
            val copy = File(file.path + ".corrupt-1-owed")
            copy.parentFile!!.mkdirs()
            copy.writeBytes(ByteArray(0))
            val run = Run()
            run.data.ready()
            run.back()
            assertEquals("+0", done(copy).readText())
        }

    /** The number of the page where [table] begins. */
    private fun SQLiteDatabase.root(table: String) =
        rawQuery("SELECT rootpage FROM sqlite_master WHERE name = '$table'", null).use {
            it.moveToFirst()
            it.getInt(0)
        }

    private fun RandomAccessFile.damage(page: Int) {
        seek((page - 1) * PAGE)
        write(ByteArray(PAGE.toInt()) { 0x5a })
    }

    /** #422: the pages below an inner page of the table can't be reached, those after them can. */
    @Test
    fun `an inner page of the table costs what lies below it, and no more`() =
        runBlocking {
            val count = 129_600
            val copy = copy { it.sql(readings(count)) }
            val root = SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.root("readings") }
            var below = 0
            RandomAccessFile(copy, "rw").use { f ->
                fun byte(
                    page: Int,
                    at: Int,
                ): Int {
                    f.seek((page - 1) * PAGE + at)
                    return f.read()
                }
                f.seek((root - 1) * PAGE + 3)
                // each with the last rowid below it
                val children =
                    List(f.readUnsignedShort()) { i ->
                        f.seek((root - 1) * PAGE + 12 + 2 * i)
                        val cell = f.readUnsignedShort()
                        f.seek((root - 1) * PAGE + cell)
                        val page = f.readInt()
                        var last = 0L
                        do {
                            val b = f.read()
                            last = (last shl 7) or (b and 0x7f).toLong()
                        } while (b and 0x80 != 0)
                        page to last
                    }
                assertTrue("inner pages: $children", children.all { byte(it.first, 0) == 5 })
                f.damage(children[0].first)
                below = children[0].second.toInt()
            }
            val run = Run()
            run.data.ready()
            run.back()
            val back = run.data.database.count("readings")
            println("an inner page damaged, $below readings below it: $back of $count readings back")
            assertEquals(count - below, back)
        }

    /** The leaf pages of the table with [root], which has one level of inner pages, each with its first and last rowid. */
    private fun RandomAccessFile.leaves(root: Int): List<Pair<Int, LongRange>> {
        fun start(page: Int) = (page - 1) * PAGE

        fun short(at: Long): Int {
            seek(at)
            return readUnsignedShort()
        }

        fun rowid(
            page: Int,
            cell: Int,
        ): Long {
            seek(start(page) + short(start(page) + 8 + 2 * cell))
            // the length of the row, then its rowid
            val (_, id) =
                List(2) {
                    var value = 0L
                    do {
                        val b = read()
                        value = (value shl 7) or (b and 0x7f).toLong()
                    } while (b and 0x80 != 0)
                    value
                }
            return id
        }
        seek(start(root))
        assertEquals("an inner page", 5, read())
        val left =
            List(short(start(root) + 3)) { i ->
                seek(start(root) + short(start(root) + 12 + 2 * i))
                readInt()
            }
        seek(start(root) + 8)
        return (left + readInt()).map { page ->
            seek(start(page))
            assertEquals("a leaf", 13, read())
            page to rowid(page, 0)..rowid(page, short(start(page) + 3) - 1)
        }
    }

    /**
     * A write that landed in the wrong place: a page of the readings lies over another one of them, and SQLite sees nothing wrong. Only
     * the rows that were there are gone, and it ends: from rows further on it would go on behind them, past thousands of others, and
     * from earlier ones round for ever.
     */
    @Test
    fun `a page of the table in another's place costs what was there, and no more`() =
        runBlocking {
            val count = 6_000
            val copy = copy { it.sql(readings(count)) }
            val root = SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.root("readings") }
            val whole = copy.readBytes()
            val leaves = RandomAccessFile(copy, "r").use { it.leaves(root) }
            val last = leaves.lastIndex
            assertTrue("${leaves.size} pages", last > 20)
            val run = Run()
            // each batch of rows ends somewhere else in them: later ones over earlier ones, and the other way
            val some = (1 until last step 5).flatMap { listOf(last - it to it, it to last - it) }.filter { it.first != it.second }
            for ((from, over) in some + listOf(last to 0, 0 to last, 10 to 11, 11 to 10)) {
                copy.writeBytes(whole)
                RandomAccessFile(copy, "rw").use { f ->
                    f.seek((leaves[over].first - 1) * PAGE)
                    f.write(whole, ((leaves[from].first - 1) * PAGE).toInt(), PAGE.toInt())
                }
                run.sql("DELETE FROM readings")
                // on a thread of its own: one that goes round for ever hears of no timeout
                CompletableFuture
                    .supplyAsync { DatabaseSalvage().into(copy, run.data.database, listOf("readings")) { emptySet() } }
                    .get(60, TimeUnit.SECONDS)
                val gone = leaves[over].second
                val back = run.readings().size
                assertEquals("page $from over $over of ${leaves.size}", count - (gone.last - gone.first + 1).toInt(), back)
            }
        }

    /** Rows that were deleted leave gaps that look like it, small ones and wide ones. */
    @Test
    fun `gaps between the rows are no damage`() =
        runBlocking {
            val copy =
                copy {
                    it.sql(
                        readings(6_000),
                        "DELETE FROM readings WHERE rowid <= 900 OR rowid % 7 = 0 OR rowid % 1000 > 600 OR rowid BETWEEN 3000 AND 4000",
                    )
                }
            val there = (1..6_000).count { !(it <= 900 || it % 7 == 0 || it % 1_000 > 600 || it in 3_000..4_000) }
            val run = Run()
            assertEquals(there, DatabaseSalvage().into(copy, run.data.database, listOf("readings")) { emptySet() })
            assertEquals(there, run.readings().size)
        }

    /** Their only row is number 0, before every other table's first. */
    private fun pensComeBack(damaged: Boolean) =
        runBlocking {
            val copy = copy { it.sql(readings(1_000), "INSERT INTO pen_ledger (id, json) VALUES (0, 'two pens')") }
            if (damaged) {
                val root = SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.root("readings") }
                RandomAccessFile(copy, "rw").use { it.damage(it.leaves(root)[2].first) }
            }
            val run = Run()
            run.data.ready()
            run.back()
            assertEquals(
                "two pens",
                run.data.database
                    .penLedger()
                    .ledger(),
            )
        }

    @Test
    fun `the insulin pens come back too`() = pensComeBack(damaged = false)

    @Test
    fun `the insulin pens come back too beside a damaged page of the readings`() = pensComeBack(damaged = true)

    @Test
    fun `a damaged page that has none of the person's rows keeps none back`() =
        runBlocking {
            val copy = copy { it.sql(readings(1_000)) }
            val page = SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.root("android_metadata") }
            RandomAccessFile(copy, "rw").use { it.damage(page) }
            val run = Run()
            run.data.ready()
            run.back()
            assertEquals(1_000, run.readings().size)
        }

    @Test
    fun `of another version's copy comes what fits, and the rest is not tried for ever`() =
        runBlocking {
            val copy =
                copy {
                    it.data.treatments.replace(carbs("t", 60, 10.0))
                    it.sql(readings(100), "ALTER TABLE readings ADD COLUMN calibrated INTEGER", "PRAGMA user_version = 2")
                }
            val run = Run()
            run.data.ready()
            run.back()
            assertEquals(setOf("t"), run.entries().keys)
            assertEquals(0, run.readings().size)
            assertEquals("+1", done(copy).readText())
        }

    private companion object {
        /** Longer than the first try takes to come and go. */
        const val TRIED = 1_500L

        /** How long SQLite waits for somebody who holds a database. */
        const val BUSY = 3_000L
        const val PAGE = 4096L
    }
}

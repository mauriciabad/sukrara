// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import android.content.Context
import android.database.sqlite.SQLiteDiskIOException
import android.database.sqlite.SQLiteFullException
import androidx.datastore.core.DataStore
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.db.SukraraDatabase
import app.mauri.sukrara.core.data.readings.HubReadings
import app.mauri.sukrara.core.data.readings.RecentReadings
import app.mauri.sukrara.core.model.DefaultDispatchers
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.StorageTrouble
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.time.Duration
import java.time.Instant

/**
 * The phone's storage is full, fails or is damaged (#315): the released 0.24.0 crashed at every start then, and with it
 * went the alarms. Nothing stored may end the process: what can't be saved goes on in memory and is saved later, what is
 * damaged is set aside and its readable rows come back.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class StorageFailureTest {
    @get:Rule val tmp = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val clock = FakeClock()

    private fun reading(
        minutesAgo: Long,
        mgdl: Int = 120,
    ) = Reading(clock.now() - Duration.ofMinutes(minutesAgo), mgdl, null, SourceId.Libre3)

    /** A file that can be made to refuse reads and writes. */
    private class Disk(
        var value: Int,
    ) : DataStore<Int> {
        var reads = true
        var writes = true

        override val data: Flow<Int> =
            flow {
                if (!reads) throw IOException("EIO")
                emit(value)
            }

        override suspend fun updateData(transform: suspend (Int) -> Int): Int {
            if (!reads || !writes) throw IOException("write failed: ENOSPC (No space left on device)")
            return transform(value).also { value = it }
        }
    }

    @Test
    fun `a full phone keeps a change in memory, says so, and saves it once there is room`() =
        runTest {
            val disk = Disk(1)
            val health = StorageHealth()
            val store = KeptDataStore("alerts", disk, fallback = 0, health, backgroundScope)
            assertEquals(1, store.data.first())
            assertNull(health.trouble.first())

            disk.writes = false
            assertEquals(2, store.updateData { it + 1 })
            store.updateData { it * 10 }
            assertEquals("every reader has it", 20, store.data.first())
            assertEquals(1, disk.value)
            assertEquals(StorageTrouble.Full, health.trouble.first())
            advanceTimeBy(60_000)
            assertEquals(20, store.data.first())

            disk.writes = true
            advanceTimeBy(16_000)
            assertEquals("saved by itself", 20, disk.value)
            assertNull(health.trouble.first())
            assertEquals(20, store.data.first())
        }

    @Test
    fun `a file another program holds for a moment has the change within a second, or as the process ends`() =
        runTest {
            val disk = Disk(1)
            val health = StorageHealth()
            val store = KeptDataStore("source", disk, fallback = 0, health, backgroundScope)
            disk.writes = false
            store.updateData { it + 1 }
            assertEquals("still held", false, store.saveNow())
            disk.writes = true
            advanceTimeBy(300)
            assertEquals(2, disk.value)
            assertNull(health.trouble.first())

            disk.writes = false
            store.updateData { it + 1 }
            disk.writes = true
            assertEquals("asked for at the end", true, store.saveNow())
            assertEquals(3, disk.value)
            // the writer that was on its way finds nothing to do
            store.updateData { it + 1 }
            advanceTimeBy(20_000)
            assertEquals(4, disk.value)
        }

    @Test
    fun `a file that can't be read yet is never written over by a change made meanwhile`() =
        runTest {
            val disk = Disk(5).apply { reads = false }
            val store = KeptDataStore("record", disk, fallback = 0, StorageHealth(), backgroundScope)
            assertEquals("the fallback while nothing can be read", 0, store.data.first())
            store.updateData { it + 1 }
            assertEquals(1, store.data.first())
            disk.reads = true
            advanceTimeBy(16_000)
            assertEquals("the change goes onto what the file holds", 6, disk.value)
            assertEquals(6, store.data.first())
        }

    private fun recent() =
        RecentReadings(File(tmp.root, "recent.json"), File(tmp.root, "locked.csv"), CorruptionLog(), clock, Dispatchers.Unconfined)

    @Test
    fun `the card and the alarms have every reading while the history refuses, and the history gets them after`() =
        runTest {
            val room = InMemoryReadingsRepository()
            var full = false
            val refusing =
                object : ReadingsRepository by room {
                    override suspend fun upsert(readings: List<Reading>) {
                        if (full) throw SQLiteFullException("database or disk is full (code 13 SQLITE_FULL)")
                        room.upsert(readings)
                    }
                }
            val health = StorageHealth()
            val hub = HubReadings({ refusing }, recent(), MutableStateFlow(true), health) { }
            hub.upsert(listOf(reading(20)))
            full = true
            // a followed person's readings never go beside the history on disk: they wait in memory too
            hub.upsert(listOf(reading(5, 60).copy(source = SourceId.Relay)))
            assertEquals(listOf(120, 60), hub.window(clock.now() - Duration.ofHours(1)).first().map { it.mgdl })
            assertEquals(60, hub.latest().first()?.mgdl)
            assertEquals(StorageTrouble.Full, health.trouble.first())
            assertEquals(1, room.range(Instant.EPOCH, clock.now()).size)

            full = false
            // by itself, before the next reading comes
            val recover = backgroundScope.launch { hub.recover() }
            advanceTimeBy(31_000)
            assertEquals(listOf(120, 60), room.range(Instant.EPOCH, clock.now().plusSeconds(1)).map { it.mgdl })
            assertNull(health.trouble.first())
            recover.cancel()
            hub.upsert(listOf(reading(0, 70)))
            assertEquals(listOf(120, 60, 70), room.range(Instant.EPOCH, clock.now().plusSeconds(1)).map { it.mgdl })
            assertNull(health.trouble.first())
        }

    /** #402: a file that stayed was taken for deleted, and its readings came back into the next person's history, which is shared. */
    @Test
    fun `readings a full phone couldn't delete never come back once it says they are gone`() =
        listOf("recent", "locked").forEach { stays ->
            runTest {
                val dir = tmp.newFolder(stays)
                val room = InMemoryReadingsRepository()
                var full = true
                val refusing =
                    object : ReadingsRepository by room {
                        override suspend fun upsert(readings: List<Reading>) {
                            if (full) throw SQLiteFullException("database or disk is full (code 13 SQLITE_FULL)")
                            room.upsert(readings)
                        }
                    }

                fun files() =
                    RecentReadings(
                        File(dir, "recent/r.json"),
                        File(dir, "locked/l.csv"),
                        CorruptionLog(),
                        clock,
                        Dispatchers.Unconfined,
                    )
                val hub = HubReadings({ refusing }, files(), MutableStateFlow(true)) { }
                hub.upsert(listOf(reading(20, 77)))

                // the folder takes neither a new file nor a delete; the database does
                assertTrue(File(dir, stays).setWritable(false))
                val change = clock.now()
                val first = runCatching { hub.deleteAll() }
                assertTrue(File(dir, stays).setWritable(true))
                if (first.isFailure) hub.deleteAll(before = change)

                full = false
                backgroundScope.launch { hub.recover() }
                advanceTimeBy(31_000)
                assertEquals("$stays: in the history", emptyList<Reading>(), room.all)
                val restarted = HubReadings({ room }, files(), MutableStateFlow(false)) { }
                assertEquals("$stays: after a restart", emptyList<Reading>(), restarted.window(Instant.EPOCH).first())
                restarted.unlock()
                assertEquals("$stays: after the unlock", emptyList<Reading>(), room.all)
            }
        }

    /** What waits is of the person whose history is here: another's never opens before it is saved. */
    @Test
    fun `another person's history waits until this one took the readings that wait`() =
        runTest {
            val room = InMemoryReadingsRepository()
            var full = true
            val refusing =
                object : ReadingsRepository by room {
                    override suspend fun upsert(readings: List<Reading>) {
                        if (full) throw SQLiteFullException("database or disk is full (code 13 SQLITE_FULL)")
                        room.upsert(readings)
                    }
                }
            val hub = HubReadings({ refusing }, recent(), MutableStateFlow(true)) { }
            hub.upsert(listOf(reading(5, 91)))
            var changed = 0
            assertTrue(runCatching { hub.another { changed++ } }.exceptionOrNull() is IOException)
            assertEquals(0, changed)
            assertEquals("still there to be saved", listOf(91), hub.window(Instant.EPOCH).first().map { it.mgdl })
            full = false
            hub.another { changed++ }
            assertEquals(1 to listOf(91), changed to room.all.map { it.mgdl })
        }

    /** The start on a full phone: the database can't even be opened, and no reading has come yet. */
    @Test
    fun `a history that can't be opened leaves this phone's last hours on the card`() =
        runTest {
            val recent = recent().also { it.add(listOf(reading(10, 88)), locked = false) }
            val closed =
                object : ReadingsRepository by InMemoryReadingsRepository() {
                    override fun window(from: Instant): Flow<List<Reading>> = MutableStateFlow(emptyList())

                    override fun latest(): Flow<Reading?> = MutableStateFlow(null)

                    override suspend fun upsert(readings: List<Reading>) = throw SQLiteDiskIOException("disk I/O error (code 4874)")
                }
            val hub = HubReadings({ closed }, recent, MutableStateFlow(true)) { }
            assertEquals(listOf(88), hub.window(clock.now() - Duration.ofHours(1)).first().map { it.mgdl })
            assertEquals(88, hub.latest().first()?.mgdl)
        }

    private fun data() = DataModule(context, "test", DefaultDispatchers, clock, secretBox = SoftwareSecretBox())

    private fun treatment(i: Int): TreatmentRecord {
        val at = clock.now() - Duration.ofHours(i.toLong())
        return TreatmentRecord(Treatment("t$i", TreatmentKind.Carbs, 10.0 + i, at, modifiedAt = at, origin = TreatmentOrigin.Phone))
    }

    @Test
    fun `a database damaged in the middle is set aside and what can be read of it comes back`() =
        runBlocking {
            val count = 20_000
            val file = context.getDatabasePath(SukraraDatabase.FILE)
            data().let { d ->
                d.database.openHelper.writableDatabase.run {
                    beginTransaction()
                    for (i in 0 until count) {
                        execSQL(
                            "INSERT INTO readings (t, source, mgdl) VALUES (${clock.now().toEpochMilli() - i * 300_000L}, 'libre3', 120)",
                        )
                    }
                    setTransactionSuccessful()
                    endTransaction()
                }
                repeat(50) { d.treatments.upsertIfNewer(treatment(it)) }
                d.database.close()
            }
            // a few pages in the middle of the file
            RandomAccessFile(file, "rw").use { f ->
                f.seek(file.length() / 2 / 4096 * 4096)
                f.write(ByteArray(3 * 4096) { (it * 31 % 251).toByte() })
            }

            val data = data()
            try {
                // reading it all finds the damage; the reader itself isn't what fails (one-shot reads may)
                runCatching { data.readings.range(Instant.EPOCH, clock.now().plusSeconds(1)) }
                withTimeout(20_000) { data.historyBroughtBack.first() }
                val back = data.readings.range(Instant.EPOCH, clock.now().plusSeconds(1)).size
                assertTrue("most readings are back: $back", back in count * 98 / 100 until count)
                assertEquals(
                    120,
                    data.readings
                        .latest()
                        .first()
                        ?.mgdl,
                )
                assertEquals(50, data.treatments.changedSince(Instant.EPOCH).size)
                val problem =
                    data.corruption.files.value
                        .single()
                assertTrue("said: ${problem.broughtBack}", (problem.broughtBack ?: 0) >= back)
                assertTrue("the damaged file stays", problem.quarantinedTo!!.isFile)
                // and it goes on working in this process
                data.readings.upsert(listOf(reading(-1, 99)))
                assertEquals(
                    99,
                    data.readings
                        .latest()
                        .first()
                        ?.mgdl,
                )
            } finally {
                data.database.close()
            }
        }

    @Test
    fun `an entry of a kind this version doesn't know is left out, not a crash at every start`() =
        runBlocking {
            val data = data()
            try {
                data.treatments.upsertIfNewer(treatment(1))
                data.database.openHelper.writableDatabase
                    .execSQL("UPDATE treatments SET kind = 'Tomorrow', id = 'x' WHERE id = 't1'")
                data.treatments.upsertIfNewer(treatment(2))
                assertEquals(
                    listOf("t2"),
                    data.treatments
                        .since(Instant.EPOCH)
                        .first()
                        .map { it.id },
                )
            } finally {
                data.database.close()
            }
        }

    /** The process ended before the rows were back (the phone off, a full phone): the next start goes on with it. */
    @Test
    fun `a damaged history left half-way is brought back at the next start`() =
        runBlocking {
            val file = context.getDatabasePath(SukraraDatabase.FILE)
            data().let { d ->
                d.readings.upsert((0L until 200L).map { reading(it * 5) })
                d.database.openHelper.writableDatabase
                    .query("PRAGMA wal_checkpoint(TRUNCATE)")
                    .use { it.moveToFirst() }
                d.database.close()
            }
            // as an earlier run left it: set aside, nothing brought back yet
            val kept = File(file.path + ".corrupt-1-owed")
            assertTrue(file.renameTo(kept))
            val data = data()
            try {
                data.ready()
                withTimeout(20_000) { data.historyBroughtBack.first() }
                assertEquals(200, data.readings.range(Instant.EPOCH, clock.now().plusSeconds(1)).size)
                withTimeout(5_000) {
                    while (data.corruption.files.value
                            .single()
                            .broughtBack != 200
                    ) {
                        kotlinx.coroutines.delay(20)
                    }
                }
            } finally {
                data.database.close()
            }
        }
}

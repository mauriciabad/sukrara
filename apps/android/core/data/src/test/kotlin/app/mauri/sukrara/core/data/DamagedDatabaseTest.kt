// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteFullException
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.db.DamagedDatabase
import app.mauri.sukrara.core.data.db.LiveDatabase
import app.mauri.sukrara.core.data.db.PumpDatabase
import app.mauri.sukrara.core.data.db.SukraraDatabase
import app.mauri.sukrara.core.model.DefaultDispatchers
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.FakeClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant

/**
 * A damaged database's rows come back (#315), but only to the person they are about: what was set aside before a change
 * of whose glucose, or while it ran, never comes back into the next person's history or pump. And one damage sets one
 * file aside, however many readers run into it.
 */
@RunWith(RobolectricTestRunner::class)
class DamagedDatabaseTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val clock = FakeClock()
    private val history = context.getDatabasePath(SukraraDatabase.FILE)
    private val pumpFile = context.getDatabasePath(PumpDatabase.FILE)
    private val opened = mutableListOf<DataModule>()

    private fun data() = DataModule(context, "test", DefaultDispatchers, clock, secretBox = SoftwareSecretBox()).also { opened += it }

    @After
    fun close() =
        opened.forEach {
            it.database.close()
            it.pumpDatabase.close()
        }

    private fun reading(
        minutesAgo: Long,
        mgdl: Int = 120,
    ) = Reading(clock.now() - Duration.ofMinutes(minutesAgo), mgdl, null, SourceId.Libre3)

    private suspend fun DataModule.all() = readings.range(Instant.EPOCH, clock.now().plusSeconds(3600)).map { it.mgdl }

    private fun pump(id: String) =
        PumpSourceInfo(
            id,
            "minimed_780g",
            PumpAlgorithm.Pump,
            PumpCaps(false, true, true, false, true, true),
            PumpRank.PhoneApp,
            300,
            0,
        )

    private fun insulin(units: Double) =
        clock.now().epochSecond.let { PumpUpdate(status = PumpStatus(t = it, iob = PumpIob(units, IobCounts.Bolus, it))) }

    private suspend fun DataModule.fill(
        readings: Int = 200,
        pumps: List<String> = listOf("minimed"),
    ) {
        this.readings.upsert((0L until readings).map { reading(it * 5) })
        val at = clock.now()
        treatments.upsertIfNewer(
            TreatmentRecord(Treatment("a", TreatmentKind.Carbs, 10.0, at, modifiedAt = at, origin = TreatmentOrigin.Phone)),
        )
        for (id in pumps) {
            pumpStore.attach(pump(id))
            pumpStore.store(pump(id), insulin(2.4))
        }
    }

    /** What SQLite says when a reader runs into a damaged page (the file itself is fine, so every row can come back). */
    private fun RoomDatabase.foundDamaged(db: Any = open()) {
        SQLiteDatabase::class.java
            .getDeclaredMethod("onCorruption")
            .apply { isAccessible = true }
            .invoke(db)
    }

    private fun RoomDatabase.open(): Any {
        val db = openHelper.writableDatabase
        return db.javaClass
            .getDeclaredField("delegate")
            .apply { isAccessible = true }
            .get(db)!!
    }

    /** Fills both databases and leaves them as a run that found them damaged and ended at once, named [ending]. */
    private suspend fun setAside(ending: String) {
        val d = data()
        d.fill()
        for ((db, file) in listOf(d.database to history, d.pumpDatabase to pumpFile)) {
            db.openHelper.writableDatabase
                .query("PRAGMA wal_checkpoint(TRUNCATE)")
                .use { it.moveToFirst() }
            db.close()
            assertTrue(file.renameTo(File("${file.path}.corrupt-1$ending")))
        }
    }

    private suspend fun DataModule.assertNobodys() {
        assertEquals(emptyList<Int>(), all())
        assertEquals(emptyList<TreatmentRecord>(), treatments.changedSince(Instant.EPOCH))
        assertEquals(emptyList<PumpSourceInfo>(), pumpStore.attached())
        assertEquals(null, pumpStore.rows("minimed"))
    }

    private fun copies() = history.parentFile!!.list { _, name -> ".corrupt-" in name || ".seen-" in name }!!.toList()

    @Test
    fun `what 0_24_0 set aside never comes back by itself, nobody knows whose it is`() =
        runBlocking {
            setAside("")
            val d = data()
            d.ready()
            delay(LATER)
            d.assertNobodys()
            assertEquals("still said, still kept", 2, d.corruption.files.value.size)
            assertEquals(2, copies().size)
        }

    @Test
    fun `a change of whose glucose takes what was set aside with it, for good`() =
        runBlocking {
            setAside("-owed")
            data().let { d ->
                d.ready()
                d.readings.deleteAll()
                d.treatments.deleteAll()
                d.pumpStore.deleteAll()
                delay(LATER)
                d.assertNobodys()
                assertEquals(emptyList<CorruptFile>(), d.corruption.files.value)
            }
            assertEquals(emptyList<String>(), copies())
            data().let { d ->
                d.ready()
                delay(LATER)
                d.assertNobodys()
            }
        }

    @Test
    fun `a change of whose glucose while the rows come back leaves none of them`() =
        runBlocking {
            val d = data()
            d.fill(readings = 20_000)
            d.database.foundDamaged()
            d.pumpDatabase.foundDamaged()
            // in the middle of it
            withTimeout(20_000) { while (d.all().size < 1_000) delay(1) }
            d.readings.deleteAll()
            d.treatments.deleteAll()
            d.pumpStore.deleteAll()
            d.readings.upsert(listOf(reading(0, 99)))
            delay(LATER)
            assertEquals("the next person's alone", listOf(99), d.all())
            assertEquals(emptyList<TreatmentRecord>(), d.treatments.changedSince(Instant.EPOCH))
            assertEquals(null, d.pumpStore.rows("minimed"))
        }

    @Test
    fun `another person's pump on one source, the other source's rows still come back`() =
        runBlocking {
            val d = data()
            d.fill(pumps = listOf("easyview", "nightscout"))
            d.pumpDatabase.foundDamaged()
            d.pumpStore.delete("easyview")
            withTimeout(20_000) { while (d.pumpStore.rows("nightscout") == null) delay(20) }
            delay(LATER)
            assertEquals(null, d.pumpStore.rows("easyview"))
            assertEquals(listOf("nightscout"), d.pumpStore.attached().map { it.id })
        }

    @Test
    fun `another reader that runs into the same damage leaves the new database alone`() =
        runBlocking {
            val d = data()
            d.fill()
            val damaged = d.database.open()
            d.database.foundDamaged(damaged)
            withTimeout(20_000) { d.historyBroughtBack.first() }
            d.readings.upsert(listOf(reading(-5, 99)))
            // the same database, the same millisecond (the clock stands)
            d.database.foundDamaged(damaged)
            delay(LATER)
            assertEquals(201, d.all().size)
            assertTrue(99 in d.all())
            assertEquals(1, d.corruption.files.value.size)
            assertEquals(
                200,
                SQLiteDatabase
                    .openDatabase(
                        d.corruption.files.value
                            .single()
                            .quarantinedTo!!
                            .path,
                        null,
                        SQLiteDatabase.OPEN_READWRITE,
                    ).use { db ->
                        db.rawQuery("SELECT count(*) FROM readings", null).use {
                            it.run {
                                moveToFirst()
                                getInt(0)
                            }
                        }
                    },
            )
        }

    /** Windows deletes no file that somebody has open, and the rescue has it open while its rows come back. */
    @Test
    fun `a copy that can't be deleted with the person's history never comes back either`() =
        runBlocking {
            // a folder that isn't empty can't be deleted
            val copy = File(history.path + ".corrupt-1-owed").apply { mkdirs() }
            File(copy, "x").writeText("")
            data().readings.deleteAll()
            assertEquals("+0", File(copy.path + "-done").readText())
        }

    // ---- several copies

    /** [DamagedDatabase] over the copies [names] with a storage that [salvage]s as told; what it was asked for, by the copy's number. */
    private fun several(
        vararg names: Int,
        test: suspend TestScope.(asked: List<Int>) -> Unit,
        salvage: suspend (Int) -> Int,
    ) = runTest {
        val folder = history.parentFile!!.apply { mkdirs() }
        for (n in names) File(folder, "sukrara.db.corrupt-$n-owed").writeText("")
        val asked = mutableListOf<Int>()
        val db = Room.inMemoryDatabaseBuilder(context, SukraraDatabase::class.java).build()
        DamagedDatabase(
            LiveDatabase(
                "history",
            ) { db },
            { history },
            emptyList(),
            CorruptionLog(),
            clock,
            backgroundScope,
            { copy, _, _, _ ->
                val n = copy.name.filter(Char::isDigit).toInt()
                asked += n
                salvage(n)
            },
        ) {}.goOn()
        test(asked)
        db.close()
    }

    @Test
    fun `several copies come back one after the other, the newest first`() {
        var now = 0
        several(1, 30, 200, 4, test = { asked ->
            advanceTimeBy(60_000)
            assertEquals(listOf(200, 30, 4, 1), asked)
        }) {
            assertEquals("one at a time", 1, ++now)
            delay(5_000)
            now--
            1
        }
    }

    @Test
    fun `a newer copy that its storage doesn't give keeps an older one waiting for some minutes, and no longer`() =
        several(1, 2, test = { asked ->
            advanceTimeBy(55_000)
            assertEquals("the newer one alone", setOf(2), asked.toSet())
            advanceTimeBy(75_000)
            assertTrue("$asked", 1 in asked)
            assertTrue(File(history.path + ".corrupt-1-owed-done").exists())
        }) { if (it == 2) throw IOException("can't be read") else 1 }

    @Test
    fun `on a full phone the newest is still the first once there is room`() {
        var full = true
        several(1, 2, test = { asked ->
            advanceTimeBy(3_600_000)
            assertEquals(setOf(2), asked.toSet())
            full = false
            advanceTimeBy(301_000)
            assertEquals(listOf(2, 1), asked.takeLast(2))
        }) { if (full) throw SQLiteFullException("database or disk is full") else 1 }
    }

    private companion object {
        /** Longer than the wait before rows come back, and than bringing these back takes. */
        const val LATER = 2_500L
    }
}

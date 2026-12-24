// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.db.LiveDao
import app.mauri.sukrara.core.data.db.RoomHistoryImport
import app.mauri.sukrara.core.data.db.RoomReadingsRepository
import app.mauri.sukrara.core.data.db.RoomTreatmentsRepository
import app.mauri.sukrara.core.data.db.SukraraDatabase
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.HistoryImport
import app.mauri.sukrara.core.model.storage.HistoryImportStore
import app.mauri.sukrara.core.model.storage.ImportCount
import app.mauri.sukrara.core.model.storage.ImportEntry
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.model.storage.PumpReport
import app.mauri.sukrara.core.model.storage.ThisImport
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

/**
 * THE import path in Room ([RoomHistoryImport]) and the sensor-first rule of [RoomReadingsRepository.upsert]: an import
 * run twice adds nothing, the sensor's own reading replaces an imported copy whenever it arrives, a deleted entry is
 * never brought back, and imported entries keep their origin through an edit. Synthetic data only.
 */
@RunWith(RobolectricTestRunner::class)
class HistoryImportStoreTest {
    private val db =
        Room
            .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), SukraraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    private val readings = RoomReadingsRepository(db.readings())
    private val treatments = RoomTreatmentsRepository(db.treatments())
    private val store = RoomHistoryImport(db.readings(), db.treatments())
    private val t0 = Instant.parse("2026-10-01T08:00:00Z")
    private val lv = ImportSource.LibreView.readings

    @After
    fun close() = db.close()

    private fun r(
        sec: Long,
        mgdl: Int,
        source: SourceId,
    ) = Reading(t0.plusSeconds(sec), mgdl, null, source)

    private suspend fun all() = readings.range(t0.minusSeconds(86_400), t0.plusSeconds(86_400))

    @Test fun anImportRunTwiceAddsNothing() =
        runTest {
            val batch = (0 until 12).map { r(it * 300L, 100 + it, lv) } + r(65, 104, lv)
            assertEquals(12, store.importReadings(batch).added)
            assertEquals(0, store.importReadings(batch).added)
            assertEquals(0, store.importReadings(batch.map { it.copy(source = ImportSource.Tidepool.readings) }).added)
            assertEquals(12, all().size)
        }

    @Test fun theNewestLiveReadingIsNeverAnImportedOne() =
        runTest {
            assertEquals(null, store.newestLive())
            store.importReadings(listOf(r(0, 100, ImportSource.HealthConnect.readings)))
            assertEquals(null, store.newestLive())
            readings.upsert(listOf(r(600, 120, SourceId.DexcomG7)))
            store.importReadings(listOf(r(3600, 130, ImportSource.HealthConnect.readings), r(7200, 140, lv)))
            assertEquals(t0.plusSeconds(600), store.newestLive())
        }

    /** More than one transaction's worth, among readings of a sensor and of another import. */
    @Test fun deletingWhatOneSourceBroughtLeavesTheRest() =
        runTest {
            val health = ImportSource.HealthConnect
            store.importReadings((0 until 12_000).map { r(it * 300L, 200, health.readings) })
            val rest = listOf(r(-900, 100, SourceId.DexcomG7), r(12_000 * 300L + 900, 101, lv))
            readings.upsert(rest.take(1))
            store.importReadings(rest.drop(1))
            val span = store.imported(health)
            assertEquals(12_000, span.count)
            assertEquals(t0, span.first)
            assertEquals(12_000, store.deleteImported(health))
            assertEquals(0, store.imported(health).count)
            assertEquals(rest, readings.range(t0.minusSeconds(86_400), t0.plusSeconds(100L * 86_400)))
            assertEquals(0, store.deleteImported(health))
        }

    @Test fun whatAnImportBroughtItselfIsNotAlreadyHere() =
        runTest {
            val minutes = (0 until 30).map { r(it * 60L, 100, ImportSource.HealthConnect.readings) }
            val ours = ThisImport()
            // two batches, as two pages: the second one's edge meets the first one's
            val counts = minutes.chunked(15).reversed().map { store.importReadings(it, ours = ours) }
            assertEquals(30, counts.sumOf { it.added + it.spare })
            assertEquals(minutes.size, store.importReadings(minutes, ours = ThisImport()).let { 30 - it.added - it.spare })
        }

    /** #355: those of the clock from before it was set back aren't the source's last one now. */
    @Test fun theNewestLiveReadingIsNeverOneAClockSetBackLeavesOut() =
        runTest {
            var out = 1200L..4800L
            val now = t0.plusSeconds(1800)
            val set =
                RoomHistoryImport(LiveDao.of(db.readings()), LiveDao.of(db.treatments()), { now }) {
                    it.t.epochSecond - t0.epochSecond in
                        out
                }
            readings.upsert(listOf(0L, 600L, 1200L, 1500L, 3600L).map { r(it, 100, SourceId.Libre3) })
            assertEquals(t0.plusSeconds(600), set.newestLive())
            // ahead of the clock and not listed yet: neither
            out = 1200L..1500L
            assertEquals(t0.plusSeconds(600), set.newestLive())
            out = 0L..4800L
            assertEquals(HistoryImportStore.LONG_AGO, set.newestLive())
        }

    @Test fun theSensorsOwnReadingWinsWhicheverCameFirst() =
        runTest {
            // the sensor first: the import skips what it has
            readings.upsert(listOf(r(0, 120, SourceId.Libre3)))
            assertEquals(1, store.importReadings(listOf(r(60, 121, lv), r(600, 130, lv))).added)
            // the sensor later (a backfill): the imported copy within two minutes goes, one further away stays
            store.importReadings(listOf(r(1200, 140, lv), r(1500, 150, lv)))
            readings.upsert(listOf(r(1260, 141, SourceId.Libre3)))
            assertEquals(
                listOf(0L to SourceId.Libre3, 600L to lv, 1260L to SourceId.Libre3, 1500L to lv),
                all().map { (it.t.epochSecond - t0.epochSecond) to it.source },
            )
            // a 1-minute stream keeps every reading of its own
            readings.upsert((0 until 5).map { r(3000 + it * 60L, 100, SourceId.Libre3) })
            assertEquals(5, all().count { it.t >= t0.plusSeconds(3000) })
        }

    private fun entry(
        id: String,
        amount: Double,
        sec: Long,
        from: ImportSource? = null,
        deleted: Boolean = false,
    ) = TreatmentRecord(
        Treatment(id, TreatmentKind.RapidInsulin, amount, t0.plusSeconds(sec), "", t0.plusSeconds(sec), deleted, TreatmentOrigin.Phone),
        importedFrom = from,
    )

    @Test fun entriesMatchByIdOrByTimeKindAndAmountAndADeletedOneStaysDeleted() =
        runTest {
            treatments.upsertIfNewer(entry("6f1c2b9a-0d3e-4c5f-8a7b-0123456789ab", 2.25, 0))
            treatments.upsertIfNewer(entry("gone", 4.0, 3600, deleted = true))
            val tp = ImportSource.Tidepool
            val batch =
                listOf(
                    // the same entry read back from Tidepool by its origin id, then from another device's upload
                    entry("6f1c2b9a-0d3e-4c5f-8a7b-0123456789ab", 2.25, 0, tp),
                    entry(HistoryImport.treatmentId(tp, "x"), 2.3, 60, tp),
                    // deleted here: not brought back
                    entry(HistoryImport.treatmentId(tp, "y"), 4.0, 3630, tp),
                    // new
                    entry(HistoryImport.treatmentId(tp, "z"), 6.0, 7200, tp),
                )
            assertEquals(1, store.importTreatments(batch.mapIndexed { i, r -> ImportEntry(r, device = "device ${i % 2}") }).added)
            assertEquals(0, store.importTreatments(batch.mapIndexed { i, r -> ImportEntry(r, device = "device ${i % 2}") }).added)
            val added = treatments.get(HistoryImport.treatmentId(tp, "z"))!!
            assertEquals(ImportSource.Tidepool, added.importedFrom)
            assertNull(treatments.get(HistoryImport.treatmentId(tp, "y")))
            assertNull(treatments.get("6f1c2b9a-0d3e-4c5f-8a7b-0123456789ab")!!.importedFrom)
            // an edit (the treatment log copies the stored record) keeps the origin
            val edited = added.copy(treatment = added.treatment.copy(amount = 6.5, modifiedAt = t0.plusSeconds(9000)))
            treatments.upsertIfNewer(edited)
            assertEquals(ImportSource.Tidepool, treatments.get(edited.treatment.id)!!.importedFrom)
            assertFalse(treatments.get("6f1c2b9a-0d3e-4c5f-8a7b-0123456789ab")!!.imported)
        }

    @Test fun aPumpsReportPutsRightWhatAnEarlierImportMisplaced() =
        runTest {
            val mine = ImportSource.CareLink
            val curve = (0 until 60).map { 100 + it * it % 41 + it }

            fun pump(
                id: String,
                sec: Long,
                from: ImportSource?,
            ) = entry(id, 4.0, sec, from).copy(via = TreatmentRecord.FROM_CARELINK)
            // an hour late: the readings and a bolus, which the live channel has at its right time
            store.importReadings(curve.mapIndexed { i, v -> r(i * 300L + 3600, v, mine.readings) })
            store.importTreatments(listOf(ImportEntry(pump("imp", 4000 + 3600, mine))))
            treatments.upsertIfNewer(pump("live", 4010, null))
            val report = PumpReport(listOf(t0.minusSeconds(86_400) to t0.plusSeconds(86_400)))
            val right = curve.mapIndexed { i, v -> r(i * 300L, v, mine.readings) }
            assertTrue(store.importReadings(right, report = true).corrected > 0)
            assertTrue(
                all().filter { it.t < t0.plusSeconds(60 * 300) }.zip(right).all { (a, b) ->
                    a.t == b.t &&
                        kotlin.math.abs(a.mgdl - b.mgdl) <= 1
                },
            )
            val entries = listOf(ImportEntry(pump("imp", 4000, mine)))
            assertEquals(ImportCount(0, 1), store.importTreatments(entries, report))
            assertEquals(ImportCount(0, 0), store.importTreatments(entries, report))
            assertTrue(treatments.get("imp")!!.treatment.deleted)
            assertFalse(treatments.get("live")!!.treatment.deleted)
        }
}

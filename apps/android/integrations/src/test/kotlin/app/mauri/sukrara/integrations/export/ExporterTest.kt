// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.export

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant

/** #302: the history is kept forever, so the export counts in storage and writes a week at a time. */
class ExporterTest {
    private val clock = FakeClock(Instant.parse("2026-12-14T12:00:00Z"))
    private val readings = InMemoryReadingsRepository()
    private val treatments = InMemoryTreatmentsRepository()
    private val exporter = Exporter(readings, treatments, flowOf(null), clock)

    private fun dose(
        id: String,
        at: Instant,
        deleted: Boolean = false,
    ) = TreatmentRecord(
        Treatment(id, TreatmentKind.RapidInsulin, 2.0, at, modifiedAt = at, deleted = deleted, origin = TreatmentOrigin.Phone),
    )

    @Test
    fun `all time is written in parts with the same bytes as one write, thinning across the parts`() =
        runTest {
            // 40 days of readings every 3 minutes (rows every 6: the thinning), a dose a day and one deleted
            val first = clock.now() - Duration.ofDays(40)
            val rs =
                (0L until 40L * 480).map {
                    Reading(
                        first + Duration.ofMinutes(it * 3),
                        100 + (it % 50).toInt(),
                        null,
                        SourceId.Libre3,
                    )
                }
            readings.upsert(rs)
            (0L until 40L).forEach { treatments.upsertIfNewer(dose("d$it", first + Duration.ofDays(it) + Duration.ofMinutes(7))) }
            treatments.upsertIfNewer(dose("gone", first + Duration.ofHours(5), deleted = true))

            val d = exporter.load(ExportPeriod.All)
            assertEquals(first, d.from)
            assertEquals(40, d.treatmentRows)
            assertEquals(40L * 24 * 60, d.glucoseMinutes)

            val streamed = StringBuilder().also { exporter.write(d, it) }.toString()
            val whole = GlucoseCsv.write(readings.all, treatments.all, d.from, d.to, clock.zone, clock.now())
            assertEquals(whole, streamed)
        }

    @Test
    fun `a period counts only its own days`() =
        runTest {
            val rs = (0L until 20L * 288).map { Reading(clock.now() - Duration.ofMinutes(it * 5), 120, null, SourceId.Libre3) }
            readings.upsert(rs)
            treatments.upsertIfNewer(dose("old", clock.now() - Duration.ofDays(10)))
            treatments.upsertIfNewer(dose("new", clock.now() - Duration.ofDays(2)))

            val d = exporter.load(ExportPeriod.Days(7))
            assertEquals(clock.now() - Duration.ofDays(7), d.from)
            assertEquals(1, d.treatmentRows)
            assertEquals(7L * 24 * 60 + 5, d.glucoseMinutes)
        }
}

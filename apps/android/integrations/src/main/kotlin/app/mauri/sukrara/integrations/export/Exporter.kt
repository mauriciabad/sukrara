// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.export

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.integrations.CurrentSensor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import java.time.Duration
import java.time.Instant

/** The period of an export: the current sensor, a number of days, or everything on this phone. */
sealed interface ExportPeriod {
    data object Sensor : ExportPeriod

    data class Days(val days: Int) : ExportPeriod

    data object All : ExportPeriod

    companion object {
        val DAYS = listOf(7, 14, 30)
        val DEFAULT: ExportPeriod = Days(14)
    }
}

/**
 * What one export covers and how much the file will hold, counted in storage: years of history are never loaded at
 * once ([Exporter.write] reads them a part at a time).
 */
data class ExportData(
    val from: Instant,
    val to: Instant,
    /**
     * The glucose time in the file, in minutes (`glucoseMinutes`: the 5-minute stretches with a reading, the measure the
     * delete-history dialog uses too).
     */
    val glucoseMinutes: Long,
    val treatmentRows: Int,
    val sensor: CurrentSensor?,
)

/**
 * Settings › Export data: what goes into [GlucoseCsv], only from what is already on this phone (no fetching). The
 * wearer's own readings and treatments; a follower's are the followed person's it received (the same stores).
 */
class Exporter(
    private val readings: ReadingsRepository,
    private val treatments: TreatmentsRepository,
    /** The current sensor (serial, start, end), null when none is known (a follower never knows the serial). */
    private val sensor: Flow<CurrentSensor?>,
    private val clock: Clock,
    /** The person's glucose unit (`general.unit`): the file's glucose column is written in it, as on the Mac. */
    private val unit: Flow<GlucoseUnit> = flowOf(GlucoseUnit.MGDL),
) {
    /** The current sensor, for the period choice ("This sensor" only when one is known). */
    suspend fun currentSensor(): CurrentSensor? = sensor.first()

    /** Counts [period] in the stores (Room: suspends on its own IO dispatcher). */
    suspend fun load(period: ExportPeriod): ExportData {
        val now = clock.now()
        val to = now.plusSeconds(1)
        val s = sensor.first()
        val from =
            when (period) {
                ExportPeriod.Sensor -> s?.start ?: now - Duration.ofDays(14)
                is ExportPeriod.Days -> now - Duration.ofDays(period.days.toLong())
                ExportPeriod.All -> null
            }
        val rs = readings.span(from, to)
        val ts = treatments.span(from, to)
        val start = from ?: listOfNotNull(rs.first, ts.first).minOrNull() ?: now
        return ExportData(start, to, rs.glucoseMinutes, ts.count, s)
    }

    /** Writes the file for [d] to [out], [PART] at a time, oldest first (the same bytes as one [GlucoseCsv.write]). */
    suspend fun write(
        d: ExportData,
        out: Appendable,
    ) {
        val file = GlucoseCsv.Stream(out, clock.zone, d.sensor, unit.first())
        file.head(clock.now())
        var a = d.from
        while (a < d.to) {
            val b = minOf(a + PART, d.to)
            file.part(readings.range(a, b), treatments.records(a, b), a, b)
            a = b
        }
    }

    fun fileName(d: ExportData): String = GlucoseCsv.fileName(d.from, d.to, clock.zone)

    companion object {
        /** A week of 1-minute readings (~10,000) per read: what the export holds in memory at a time. */
        val PART: Duration = Duration.ofDays(7)
    }
}

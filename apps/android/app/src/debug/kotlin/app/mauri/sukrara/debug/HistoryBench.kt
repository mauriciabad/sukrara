// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.debug

import android.content.Context
import android.content.Intent
import android.util.Log
import app.mauri.sukrara.core.data.db.SukraraDatabase
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.graph
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.Report
import app.mauri.sukrara.graph.stats.toPoint
import app.mauri.sukrara.integrations.export.ExportPeriod
import app.mauri.sukrara.monitor.hub.GlucoseHistory
import app.mauri.sukrara.monitor.hub.GlucoseHubImpl
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * `HISTORY_BENCH [--ei treatmentsPerDay N --ei days D]`: times every read of the stored history (docs/ARCHITECTURE.md
 * "A history with no time limit", #302) and logs them under `SukraraBench`. With `treatmentsPerDay`, first
 * stores N made-up treatments a day over the last D days (insulin and carbs, a note now and then). Fill the readings
 * with `SYNTHETIC --ei history D` first. Debug builds only: it writes made-up data into the history.
 */
object HistoryBench {
    private const val TAG = "SukraraBench"

    fun run(
        context: Context,
        intent: Intent,
    ) {
        val graph = context.graph
        graph.scope.launch {
            graph.ready.await()
            val data = graph.data
            val now = graph.clock.now()
            val perDay = intent.getIntExtra("treatmentsPerDay", 0)
            val days = intent.getIntExtra("days", 0).toLong()
            if (perDay > 0 && days > 0) {
                val t0 = System.nanoTime()
                val first = now.truncatedTo(ChronoUnit.DAYS) - Duration.ofDays(days)
                var n = 0
                for (d in 0 until days) {
                    for (i in 0 until perDay) {
                        val at = first + Duration.ofDays(d) + Duration.ofMinutes(i * 24L * 60 / perDay + 7)
                        val kind =
                            when (i % 4) {
                                0, 2 -> TreatmentKind.RapidInsulin
                                1 -> TreatmentKind.Carbs
                                else -> if (i % 8 == 3) TreatmentKind.Note else TreatmentKind.LongInsulin
                            }
                        val amount =
                            if (kind == TreatmentKind.Carbs) {
                                45.0
                            } else if (kind == TreatmentKind.Note) {
                                0.0
                            } else {
                                4.5
                            }
                        val t = Treatment("bench-$d-$i", kind, amount, at, modifiedAt = at, origin = TreatmentOrigin.Phone)
                        data.treatments.upsertIfNewer(TreatmentRecord(t))
                        n++
                    }
                }
                log("filled $n treatments over $days days", t0)
            }

            val db = context.getDatabasePath(SukraraDatabase.FILE)
            val wal = java.io.File(db.path + "-wal")
            // the file's own header (as of the last checkpoint): page size at 16, page count at 28, free pages at 36
            val head = ByteArray(40).also { b -> java.io.RandomAccessFile(db, "r").use { it.readFully(b) } }
            val buf = java.nio.ByteBuffer.wrap(head)
            Log.i(
                TAG,
                "db ${db.length() / 1024} KiB, wal ${wal.length() / 1024} KiB, page ${buf.getShort(16).toInt() and 0xffff} B, " +
                    "pages ${buf.getInt(28)}, free ${buf.getInt(36)}",
            )

            time("span() (a person change's loss)") { data.readings.span().let { "${it.count} readings, ${it.slots} slots" } }
            time("treatments span()") {
                data.treatments
                    .span()
                    .count
                    .toString()
            }
            time("latest()") {
                data.readings
                    .latest()
                    .first()
                    ?.t
                    .toString()
            }
            time("hub window 24 h (+ trend lookback)") {
                graph.readings
                    .window(now - GlucoseHubImpl.WINDOW)
                    .first()
                    .size
                    .toString()
            }
            time("home's stored days (31 d)") {
                graph.readings
                    .range(now - GlucoseHistory.DAYS, now - GlucoseHistory.SPLIT)
                    .size
                    .toString()
            }
            val nowS = now.epochSecond
            val longest = data.readings.range(now - Duration.ofDays(Report.LONGEST.toLong()), now)
            time("report read (${Report.LONGEST} d, no trend)") {
                data.readings
                    .range(now - Duration.ofDays(Report.LONGEST.toLong()), now)
                    .size
                    .toString()
            }
            val points = longest.map { it.toPoint() }
            for (d in Report.DAYS) {
                time("report count $d d") {
                    Report
                        .metrics(points, nowS, d, Bands())
                        .tir.coverage
                        .toString()
                }
            }
            time(
                "history fill scan (slotsPerHour 90 d)",
            ) {
                data.historyImport
                    .slotsPerHour(now - Duration.ofDays(90), now)
                    .size
                    .toString()
            }
            time(
                "follower backfill: an hour",
            ) {
                graph.readings
                    .range(now - Duration.ofHours(2), now - Duration.ofHours(1))
                    .size
                    .toString()
            }
            time("follower backfill: a day") {
                graph.readings
                    .range(now - Duration.ofDays(1), now)
                    .size
                    .toString()
            }
            time("spanOf(relay) (Advanced)") {
                data.readings
                    .spanOf(setOf(SourceId.Relay))
                    .count
                    .toString()
            }
            time("spanOf(sensor) (inferred source)") {
                data.readings
                    .spanOf(app.mauri.sukrara.core.model.SourceKind.Sensor.readings)
                    .count
                    .toString()
            }
            time("treatments since 31 d (Treatments page)") {
                data.treatments
                    .since(now - Duration.ofDays(31))
                    .first()
                    .size
                    .toString()
            }
            time("pen: every insulin entry") {
                data.penLedger
                    .insulin()
                    .size
                    .toString()
            }
            time("treatments changedSince(EPOCH)") {
                data.treatments
                    .changedSince(Instant.EPOCH)
                    .size
                    .toString()
            }
            val exporter = graph.integrations.exporter
            for (p in listOf(ExportPeriod.Days(30), ExportPeriod.All)) {
                var d: app.mauri.sukrara.integrations.export.ExportData? = null
                time("export count $p") {
                    exporter
                        .load(p)
                        .also { d = it }
                        .glucoseMinutes
                        .toString()
                }
                time("export write $p") {
                    val chars = CountingAppendable()
                    exporter.write(d!!, chars)
                    "${chars.chars / 1024} KiB"
                }
            }
            val rt = Runtime.getRuntime()
            Log.i(TAG, "heap used ${(rt.totalMemory() - rt.freeMemory()) / 1_048_576} MiB of ${rt.maxMemory() / 1_048_576} MiB")
            Log.i(TAG, "done")
        }
    }

    /** Runs [block] 3 times; logs the first (cold) and the fastest. */
    private suspend fun time(
        what: String,
        block: suspend () -> String,
    ) {
        val ms = ArrayList<Double>()
        var result = ""
        repeat(3) {
            val t0 = System.nanoTime()
            result = block()
            ms += (System.nanoTime() - t0) / 1e6
        }
        Log.i(TAG, "%s: first %.1f ms, best %.1f ms (%s)".format(what, ms.first(), ms.min(), result))
    }

    private fun log(
        what: String,
        t0: Long,
    ) = Log.i(TAG, "%s in %.1f s".format(what, (System.nanoTime() - t0) / 1e9))

    private class CountingAppendable : Appendable {
        var chars = 0L

        override fun append(csq: CharSequence?): Appendable = apply { chars += csq?.length ?: 4 }

        override fun append(
            csq: CharSequence?,
            start: Int,
            end: Int,
        ): Appendable = apply { chars += end - start }

        override fun append(c: Char): Appendable = apply { chars++ }
    }
}

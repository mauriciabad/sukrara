// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.model.GlucoseRange
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.AutomaticDose
import app.mauri.sukrara.core.model.storage.HistoryImport
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * CareLink's *Data export (CSV)* (docs/52 "What maps to what", contracts/history/carelink-csv.json): the sensor's
 * glucose, the pump's manual boluses (the delivered dose, at the programmed row's time) and the bolus wizard's carbs.
 * Never an automatic dose (docs/51 D4: a logged rapid dose mutes highs for an hour): only the [MANUAL] sources are kept,
 * an unknown one is left out, never guessed. Everything else the pump wrote (automatic insulin, basal, suspends, alerts,
 * meter BGs, clock changes) is counted as [Parsed.pumpEvents]; Sensor rows that are no reading as [Parsed.skipped].
 *
 * - Layout: UTF-8 (a BOM dropped), `;` or `,` cells, `,` or `.` decimals, CRLF or LF; the header block (name, serials,
 *   birth date) is never read; each section line `-------;<device>;Pump|Sensor;<serial>;…` (or *Aggregated Auto Insulin
 *   Data*) is followed by its column names, found by name, else by their place in the 54-column layout (a translated
 *   export). Rows in any order.
 * - Times are pump-local (the 780G's clock, set by hand). Each device ([Device], by serial) is placed on its own: its
 *   `New Device Time` rows move every row before them onto its newest clock ([walk]), then [anchor] finds that clock's
 *   offset from UTC, and [place] turns the rows into readings and entries.
 * - Read in memory only; nothing here keeps or logs a value, a name or a serial (a serial goes into an entry's id only
 *   as part of a hash).
 */
object CareLinkCsv {
    /** The manual bolus sources (the automatic-dose guard's allow-list: anything else, automatic or unknown, is left out). */
    val MANUAL = AutomaticDose.CARELINK_CSV_GIVEN

    private const val MGDL_PER_MMOL = 18.0182

    /** Two rows of one Bolus Number this far apart are two boluses (the pump reuses its numbers). */
    private const val SAME_BOLUS_S = 12 * 3600L

    /** At least this many of a device's last day's readings must agree on an offset with stored ones. */
    private const val MIN_MATCHES = 3

    /** One reading below the last: the 780G writes one every 5 minutes (and some slack). */
    private const val READING_STEP_S = 330L

    /** A pump's clock is never further than this from UTC. */
    private const val MAX_OFFSET_S = 15 * 3600L

    /** How long the live channel keeps an answer's pump clock (its pins' and anchors' 26 h, `CareLinkParse.PIN_KEEP_S`). */
    private const val LIVE_KEEP_S = 26 * 3600L

    /**
     * One pump clock of the live CareLink channel (its state's `clocks.anchors`, oldest first): [offsetS] = pump-local −
     * UTC (s), the newest upload it held for ([lastS], epoch s). It holds from the one before it on (the oldest from
     * [LIVE_KEEP_S] before its last upload), the newest also after its last upload.
     */
    data class LiveClock(
        val offsetS: Long,
        val lastS: Long,
    )

    /** A reading or entry in the device's newest clock (epoch s read as if it were UTC). */
    data class LocalReading(
        val local: Long,
        val mgdl: Int,
    )

    data class LocalEntry(
        val kind: TreatmentKind,
        val amount: Double,
        val local: Long,
        /** What the entry's id is made from: kind, serial and the pump's own time text. */
        val key: String,
    )

    /** One pump (by its serial): what it wrote, on its newest clock. */
    data class Device(
        val serial: String,
        val readings: List<LocalReading>,
        val entries: List<LocalEntry>,
        /** Its newest row's time (the export's end for this device). */
        val newest: Long,
    ) {
        override fun toString() = "Device(${readings.size} readings, ${entries.size} entries)"
    }

    data class Parsed(
        val devices: List<Device>,
        /** Pump and Aggregated rows nothing was kept from: automatic insulin, unknown sources, basal, alerts, … */
        val pumpEvents: Int,
        /** Sensor rows that are no reading (exceptions, markers, empty). */
        val skipped: Int,
    )

    sealed interface Result {
        data class Ok(
            val parsed: Parsed,
        ) : Result

        data class Refused(
            val why: FileProblem,
        ) : Result
    }

    /** Whether [text] is CareLink's export: a section line, or a header with `Index` and `Bolus Source` / `Sensor Glucose`. */
    fun isCareLink(text: String): Boolean = separator(text.removePrefix("\uFEFF")) != null

    /** The cell separator: the one after a section line's dashes or after a header's `Index`; null = not CareLink's. */
    private fun separator(text: String): Char? {
        for (line in text.lineSequence().take(MAX_HEADER_LINES)) {
            val l = line.trimStart('"')
            if (l.startsWith("-------") && ("Pump" in l || "Sensor" in l)) {
                return l.firstOrNull { it in SEPARATORS }
            }
            if (l.startsWith("Index") && l.length > 5 && l[5] in SEPARATORS &&
                ("Bolus Source" in l || "Sensor Glucose" in l)
            ) {
                return l[5]
            }
        }
        return null
    }

    private const val MAX_HEADER_LINES = 40
    private val SEPARATORS = setOf(';', ',', '\t')

    /** The 54 English column names at their places (a translated export is read by these places). */
    private val COLUMNS =
        listOf(
            "Index",
            "Date",
            "Time",
            "New Device Time",
            "BG Source",
            "BG Reading",
            "Linked BG Meter ID",
            "Basal Rate",
            "Temp Basal Amount",
            "Temp Basal Type",
            "Temp Basal Duration",
            "Bolus Type",
            "Bolus Volume Selected",
            "Bolus Volume Delivered",
            "Bolus Duration",
            "Prime Type",
            "Prime Volume Delivered",
            "Estimated Reservoir Volume after Fill",
            "Alert",
            "User Cleared Alerts",
            "Suspend",
            "Rewind",
            "BWZ Estimate",
            "BWZ Target High BG",
            "BWZ Target Low BG",
            "BWZ Carb Ratio",
            "BWZ Insulin Sensitivity",
            "BWZ Carb Input",
            "BWZ BG/SG Input",
            "BWZ Correction Estimate",
            "BWZ Food Estimate",
            "BWZ Active Insulin",
            "BWZ Status",
            "System BG Check",
            "Sensor Glucose",
            "ISIG Value",
            "Event Marker",
            "Bolus Number",
            "Bolus Cancellation Reason",
            "BWZ Unabsorbed Insulin Total",
            "Final Bolus Estimate",
            "Scroll Step Size",
            "Insulin Action Curve Time",
            "Sensor System BG Check Rejected Reason",
            "Preset Bolus",
            "Bolus Source",
        )

    /** A section's columns: each wanted name's place (by name, else its place in [COLUMNS]). */
    private class Columns(
        header: List<String>,
    ) {
        private val names = header.map { it.trim() }
        private val english = names.any { it.startsWith("Sensor Glucose") || it.startsWith("Bolus Volume Delivered") }

        fun at(name: String): Int =
            names.indexOfFirst { it == name || it.startsWith("$name (") }.takeIf { it >= 0 }
                ?: if (english) -1 else COLUMNS.indexOf(name)

        val date = at("Date").coerceAtLeast(1)
        val time = at("Time").coerceAtLeast(2)
        val newTime = at("New Device Time")
        val glucose = at("Sensor Glucose")
        val mmol = names.getOrNull(glucose).orEmpty().contains("mmol", ignoreCase = true)
        val bolusType = at("Bolus Type")
        val selected = at("Bolus Volume Selected")
        val delivered = at("Bolus Volume Delivered")
        val carbs = at("BWZ Carb Input")
        val carbsInGrams = names.getOrNull(carbs).orEmpty().let { !it.contains("exchange", ignoreCase = true) }
        val wizard = at("BWZ Status")
        val number = at("Bolus Number")
        val source = at("Bolus Source")
    }

    private enum class Kind { Pump, Aggregated, Sensor, Unknown }

    private class Row(
        val serial: String,
        val kind: Kind,
        val section: Int,
        val cols: Columns,
        val cells: List<String>,
        val local: Long,
        /** The row's own date and time text (an entry's id). */
        val stamp: String,
    ) {
        /** Moved onto the device's newest clock by [walk]. */
        var shift = 0L

        fun cell(i: Int): String = if (i < 0) "" else cells.getOrElse(i) { "" }.trim()

        val at: Long get() = local + shift
    }

    /** Reads [text]: refused when it isn't CareLink's export, or a time can't be read. */
    fun parse(text: String): Result {
        val body = text.removePrefix("\uFEFF")
        val sep = separator(body) ?: return Result.Refused(FileProblem.NotGlucoseData)
        val lines = HistoryCsv.rows(body, sep)
        val rows = ArrayList<Row>()
        var serial = ""
        var kind = Kind.Unknown
        var section = 0
        var cols: Columns? = null
        for (cells in lines) {
            val first = cells.firstOrNull()?.trim().orEmpty()
            if (first.startsWith("-------")) {
                section++
                serial = cells.getOrNull(3)?.trim().orEmpty()
                kind =
                    when {
                        cells.any { it.contains("Aggregated", ignoreCase = true) } -> Kind.Aggregated
                        cells.getOrNull(2)?.trim() == "Sensor" -> Kind.Sensor
                        cells.getOrNull(2)?.trim() == "Pump" -> Kind.Pump
                        else -> Kind.Unknown
                    }
                cols = null
                continue
            }
            if (cols == null) {
                // the section's column names: the next row that isn't a data row
                if (cells.size >= 10 && first.isNotEmpty() && first.replace(',', '.').toDoubleOrNull() == null) cols = Columns(cells)
                continue
            }
            val c = cols
            if (cells.size < 3 || first.replace(',', '.').toDoubleOrNull() == null) continue
            val date = cells.getOrElse(c.date) { "" }.trim()
            val time = cells.getOrElse(c.time) { "" }.trim()
            if (date.isEmpty() && time.isEmpty()) continue
            val local = local(date, time) ?: return Result.Refused(FileProblem.UnknownDates("$date $time".trim()))
            rows += Row(serial, kind, section, c, cells, local, "$date $time")
        }
        if (rows.isEmpty()) return Result.Refused(FileProblem.NotGlucoseData)

        var pumpEvents = 0
        var skipped = 0
        val devices = ArrayList<Device>()
        for ((s, mine) in rows.groupBy { it.serial }) {
            walk(mine)
            val readings = ArrayList<LocalReading>()
            val entries = ArrayList<LocalEntry>()
            val bolusRows = ArrayList<Row>()
            for (r in mine) {
                val sensor = r.kind == Kind.Sensor || (r.kind == Kind.Unknown && r.cell(r.cols.glucose).isNotEmpty())
                when {
                    r.kind == Kind.Aggregated -> {
                        pumpEvents++
                    }

                    sensor -> {
                        val mgdl = glucose(r.cell(r.cols.glucose), r.cols.mmol)
                        if (mgdl == null) skipped++ else readings += LocalReading(r.at, mgdl)
                    }

                    r.cell(r.cols.number).isNotEmpty() || r.cell(r.cols.selected).isNotEmpty() || r.cell(r.cols.delivered).isNotEmpty() -> {
                        bolusRows += r
                    }

                    r.cell(r.cols.wizard).isNotEmpty() -> {
                        val grams = number(r.cell(r.cols.carbs))
                        if (r.cols.carbsInGrams && r.cell(r.cols.wizard).equals("Delivered", ignoreCase = true) && grams != null &&
                            grams > 0
                        ) {
                            entries += LocalEntry(TreatmentKind.Carbs, Math.round(grams).toDouble(), r.at, "carbs:$s:${r.stamp}")
                        } else {
                            pumpEvents++
                        }
                    }

                    else -> {
                        pumpEvents++
                    }
                }
            }
            for (bolus in boluses(bolusRows)) {
                val sources = bolus.map { it.cell(it.cols.source) }.filter { it.isNotEmpty() }.toSet()
                val delivered =
                    bolus
                        .groupBy { it.cell(it.cols.bolusType) }
                        .values
                        .sumOf { part -> part.mapNotNull { number(it.cell(it.cols.delivered)) }.maxOrNull() ?: 0.0 }
                if (sources.isEmpty() || sources.any(AutomaticDose::careLinkCsv) || delivered <= 0) {
                    pumpEvents += bolus.size
                    continue
                }
                val start = bolus.minBy { it.at }
                entries +=
                    LocalEntry(TreatmentKind.RapidInsulin, Math.round(delivered * 1000) / 1000.0, start.at, "bolus:$s:${start.stamp}")
            }
            if (readings.isNotEmpty() || entries.isNotEmpty()) {
                devices += Device(s, readings.sortedBy { it.local }, entries.sortedBy { it.local }, mine.maxOf { it.at })
            }
        }
        return Result.Ok(Parsed(devices, pumpEvents, skipped))
    }

    /** The bolus rows as boluses: one Bolus Number within [SAME_BOLUS_S]; a row without a number is one of its own. */
    private fun boluses(rows: List<Row>): List<List<Row>> {
        val out = ArrayList<List<Row>>()
        for ((number, same) in rows.groupBy { it.cell(it.cols.number) }) {
            val sorted = same.sortedBy { it.at }
            if (number.isEmpty()) {
                sorted.forEach { out += listOf(it) }
                continue
            }
            var current = ArrayList<Row>()
            for (r in sorted) {
                if (current.isNotEmpty() && r.at - current.first().at > SAME_BOLUS_S) {
                    out += current
                    current = ArrayList()
                }
                current += r
            }
            if (current.isNotEmpty()) out += current
        }
        return out
    }

    /**
     * Moves every row of one device onto its newest clock: each `New Device Time` row (the clock went from its `Time` to
     * its new time) moves the rows written before it by the change. A row before a change forward is one older than the
     * old time; after a change back, the hour that was written twice is settled by the row's place in its section
     * (CareLink lists newest first: the later pass comes first, then the times jump up to the earlier pass), and in the
     * section of the change row itself, by that row's place. Rows the new clock wrote for the minutes before a change
     * back (a batch written after it) follow its rows a reading's step apart: they stay; past them, the jump up.
     */
    private fun walk(rows: List<Row>) {
        val changes =
            rows.mapNotNull { r ->
                val text = r.cell(r.cols.newTime).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val parts = text.split(' ', 'T').filter { it.isNotEmpty() }
                val new = local(parts.getOrElse(0) { "" }, parts.getOrElse(1) { "" }) ?: return@mapNotNull null
                r to new
            }
        if (changes.isEmpty()) return
        val sections = rows.groupBy { it.section }.values.map(::newestFirst)
        for ((change, new) in changes) {
            val old = change.local
            val delta = new - old
            for (section in sections) {
                var later = true
                var previous: Long? = null
                // the row above on the new clock (a reading's step below it is the new clock writing the minutes
                // before the change, as the CSV of 2026-12-05 showed)
                var above: Long? = null
                for (r in section) {
                    if (r === change) {
                        later = false
                        continue
                    }
                    val l = r.local
                    val before =
                        if (delta >= 0) {
                            l < old
                        } else {
                            when {
                                !later -> {
                                    true
                                }

                                l < new -> {
                                    val step = above?.let { it - l }
                                    if (step != null && step in 0..READING_STEP_S) {
                                        false
                                    } else {
                                        later = false
                                        true
                                    }
                                }

                                l >= old -> {
                                    false
                                }

                                // the hour written twice
                                previous != null && l > previous -> {
                                    later = false
                                    true
                                }

                                else -> {
                                    previous = l
                                    false
                                }
                            }
                        }
                    if (!before) above = l
                    if (before) r.shift += delta
                }
            }
        }
    }

    /** A section's rows newest first (as CareLink lists them; reversed when a section is mostly oldest first). */
    private fun newestFirst(rows: List<Row>): List<Row> {
        var up = 0
        var down = 0
        for (i in 1 until rows.size) {
            if (rows[i].local > rows[i - 1].local) up++
            if (rows[i].local < rows[i - 1].local) down++
        }
        return if (up > down) rows.reversed() else rows
    }

    /**
     * The device's clock offset from UTC (s, pump-local − UTC): the whole minutes most of its last day's readings agree on
     * with the same value already stored ([stored], any source, within a minute either side), when at least
     * [MIN_MATCHES] do and no other offset comes close; else the live channel's pump clock that held at the device's
     * newest row ([live], docs/52 D7 (2)); else [zone]'s offset at that row. The phone's zone is the last guess: a pump
     * set by hand an hour off it would place every bolus an hour off its live copy, a second time.
     */
    fun anchor(
        device: Device,
        stored: List<Reading>,
        zone: ZoneId,
        live: List<LiveClock> = emptyList(),
    ): Long = lined(device, stored, zone) ?: liveOffset(device, live) ?: zoneOffset(device, zone)

    /** The [live] pump clock (pump-local − UTC, s) that held at the device's newest row; null when none reaches it. */
    fun liveOffset(
        device: Device,
        live: List<LiveClock>,
    ): Long? {
        var from = (live.firstOrNull() ?: return null).lastS - LIVE_KEEP_S
        for ((i, c) in live.withIndex()) {
            val at = device.newest - c.offsetS
            if (at >= from && (at <= c.lastS || i == live.lastIndex)) return c.offsetS
            from = c.lastS
        }
        return null
    }

    private fun zoneOffset(
        device: Device,
        zone: ZoneId,
    ): Long =
        zone.rules
            .getOffset(LocalDateTime.ofEpochSecond(device.newest, 0, ZoneOffset.UTC))
            .totalSeconds
            .toLong()

    /**
     * [anchor] by the stored readings alone: null when they don't line the device's last day up (after a pump clock
     * change the phone's zone would be a guess, docs/51 "Clocks").
     */
    fun lined(
        device: Device,
        stored: List<Reading>,
        zone: ZoneId,
    ): Long? {
        val fallback = zoneOffset(device, zone)
        val day = device.readings.filter { it.local > device.newest - 86_400 }
        val byValue = stored.groupBy { it.mgdl }
        val minutes = HashMap<Long, Int>()
        for (r in day) {
            for (s in byValue[r.mgdl].orEmpty()) {
                val d = r.local - s.t.epochSecond
                if (abs(d) > MAX_OFFSET_S) continue
                val m = Math.floorDiv(d + 30, 60L)
                minutes[m] = (minutes[m] ?: 0) + 1
            }
        }
        if (minutes.isEmpty()) return null

        fun score(m: Long) = (minutes[m - 1] ?: 0) + (minutes[m] ?: 0) + (minutes[m + 1] ?: 0)
        val best = minutes.keys.maxWith(compareBy<Long>({ score(it) }, { minutes[it] ?: 0 }, { -abs(it * 60 - fallback) }))
        val runnerUp = minutes.keys.filter { abs(it - best) > 2 }.maxOfOrNull { score(it) } ?: 0
        if (score(best) < MIN_MATCHES || score(best) < 2 * runnerUp) return null
        val exact = listOf(best - 1, best, best + 1).maxWith(compareBy({ minutes[it] ?: 0 }, { -abs(it - best) }))
        return exact * 60
    }

    /**
     * [parsed] placed with each device's [offsets] (pump-local − UTC, s; a device without one is left out): its readings and its
     * entries, read-only pump entries (*From your pump*) that are imported (never uploaded).
     */
    fun place(
        parsed: Parsed,
        offsets: Map<String, Long>,
    ): FileHistory {
        val source = ImportSource.CareLink
        val readings = ArrayList<Reading>()
        val treatments = ArrayList<TreatmentRecord>()
        for (d in parsed.devices) {
            // a pump whose clock couldn't be told is left out, never guessed (docs/51 "Clocks")
            val offset = offsets[d.serial] ?: continue
            d.readings.mapTo(readings) { Reading(Instant.ofEpochSecond(it.local - offset), it.mgdl, null, source.readings) }
            d.entries.mapTo(treatments) { e ->
                val at = Instant.ofEpochSecond(e.local - offset)
                TreatmentRecord(
                    Treatment(HistoryImport.treatmentId(source, e.key), e.kind, e.amount, at, "", at, false, TreatmentOrigin.Phone),
                    via = TreatmentRecord.FROM_CARELINK,
                    importedFrom = source,
                )
            }
        }
        return FileHistory(source, readings, treatments, parsed.skipped, parsed.pumpEvents)
    }

    /** A date (`YYYY/MM/DD`, `YYYY-MM-DD`) and time (`H:MM[:SS]`) as epoch s read as UTC; null when it isn't one. */
    private fun local(
        date: String,
        time: String,
    ): Long? {
        val d = DATE.matchEntire(date) ?: return null
        val t = TIME.matchEntire(time) ?: return null
        return runCatching {
            LocalDateTime
                .of(
                    LocalDate.of(d.groupValues[1].toInt(), d.groupValues[2].toInt(), d.groupValues[3].toInt()),
                    LocalTime.of(t.groupValues[1].toInt(), t.groupValues[2].toInt(), t.groupValues[3].ifEmpty { "0" }.toInt()),
                ).toEpochSecond(ZoneOffset.UTC)
        }.getOrNull()
    }

    private val DATE = Regex("(\\d{4})[/-](\\d{1,2})[/-](\\d{1,2})")
    private val TIME = Regex("(\\d{1,2}):(\\d{2})(?::(\\d{2}))?")

    /** A glucose cell: a number (mg/dL, or mmol/L with `.` or `,`), or LO / HI; null when it's empty or not a value. */
    private fun glucose(
        cell: String,
        mmol: Boolean,
    ): Int? {
        if (cell.equals("LO", ignoreCase = true)) return GlucoseRange.LO // card-ok: reads a file's LO cell, never shown
        if (cell.equals("HI", ignoreCase = true)) return GlucoseRange.HI // card-ok: reads a file's HI cell, never shown
        val v = number(cell)?.takeIf { it > 0 } ?: return null
        return (if (mmol) v * MGDL_PER_MMOL else v).roundToInt()
    }

    private fun number(cell: String): Double? =
        cell
            .trim()
            .replace(',', '.')
            .takeIf { it.isNotEmpty() }
            ?.toDoubleOrNull()
            ?.takeIf { it.isFinite() }
}

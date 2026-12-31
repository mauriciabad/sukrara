// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.model.GlucoseRange
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingRank
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.AutoDose
import app.mauri.sukrara.core.model.pump.AutomaticDose
import app.mauri.sukrara.core.model.pump.PumpSpan
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.storage.HistoryImport
import app.mauri.sukrara.core.model.storage.ImportEntry
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.model.storage.PumpReport
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TreeMap
import java.util.TreeSet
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
 *   offset from UTC, and [place] turns the rows into readings and entries. The pump's own stamps tell best: the live
 *   CareLink channel placed the same ones ([pinned]), so an import always agrees with it (docs/52 "Duplicates", #315).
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

    /** And this many when only the values tell: a handful agree by chance hours away. */
    private const val MIN_LINED = 6

    /** At least this many readings at the same times before they can contradict a clock. */
    private const val MIN_COMPARED = 6

    /** One reading below the last: the 780G writes one every 5 minutes (and some slack). */
    private const val READING_STEP_S = 330L

    /** The live answers drop a reading's seconds: the same stamp, this close (s). */
    private const val SAME_STAMP_S = 60L

    /** Rows further apart than this (s) are days CareLink got no upload for: the report doesn't speak for them. */
    private const val COVER_GAP_S = 3 * 3600L

    /** A bolus of the report's first minutes (s) may have started the day before, in the rows it doesn't have. */
    private const val CUT_S = 30 * 60L

    /** Delivered this much under what was programmed is rounding, not a stop. */
    private const val SAME_DOSE = 0.0125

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
        /** As the pump wrote it, before [walk] moved it onto its newest clock. */
        val raw: Long = local,
    )

    data class LocalEntry(
        val kind: TreatmentKind,
        val amount: Double,
        val local: Long,
        /** What the entry's id is made from: kind, serial and the pump's own time text. */
        val key: String,
        /** When the pump wrote the bolus as delivered (its last row). */
        val until: Long = local,
        val raw: Long = local,
        /** Only its delivered row, in the report's first minutes: it started before them. */
        val cut: Boolean = false,
    )

    /** A clock's offset (pump-local − UTC, s); [sure]: something else says so too, not only the phone's zone. */
    data class Anchor(
        val offsetS: Long,
        val sure: Boolean,
    )

    /** One pump (by its serial): what it wrote, on its newest clock. */
    data class Device(
        val serial: String,
        val readings: List<LocalReading>,
        val entries: List<LocalEntry>,
        /** Its newest row's time (the export's end for this device). */
        val newest: Long,
        /** Doses and meals it lists that are no entry (automatic, an unknown source, a meal not bolused). */
        val others: List<LocalEntry> = emptyList(),
        /** Where it lists everything the pump did: its rows without a long hole, from its first pump row to its last. */
        val covers: List<LongRange> = emptyList(),
        /** What its pump rows say besides: [CareLinkPumpRows]. */
        val pump: CareLinkPumpRows.Events = CareLinkPumpRows.Events(),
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
        val duration = at("Bolus Duration")
        val cancelled = at("Bolus Cancellation Reason")
        val suspend = at("Suspend")
        val rewind = at("Rewind")
        val prime = at("Prime Type")
        val primeUnits = at("Prime Volume Delivered")
        val reservoir = at("Estimated Reservoir Volume after Fill")
        val alert = at("Alert")
        val cleared = at("User Cleared Alerts")
        val activeInsulin = at("BWZ Active Insulin")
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
            val others = ArrayList<LocalEntry>()
            val pumpRows = ArrayList<CareLinkPumpRows.Row>()
            val hers = ArrayList<CareLinkPumpRows.Bolus>()
            val doses = ArrayList<AutoDose>()
            var exchanges = false
            val bolusRows = ArrayList<Row>()
            for (r in mine) {
                val sensor = r.kind == Kind.Sensor || (r.kind == Kind.Unknown && r.cell(r.cols.glucose).isNotEmpty())
                when {
                    r.kind == Kind.Aggregated -> {
                        pumpEvents++
                    }

                    sensor -> {
                        val mgdl = glucose(r.cell(r.cols.glucose), r.cols.mmol)
                        if (mgdl == null) skipped++ else readings += LocalReading(r.at, mgdl, r.local)
                    }

                    r.cell(r.cols.number).isNotEmpty() || r.cell(r.cols.selected).isNotEmpty() || r.cell(r.cols.delivered).isNotEmpty() -> {
                        bolusRows += r
                    }

                    r.cell(r.cols.wizard).isNotEmpty() -> {
                        if (r.cell(r.cols.activeInsulin).isNotEmpty()) pumpRows += pumpRow(r)
                        val grams = number(r.cell(r.cols.carbs))
                        if (r.cols.carbsInGrams && r.cell(r.cols.wizard).equals("Delivered", ignoreCase = true) && grams != null &&
                            grams > 0
                        ) {
                            entries +=
                                LocalEntry(TreatmentKind.Carbs, Math.round(grams).toDouble(), r.at, "carbs:$s:${r.stamp}", raw = r.local)
                        } else {
                            pumpEvents++
                            if (grams != null && grams > 0) {
                                exchanges = exchanges || !r.cols.carbsInGrams
                                others += LocalEntry(TreatmentKind.Carbs, Math.round(grams).toDouble(), r.at, "")
                            }
                        }
                    }

                    else -> {
                        pumpEvents++
                        pumpRows += pumpRow(r)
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
                val start = bolus.minBy { it.at }
                val entry =
                    LocalEntry(
                        TreatmentKind.RapidInsulin,
                        Math.round(delivered * 1000) / 1000.0,
                        start.at,
                        "bolus:$s:${start.stamp}",
                        until = bolus.maxOf { it.at },
                        raw = start.local,
                        cut =
                            bolus.all { it.cell(it.cols.delivered).isNotEmpty() } &&
                                start.local - Math.floorDiv(mine.minOf { it.local }, 86_400L) * 86_400 < CUT_S,
                    )
                val auto = sources.singleOrNull()?.let { CareLinkPumpRows.AUTO[it] }
                if (auto != null && delivered > 0) {
                    // an automatic dose for the pump's history, never a treatment
                    doses += AutoDose(entry.local, entry.amount, auto)
                    others += entry
                } else if (sources.isEmpty() || sources.any(AutomaticDose::careLinkCsv) || delivered <= 0) {
                    pumpEvents += bolus.size
                    if (delivered > 0) others += entry
                } else {
                    entries += entry
                    hers += details(bolus, entry)
                }
            }
            val (events, read) = CareLinkPumpRows.read(pumpRows)
            pumpEvents -= read
            if (readings.isNotEmpty() || entries.isNotEmpty()) {
                devices +=
                    Device(
                        s,
                        readings.sortedBy { it.local },
                        entries.sortedBy { it.local },
                        mine.maxOf { it.at },
                        others,
                        // meals in exchanges can't be told from grams: nothing is corrected by such a report
                        if (exchanges) emptyList() else covers(mine),
                        CareLinkPumpRows.Events(
                            doses.sortedBy { it.t },
                            events.stops,
                            events.modes,
                            events.parts,
                            events.alarms,
                            events.iob,
                            hers.sortedBy { it.at },
                            events.filledSets,
                        ),
                    )
            }
        }
        return Result.Ok(Parsed(devices, pumpEvents, skipped))
    }

    private fun pumpRow(r: Row) =
        CareLinkPumpRows.Row(
            r.at,
            r.local,
            r.cell(r.cols.suspend),
            r.cell(r.cols.rewind),
            r.cell(r.cols.prime),
            number(r.cell(r.cols.primeUnits)),
            number(r.cell(r.cols.reservoir)),
            r.cell(r.cols.alert),
            r.cell(r.cols.cleared),
            number(r.cell(r.cols.activeInsulin)),
        )

    /** What was programmed, the slow part (a square bolus, a dual wave's second) and whether it was stopped. */
    private fun details(
        rows: List<Row>,
        entry: LocalEntry,
    ): CareLinkPumpRows.Bolus {
        fun most(
            of: List<Row>,
            cell: (Row) -> String,
        ) = of.groupBy { it.cell(it.cols.bolusType) }.values.sumOf { part -> part.mapNotNull { number(cell(it)) }.maxOrNull() ?: 0.0 }
        val programmed = most(rows) { it.cell(it.cols.selected) }
        val slow = rows.filter { it.cell(it.cols.bolusType).contains("square", ignoreCase = true) }
        val minutes =
            slow.firstNotNullOfOrNull { r -> TIME.matchEntire(r.cell(r.cols.duration)) }?.let {
                it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt()
            }
        return CareLinkPumpRows.Bolus(
            entry.key,
            entry.local,
            entry.amount,
            Math.round(maxOf(programmed, entry.amount) * 1000) / 1000.0,
            most(slow) { it.cell(it.cols.delivered) }.takeIf { it > 0 },
            minutes?.takeIf { it > 0 },
            cancelled = rows.any { it.cell(it.cols.cancelled).isNotEmpty() } || entry.amount < programmed - SAME_DOSE,
        )
    }

    private fun covers(rows: List<Row>): List<LongRange> {
        val pump = rows.filter { it.kind == Kind.Pump }.map { it.at }
        if (pump.isEmpty()) return emptyList()
        val span = pump.min()..pump.max()
        val out = ArrayList<LongRange>()
        for (t in rows.filter { it.kind != Kind.Aggregated && it.at in span }.map { it.at }.sorted()) {
            val last = out.lastOrNull()
            if (last != null && t - last.last <= COVER_GAP_S) out[out.size - 1] = last.first..t else out += t..t
        }
        return out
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
     * The device's clock offset from UTC, by what tells it best: the live CareLink channel's own placing of the same
     * stamps ([pins], [pinned]); its readings stored here ([lined]); its pump clock that held at the device's newest row
     * ([live], docs/52 D7 (2)); the readings [stored] from any other source, else an earlier import's. With none of them,
     * [zone]'s offset at that row: a guess ([Anchor.sure] false), since a pump is set by hand. One that shares the live
     * channel's clock never stands beside its entries a second time, whatever the pump's clock is worth.
     */
    fun anchor(
        device: Device,
        stored: List<Reading>,
        zone: ZoneId,
        live: List<LiveClock> = emptyList(),
        pins: Map<String, Long> = emptyMap(),
        /** The imported readings stored here were placed on a clock known for sure. */
        importedSure: Boolean = false,
    ): Anchor {
        val mine = ImportSource.CareLink.readings
        val known =
            pinned(device, pins)
                ?: lined(device, stored.filter { it.source == SourceId.CareLink }, zone)
                ?: liveOffset(device, live)
                ?: lined(device, stored.filter { it.source != mine }, zone)
        if (known != null) return Anchor(known, sure = true)
        val imported = lined(device, stored.filter { it.source == mine }, zone)
        return Anchor(imported ?: zoneOffset(device, zone), sure = imported != null && importedSure)
    }

    /**
     * The offset by the stamps the live channel placed ([pins]: `SG|<naive s>|<mg/dL>` and `<type>|<naive s>|<amount ×
     * 1000>` → epoch s, `CareLinkClocks.pins`): the same pump wrote the same stamps, so they match as they are, whatever
     * clock it was on. The rows written since its last clock change speak first. Null: too few match, or they disagree.
     */
    fun pinned(
        device: Device,
        pins: Map<String, Long>,
    ): Long? {
        if (pins.isEmpty()) return null
        val byValue = HashMap<String, ArrayList<Pair<Long, Long>>>()
        for ((k, t) in pins) {
            val f = k.split("|")
            val naive = f.getOrNull(1)?.toLongOrNull() ?: continue
            byValue.getOrPut("${f[0]}|${f.getOrNull(2)}") { ArrayList() } += naive to t
        }
        val rows =
            device.readings.map { Triple("SG|${it.mgdl}", it.raw, it.local) } +
                device.entries.map {
                    val type = if (it.kind == TreatmentKind.Carbs) "MEAL" else "INSULIN"
                    Triple("$type|${Math.round(it.amount * 1000)}", it.raw, it.local)
                }

        fun offset(of: List<Triple<String, Long, Long>>): Long? {
            val votes = HashMap<Long, Int>()
            for ((key, raw, local) in of) {
                val (naive, t) = byValue[key]?.minByOrNull { abs(it.first - raw) } ?: continue
                // the same stamp: the row's time is the pin's, give or take the seconds the live answer dropped
                if (abs(naive - raw) <= SAME_STAMP_S) votes.merge(local - raw + naive - t, 1, Int::plus)
            }
            val best = votes.maxByOrNull { it.value } ?: return null
            val other = votes.filterKeys { it != best.key }.values.maxOrNull() ?: 0
            return best.key.takeIf { best.value >= MIN_MATCHES && best.value >= 2 * other }
        }
        return offset(rows.filter { it.second == it.third }) ?: offset(rows)
    }

    /** What [device]'s rows say of their own stamps once placed at [offsetS], as [pinned] reads it (an older window's pins). */
    fun pins(
        device: Device,
        offsetS: Long,
    ): Map<String, Long> =
        device.readings.associate { "SG|${it.raw}|${it.mgdl}" to it.local - offsetS } +
            device.entries.associate {
                val type = if (it.kind == TreatmentKind.Carbs) "MEAL" else "INSULIN"
                "$type|${it.raw}|${Math.round(it.amount * 1000)}" to it.local - offsetS
            }

    /**
     * Whether [device]'s readings placed at [offsetS] go with the ones [stored] at the same times: false when enough of
     * them are there to compare and most say another glucose, so the clock is wrong (it isn't the phone's zone after all).
     */
    fun agrees(
        device: Device,
        offsetS: Long,
        stored: List<Reading>,
    ): Boolean {
        val at = TreeMap<Long, Int>()
        stored.forEach { at[it.t.epochSecond] = it.mgdl }
        var near = 0
        var alike = 0
        for (r in device.readings) {
            val t = r.local - offsetS
            val k = listOfNotNull(at.floorKey(t), at.ceilingKey(t)).minByOrNull { abs(it - t) } ?: continue
            if (abs(k - t) > ReadingRank.SLOT.seconds) continue
            near++
            if (abs(at.getValue(k) - r.mgdl) <= maxOf(15, r.mgdl * 15 / 100)) alike++
        }
        return near < MIN_COMPARED || alike * 10 >= near * 6
    }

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
        if (score(best) < MIN_LINED || score(best) < 2 * runnerUp) return null
        val exact = listOf(best - 1, best, best + 1).maxWith(compareBy({ minutes[it] ?: 0 }, { -abs(it - best) })) * 60
        // a few equal values far away are chance: on the right clock nearly every reading with a stored one beside it is it
        val at = TreeSet(stored.map { it.t.epochSecond })
        val beside =
            day.count { r ->
                val t = r.local - exact
                listOfNotNull(at.floor(t), at.ceiling(t)).any { abs(it - t) <= SAME_STAMP_S + 30 }
            }
        return exact.takeIf { score(best) * 10 >= beside * 7 }
    }

    /**
     * [parsed] placed with each device's [offsets] (pump-local − UTC, s; a device without one is left out): its readings and its
     * entries, read-only pump entries (*From your pump*) that are imported (never uploaded). [sure]: those clocks are known,
     * so the report corrects what is stored from the pump ([FileHistory.report]).
     */
    fun place(
        parsed: Parsed,
        offsets: Map<String, Long>,
        sure: Boolean = false,
    ): FileHistory {
        val source = ImportSource.CareLink
        val readings = ArrayList<Reading>()
        val treatments = ArrayList<ImportEntry>()
        val others = ArrayList<ImportEntry>()
        val covers = ArrayList<Pair<Instant, Instant>>()
        val pump = ArrayList<PumpUpdate>()
        for (d in parsed.devices) {
            // a pump whose clock couldn't be told is left out, never guessed (docs/51 "Clocks")
            val offset = offsets[d.serial] ?: continue

            fun entry(e: LocalEntry): ImportEntry {
                val at = Instant.ofEpochSecond(e.local - offset)
                return ImportEntry(
                    TreatmentRecord(
                        Treatment(HistoryImport.treatmentId(source, e.key), e.kind, e.amount, at, "", at, false, TreatmentOrigin.Phone),
                        via = TreatmentRecord.FROM_CARELINK,
                        importedFrom = source,
                    ),
                    until = Instant.ofEpochSecond(e.until - offset),
                    cut = e.cut,
                )
            }
            d.readings.mapTo(readings) { Reading(Instant.ofEpochSecond(it.local - offset), it.mgdl, null, source.readings) }
            d.entries.mapTo(treatments, ::entry)
            d.others.mapTo(others, ::entry)
            pump += updates(d, offset, sure)
            d.covers.mapTo(covers) { Instant.ofEpochSecond(it.first - offset) to Instant.ofEpochSecond(it.last - offset) }
        }
        return FileHistory(
            source,
            readings,
            treatments,
            parsed.skipped,
            parsed.pumpEvents,
            if (sure) PumpReport(covers, others) else null,
            pump,
        )
    }

    /** [d]'s pump rows for the hub's imported history; on a clock known for sure they replace all there in its spans. */
    private fun updates(
        d: Device,
        offset: Long,
        sure: Boolean,
    ): List<PumpUpdate> =
        (if (sure) d.covers else emptyList()).map { PumpUpdate(covers = PumpSpan(it.first - offset, it.last - offset)) } +
            d.pump.update(offset)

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

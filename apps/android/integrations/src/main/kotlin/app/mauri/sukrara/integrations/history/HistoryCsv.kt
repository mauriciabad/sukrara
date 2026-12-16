// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.model.GlucoseRange
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.storage.HistoryImport
import app.mauri.sukrara.core.model.storage.ImportEntry
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.model.storage.PumpReport
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import java.io.Reader
import java.io.StringReader
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import kotlin.math.roundToInt

/** What a glucose file holds, ready for the import path. */
data class FileHistory(
    /**
     * [ImportSource.File] for a Sukrara export (this app's or the earlier app's), [ImportSource.LibreView] for LibreView's,
     * [ImportSource.CareLink] for CareLink's ([CareLinkCsv]).
     */
    val source: ImportSource,
    val readings: List<Reading>,
    val treatments: List<ImportEntry>,
    /** Rows that are nothing Sukrara keeps (finger-stick and ketone checks, food in servings, non-numeric amounts). */
    val skipped: Int,
    /** CareLink's: automatic insulin and pump events (basal, suspends, alerts…), which Sukrara doesn't keep. */
    val pumpEvents: Int = 0,
    /** CareLink's, its clock known: what the report covers ([PumpReport]); null: it corrects nothing. */
    val report: PumpReport? = null,
    /** CareLink's: the pump's own history for the hub ([CareLinkPumpRows]). */
    val pump: List<PumpUpdate> = emptyList(),
    /** CareLink's readings and entries left out: their pump's clock couldn't be told. */
    val noClock: Int = 0,
)

/** Why a file can't be imported. */
sealed interface FileProblem {
    /** Not LibreView's "Glucose Data" layout nor CareLink's export (any other CSV, a spreadsheet, a picture…). */
    data object NotGlucoseData : FileProblem

    /** The layout is right but its times can't be read: [example] is the first time that couldn't (as the file has it). */
    data class UnknownDates(
        val example: String,
    ) : FileProblem
}

/**
 * Reads a file in LibreView's "Glucose Data" layout (contracts/export): Sukrara's own CSV export, the earlier app's
 * *Export data* (the same format) and LibreView's *Download glucose data* file. Columns by position, as Tidepool's
 * LibreView driver reads them, so LibreView's translated headers work too; the unit from the glucose column's header.
 *
 * - Time: Sukrara's `Time (ISO 8601)` column (with the offset) when it has one, else `Device Timestamp` in the
 *   person's time zone, in whatever layout LibreView wrote it ([FileDates]: day, month or year first, 12 or 24 hours,
 *   one- or two-digit hours, seconds or not); a row with no time is left out. In the hour a clock change repeats, the
 *   second pass gets the later offset.
 * - Comma-separated; a file a spreadsheet saved again with `;` or tabs is read too. UTF-8 or UTF-16 ([decode]).
 * - Record type 0 (historic) and 1 (scan) are readings, LO / HI as the flags; 4 rapid / long insulin (meal + correction
 *   + user change when the rapid column is empty), 5 carbs in grams, 6 a note; the note text goes with its entry, and a
 *   note row on the same minute as a dose of the same device is that dose's note ([mergeNotes]).
 *   Strip glucose (finger-stick), ketones, food in servings and non-numeric amounts are counted as skipped: Sukrara
 *   has no record for them. A pen's priming column isn't read (the pen rebuilds its own record at its next read).
 * - Entries get stable ids from what the file says (device, kind, time as written, amount, note), so the same file
 *   imported again matches by id, in another time zone too; two equal doses of one minute are two (a split injection); `Entered By` (phone / mac / follower) is kept as the entry's origin.
 */
object HistoryCsv {
    private const val MGDL_PER_MMOL = 18.0182

    sealed interface Result {
        data class Ok(
            val history: FileHistory,
        ) : Result

        data class Refused(
            val why: FileProblem,
        ) : Result
    }

    /** Reads [text] whole ([scan], then [Rows]). [now] (when known) settles a file whose dates fit both day first and month first: see [FileDates]. */
    fun parse(
        text: String,
        zone: ZoneId,
        now: Instant? = null,
    ): Result {
        val layout =
            when (val s = scan(StringReader(text), zone, now)) {
                is Scan.Refused -> return Result.Refused(s.why)
                is Scan.Ok -> s.layout
            }
        val part = Part()
        Rows(StringReader(text), layout, zone).next(Int.MAX_VALUE, part)
        return Result.Ok(FileHistory(layout.source, part.readings, mergeNotes(part.treatments, part.places), part.skipped))
    }

    /** What the first pass ([scan]) found: how to read the rows ([Rows]). */
    internal data class Layout(
        val separator: Char,
        val mmol: Boolean,
        val source: ImportSource,
        /** The order of the file's local dates; null when it has none (every row has its ISO time). */
        val order: FileDates.Order?,
        val oldestFirst: Boolean,
        /** Records before the data: the lines above the column row, and the column row. */
        val head: Int,
    )

    internal sealed interface Scan {
        data class Ok(
            val layout: Layout,
        ) : Scan

        data class Refused(
            val why: FileProblem,
        ) : Scan
    }

    /**
     * The first pass over a file (#302: LibreView's holds years, read a record at a time, never whole): its column row in
     * the first [HEAD_LINES] records (else [FileProblem.NotGlucoseData]), the unit and whose file it is from the column
     * row, and the one order all its local dates fit ([FileDates.Vote]: else [FileProblem.UnknownDates] with the first
     * one that doesn't). [progress] gets the characters read so far, now and then.
     */
    internal fun scan(
        reader: Reader,
        zone: ZoneId,
        now: Instant?,
        progress: (Long) -> Unit = {},
    ): Scan {
        val records = Records(reader)
        val before = ArrayList<String>()
        var sep: Char? = null
        var header: List<String>? = null
        while (header == null) {
            val record = records.next() ?: return Scan.Refused(FileProblem.NotGlucoseData)
            for (s in SEPARATORS) {
                val row = cells(record, s)
                if (isHeader(row)) {
                    sep = s
                    header = row
                    break
                }
            }
            if (header == null) {
                before += record
                if (before.size >= HEAD_LINES) return Scan.Refused(FileProblem.NotGlucoseData)
            }
        }
        val separator = sep!!
        val mmol = header.getOrNull(4).orEmpty().contains("mmol", ignoreCase = true)
        val ours = header.getOrNull(19).orEmpty().startsWith("Time (ISO") || before.any { "Sukrara" in cells(it, separator) }
        val vote = FileDates.Vote(now?.atZone(zone)?.toLocalDateTime())
        var dated = 0
        var count = 0
        while (true) {
            val record = records.next() ?: break
            if (++count % PROGRESS_EVERY == 0) progress(records.chars)
            val row = cells(record, separator)
            if (!data(row) || iso(row) != null || row[2].isBlank()) continue
            val parts = FileDates.split(row[2]) ?: return Scan.Refused(FileProblem.UnknownDates(row[2].trim()))
            vote.add(parts, row[2])
            dated++
        }
        progress(records.chars)
        val order =
            if (dated == 0) {
                null
            } else {
                vote.order() ?: return Scan.Refused(FileProblem.UnknownDates(vote.misfit().orEmpty()))
            }
        val source = if (ours) ImportSource.File else ImportSource.LibreView
        return Scan.Ok(Layout(separator, mmol, source, order, order?.let(vote::oldestFirst) ?: true, before.size + 1))
    }

    /** What [Rows.next] read: readings, entries (each with its device and minute, for [mergeNotes]) and rows skipped. */
    internal class Part {
        val readings = ArrayList<Reading>()
        val treatments = ArrayList<ImportEntry>()
        val places = ArrayList<String>()
        var skipped = 0
    }

    /**
     * The second pass: a file's rows as readings and entries, in the file's order, [Layout] as [scan] found it. Time:
     * Sukrara's ISO column when it has one, else `Device Timestamp` in [zone] read in the file's order; per device (its
     * serial), the hour a clock change repeats follows that device's own direction.
     */
    internal class Rows(
        reader: Reader,
        private val layout: Layout,
        private val zone: ZoneId,
    ) {
        private val records = Records(reader)
        private val previous = HashMap<String, Instant>()

        /** How often each entry's words came up: the second equal dose of one minute is a second dose, not the first again. */
        private val times = HashMap<String, Int>()
        private var started = false

        /** Characters read so far. */
        val chars: Long get() = records.chars

        /** Reads up to [max] records into [into]; false once the file has ended. */
        fun next(
            max: Int,
            into: Part,
        ): Boolean {
            if (!started) {
                repeat(layout.head) { records.next() }
                started = true
            }
            var n = 0
            while (n < max) {
                val record = records.next() ?: return false
                n++
                val row = cells(record, layout.separator)
                if (!data(row)) continue
                row(row, into)
            }
            return true
        }

        private fun time(row: List<String>): Instant? {
            iso(row)?.let { return it }
            if (row[2].isBlank()) return null
            val local = FileDates.split(row[2])?.let { p -> layout.order?.let { FileDates.local(p, it) } } ?: return null
            return FileDates.instant(local, zone, previous[row[1]], layout.oldestFirst).also { previous[row[1]] = it }
        }

        private fun row(
            row: List<String>,
            into: Part,
        ) {
            val source = layout.source
            val at = time(row)
            if (at == null) {
                into.skipped++
                return
            }
            val treatments = into.treatments
            val before = treatments.size
            when (row[3].trim().toInt()) {
                0, 1 -> {
                    val mgdl = glucose(row[if (row[3].trim() == "0") 4 else 5], layout.mmol)
                    if (mgdl ==
                        null
                    ) {
                        into.skipped++
                    } else {
                        into.readings += Reading(at, mgdl, row.getOrNull(20)?.let(::number), source.readings)
                    }
                }

                4 -> {
                    val rapid =
                        number(row[7])
                            ?: listOf(16, 17, 18).mapNotNull { row.getOrNull(it)?.let(::number) }.takeIf { it.isNotEmpty() }?.sum()
                    val long = number(row[12])
                    val made =
                        listOfNotNull(
                            rapid?.takeIf { it > 0 }?.let { entry(TreatmentKind.RapidInsulin, it, at, row) },
                            long?.takeIf { it > 0 }?.let { entry(TreatmentKind.LongInsulin, it, at, row) },
                        )
                    if (made.isEmpty()) into.skipped++ else treatments += made
                }

                5 -> {
                    val grams = number(row[9])?.takeIf { it > 0 }
                    if (grams == null) into.skipped++ else treatments += entry(TreatmentKind.Carbs, grams, at, row)
                }

                6 -> {
                    if (note(row).isBlank()) into.skipped++ else treatments += entry(TreatmentKind.Note, 0.0, at, row)
                }

                else -> {
                    into.skipped++
                }
            }
            repeat(treatments.size - before) { into.places += "${device(row)}|${at.epochSecond / 60}" }
        }

        private fun device(row: List<String>) = "${row[0].trim()}|${row[1].trim()}"

        private fun entry(
            kind: TreatmentKind,
            amount: Double,
            at: Instant,
            row: List<String>,
        ): ImportEntry {
            val source = layout.source
            val note = note(row)
            val rounded = if (kind == TreatmentKind.Carbs) Math.round(amount).toDouble() else Math.round(amount * 1000) / 1000.0
            val origin =
                when (row.getOrNull(21)?.trim()) {
                    "mac" -> TreatmentOrigin.Mac
                    "follower" -> TreatmentOrigin.Follower
                    else -> TreatmentOrigin.Phone
                }
            // the time as the file writes it: the same file read in another time zone gives the same entries
            val time = row.getOrNull(19)?.trim()?.takeIf { iso(row) != null } ?: row[2].trim()
            val words = "${device(row)}|${kind.name}|$time|$rounded|$note"
            val nth = times.merge(words, 1, Int::plus)!!
            val id = HistoryImport.treatmentId(source, if (nth == 1) words else "$words|$nth")
            return ImportEntry(
                TreatmentRecord(Treatment(id, kind, rounded, at, note, at, false, origin), importedFrom = source),
                device = device(row),
            )
        }
    }

    /**
     * A file's CSV records one at a time (RFC 4180: a record ends at a line break outside quotes, so a quoted note may
     * hold one), never the whole text; a byte-order mark before the first is dropped.
     */
    internal class Records(
        private val reader: Reader,
    ) {
        private val buf = CharArray(64 * 1024)
        private var len = 0
        private var pos = 0
        private var first = true

        /** Characters read so far. */
        var chars: Long = 0
            private set

        /** The next record with its line break (the last one maybe without), or null at the end. */
        fun next(): String? {
            val record = StringBuilder()
            var quoted = false
            while (true) {
                if (pos >= len) {
                    len = reader.read(buf).coerceAtLeast(0)
                    pos = 0
                    if (len == 0) break
                }
                val c = buf[pos++]
                chars++
                if (first) {
                    first = false
                    if (c == '\uFEFF') continue
                }
                record.append(c)
                if (c == '"') {
                    quoted = !quoted
                } else if (c == '\n' && !quoted) {
                    return record.toString()
                }
            }
            return if (record.isEmpty()) null else record.toString()
        }
    }

    /** A record's cells: split by [sep] when it holds no quote (most rows: fast), else as [rows] reads it. */
    private fun cells(
        record: String,
        sep: Char,
    ): List<String> =
        if (record.indexOf('"') < 0) {
            record.trimEnd('\r', '\n').split(sep)
        } else {
            rows(record, sep).firstOrNull().orEmpty()
        }

    /** A data row: enough cells and a record type. */
    private fun data(row: List<String>): Boolean = row.size >= 14 && row[3].trim().toIntOrNull() != null

    /** Records [scan] reads between two calls of its progress. */
    private const val PROGRESS_EVERY = 2_000

    /**
     * A note row on the same minute as a dose of the same device becomes that dose's note (#228): the Libre app sends a
     * dose's note as a note row at the dose's time, and so does Sukrara's LibreView upload. Insulin first, then carbs,
     * in the file's order; a dose takes one note (the next note row there goes to the minute's next dose, else stays a
     * note of its own); a note row repeating a dose's own note goes.
     */
    internal fun mergeNotes(
        treatments: List<ImportEntry>,
        places: List<String>,
    ): List<ImportEntry> {
        val out = treatments.toMutableList()
        val gone = HashSet<Int>()
        val doses =
            treatments.indices
                .filter { treatments[it].treatment.kind != TreatmentKind.Note }
                .sortedBy { if (treatments[it].treatment.kind == TreatmentKind.Carbs) 1 else 0 }
        for (i in treatments.indices) {
            val note = treatments[i].treatment
            if (note.kind != TreatmentKind.Note) continue
            val j =
                doses.firstOrNull { places[it] == places[i] && out[it].treatment.note.let { n -> n.isEmpty() || n == note.note } }
                    ?: continue
            val dose = out[j]
            if (dose.treatment.note.isEmpty()) {
                out[j] =
                    dose.copy(record = dose.record.copy(treatment = dose.treatment.copy(note = note.note)))
            }
            gone += i
        }
        return out.filterIndexed { i, _ -> i !in gone }
    }

    /**
     * Whether [text] is in the layout [parse] reads (LibreView's file, a Sukrara export): its column row within the first
     * lines. Cheap: what LibreView's page in Sukrara checks before it takes a download (docs/52 "LibreView in Sukrara").
     */
    fun recognized(text: String): Boolean {
        val head =
            text
                .removePrefix("\uFEFF")
                .lineSequence()
                .take(HEAD_LINES)
                .joinToString("\n")
        return SEPARATORS.any { sep -> rows(head, sep).any { isHeader(it) } }
    }

    private const val HEAD_LINES = 12

    /** The column-name row: `Device`, `Serial Number`, `Device Timestamp`, `Record Type`, … in any language (by shape). */
    internal fun isHeader(row: List<String>): Boolean =
        row.size >= 19 && row[3].trim().toIntOrNull() == null && row[3].isNotBlank() &&
            row.getOrNull(4).orEmpty().let { it.contains("mg/dL", ignoreCase = true) || it.contains("mmol", ignoreCase = true) }

    private fun iso(row: List<String>): Instant? =
        row.getOrNull(19)?.trim()?.takeIf { it.isNotEmpty() }?.let {
            try {
                OffsetDateTime.parse(it).toInstant()
            } catch (e: DateTimeParseException) {
                null
            }
        }

    /** A glucose cell: a number (mg/dL, or mmol/L with `.` or `,`), or LO / HI; null when it's empty or not a value. */
    private fun glucose(
        cell: String,
        mmol: Boolean,
    ): Int? {
        val c = cell.trim()
        if (c.equals("LO", ignoreCase = true)) return GlucoseRange.LO // card-ok: reads a file's LO cell, never shown
        if (c.equals("HI", ignoreCase = true)) return GlucoseRange.HI // card-ok: reads a file's HI cell, never shown
        val v = number(c) ?: return null
        return (if (mmol) v * MGDL_PER_MMOL else v).roundToInt()
    }

    private fun number(cell: String): Double? =
        cell
            .trim()
            .replace(',', '.')
            .takeIf { it.isNotEmpty() }
            ?.toDoubleOrNull()
            ?.takeIf { it.isFinite() }

    /** The Notes column without the export's formula guard (a leading `'` before = + - @). */
    private fun note(row: List<String>): String {
        val n = row[13]
        return (if (n.length > 1 && n[0] == '\'' && n[1] in "=+-@\t\r") n.substring(1) else n).trim()
    }

    /** What the cells may be separated by: LibreView's comma, then what spreadsheets save (semicolon, tab). */
    private val SEPARATORS = listOf(',', ';', '\t')

    /**
     * A chosen file's text: UTF-16 when it starts with that byte-order mark (a spreadsheet's "Unicode text"), else UTF-8
     * (its mark dropped too).
     */
    fun decode(bytes: ByteArray): String =
        when {
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else -> bytes.decodeToString().removePrefix("\uFEFF")
        }

    /** RFC 4180 rows: quoted cells may hold [sep], quotes (doubled) and line breaks; CRLF or LF. */
    internal fun rows(
        text: String,
        sep: Char = ',',
    ): List<List<String>> {
        val out = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                if (c == '"' && i + 1 < text.length && text[i + 1] == '"') {
                    cell.append('"')
                    i++
                } else if (c == '"') {
                    quoted = false
                } else {
                    cell.append(c)
                }
            } else {
                when (c) {
                    '"' -> {
                        quoted = true
                    }

                    sep -> {
                        row += cell.toString()
                        cell.clear()
                    }

                    '\r' -> {}

                    '\n' -> {
                        row += cell.toString()
                        cell.clear()
                        out += row
                        row = ArrayList()
                    }

                    else -> {
                        cell.append(c)
                    }
                }
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) {
            row += cell.toString()
            out += row
        }
        return out
    }
}

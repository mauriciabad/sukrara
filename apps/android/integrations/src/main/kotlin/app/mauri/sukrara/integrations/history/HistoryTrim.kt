// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.model.storage.HistoryImport
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException

/**
 * A glucose file cut to the days Import history keeps, as it streams in (docs/52 "A whole history at once", #299).
 * LibreView's *Download glucose data* holds the account's whole history (34 MB, years of it, on the owner's account),
 * of which the import keeps [HistoryImport.PERIOD]: the rest never needs to be held, split into cells or parsed. Fed in
 * parts ([add]), it keeps the lines before the column row and the column row, then each row that may fall in the last
 * [HistoryImport.PERIOD] ([keep]: under every order a date may be read in, day / month / year, month / day / year or
 * year / month / day, with [MARGIN] around the zone; a time it can't read stays for THE reader to judge), in the file's
 * order; [dropped] counts what went. A file that isn't in LibreView's layout (no column row in its first
 * [HEAD_RECORDS] lines: CareLink's export, any other file) passes through whole, for its own reader to decide.
 *
 * CSV records may hold line breaks inside quotes (a note): a record ends at a line break outside quotes.
 */
class HistoryTrim(
    now: Instant,
    /** At most this many characters in (a bigger file isn't a glucose file): past it [tooBig]. */
    private val maxChars: Long = MAX_CHARS,
) {
    private val since: Instant = now - HistoryImport.PERIOD - MARGIN
    private val sinceDay: LocalDate = since.atOffset(ZoneOffset.UTC).toLocalDate()
    private val out = StringBuilder()
    private val record = StringBuilder()
    private var quoted = false
    private var records = 0
    private var separator: Char? = null
    private var whole = false

    /** Characters read so far. */
    var read: Long = 0
        private set

    /** Rows left out: older than the history the phone keeps. */
    var dropped: Int = 0
        private set

    /** More than [maxChars] came in: nothing more is kept. */
    var tooBig: Boolean = false
        private set

    /** Feeds the next part of the file. */
    fun add(part: CharSequence) {
        if (tooBig) return
        read += part.length
        if (read > maxChars) return overflow()
        var start = 0
        while (start < part.length) {
            val nl = indexOf(part, '\n', start)
            val end = if (nl < 0) part.length else nl + 1
            for (i in start until end) if (part[i] == '"') quoted = !quoted
            record.append(part, start, end)
            if (nl >= 0 && !quoted) {
                take(record)
                record.setLength(0)
                if (tooBig) return
            }
            start = end
        }
    }

    private fun overflow() {
        tooBig = true
        out.setLength(0)
        record.setLength(0)
    }

    /** The kept text (null: more than [maxChars]); call once, after the last [add]. */
    fun finish(): String? {
        if (tooBig) return null
        if (record.isNotEmpty()) take(record)
        record.setLength(0)
        return if (tooBig) null else out.toString()
    }

    private fun take(line: CharSequence) {
        records++
        val sep = separator
        if (whole) {
            out.append(line)
            // a file this big in no layout Sukrara trims isn't a glucose file: never held
            if (out.length > MAX_WHOLE) overflow()
            return
        }
        if (sep == null) {
            // before the column row everything stays (LibreView's first line, a Sukrara export's)
            out.append(line)
            val text = line.toString()
            separator = SEPARATORS.firstOrNull { s -> HistoryCsv.rows(text, s).firstOrNull()?.let(HistoryCsv::isHeader) == true }
            if (separator == null && records >= HEAD_RECORDS) whole = true
            return
        }
        val text = line.toString()
        // most rows hold no quote: their cells by the separator (fast); a quoted one as THE reader splits it
        val row = if (text.indexOf('"') < 0) text.trimEnd('\r', '\n').split(sep) else HistoryCsv.rows(text, sep).firstOrNull()
        if (row != null && row.size >= DATA_CELLS && row[3].trim().toIntOrNull() != null && !keep(row)) {
            dropped++
        } else {
            out.append(line)
        }
    }

    /** Whether a data row may be in the window: its ISO time (a Sukrara export), else any reading of its local time. */
    private fun keep(row: List<String>): Boolean {
        row.getOrNull(ISO)?.trim()?.takeIf { it.isNotEmpty() }?.let { iso ->
            try {
                return !OffsetDateTime.parse(iso).toInstant().isBefore(since)
            } catch (e: DateTimeParseException) {
                // read below, as THE reader does
            }
        }
        val cell = row[2]
        if (cell.isBlank()) return true
        val parts = date(cell) ?: FileDates.split(cell) ?: return true
        val days = FileDates.Order.entries.mapNotNull { FileDates.local(parts, it)?.toLocalDate() }
        return days.isEmpty() || days.any { !it.isBefore(sinceDay) }
    }

    /**
     * The date's three numbers at the cell's start (`13-12-2026`, `12/13/2026`, `2026.12.13`) without the time (the
     * window is in days), quicker than [FileDates.split]; null: not written that way.
     */
    private fun date(cell: String): FileDates.Parts? {
        var i = 0
        while (i < cell.length && cell[i] == ' ') i++
        val numbers = IntArray(3)
        val digits = IntArray(3)
        for (k in 0 until 3) {
            if (k > 0) {
                while (i < cell.length && cell[i] == ' ') i++
                if (i >= cell.length || cell[i] !in "-/.") return null
                i++
                while (i < cell.length && cell[i] == ' ') i++
            }
            var n = 0
            var d = 0
            while (i < cell.length && cell[i] in '0'..'9' && d < 5) {
                n = n * 10 + (cell[i] - '0')
                d++
                i++
            }
            if (d == 0 || d > 4) return null
            numbers[k] = n
            digits[k] = d
        }
        return FileDates.Parts(numbers[0], digits[0], numbers[1], numbers[2], digits[2], 0, 0, 0, null)
    }

    companion object {
        /** The phone's zone and the file's own (a trip) can be a day apart either way; THE reader cuts the exact window. */
        val MARGIN: Duration = Duration.ofDays(2)

        /** LibreView's column row is its second line; a file without one in its first lines isn't in LibreView's layout. */
        const val HEAD_RECORDS = 12

        /** A file far bigger than years of LibreView history isn't a glucose file (characters). */
        const val MAX_CHARS: Long = 256L * 1024 * 1024

        /** A file that passes through whole (CareLink's, at most 90 days) is far smaller than this (characters). */
        const val MAX_WHOLE = 64 * 1024 * 1024

        private val SEPARATORS = listOf(',', ';', '\t')
        private const val DATA_CELLS = 14
        private const val ISO = 19
        private const val CHUNK = 256 * 1024

        /**
         * A chosen file trimmed as it is read ([HistoryCsv.decode]'s encodings: UTF-16 with its mark, else UTF-8 without
         * it), never held whole; null when it is bigger than [maxChars].
         */
        fun read(
            input: InputStream,
            now: Instant,
            maxChars: Long = MAX_CHARS,
        ): FileText? {
            val stream = BufferedInputStream(input)
            stream.mark(3)
            val head = ByteArray(3)
            val n = stream.readNBytes(head, 0, 3)
            stream.reset()
            val charset =
                when {
                    n >= 2 && head[0] == 0xFF.toByte() && head[1] == 0xFE.toByte() -> {
                        Charsets.UTF_16LE.also { stream.skipNBytes(2) }
                    }

                    n >= 2 && head[0] == 0xFE.toByte() && head[1] == 0xFF.toByte() -> {
                        Charsets.UTF_16BE.also { stream.skipNBytes(2) }
                    }

                    n == 3 && head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() && head[2] == 0xBF.toByte() -> {
                        Charsets.UTF_8.also {
                            stream
                                .skipNBytes(
                                    3,
                                )
                        }
                    }

                    else -> {
                        Charsets.UTF_8
                    }
                }
            val trim = HistoryTrim(now, maxChars)
            val buf = CharArray(CHUNK)
            InputStreamReader(stream, charset).use { reader ->
                while (true) {
                    val got = reader.read(buf)
                    if (got < 0) break
                    trim.add(java.nio.CharBuffer.wrap(buf, 0, got))
                    if (trim.tooBig) return null
                }
            }
            return trim.finish()?.let { FileText(it, trim.dropped) }
        }

        private fun indexOf(
            s: CharSequence,
            c: Char,
            from: Int,
        ): Int {
            for (i in from until s.length) if (s[i] == c) return i
            return -1
        }
    }
}

/** A file's text as the import gets it: [leftOut] rows older than the history the phone keeps already left out ([HistoryTrim]). */
data class FileText(
    val text: String,
    val leftOut: Int = 0,
)

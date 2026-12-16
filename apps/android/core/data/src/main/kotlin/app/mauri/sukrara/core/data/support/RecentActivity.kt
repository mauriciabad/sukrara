// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.support

import android.content.Context
import app.mauri.sukrara.core.data.diag.DiagLog
import app.mauri.sukrara.core.model.support.Redact
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * *Recent activity*: the lines of the diagnostic log a report takes, read from its files, so from any process and with
 * the app broken. Each passes [Redact] again, whatever version of Sukrara wrote it, and says when in the phone's own time,
 * as the person remembers it ([zone] says which that is).
 */
object RecentActivity {
    /** The lines since [from] (null = all), oldest first; a line without a time goes with the one before it. */
    fun read(
        context: Context,
        from: Instant?,
    ): List<String> = read(File(context.filesDir, DiagLog.DIR), from, ZoneId.systemDefault())

    /** "UTC+02:00": whose time the lines say, for who reads the report. */
    fun zone(now: Instant = Instant.now()): String =
        "UTC" +
            ZoneId
                .systemDefault()
                .rules
                .getOffset(now)
                .id
                .removePrefix("Z")

    internal fun read(
        dir: File,
        from: Instant?,
        zone: ZoneId,
    ): List<String> {
        val lines =
            DiagLog.files(dir).flatMap { f -> runCatching { f.readLines() }.getOrDefault(emptyList()) }.filter { it.isNotBlank() }
        val start = if (from == null) 0 else lines.indexOfFirst { l -> at(l)?.let { !it.isBefore(from) } == true }
        return if (start < 0) emptyList() else lines.drop(start).map { Redact.scrub(local(it, zone)) }
    }

    private fun local(
        line: String,
        zone: ZoneId,
    ): String = at(line)?.let { TIME.format(it.atZone(zone)) + " " + line.substringAfter(' ') } ?: line

    private fun at(line: String): Instant? = runCatching { Instant.parse(line.substringBefore(' ')) }.getOrNull()

    private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.diag

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.support.Redact
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * The app's diagnostic log (`files/diag/activity.log` + one rotated `activity.log.1`, each at most [maxBytes]): the
 * *Recent activity* of a report the person sends (#312). Every module logs here instead of its own files.
 *
 * Rule for callers: log events and states, never glucose values, treatment amounts, names, addresses, keys, tokens or
 * serials, and never an error's own message (it may quote any of them). [Redact] is the second line of defence, at
 * every write: a number stays only where the line says what it counts.
 *
 * The files are credential-encrypted: before the first unlock after a restart ([writable] false) the lines wait in
 * memory (the newest [HELD] of them) and are written at the first line after the unlock.
 */
class DiagLog(
    private val dirOf: () -> File,
    private val clock: Clock,
    io: CoroutineDispatcher,
    private val scope: CoroutineScope,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val writable: () -> Boolean = { true },
) {
    constructor(
        dir: File,
        clock: Clock,
        io: CoroutineDispatcher,
        scope: CoroutineScope,
        maxBytes: Long = DEFAULT_MAX_BYTES,
    ) : this({ dir }, clock, io, scope, maxBytes)

    /** One writer at a time, in call order. */
    private val writer = io.limitedParallelism(1)
    private val dir by lazy(dirOf)
    private val current by lazy {
        // the log up to 0.25.0 was written for this phone only (serials, doses): never in a report
        for (old in OLD) File(dir, old).delete()
        File(dir, NAME)
    }
    private val previous by lazy { File(dir, "$NAME.1") }

    /** Lines logged before the unlock (writer only). */
    private val held = ArrayDeque<String>()

    /** Appends a line off the caller's thread. */
    fun log(
        tag: String,
        message: String,
    ) {
        // "sensor authorized" of the sensor says sensor once
        val line = "${clock.now()} $tag ${Redact.scrub(message).removePrefix("$tag ").replace('\n', ' ')}\n"
        scope.launch(writer) { append(line) }
    }

    /** Both files, oldest first (a report takes its part: [RecentActivity]), and the lines still waiting for the unlock. */
    suspend fun snapshot(): String =
        withContext(writer) {
            val files = if (writable()) files(dir).joinToString("") { it.readText() } else ""
            files + held.joinToString("")
        }

    private fun append(line: String) {
        if (!writable()) {
            held.addLast(line)
            while (held.size > HELD) held.removeFirst()
            return
        }
        while (held.isNotEmpty()) write(held.removeFirst())
        write(line)
    }

    /** A failing write (disk full) loses the line, never crashes the app. */
    private fun write(line: String) {
        val bytes = line.encodeToByteArray()
        try {
            dir.mkdirs()
            if (current.exists() && current.length() + bytes.size > maxBytes) {
                previous.delete()
                current.renameTo(previous)
            }
            current.appendBytes(bytes)
        } catch (_: IOException) {
            // nowhere left to report it; the next line tries again
        }
    }

    companion object {
        /** Its folder under the credential-encrypted files. */
        const val DIR = "diag"
        private const val NAME = "activity.log"
        private val OLD = listOf("diag.log", "diag.log.1")
        private const val DEFAULT_MAX_BYTES = 512L * 1024

        /** The log's files in [dir], oldest first. */
        internal fun files(dir: File): List<File> = listOf(File(dir, "$NAME.1"), File(dir, NAME)).filter { it.exists() }

        /** Lines kept in memory before the first unlock. */
        private const val HELD = 500
    }
}

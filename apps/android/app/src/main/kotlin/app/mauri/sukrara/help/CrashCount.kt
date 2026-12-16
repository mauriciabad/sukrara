// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.help

import java.io.File
import java.io.RandomAccessFile
import java.time.Duration
import java.time.Instant

/**
 * When Sukrara's last crashes were, in a file that always has its full size, so it can be written with the phone's
 * storage full (as the crash record's). Device-protected, read from any process. Nothing decides on it whether Sukrara
 * starts: only what is shown after a crash ([StartGuard]).
 */
internal class CrashCount(
    dir: File,
) {
    private val file = File(dir, "count.txt")

    /** Notes a crash at [at]; returns how many there were within [WINDOW], this one included. */
    fun add(at: Instant): Int {
        val times = (recent(at) + at).takeLast(KEPT)
        write(times.joinToString(" ") { it.epochSecond.toString() })
        return times.size
    }

    /** The crashes in the [WINDOW] before [now]; none after a clock set back (they would count for hours). */
    fun recent(now: Instant): List<Instant> =
        runCatching { file.readText() }
            .getOrDefault("")
            .split(' ')
            .mapNotNull { it.trim().toLongOrNull()?.let(Instant::ofEpochSecond) }
            .filter { !it.isAfter(now) && Duration.between(it, now) < WINDOW }

    /** When Sukrara last worked (epoch ms; 0 = not known): the file is written then, and at each crash after. */
    val workedAt: Long get() = if (runCatching { file.readText().isBlank() }.getOrDefault(false)) file.lastModified() else 0

    /** Sukrara works: what came before doesn't count any more. Also makes the file, so a crash finds it there. */
    fun clear() = write("")

    private fun write(text: String) {
        file.parentFile?.mkdirs()
        RandomAccessFile(file, "rw").use { f ->
            f.write(text.padEnd(SIZE).encodeToByteArray())
            f.fd.sync()
        }
    }

    companion object {
        /** Crashes this close belong together. */
        val WINDOW: Duration = Duration.ofMinutes(15)
        private const val KEPT = 8
        private const val SIZE = 256
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import android.content.Context
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import java.io.StringReader
import java.io.Writer

/**
 * A file's text as Import history reads it: as often as it needs (twice for LibreView's layout: its dates first,
 * [HistoryCsv.scan]), a record at a time. A chosen or caught file is [Spooled] to this app's cache, never held whole
 * (#302: LibreView's file holds the account's whole history, 34 MB on the owner's account, and all of it comes in).
 */
sealed interface ImportText {
    /** How many characters it has (the import's progress). */
    val chars: Long

    /** Its text from the start. */
    fun reader(): Reader

    /** Its first [n] characters (what tells CareLink's export from LibreView's layout). */
    fun head(n: Int = HEAD_CHARS): String =
        reader().use { r ->
            val b = CharArray(n)
            var got = 0
            while (got < n) {
                val k = r.read(b, got, n - got)
                if (k < 0) break
                got += k
            }
            String(b, 0, got)
        }

    /** Gone once imported: a spooled file is deleted. */
    fun delete() {}

    /** Text already in memory (a CareLink window, tests). */
    class Text(
        val text: String,
    ) : ImportText {
        override val chars: Long get() = text.length.toLong()

        override fun reader(): Reader = StringReader(text)
    }

    /** A file in this app's cache, UTF-8 ([HistorySpool]); deleted after the import. [chars]: its bytes (most are one). */
    class Spooled(
        val file: File,
    ) : ImportText {
        override val chars: Long get() = file.length()

        override fun reader(): Reader = file.bufferedReader(Charsets.UTF_8)

        override fun delete() {
            file.delete()
        }
    }

    companion object {
        const val HEAD_CHARS = 64 * 1024
    }
}

/**
 * Spools a file into [file] (UTF-8) as it comes, a part at a time ([add]), never holding it whole: LibreView's page in
 * Sukrara hands its download over this way, and [copy] takes a chosen file. More than [maxChars] isn't a glucose file
 * ([tooBig]: nothing more is written). [head] keeps the first characters, to tell whether it is one before it is kept.
 */
class HistorySpool(
    private val file: File,
    private val maxChars: Long = MAX_CHARS,
) {
    private val out: Writer = file.also { it.parentFile?.mkdirs() }.bufferedWriter(Charsets.UTF_8)
    private val head = StringBuilder()
    private var closed = false

    /** Characters written so far. */
    var chars: Long = 0
        private set

    /** More than [maxChars] came in. */
    var tooBig: Boolean = false
        private set

    /** The file's first characters (up to [ImportText.HEAD_CHARS]). */
    val start: String get() = head.toString()

    /** Writes the next part. */
    fun add(part: CharSequence) {
        if (tooBig || closed) return
        chars += part.length
        if (chars > maxChars) {
            tooBig = true
            abandon()
            return
        }
        if (head.length < ImportText.HEAD_CHARS) head.append(part, 0, minOf(part.length, ImportText.HEAD_CHARS - head.length))
        out.append(part)
    }

    /** The spooled text (null: too big, or the disk refused it); call once, after the last [add]. */
    fun finish(): ImportText.Spooled? {
        if (tooBig) return null
        return try {
            out.close()
            closed = true
            ImportText.Spooled(file)
        } catch (e: java.io.IOException) {
            abandon()
            null
        }
    }

    /** Stops and deletes what was written (a failed or refused download). */
    fun abandon() {
        if (!closed) runCatching { out.close() }
        closed = true
        file.delete()
    }

    companion object {
        /** A file far bigger than years of LibreView history isn't a glucose file (characters). */
        const val MAX_CHARS: Long = 256L * 1024 * 1024

        private const val CHUNK = 256 * 1024

        /** Where a file waits for its import (this app's cache: never backed up); each import deletes its own. */
        fun dir(context: Context): File = File(context.cacheDir, "import")

        /**
         * Copies a chosen file into [to] ([HistoryCsv.decode]'s encodings: UTF-16 with its mark, else UTF-8 without it),
         * never held whole; null when it is bigger than [maxChars] or can't be written.
         */
        fun copy(
            input: InputStream,
            to: File,
            maxChars: Long = MAX_CHARS,
        ): ImportText.Spooled? {
            val stream = BufferedInputStream(input)
            stream.mark(3)
            val mark = ByteArray(3)
            val n = stream.readNBytes(mark, 0, 3)
            stream.reset()
            val charset =
                when {
                    n >= 2 && mark[0] == 0xFF.toByte() && mark[1] == 0xFE.toByte() -> {
                        Charsets.UTF_16LE.also { stream.skipNBytes(2) }
                    }

                    n >= 2 && mark[0] == 0xFE.toByte() && mark[1] == 0xFF.toByte() -> {
                        Charsets.UTF_16BE.also { stream.skipNBytes(2) }
                    }

                    n == 3 && mark[0] == 0xEF.toByte() && mark[1] == 0xBB.toByte() && mark[2] == 0xBF.toByte() -> {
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
            val spool = HistorySpool(to, maxChars)
            val buf = CharArray(CHUNK)
            try {
                InputStreamReader(stream, charset).use { reader ->
                    while (true) {
                        val got = reader.read(buf)
                        if (got < 0) break
                        spool.add(java.nio.CharBuffer.wrap(buf, 0, got))
                        if (spool.tooBig) return null
                    }
                }
            } catch (e: java.io.IOException) {
                spool.abandon()
                throw e
            }
            return spool.finish()
        }
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import java.io.File
import java.io.Reader
import java.io.StringReader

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

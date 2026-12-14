// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.minimed

/**
 * The diagnostic log's line for a post of MiniMed Mobile that Sukrara doesn't recognise (#288): its channel id, title,
 * text and every text it shows by MiniMed's view id, so the next real alert captures itself and an exported log
 * confirms or corrects the alert table (alerts.json). Every run of digits is masked as `#` (the diagnostic log's rule:
 * never a glucose value, in any script's digits); the words, the channel id and the view ids stay. Local: the log leaves the phone only when
 * the person sends it.
 */
object MiniMedDiagnostic {
    /** Any script's digits (an Arabic-language MiniMed Mobile writes its numbers in its own): never a value in the log. */
    private val DIGITS = Regex("\\p{Nd}+")
    private val BREAKS = Regex("[\\r\\n]+")

    /** Longest text kept per field. */
    const val MAX_TEXT = 160

    /** At most this many of the layout's texts. */
    const val MAX_TEXTS = 16

    fun mask(s: String): String = DIGITS.replace(s, "#")

    private fun q(s: String?): String =
        if (s == null) {
            "null"
        } else {
            "\"" + mask(BREAKS.replace(s, " ⏎ ")).take(MAX_TEXT).replace("\"", "'") + "\""
        }

    /** One line: [why] it wasn't recognised, MiniMed's [versionCode] and the post. */
    fun line(
        why: String,
        versionCode: Long,
        snap: MiniMedSnapshot,
    ): String {
        val texts =
            snap.texts.entries
                .sortedBy { it.key }
                .take(MAX_TEXTS)
                .joinToString(", ") { (k, v) -> "$k=${q(v)}" }
        return "minimed post not recognised ($why): version $versionCode, ongoing ${snap.ongoing}, " +
            "channel ${snap.channel ?: "null"}, title ${q(snap.title)}, text ${q(snap.text)}, texts {$texts}"
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.notifications

/**
 * What a post of another app's notification may leave in the diagnostic log (#288): its words, never its numbers. Every run
 * of digits is masked as `#`, in any script's digits (the log's rule: never a glucose value); a line break shows as ⏎.
 * Each reader writes its own line with these.
 */
object PostDiagnostic {
    private val DIGITS = Regex("\\p{Nd}+")
    private val BREAKS = Regex("[\\r\\n]+")

    /** Longest text kept per field. */
    const val MAX_TEXT = 160

    fun mask(s: String): String = DIGITS.replace(s, "#")

    /** [s] masked, on one line and in quotes; `null` for none. */
    fun quoted(s: String?): String =
        if (s == null) {
            "null"
        } else {
            "\"" + mask(BREAKS.replace(s, " ⏎ ")).take(MAX_TEXT).replace("\"", "'") + "\""
        }
}

/** A reader's diagnostic lines: each distinct one goes to [log] once in this process (the newest [MAX] are remembered). */
class DiagnosticLines(
    private val log: (String) -> Unit,
) {
    private val logged = LinkedHashSet<String>()

    fun add(line: String) {
        if (!logged.add(line)) return
        if (logged.size > MAX) logged.remove(logged.first())
        log(line)
    }

    private companion object {
        const val MAX = 64
    }
}

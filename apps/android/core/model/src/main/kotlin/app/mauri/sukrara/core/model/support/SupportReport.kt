// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.support

/** Where the person saw it: the chips of *Report a problem*. */
enum class ReportPlace { App, Widget, Notification, Watch }

/** How much of the log goes: the chips of *Recent activity*. */
enum class ActivitySpan(
    val hours: Long?,
) {
    Day(24),

    /** What a report starts with: a problem in the night is often reported the next evening. */
    TwoDays(48),
    All(null),
}

/** A problem (with the phone's details and the log) or an idea (the words, pictures and the version). */
enum class ReportKind { Problem, Idea }

/**
 * The text of a report: what the person reads on the page is what goes. Everything that isn't the person's own words
 * passes [Redact] here once more, whatever wrote it.
 */
object ReportText {
    /** The message's body: the [words], then the phone's details ([about], none = switched off). */
    fun body(
        words: String,
        about: List<String>,
    ): String =
        listOf(words.trim(), about.joinToString("\n") { it }.let { if (it.isEmpty()) "" else "—\n$it" })
            .filter { it.isNotEmpty() }
            .joinToString("\n\n")

    /** The attached file: each part that is on, under its title. */
    fun file(parts: List<Pair<String, String>>): String =
        parts.filter { it.second.isNotBlank() }.joinToString("\n\n\n") { (title, text) -> "== $title ==\n${text.trim()}" } + "\n"

    /** [record] (the crash record's text) without the phone's own lines when *About this phone* is off. */
    fun crash(
        record: String,
        about: Boolean,
    ): String =
        if (about) {
            record
        } else {
            record.lineSequence().filterNot { it.startsWith("phone: ") || it.startsWith("app: ") }.joinToString("\n")
        }
}

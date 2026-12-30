// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.support.Redact
import app.mauri.sukrara.core.model.support.ReportText

/**
 * Android's rules of a report (#312), for the iPhone's *Report a Problem*: what never goes in it ([Redact]) and how its parts
 * are put together ([ReportText]).
 */
class ReportForSwift {
    /** Names, addresses and serial numbers this iPhone knows: each is taken out wherever it shows. */
    fun know(names: List<String>) {
        Redact.known = names.toSet()
    }

    /** The lines of a log as they may go. */
    fun scrub(lines: List<String>): List<String> = lines.map(Redact::scrub)

    fun body(
        words: String,
        about: List<String>,
    ): String = ReportText.body(words, about)

    /** The attached file, a title and a text for each part. */
    fun file(
        titles: List<String>,
        texts: List<String>,
    ): String = ReportText.file(titles.zip(texts))

    fun crash(
        record: String,
        about: Boolean,
    ): String = ReportText.crash(record, about)
}

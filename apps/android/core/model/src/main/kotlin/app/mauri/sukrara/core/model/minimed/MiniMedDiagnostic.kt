// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.minimed

import app.mauri.sukrara.core.model.notifications.PostDiagnostic.quoted

/**
 * The diagnostic log's line for a post of MiniMed Mobile that Sukrara doesn't recognise (#288): its channel id, title,
 * text and every text it shows by MiniMed's view id, so the next real alert captures itself and an exported log
 * confirms or corrects the alert table (alerts.json). Digits are masked (`PostDiagnostic`); the words, the channel id
 * and the view ids stay. Local: the log leaves the phone only when the person sends it.
 */
object MiniMedDiagnostic {
    /** At most this many of the layout's texts. */
    const val MAX_TEXTS = 16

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
                .joinToString(", ") { (k, v) -> "$k=${quoted(v)}" }
        return "minimed post not recognised ($why): version $versionCode, ongoing ${snap.ongoing}, " +
            "channel ${snap.channel ?: "null"}, title ${quoted(snap.title)}, text ${quoted(snap.text)}, texts {$texts}"
    }
}

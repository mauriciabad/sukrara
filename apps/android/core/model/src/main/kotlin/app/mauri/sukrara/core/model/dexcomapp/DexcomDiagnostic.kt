// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.dexcomapp

import app.mauri.sukrara.core.model.notifications.PostDiagnostic.quoted

/**
 * The diagnostic log's lines for a Dexcom app's posts: nobody has seen a real one through Sukrara yet, so the first phone
 * that reads one says how it is built. What it looks like, never what it says: no glucose, and the words Sukrara doesn't
 * know with their digits masked. Local: the log leaves the phone only when the person sends it.
 */
object DexcomDiagnostic {
    /** How a post is built: which layouts have the glucose's view and which of the reader's views each shows. */
    fun post(
        version: String,
        p: DexcomPost,
        layout: DexcomLayout,
    ): String =
        "dexcom post: version $version, ongoing ${p.ongoing}, channel ${p.channel ?: "null"}, title ${if (p.titled) "yes" else "no"}, " +
            "small ${shows(p.collapsed, layout)}, big ${shows(p.expanded, layout)}"

    /** Why a post was refused, or what of it Sukrara didn't know, with the text it is about; null = nothing to say. */
    fun trouble(
        version: String,
        p: DexcomPost,
        layout: DexcomLayout,
        r: DexcomReading,
    ): String? {
        val (what, views) =
            when {
                r.why != null -> "refused ${r.why.id}" to listOf(layout.value, layout.unit)
                r.note == DexcomNote.UnknownStatus -> "note ${DexcomNote.UnknownStatus.id}" to layout.status
                r.note != null -> "note ${r.note.id}" to emptyList()
                else -> return null
            }
        val said =
            views.joinToString(", ") { name ->
                "$name=" + quoted(listOfNotNull(p.expanded, p.collapsed).firstNotNullOfOrNull { it[name]?.takeIf { v -> v.shown }?.text })
            }
        return "dexcom post $what: version $version" + if (said.isEmpty()) "" else ", $said"
    }

    private fun shows(
        views: Map<String, DexcomView>?,
        layout: DexcomLayout,
    ): String {
        if (views == null) return "none"
        val shown =
            views.entries.filter { it.value.shown && it.key in layout.views }.joinToString(" ") { (name, v) ->
                if (name in layout.arrows) "$name=${arrow(v)}" else name
            }
        return "{$shown}"
    }

    private fun arrow(v: DexcomView): String =
        when (v.drawable) {
            null -> "none"
            DexcomView.OTHER -> "other"
            else -> "known"
        }
}

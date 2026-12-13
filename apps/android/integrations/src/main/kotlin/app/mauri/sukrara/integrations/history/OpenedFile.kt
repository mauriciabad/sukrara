// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * A CSV opened with Sukrara (#299, docs/52 "Open with Sukrara"): Chrome's *Open* on a finished download, Files' *Open
 * with*, a mail's attachment. They send `ACTION_VIEW` with a `content:` URI and a read grant to MainActivity (its CSV
 * filter lists [TYPES]); Import history opens on its card and imports the file at once through THE import path, or
 * says why it didn't ([Refusal]).
 *
 * MainActivity is exported, so anything may send it this: only the action, the URI and its type are read (never an
 * extra), only a `content:` URI of another app's provider (never `file:`, never one of Sukrara's own providers), only a
 * CSV type; the file is read once, cut to the days the import keeps as it is read ([HistoryTrim]), and imported only when it is in a layout
 * the import reads ([HistoryCsv], [CareLinkCsv]); anything else is *This isn't a glucose file*.
 */
object OpenedFile {
    /**
     * What browsers and file managers call a CSV: `text/comma-separated-values` is Android's own type for `.csv` (what
     * Chrome turns a generic download type into, and what Files reports), `text/csv` the registered one (RFC 4180) a
     * server may send, and the rest older names some servers still use. Never `application/octet-stream`,
     * `text/plain` or Excel's: Sukrara would be offered for every unknown file, text or spreadsheet.
     */
    val TYPES =
        setOf(
            "text/csv",
            "text/comma-separated-values",
            "application/csv",
            "application/x-csv",
            "text/x-csv",
            "text/x-comma-separated-values",
        )

    /** The file [intent] opens when Sukrara may read it ([accepts]); null for anything else. Reads no extra. */
    fun of(
        context: Context,
        intent: Intent?,
    ): Uri? {
        val uri = intent?.data ?: return null
        val provider =
            uri.authority?.let { authority ->
                runCatching { context.packageManager.resolveContentProvider(authority, 0)?.packageName }.getOrNull()
            }
        return uri.takeIf { accepts(intent.action, uri.scheme, intent.type, provider, context.packageName) }
    }

    /**
     * Whether an intent with [action], a URI of [scheme] and [type] (as the sender gave it), served by [provider]'s app
     * (null: not visible to Sukrara), is a file Sukrara may open as history. [own]: Sukrara's package.
     */
    fun accepts(
        action: String?,
        scheme: String?,
        type: String?,
        provider: String?,
        own: String,
    ): Boolean =
        action == Intent.ACTION_VIEW &&
            scheme == ContentResolver.SCHEME_CONTENT &&
            provider != own &&
            normalize(type) in TYPES

    /** `TEXT/CSV; charset=utf-8` → `text/csv` (as Android's own matching reads a type). */
    fun normalize(type: String?): String? =
        type
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase()
            ?.takeIf { it.isNotEmpty() }

    /** Why an opened file wasn't imported (Import history's rules); null: it is imported. */
    enum class Refusal {
        /** No source chosen yet: Sukrara doesn't know whose glucose it shows. */
        NotSetUp,

        /** Someone else's glucose, or your own from another Sukrara: the history is that phone's (Import history's rule). */
        NotYours,

        /** An import is running (one at a time). */
        Busy,
    }

    /** What happens to a file opened now: imported (null) or refused, by Import history's rules. */
    fun decide(
        setUp: Boolean,
        wearer: Boolean,
        running: Boolean,
    ): Refusal? =
        when {
            !setUp -> Refusal.NotSetUp
            !wearer -> Refusal.NotYours
            running -> Refusal.Busy
            else -> null
        }
}

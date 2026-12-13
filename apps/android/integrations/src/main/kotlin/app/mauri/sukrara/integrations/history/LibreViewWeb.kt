// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import java.net.URI
import java.util.Base64
import java.util.Locale

/**
 * LibreView's own website inside Sukrara (docs/52 "LibreView in Sukrara", #299): the rules of [LibreViewDownloadActivity],
 * pure. The person signs in, types the code, ticks the captcha and taps *Download glucose data* themselves; Sukrara only
 * opens the page and takes the file that download hands the browser. Never a script on the page, never a field filled,
 * never a click made, never a request of its own to LibreView beyond the download the person started.
 */
object LibreViewWeb {
    /** Where the person starts: LibreView's sign-in (its country and language picker, then *Glucose History*). */
    const val SITE = "https://www.libreview.com"

    /** Years of LibreView history are a few MB; anything far bigger isn't LibreView's glucose file. */
    const val MAX_BYTES = 64 * 1024 * 1024

    /**
     * Whether a page may open inside (the main frame): https only (LibreView's own pages, its help, and the link its
     * export ends in, a file on another host: docs/52), or, from a debug build's `LIBREVIEW_WEB` fake only, its loopback
     * page ([fake]: `scheme://host:port`). Anything else never loads here (a mail or phone link opens its app).
     */
    fun pageOk(
        url: String,
        fake: String? = null,
    ): Boolean {
        val u = parse(url) ?: return false
        if (fake != null && u.origin() == fake) return true
        return u.scheme.equals("https", ignoreCase = true)
    }

    /** What a download the page started is, and how Sukrara takes it (the same bytes the browser would have saved). */
    sealed interface Download {
        /** An https file (LibreView's export ends in a link to it): fetched once with its host's cookies, as a browser does. */
        data class Link(
            val url: String,
        ) : Download

        /** A file the page made itself (`blob:` of the page's own origin): read back from the page, nothing sent. */
        data class Blob(
            val url: String,
        ) : Download

        /** The file in the link itself (`data:`): decoded here. */
        data class Inline(
            val bytes: ByteArray,
        ) : Download {
            override fun equals(other: Any?) = other is Inline && other.bytes.contentEquals(bytes)

            override fun hashCode() = bytes.contentHashCode()
        }

        /** Not a file a browser would download here (another scheme) or too big: never fetched. */
        data object Refused : Download
    }

    /** Which [Download] [url] is; [fake] as in [pageOk]. */
    fun download(
        url: String,
        fake: String? = null,
    ): Download {
        if (url.startsWith("data:", ignoreCase = true)) return inline(url)?.let { Download.Inline(it) } ?: Download.Refused
        if (url.startsWith("blob:", ignoreCase = true)) {
            // blob:<origin>/<uuid>: a blob an https page (or the debug fake) made
            return if (pageOk(url.substring(5), fake)) Download.Blob(url) else Download.Refused
        }
        return if (pageOk(url, fake)) Download.Link(url) else Download.Refused
    }

    /** A `data:` URL's bytes (base64 or percent-encoded), null when it isn't one or is too big. */
    fun inline(url: String): ByteArray? {
        val comma = url.indexOf(',')
        if (!url.startsWith("data:", ignoreCase = true) || comma < 0) return null
        val meta = url.substring(5, comma)
        val body = url.substring(comma + 1)
        if (body.length > MAX_BYTES * 4L / 3 + 4) return null
        return runCatching {
            if (meta.endsWith(";base64", ignoreCase = true)) {
                Base64.getDecoder().decode(body)
            } else {
                java.net.URLDecoder
                    .decode(body.replace("+", "%2B"), Charsets.UTF_8)
                    .toByteArray()
            }
        }.getOrNull()?.takeIf { it.size <= MAX_BYTES }
    }

    /** Whether [text] is a glucose file Sukrara imports (LibreView's layout, a Sukrara export): its column row is there. */
    fun glucoseFile(text: String): Boolean = HistoryCsv.recognized(text)

    private fun parse(url: String): URI? =
        runCatching { URI(url) }.getOrNull()?.takeIf { it.scheme != null && it.host != null && it.rawUserInfo == null }

    private fun URI.origin(): String = "${scheme.lowercase(Locale.ROOT)}://${host.lowercase(Locale.ROOT)}${if (port >= 0) ":$port" else ""}"
}

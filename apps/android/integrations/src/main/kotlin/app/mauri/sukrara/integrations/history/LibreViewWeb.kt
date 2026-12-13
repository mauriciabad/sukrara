// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.URI
import java.util.Locale

/**
 * LibreView's own website inside Sukrara (docs/52 "LibreView in Sukrara", "LibreView's real download", #299): the rules of
 * [LibreViewDownloadActivity], pure. The person signs in, types the code, ticks the captcha and taps *Download glucose
 * data* themselves; Sukrara only opens the page and takes the file that download hands the browser. Never a field
 * filled, never a click made, never a request of its own to LibreView. LibreView's site makes the file itself (its
 * front end fetches it into a Blob and clicks an `a[download]` on a `blob:` URL), so the one thing Sukrara runs on the
 * page, after the person's download, is reading that file back ([readScript], [pollScript], [dropScript]).
 */
object LibreViewWeb {
    /** Where the person starts: LibreView's sign-in (its country and language picker, then *Glucose History*). */
    const val SITE = "https://www.libreview.com"

    /**
     * LibreView's file holds the account's whole history (34 MB on the owner's, 2026-12-13); anything far bigger isn't
     * its glucose file (characters; the page holds it, Sukrara writes it to its cache as it comes: [HistorySpool]).
     */
    const val MAX_CHARS = HistorySpool.MAX_CHARS

    /** How much of the file one read back carries (characters): a big file comes in parts, never one huge message. */
    const val PART_CHARS = 1024 * 1024

    /** The release-safe log tag: one line per download (scheme, host, type, outcome), never the URL's path or the file. */
    const val TAG = "Sukrara.LibreViewWeb"

    /**
     * Whether a page may open inside (the main frame): https only (LibreView's own pages and its help), or, from a debug
     * build's `LIBREVIEW_WEB` fake only, its loopback page ([fake]: `scheme://host:port`). Anything else never loads here
     * (a mail or phone link opens its app).
     */
    fun pageOk(
        url: String,
        fake: String? = null,
    ): Boolean {
        val u = parse(url) ?: return false
        if (fake != null && u.origin() == fake) return true
        return u.scheme.equals("https", ignoreCase = true)
    }

    /**
     * Whether a request the page makes is its export (LibreView's `POST {api}/export`, docs/52 "LibreView's real
     * download"): from then until the download, LibreView builds the file. Only looked at: the request goes on
     * unchanged. LibreView's hosts (`*.libreview.io`, `*.libreview.com`) over https, or a debug build's [fake].
     */
    fun exportRequest(
        url: String,
        method: String?,
        fake: String? = null,
    ): Boolean {
        if (!method.equals("POST", ignoreCase = true)) return false
        val u = parse(url) ?: return false
        if (!u.rawPath
                .orEmpty()
                .trimEnd('/')
                .endsWith("/export", ignoreCase = true)
        ) {
            return false
        }
        if (fake != null && u.origin() == fake) return true
        val host = u.host.lowercase(Locale.ROOT)
        return u.scheme.equals("https", ignoreCase = true) &&
            LIBREVIEW_HOSTS.any { host == it || host.endsWith(".$it") }
    }

    private val LIBREVIEW_HOSTS = listOf("libreview.io", "libreview.com")

    /**
     * Whether a download is a file the page itself made: a `blob:` URL of the page's own origin ([page]: the WebView's
     * current URL), the page one that loads here ([pageOk]). How LibreView's *Download glucose data* hands its file over;
     * anything else (an https link, a `data:` link, another frame's blob) isn't LibreView's file and is never taken.
     */
    fun pageBlob(
        url: String,
        page: String?,
        fake: String? = null,
    ): Boolean {
        if (!url.startsWith("blob:", ignoreCase = true) || page == null) return false
        val inner = url.substring(5)
        if (!pageOk(inner, fake) || !pageOk(page, fake)) return false
        val a = parse(inner) ?: return false
        val b = parse(page) ?: return false
        return a.origin() == b.origin()
    }

    /**
     * The script that starts reading the page's file [url] back (an async `fetch` of the page's own `blob:`; LibreView's
     * pages forbid synchronous requests, `Permissions-Policy: sync-xhr=()`), its result left under [key] for [pollScript].
     */
    fun readScript(
        url: String,
        key: String,
    ): String {
        val k = JsonPrimitive(key)
        return "(function(){var k=$k;window[k]={};fetch(${JsonPrimitive(url)})" +
            ".then(function(r){if(!r.ok)throw new Error('HTTP '+r.status);return r.text();})" +
            ".then(function(t){window[k]=t.length>$MAX_CHARS?{e:'too big'}:{t:t};})" +
            ".catch(function(e){window[k]={e:String(e&&e.name||'error')};});return 1;})()"
    }

    /** The script that hands back the read's state: waiting, its error, or [PART_CHARS] of the text from [from]. */
    fun pollScript(
        key: String,
        from: Long,
    ): String =
        "(function(){var v=window[${JsonPrimitive(key)}];if(!v)return {s:'gone'};if(v.e)return {s:'error',e:v.e};" +
            "if(v.t===undefined)return {s:'wait'};return {s:'part',n:v.t.length,t:v.t.substr($from,$PART_CHARS)};})()"

    /** Whether [pollScript]'s answer [raw] says the page is still reading (told without decoding the answer). */
    fun waiting(raw: String): Boolean = raw == WAITING

    /**
     * Whether [raw] may be followed by another part: only a whole part's answer is this long (an error, the end or the
     * last part are shorter; a last part that isn't is followed by an empty one).
     */
    fun full(raw: String): Boolean = raw.length >= PART_CHARS

    private const val WAITING = "{\"s\":\"wait\"}"

    /** The script that removes the read's result from the page (once taken, or given up). */
    fun dropScript(key: String): String = "(function(){delete window[${JsonPrimitive(key)}];return 1;})()"

    /** What [pollScript] said. */
    sealed interface Poll {
        /** The page is still reading its file. */
        data object Waiting : Poll

        /** A part of the file ([total] characters in all). */
        data class Part(
            val total: Long,
            val text: String,
        ) : Poll

        /** The read failed: [reason] is the browser's error name (`TypeError` for a revoked blob), never the file. */
        data class Failed(
            val reason: String,
        ) : Poll
    }

    /** [pollScript]'s result as `evaluateJavascript` returns it (JSON). */
    fun poll(raw: String?): Poll {
        val o =
            runCatching { Json.parseToJsonElement(raw ?: "null") as? JsonObject }.getOrNull()
                ?: return Poll.Failed("no answer")

        fun str(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        return when (str("s")) {
            "wait" -> {
                Poll.Waiting
            }

            "error" -> {
                Poll.Failed(str("e") ?: "error")
            }

            "part" -> {
                val total = (o["n"] as? JsonPrimitive)?.longOrNull
                val text = str("t")
                if (total == null || text == null) Poll.Failed("bad answer") else Poll.Part(total, text)
            }

            "gone" -> {
                Poll.Failed("gone")
            }

            else -> {
                Poll.Failed("bad answer")
            }
        }
    }

    /** How a download ended, for the log. */
    enum class Outcome(
        val word: String,
    ) {
        /** LibreView's glucose file, handed to Import history. */
        Caught("caught"),

        /** A file, but not glucose data (a PDF report). */
        NotGlucose("not-glucose"),

        /** The page's file couldn't be read back (revoked, gone, too big, timed out). */
        Unread("unread"),

        /** Not a file the page made (another scheme, another origin): never taken. */
        Refused("refused"),

        /** Read, but this app's cache refused it. */
        NotKept("not-kept"),

        /** Another download while one is being taken: ignored. */
        Busy("busy"),
    }

    /**
     * The one log line for a download: the URL's scheme and host, the type the page gave, the outcome and [detail] (a
     * size, a browser error name). Never the URL's path or query, the file, a cookie or the account.
     */
    fun logLine(
        url: String,
        mime: String?,
        outcome: Outcome,
        detail: String? = null,
    ): String {
        val scheme = url.substringBefore(':', "").lowercase(Locale.ROOT).takeIf { s -> s.all { it.isLetterOrDigit() || it in "+-." } }
        // a blob's host is its page's; a data: link carries the file itself (never parsed)
        val host = if (scheme == "data") null else parse(if (scheme == "blob") url.substring(5) else url)?.host
        return listOfNotNull(
            "download",
            "scheme=${scheme?.ifEmpty { null } ?: "?"}",
            host?.let { "host=${clean(it)}" },
            "type=${mime
                ?.substringBefore(';')
                ?.trim()
                ?.ifEmpty { null }
                ?.let(::clean) ?: "?"}",
            "outcome=${outcome.word}",
            detail?.let { clean(it) },
        ).joinToString(" ")
    }

    /**
     * The log line for the import of a caught file once it ended: its outcome and counts only (added, already here,
     * left out, skipped; never a value, a time or the file).
     */
    fun importLine(state: ImportState): String {
        fun counts(t: ImportTally) =
            "added=${t.added} readings=${t.readings} treatments=${t.entries} already=${t.alreadyHere} " +
                "too-new=${t.tooNew} skipped=${t.skipped}"
        return when (state) {
            is ImportState.Done -> "import outcome=done ${counts(state.tally)}"
            is ImportState.Stopped -> "import outcome=stopped ${counts(state.tally)}"
            is ImportState.Failed -> "import outcome=failed why=${state.why.javaClass.simpleName} ${counts(state.tally)}"
            is ImportState.Running -> "import outcome=running"
            ImportState.Idle -> "import outcome=none"
        }
    }

    /** Whether [text] is a glucose file Sukrara imports (LibreView's layout, a Sukrara export): its column row is there. */
    fun glucoseFile(text: String): Boolean = HistoryCsv.recognized(text)

    private fun clean(s: String): String = s.filter { it.isLetterOrDigit() || it in "._-/=+ " }.take(60)

    private fun parse(url: String): URI? =
        runCatching { URI(url) }.getOrNull()?.takeIf { it.scheme != null && it.host != null && it.rawUserInfo == null }

    private fun URI.origin(): String = "${scheme.lowercase(Locale.ROOT)}://${host.lowercase(Locale.ROOT)}${if (port >= 0) ":$port" else ""}"
}

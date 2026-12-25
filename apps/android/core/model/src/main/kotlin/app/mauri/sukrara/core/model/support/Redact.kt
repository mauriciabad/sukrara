// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.support

import kotlin.concurrent.Volatile

/**
 * What keeps the diagnostic log and a report to their promise: *never included: glucose values, insulin amounts, names,
 * serial numbers or passwords* (#312), and no private site's address, email or device id either.
 *
 * It fails closed on numbers: one stays only where the text says what it counts (`3 readings`, `12 s`, `status 133`,
 * a date, a time, a version), any other becomes `#`. So a line that says a value by mistake says `#`.
 * Names can't be told from words: no line may hold one, and [known] removes the ones this phone knows.
 */
object Redact {
    /** Names, addresses and serial numbers Sukrara holds now (`AppGraph` sets it); each is removed wherever it shows. */
    @Volatile
    var known: Set<String> = emptySet()
        set(value) {
            field = value.map { it.trim() }.filter { it.length >= MIN_KNOWN }.toSet()
        }

    /** Shorter than this it would be found inside other words ("Al" in "Alert": whole words only, and still). */
    private const val MIN_KNOWN = 3

    private val secrets: List<Pair<Regex, String>> =
        listOf(
            // Nostr keys and other bech32 entities
            Regex("\\b(nsec|npub|nprofile|ncryptsec)1[02-9ac-hj-np-z]{20,}\\b") to "$1…",
            // addresses with what they carry (a site, its token, a user), and credentials in headers
            Regex("\\b[A-Za-z][A-Za-z0-9+.-]*://[^\\s\"'<>]+") to "<address>",
            Regex("(?i)\\b(Bearer|Basic)\\s+[A-Za-z0-9._~+/=-]+") to "$1 …",
            Regex("(?i)\\b([a-z_-]*(?:token|secret|password|passwd|pass|key|auth|pin|code_verifier))=([^&\\s,;]+)") to "$1=…",
            Regex("(?i)\\b([a-z_-]*(?:token|secret|password|passwd))\\s*:\\s*([^&\\s,;]+)") to "$1: …",
            Regex("[^\\s@<>\"'(),;]+@[^\\s@<>\"'(),;]+\\.[^\\s@<>\"'(),;]+") to "<email>",
            // a device id, a MAC address, IPv6
            Regex("\\b[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}\\b") to "<id>",
            Regex("\\b(?:[0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}\\b") to "<address>",
            Regex("(?<![\\w:])(?:[0-9a-fA-F]{1,4}:){3,7}:?[0-9a-fA-F]{0,4}(?![\\w:])") to "<address>",
            Regex("\\b\\d{1,3}(?:\\.\\d{1,3}){3}\\b") to "<address>",
            // long hex (keys, hashes, event ids) and long opaque tokens (JWT, base64)
            Regex("\\b[0-9a-fA-F]{16,}\\b") to "<hex>",
            Regex("\\b(?=[\\w.-]*[A-Z0-9])[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\b") to "<token>",
            Regex("[A-Za-z0-9+/]{32,}={0,2}") to "<token>",
        )

    /** A host name: words joined by dots that aren't a Java package (which starts as a host name ends) or a file. */
    private val host = Regex("\\b(?:[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?\\.)+([a-z]{2,10})\\b")
    private val packages =
        setOf(
            "com",
            "org",
            "net",
            "io",
            "app",
            "eu",
            "de",
            "es",
            "uk",
            "tk",
            "jamorham",
            "info",
            "java",
            "javax",
            "kotlin",
            "kotlinx",
            "android",
            "androidx",
            "dalvik",
            "okhttp3",
            "okio",
            "junit",
        )
    private val files = setOf("kt", "so", "db", "js", "json", "csv", "txt", "xml", "log", "bin", "png", "zip", "apk", "java")

    /** A serial number: capitals and digits together, six or more (a transmitter's id, a sensor's, a pump's). */
    private val serial = Regex("(?<![\\w-])(?=[A-Z0-9-]*[0-9])(?=[A-Z0-9-]*[A-Z])[A-Z0-9]+(?:-?[A-Z0-9]+)*(?![\\w-])")

    /** Any script's digits, alone or glued to what follows (`90s`). */
    private val number = Regex("(?<![\\p{L}\\p{Nd}_#<])[-+−]?\\p{Nd}+(?:[.,:/٫]\\p{Nd}+)*")

    /** A date, a time, a version, a pump's model and a picture's fingerprint (MiniMed's shield): kept as they are. */
    private val moment =
        Regex(
            listOf(
                "\\b\\d{4}-\\d{2}-\\d{2}(?:T\\d{2}:\\d{2}(?::\\d{2}(?:\\.\\d+)?)?(?:Z|[+-]\\d{2}:?\\d{2})?)?\\b",
                "(?<![\\d.:])\\d{1,2}:\\d{2}(?::\\d{2})?(?![\\d.:])",
                "\\b\\d+\\.\\d+\\.\\d+\\b",
                "\\bMiniMed \\d{3}G\\b",
                "=\\d+x\\d+ [0-9a-f]{8} #[0-9a-f]{6} \\d+%",
            ).joinToString("|"),
        )

    /** What a whole number may count: nothing that is a glucose value or an amount of insulin or carbs. */
    private val counted =
        setOf(
            "ms",
            "s",
            "min",
            "h",
            "d",
            "seconds",
            "minutes",
            "hours",
            "days",
            "weeks",
            "kb",
            "mb",
            "gb",
            "byte",
            "bytes",
            "readings",
            "reading",
            "entries",
            "entry",
            "values",
            "events",
            "rows",
            "copies",
            "windows",
            "files",
            "pieces",
            "treatments",
            "notes",
            "times",
            "tries",
            "sessions",
            "apps",
            "watches",
            "followers",
            "checks",
            "of",
            "free",
            "lines",
            "relays",
            "posts",
            "failures",
            "alerts",
            "people",
        )

    /** The word before a number that says it is a code, a version or a counter. */
    private val named =
        setOf(
            "status",
            "code",
            "error",
            "exit",
            "http",
            "version",
            "versioncode",
            "state",
            "product",
            "android",
            "api",
            "sdk",
            "call",
            "try",
            "attempt",
            "lifecount",
            "currentlifecount",
            "warmup",
            "wear",
            "port",
            "build",
            "x",
            "mtu",
            "times",
            "libre",
            "omnipod",
            "event",
            "connected",
            "volume",
            "characteristic",
            "descriptor",
            "signal",
        )

    fun scrub(text: String): String {
        var t = secrets.fold(text) { acc, (pattern, replacement) -> pattern.replace(acc, replacement) }
        for (word in known) {
            val whole = Regex("(?<![\\p{L}\\p{Nd}])${Regex.escape(word)}(?![\\p{L}\\p{Nd}])", RegexOption.IGNORE_CASE)
            t = whole.replace(t, "<name>")
        }
        t = host.replace(t) { m -> if (isHost(m.value, m.groupValues[1])) "<address>" else m.value }
        val moments = moment.findAll(t).map { it.range }.toList()
        t =
            serial.replace(t) { m ->
                val time = moments.any { m.range.first <= it.last && it.first <= m.range.last }
                if (!time && m.value.count { it != '-' } >= SERIAL) "<serial>" else m.value
            }
        return numbers(t)
    }

    private const val SERIAL = 6

    private fun isHost(
        name: String,
        ending: String,
    ): Boolean =
        name.substringBefore('.').lowercase() !in packages && ending !in files

    private fun numbers(text: String): String {
        val kept = moment.findAll(text).map { it.range }.toList()
        return number.replace(text) { m ->
            val keep =
                kept.any { m.range.first >= it.first && m.range.last <= it.last } ||
                    counts(text, m)
            if (keep) m.value else "#"
        }
    }

    private fun counts(
        text: String,
        m: MatchResult,
    ): Boolean {
        val plain = m.value.trimStart('-', '+', '−')
        if (plain.any { it !in '0'..'9' }) return false
        // "3 readings", "90s", "12 s", "4 of 7": the word right after
        val after = text.substring(m.range.last + 1)
        val word = after.removePrefix(" ").takeWhile { it.isLetter() }
        val glued = after.firstOrNull()?.isLetter() == true
        if (word.lowercase() in counted && word != "D") return true
        if (glued) return false
        // "status 133", "state=4", "HTTP 429", "code: 5", "7 of 12"
        val before = text.substring(0, m.range.first).trimEnd(' ', '=', ':', '(', '#')
        val name = before.takeLastWhile { it.isLetter() }
        return name.lowercase() in named || (name == "of" && Regex("\\d+ of$").containsMatchIn(before))
    }
}

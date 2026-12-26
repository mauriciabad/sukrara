// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.net

/** The parts of an address as the JDK tells them; what isn't one throws. A host that isn't a name or a number is null, as there. */
class URI(text: String) {
    private val whole = text
    val scheme: String?
    val rawUserInfo: String?
    val host: String?
    val port: Int
    val rawPath: String
    val rawQuery: String?
    val fragment: String?

    init {
        val m = requireNotNull(FORM.matchEntire(text)) { "not an address" }
        // it says something, and only with letters that an address has
        require(text.isNotEmpty() && LEGAL.matches(text)) { "not an address" }
        scheme = m.groups[1]?.value
        val authority = m.groups[2]?.value
        require(authority == null || authority.isNotEmpty() || m.groupValues[3].isNotEmpty()) { "no host" }
        require(scheme == null || authority != null || m.groupValues[3].isNotEmpty()) { "nothing after the scheme" }
        val server = authority?.let(SERVER::matchEntire)
        rawUserInfo = server?.groups?.get(1)?.value
        host = server?.groups?.get(2)?.value
        port = server?.groups?.get(3)?.value?.takeIf { it.isNotEmpty() }?.toIntOrNull() ?: -1
        rawPath = m.groupValues[3]
        rawQuery = m.groups[4]?.value
        fragment = m.groups[5]?.value
    }

    /** null for one that is no way to a place (`mailto:…`). */
    val path: String? get() = if (scheme != null && host == null && !rawPath.startsWith('/')) null else URLDecoder.percent(rawPath)
    val rawSchemeSpecificPart: String get() = whole.substringBefore('#').removePrefix(scheme?.let { "$it:" }.orEmpty())
    val userInfo: String? get() = rawUserInfo?.let { URLDecoder.percent(it) }
    val query: String? get() = rawQuery?.let { URLDecoder.percent(it) }

    private companion object {
        val FORM = Regex("(?:([A-Za-z][A-Za-z0-9+.-]*):)?(?://([^/?#]*))?([^?#]*)(?:[?]([^#]*))?(?:#(.*))?")
        val LEGAL = Regex("(?:[A-Za-z0-9._~:/?#\\[\\]@!$&'()*+,;=-]|%[0-9A-Fa-f]{2}|[^\\x00-\\x7F\\s])*")
        const val NAME = "(?:[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?[.])*[A-Za-z](?:[A-Za-z0-9-]*[A-Za-z0-9])?[.]?"
        val SERVER = Regex("(?:([^@]*)@)?($NAME|[0-9]{1,3}(?:[.][0-9]{1,3}){3}|\\[[0-9A-Fa-f:.%]+\\])(?::([0-9]*))?")
    }
}

/** As a form writes its values: a space is `+`. Only UTF-8. */
object URLEncoder {
    fun encode(s: String, charset: String): String {
        require(charset == "UTF-8")
        return buildString {
            for (b in s.encodeToByteArray()) {
                val c = (b.toInt() and 0xFF).toChar()
                when {
                    c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in ".-*_" -> append(c)
                    c == ' ' -> append('+')
                    else -> append('%').append((b.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0'))
                }
            }
        }
    }
}

object URLDecoder {
    fun decode(s: String, charset: String): String {
        require(charset == "UTF-8")
        return percent(s.replace('+', ' '))
    }

    internal fun percent(s: String): String {
        if ('%' !in s) return s
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            if (s[i] == '%') {
                out.write(requireNotNull(s.substring(i + 1, minOf(i + 3, s.length)).takeIf { it.length == 2 }?.toIntOrNull(16)) { "a broken %" })
                i += 3
            } else {
                val end = s.indexOf('%', i).let { if (it < 0) s.length else it }
                out.write(s.substring(i, end).encodeToByteArray())
                i = end
            }
        }
        return out.toByteArray().decodeToString()
    }
}

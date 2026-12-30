// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.net

/** One request. [body]: JSON as text; null = none. */
class HttpAsk(
    val method: String,
    val url: String,
    val headers: List<Pair<String, String>> = emptyList(),
    val body: String? = null,
)

class HttpAnswer(
    val code: Int,
    val body: String,
)

/**
 * How an upload talks to its service: OkHttp on Android and Windows ([OkHttpCalls]), URLSession on the iPhone. It never
 * follows a redirect, so no token is carried to another host, keeps no cookie and caches nothing. Without an answer it
 * throws what the platform's network says, an `IOException`: `UserErrors.of` has the words for it.
 */
fun interface Http {
    suspend fun ask(ask: HttpAsk): HttpAnswer
}

/** Which addresses an upload may send to. */
object SafeAddress {
    /** Neither `@`, which would make a user of what is before it, nor a backslash. */
    private const val PATH = "(/[!-?A-\\[\\]-~]*)?"
    private val HTTPS = Regex("https://[A-Za-z0-9.-]+(:[0-9]{1,5})?$PATH")
    private val LOOPBACK = Regex("http://(127[.]0[.]0[.]1|localhost)(:[0-9]{1,5})?$PATH")

    /**
     * [url] without spaces around it if it may be sent to, else null: https and a plain host, never a user or a password
     * in it. [loopback]: a made-up server on this device too (tests, debug builds).
     */
    fun of(
        url: String,
        loopback: Boolean = false,
    ): String? = url.trim().takeIf { HTTPS.matches(it) || (loopback && LOOPBACK.matches(it)) }
}

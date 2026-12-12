// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.carelink

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** What the sign-in page's redirect brought back (auth.json `redirect`). */
sealed interface CareLinkRedirect {
    /** Another scheme or path: the page goes on loading it. */
    data object NotOurs : CareLinkRedirect

    /** The person cancelled, or Medtronic refused: nothing saved. */
    data class Refused(
        val error: String,
        val description: String?,
    ) : CareLinkRedirect

    data object StateMismatch : CareLinkRedirect

    data object NoCode : CareLinkRedirect

    data class Ok(
        val code: String,
    ) : CareLinkRedirect {
        override fun toString() = "Ok(***)"
    }
}

/**
 * CareLink's sign-in (docs/51 D5, contracts/sources/carelink/auth.json; the Mac's `CareLink` sign-in half): Auth0's
 * authorization code with PKCE S256 and the CareLink Connect app's public client, on Medtronic's page in the system
 * browser (Auth Tab) or a WebView, never a password in Sukrara. Pure: [CareLink] sends the token requests.
 */
object CareLinkAuth {
    /** The CareLink Connect app's redirect scheme: caught by the sign-in, never declared in the manifest (D5). */
    const val SCHEME = "com.medtronic.carepartner"

    private val random = SecureRandom()

    private fun b64url(b: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(b)

    /** A new PKCE verifier or state: [bytes] random bytes, base64url. */
    fun random(bytes: Int): String = ByteArray(bytes).also(random::nextBytes).let(::b64url)

    /** code_challenge = base64url(SHA-256(verifier)), no padding. */
    fun challenge(verifier: String): String = b64url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    /** The sign-in page's query parameters (auth.json `authorize`): response_mode query (form_post stops on a desktop). */
    fun authorizeParams(
        s: CareLinkSignIn,
        verifier: String,
        state: String,
    ): Map<String, String> =
        mapOf(
            "client_id" to s.clientId,
            "response_type" to "code",
            "scope" to s.scope,
            "audience" to s.audience,
            "redirect_uri" to s.redirect,
            "code_challenge" to challenge(verifier),
            "code_challenge_method" to "S256",
            "state" to state,
            "response_mode" to "query",
        )

    /** The sign-in page's URL (every value percent-encoded: a '+' would be a space to Auth0). */
    fun authorizeUrl(
        s: CareLinkSignIn,
        verifier: String,
        state: String,
    ): String = s.authorize + "?" + encode(authorizeParams(s, verifier, state))

    /** `k=v&…` sorted by key, each part percent-encoded (spaces as `%20`). */
    fun encode(fields: Map<String, String>): String =
        fields.entries.sortedBy { it.key }.joinToString("&") { (k, v) -> "${pct(k)}=${pct(v)}" }

    private fun pct(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20").replace("%7E", "~")

    /** The URL the browser came back with (auth.json `redirect`): only the redirect URI's own scheme and path are ours. */
    fun redirect(
        url: String,
        redirectUri: String,
        state: String,
    ): CareLinkRedirect {
        val u = runCatching { URI(url) }.getOrNull() ?: return CareLinkRedirect.NotOurs
        val want = runCatching { URI(redirectUri) }.getOrNull() ?: return CareLinkRedirect.NotOurs
        if (!u.scheme.equals(want.scheme, ignoreCase = true) || pathOf(u) != pathOf(want)) return CareLinkRedirect.NotOurs
        val q = LinkedHashMap<String, String>()
        u.rawQuery?.split('&')?.forEach { part ->
            if (part.isEmpty()) return@forEach
            val i = part.indexOf('=')
            val k = decode(if (i < 0) part else part.substring(0, i))
            val v = if (i < 0) "" else decode(part.substring(i + 1))
            q.putIfAbsent(k, v)
        }
        q["error"]?.let { return CareLinkRedirect.Refused(it, q["error_description"]) }
        if (q["state"] != state) return CareLinkRedirect.StateMismatch
        val code = q["code"]?.takeIf { it.isNotEmpty() } ?: return CareLinkRedirect.NoCode
        return CareLinkRedirect.Ok(code)
    }

    /** An opaque URI (`scheme:/path?…`) has its path in the scheme-specific part. */
    private fun pathOf(u: URI): String = u.path ?: u.rawSchemeSpecificPart.substringBefore('?')

    private fun decode(s: String): String = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    /** The token request's form: the code with its verifier. */
    fun tokenForm(
        s: CareLinkSignIn,
        code: String,
        verifier: String,
    ): Map<String, String> =
        mapOf(
            "grant_type" to "authorization_code",
            "client_id" to s.clientId,
            "code" to code,
            "redirect_uri" to s.redirect,
            "code_verifier" to verifier,
        )

    /** The token request's form: a refresh. */
    fun refreshForm(
        clientId: String,
        refresh: String,
    ): Map<String, String> = mapOf("grant_type" to "refresh_token", "client_id" to clientId, "refresh_token" to refresh)

    /** The revocation's form: the refresh token's family ends at CareLink. */
    fun revokeForm(
        clientId: String,
        refresh: String,
    ): Map<String, String> = mapOf("client_id" to clientId, "token" to refresh)
}

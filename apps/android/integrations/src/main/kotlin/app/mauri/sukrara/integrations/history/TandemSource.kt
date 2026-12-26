// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeParseException
import java.util.Base64

/**
 * Tandem Source's two regions: its accounts service, the web client and the redirect Tandem Source's own site signs in
 * with, and the site whose API serves the pump log (tconnectsync `tconnectsync/api/tandemsource.py`, `_US_URLS` /
 * `_EU_URLS`). Outside the US the account is on the EU one.
 */
enum class TandemRegion(
    val id: String,
    val accounts: String,
    val clientId: String,
    val redirect: String,
    val site: String,
) {
    US(
        "us",
        "https://tdcservices.tandemdiabetes.com/accounts/api",
        "0oa4wnbvtladeyVZX4h7",
        "https://sso.tandemdiabetes.com/auth/callback",
        "https://source.tandemdiabetes.com/",
    ),
    EU(
        "eu",
        "https://tdcservices.eu.tandemdiabetes.com/accounts/api",
        "1519e414-eeec-492e-8c5e-97bea4815a10",
        "https://source.eu.tandemdiabetes.com/authorize/callback",
        "https://source.eu.tandemdiabetes.com/",
    ),
    ;

    companion object {
        /** The region a phone in [country] most likely has (the person can change it before signing in). */
        fun of(country: String): TandemRegion = if (country.uppercase() in setOf("US", "PR")) US else EU
    }
}

/** One sign-in on its way (memory only): Tandem's page, where it comes back to, and its PKCE secret and state. */
data class TandemSignIn(
    val region: TandemRegion,
    val page: String,
    val redirect: String,
    val verifier: String,
    val state: String,
) {
    override fun toString() = "TandemSignIn(${region.id}, ***)"
}

/** A download's access (memory only, dropped when the import ends): the token and the account's pumper id. */
data class TandemSession(
    val token: String,
    val pumperId: String,
    val region: TandemRegion,
) {
    override fun toString() = "TandemSession(${region.id}, ***)"
}

/** A pump on the account (`pumps[]` of `api/reports/bff/pumper/{pumperId}`): its id, model, and the days Source holds. */
data class TandemPump(
    val id: String,
    val model: String,
    val first: LocalDate,
    val last: LocalDate,
)

/**
 * A refused or failed request ([code] 0 = an answer that isn't Tandem Source's API); the message never holds a token.
 */
class TandemFailure(
    val code: Int,
    why: String,
    /** Tandem's `Retry-After` (seconds) on a 429 / 503, when it sent one. */
    val retryAfterS: Long? = null,
) : Exception(why) {
    /** The sign-in didn't finish or the token was refused: sign in again. */
    val signedOut: Boolean get() = code == 401

    /** Tandem asked to slow down or is busy: the same request may be asked again later. */
    val busy: Boolean get() = code == 429 || code == 503

    /** Tandem's servers failed (5xx other than busy). */
    val down: Boolean get() = code >= 500 && !busy
}

/**
 * Tandem Source (docs/54 I6): the browser sign-in and the pump log, as tconnectsync reads them
 * (`tconnectsync/api/tandemsource.py`, MIT). Blocking: call on IO.
 *
 * - **Sign-in**: OpenID Connect's authorization code with PKCE against Tandem's accounts service, on **Tandem's own page**
 *   (`TandemSignInActivity`): the person signs in there, the redirect to Tandem Source's callback is caught before it
 *   loads, and its code is exchanged here (`connect/token`). Sukrara never sees the password. There is no refresh token:
 *   nothing is kept, and each download signs in again. The id token comes straight from the token endpoint over TLS, so
 *   its claims are read without checking its signature (OpenID Connect Core §3.1.3.7, 6); only `pumperId` is read.
 * - **The log**: `api/reports/bff/pumper/{pumperId}` (the account's pumps and the days each has), then
 *   `api/reports/bff/pump-logs/{assignmentId}` per date window (Tandem answers at most about four weeks at once), with
 *   the event codes [TandemHistory] reads. Tandem's firewall wants its site as `Origin` / `Referer`, as tconnectsync
 *   sends them.
 *
 * Every URL is https on `*.tandemdiabetes.com` ([hostOk]); redirects are never followed; no cookies. A debug build's
 * `TANDEM` command ([swap]) moves the scheme, host and port of every URL to a local fake.
 */
class TandemSource(
    http: OkHttpClient,
    private val version: String,
    /** A debug build's fake (scheme to host:port); null = Tandem's hosts (release: always). */
    private val swap: Pair<String, String>? = null,
    /** What asks, in the user agent. */
    private val system: String = "Android",
) {
    private val http =
        http
            .newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    private val random = SecureRandom()

    /** Starts a sign-in in [region]: Tandem's page to open and where it comes back. */
    fun begin(region: TandemRegion): TandemSignIn {
        val verifier = random(48)
        val state = random(16)
        val url =
            at("${region.accounts}/connect/authorize")
                .newBuilder()
                .addQueryParameter("client_id", region.clientId)
                .addQueryParameter("response_type", "code")
                .addQueryParameter("scope", SCOPE)
                .addQueryParameter("redirect_uri", region.redirect)
                .addQueryParameter("code_challenge", challenge(verifier))
                .addQueryParameter("code_challenge_method", "S256")
                .addQueryParameter("state", state)
                .build()
        return TandemSignIn(region, url.toString(), at(region.redirect).toString(), verifier, state)
    }

    /** Whether [url] is where the sign-in comes back ([TandemSignIn.redirect], whatever its query). */
    fun isRedirect(
        signIn: TandemSignIn,
        url: String,
    ): Boolean {
        val u = url.toHttpUrlOrNull() ?: return false
        val r = signIn.redirect.toHttpUrl()
        return u.scheme == r.scheme && u.host == r.host && u.port == r.port && u.encodedPath == r.encodedPath
    }

    /**
     * The session from the URL the sign-in came back with: its code (its state must be this sign-in's) exchanged for the
     * tokens. A sign-in that didn't finish (no code, another state, Tandem's error) is [TandemFailure.signedOut].
     */
    fun session(
        signIn: TandemSignIn,
        callback: String,
    ): TandemSession {
        val u = callback.toHttpUrlOrNull()
        if (u == null || !isRedirect(signIn, callback)) throw TandemFailure(401, "not the sign-in's redirect")
        if (u.queryParameter("state") != signIn.state) throw TandemFailure(401, "another sign-in's state")
        val code =
            u.queryParameter("code")?.takeIf { it.isNotEmpty() } ?: throw TandemFailure(401, "no code (${u.queryParameter("error")})")
        val region = signIn.region
        val body =
            FormBody
                .Builder()
                .add("grant_type", "authorization_code")
                .add("client_id", region.clientId)
                .add("code", code)
                .add("redirect_uri", region.redirect)
                .add("code_verifier", signIn.verifier)
                .build()
        val answer = call(Request.Builder().url(at("${region.accounts}/connect/token")).post(body), "token", signedOutOn = setOf(400, 401))
        val token = answer.text("access_token") ?: throw TandemFailure(0, "token: no access_token")
        val pumper = answer.text("id_token")?.let(::claims)?.text("pumperId") ?: throw TandemFailure(0, "token: no pumperId")
        return TandemSession(token, pumper, region)
    }

    /** The account's pumps that have uploaded (a pump that never did has no days), newest last day first. */
    fun pumps(s: TandemSession): List<TandemPump> {
        val o = call(api(s, "api/reports/bff/pumper/${s.pumperId}"), "pumper")
        val pumps = o["pumps"] as? JsonArray ?: throw TandemFailure(0, "pumper: no pumps")
        return pumps
            .mapNotNull { e ->
                val p = e as? JsonObject ?: return@mapNotNull null
                val id = p.text("assignmentId") ?: return@mapNotNull null
                val range = p["availableDataRange"] as? JsonObject
                val first = range?.text("start")?.let(::day) ?: return@mapNotNull null
                val last = (range.text("end") ?: p.text("maxDateOfEvents"))?.let(::day) ?: return@mapNotNull null
                TandemPump(id, p.text("modelName").orEmpty(), first, maxOf(first, last))
            }.sortedByDescending { it.last }
    }

    /** [pump]'s log from [from] to [to] (whole days of the pump's clock): its `events`. */
    fun logs(
        s: TandemSession,
        pump: TandemPump,
        from: LocalDate,
        to: LocalDate,
    ): JsonArray {
        val url =
            at("${s.region.site}api/reports/bff/pump-logs/${pump.id}")
                .newBuilder()
                .addQueryParameter("pumperId", s.pumperId)
                .addQueryParameter("startDate", "${from}T00:00:00Z")
                .addQueryParameter("endDate", "${to}T23:59:59Z")
                .addQueryParameter("eventCodes", TandemHistory.CODES.joinToString(","))
                .build()
        val o = call(api(s, url), "pump-logs")
        return o["events"] as? JsonArray ?: throw TandemFailure(0, "pump-logs: no events")
    }

    private fun api(
        s: TandemSession,
        path: String,
    ) = api(s, at(s.region.site + path))

    private fun api(
        s: TandemSession,
        url: HttpUrl,
    ): Request.Builder {
        val site = s.region.site
        return Request
            .Builder()
            .url(url)
            .header("Authorization", "Bearer ${s.token}")
            .header("Origin", site.removeSuffix("/"))
            .header("Referer", site)
            .header("Accept", "application/json")
    }

    /** One call: its JSON object, or the [TandemFailure] its answer means (never a token in the message). */
    private fun call(
        b: Request.Builder,
        what: String,
        signedOutOn: Set<Int> = setOf(401),
    ): JsonObject {
        val request = b.header("User-Agent", "Sukrara/$version ($system)").build()
        check(hostOk(request.url)) { "$what: not a Tandem host" }
        http.newCall(request).execute().use { r ->
            if (r.code in signedOutOn) throw TandemFailure(401, "$what: status ${r.code}")
            if (!r.isSuccessful) throw TandemFailure(r.code, "$what: status ${r.code}", r.header("Retry-After")?.trim()?.toLongOrNull())
            val body = r.body ?: throw TandemFailure(0, "$what: no body")
            val text =
                body.source().let { src -> if (src.request(MAX_BYTES + 1)) null else body.string() }
                    ?: throw TandemFailure(0, "$what: too big")
            return runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: throw TandemFailure(0, "$what: not JSON")
        }
    }

    /** https on Tandem's hosts; a debug build's fake only on its own host. */
    fun hostOk(url: HttpUrl): Boolean =
        if (swap != null) {
            url.scheme == swap.first && "${url.host}:${url.port}" == swap.second
        } else {
            url.isHttps && (url.host == "tandemdiabetes.com" || url.host.endsWith(".tandemdiabetes.com"))
        }

    /** [url] as asked: Tandem's, or the debug fake's scheme, host and port. */
    private fun at(url: String): HttpUrl {
        val u = url.toHttpUrl()
        val (scheme, hostPort) = swap ?: return u
        return u
            .newBuilder()
            .scheme(scheme)
            .host(hostPort.substringBeforeLast(':'))
            .port(hostPort.substringAfterLast(':').toInt())
            .build()
    }

    private fun random(bytes: Int): String = ByteArray(bytes).also(random::nextBytes).let(::b64url)

    companion object {
        const val SCOPE = "openid profile email"

        /** A window's log bigger than this isn't one (bytes). */
        const val MAX_BYTES = 64L * 1024 * 1024

        private fun b64url(b: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(b)

        /** PKCE's S256 challenge of [verifier]. */
        fun challenge(
            verifier: String,
        ): String = b64url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

        /** An id token's claims (its middle part), unverified: it came straight from the token endpoint. */
        fun claims(idToken: String): JsonObject? =
            runCatching {
                val part = idToken.split('.').getOrNull(1) ?: return null
                Json.parseToJsonElement(String(Base64.getUrlDecoder().decode(part.trimEnd('=')), Charsets.UTF_8)) as? JsonObject
            }.getOrNull()

        /** A day of the pump's clock (`2026-05-14T00:01:00`, no zone). */
        fun day(s: String): LocalDate? =
            try {
                LocalDateTime.parse(s).toLocalDate()
            } catch (e: DateTimeParseException) {
                runCatching { LocalDate.parse(s.take(10)) }.getOrNull()
            }

        private fun JsonObject.text(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
    }
}

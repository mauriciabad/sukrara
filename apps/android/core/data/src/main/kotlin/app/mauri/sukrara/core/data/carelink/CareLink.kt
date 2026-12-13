// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.carelink

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * THE CareLink client's I/O (docs/51 "CareLink on Android", contracts/sources/carelink; the Mac's `CareLinkApi` +
 * `URLSessionCareLinkHTTP`): discovery and the SSO config (public), the token endpoint (the code, a refresh, a
 * revocation), users/me and links/patients, display/message. Every URL comes from discovery and is called only when it is
 * https on Medtronic's hosts ([CareLinkParse.hostOk]); redirects are never followed (one could carry a token to another
 * host); no cookies. Each call is one blocking request (call it off the main thread). Never logs a body or a token.
 *
 * [fake] (scheme to host:port) swaps only the scheme, host and port of every Medtronic URL: tests' MockWebServer and a
 * debug build's `CARELINK` command (`tools/carelink-probe/fake.py`, loopback); null = Medtronic's hosts, https.
 */
class CareLink(
    http: OkHttpClient,
    private val fake: Pair<String, String>? = null,
) {
    private val client =
        http
            .newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            // what the CareLink Connect app's own calls look like (the spike's, which CareLink answered: docs/49); after
            // the app's own User-Agent interceptor
            .addInterceptor { chain ->
                chain.proceed(
                    chain
                        .request()
                        .newBuilder()
                        .header("User-Agent", USER_AGENT)
                        .build(),
                )
            }.build()

    /** An answer: its status, body, Retry-After (s) and content type (the media type, no parameters). */
    data class Answer(
        val code: Int,
        val body: String,
        val retryAfterS: Long? = null,
        val contentType: String? = null,
    ) {
        override fun toString() = "Answer($code)"
    }

    /** The address [url] is reached at: Medtronic's, or the fake's (its scheme, host and port); null = not Medtronic's. */
    fun target(url: String): HttpUrl? {
        if (!CareLinkParse.hostOk(url)) return null
        val u = url.toHttpUrlOrNull() ?: return null
        val (scheme, hostPort) = fake ?: return u
        val host = hostPort.substringBeforeLast(':')
        val port = hostPort.substringAfterLast(':', "").toIntOrNull()
        return u
            .newBuilder()
            .scheme(scheme)
            .host(host)
            .apply { if (port != null) port(port) }
            .build()
    }

    /** Where the sign-in page is opened (the fake serves Medtronic's page on this computer); null = not Medtronic's. */
    fun page(url: String): String? = target(url)?.toString()

    /** A public GET (discovery, the SSO config); null = no answer (the network). */
    fun get(url: String): Answer? = send(url) { it.get() }

    /** An authenticated GET (users/me, links/patients, the report API); a body over [maxChars] answers 413 unread. */
    fun get(
        url: String,
        access: String,
        maxChars: Long? = null,
    ): Answer? = send(url, access, maxChars) { it.get() }

    /** The token endpoint's form POST (the code, a refresh, a revocation). */
    fun form(
        url: String,
        fields: Map<String, String>,
    ): Answer? = send(url) { it.post(CareLinkAuth.encode(fields).toRequestBody(FORM)) }

    /** display/message: a JSON POST. */
    fun post(
        url: String,
        json: Map<String, String>,
        access: String,
    ): Answer? =
        send(url, access) {
            it.post(JsonObject(json.toSortedMap().mapValues { (_, v) -> JsonPrimitive(v) }).toString().toRequestBody(JSON))
        }

    /** A JSON POST with a body of any shape ([json] = its text): the report API's `generateReport` (docs/52). */
    fun postJson(
        url: String,
        json: String,
        access: String,
    ): Answer? = send(url, access) { it.post(json.toRequestBody(JSON)) }

    private fun send(
        url: String,
        access: String? = null,
        maxChars: Long? = null,
        method: (Request.Builder) -> Request.Builder,
    ): Answer? {
        // an address that isn't https on Medtronic's hosts is never asked: said as gone
        val to = target(url) ?: return Answer(404, "")
        val b =
            Request
                .Builder()
                .url(to)
                .header("Accept", "application/json")
                .header("Cache-Control", "no-cache")
        if (access != null) b.header("Authorization", "Bearer $access")
        return try {
            client.newCall(method(b).build()).execute().use { r ->
                val body = r.body
                // a capped read: the size said, else what arrives, never more than the cap kept in memory
                if (maxChars != null && body != null &&
                    (body.contentLength() > maxChars || body.source().request(maxChars + 1))
                ) {
                    return Answer(413, "")
                }
                Answer(
                    r.code,
                    body?.string().orEmpty(),
                    r.header("Retry-After")?.trim()?.toLongOrNull(),
                    r.body?.contentType()?.let { "${it.type}/${it.subtype}" },
                )
            }
        } catch (e: IOException) {
            null
        }
    }

    companion object {
        const val USER_AGENT = "Mozilla/5.0 (Linux; Android 17) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0 Mobile Safari/537.36"
        private val FORM = "application/x-www-form-urlencoded".toMediaType()
        private val JSON = "application/json".toMediaType()
    }
}

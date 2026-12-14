// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.medtrum

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** What an EasyView call's answer means (contracts/sources/medtrum/calls.json). */
enum class EvOutcome(
    val id: String,
) {
    Ok("ok"),

    /** The login said no: the password is forgotten; nothing asks again until she signs in. */
    Refused("refused"),

    /** The status call refused the cookie: sign in once with the saved password and ask again. */
    Expired("expired"),
    RateLimited("rateLimited"),

    /** 5xx, another status, or an answer that isn't EasyView's. */
    Server("server"),

    /** No answer at all. */
    Network("network"),
    ;

    companion object {
        fun of(id: String?): EvOutcome? = entries.firstOrNull { it.id == id }
    }
}

/** A login's outcome and, signed in, the cookie later calls send. */
data class EvLogin(
    val outcome: EvOutcome,
    val cookie: String? = null,
    val retryAfterS: Long? = null,
) {
    override fun toString() = "EvLogin($outcome)"
}

/** A status call's outcome and, answered, its JSON. */
data class EvStatus(
    val outcome: EvOutcome,
    val body: JsonObject? = null,
    val retryAfterS: Long? = null,
)

/** One person the account follows (monitor.json `people`): uid as text, their name, whether a pump_status came. */
data class EvPerson(
    val uid: String,
    val name: String,
    val pump: Boolean,
)

/**
 * THE Medtrum EasyView client (docs/54 I5; contracts/sources/medtrum; the Mac's `EasyViewApi`): the follower login
 * (EasyFollow's form, its session cookie) and the status call that lists everyone the account follows with their
 * `pump_status`. https only to EasyView's two hosts ([HOSTS]); redirects never followed; no cookie jar (the cookie is
 * the account's, sent by hand). Another scheme or host only from tests or a debug build's fake.
 */
class EasyView(
    http: OkHttpClient,
    private val scheme: String = "https",
    /** A test server's host for every server choice, null = EasyView's own ([HOSTS]). */
    private val hostOverride: String? = null,
) {
    private val client =
        http
            .newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

    /** The host of [server] (`eu` / `fr`; another = `eu`). */
    fun host(server: String): String = hostOverride ?: HOSTS[server] ?: HOSTS.getValue(DEFAULT_SERVER)

    /** POST the login form. A network failure is [EvOutcome.Network]. */
    fun login(
        server: String,
        user: String,
        password: String,
    ): EvLogin {
        val request =
            Request
                .Builder()
                .url("$scheme://${host(server)}$LOGIN")
                .header("AppTag", APP_TAG)
                .header("Accept", "application/json")
                .post(encode(user, password).toRequestBody(FORM))
                .build()
        return try {
            client.newCall(request).execute().use { r ->
                parseLogin(r.code, r.body?.string().orEmpty(), r.headers("Set-Cookie"), retryAfter(r.header("Retry-After")))
            }
        } catch (e: IOException) {
            EvLogin(EvOutcome.Network)
        }
    }

    /** GET the monitor list with [cookie]. */
    fun status(
        server: String,
        cookie: String,
    ): EvStatus {
        val request =
            Request
                .Builder()
                .url("$scheme://${host(server)}$STATUS")
                .header("AppTag", APP_TAG)
                .header("Accept", "application/json")
                .header("Cookie", cookie)
                .get()
                .build()
        return try {
            client.newCall(request).execute().use { r ->
                parseStatus(r.code, r.body?.string().orEmpty(), retryAfter(r.header("Retry-After")))
            }
        } catch (e: IOException) {
            EvStatus(EvOutcome.Network)
        }
    }

    companion object {
        /** poll.json `hosts`. */
        val HOSTS = mapOf("eu" to "easyview.medtrum.eu", "fr" to "easyview.medtrum.fr")
        const val DEFAULT_SERVER = "eu"
        const val LOGIN = "/mobile/ajax/login"
        const val STATUS = "/mobile/ajax/monitor?flag=monitor_list"

        /** calls.json `request.headers` (EasyFollow's, as the open clients send it). */
        const val APP_TAG = "v=1.2.70(112);n=eyfo;p=android"

        private val json = Json { ignoreUnknownKeys = true }
        private val FORM = "application/x-www-form-urlencoded".toMediaType()

        /** The login form, in order (calls.json `request.login.form`). */
        fun fields(
            user: String,
            password: String,
        ): List<Pair<String, String>> =
            listOf(
                "apptype" to "Follow",
                "user_type" to "M",
                "platform" to "google",
                "user_name" to user.trim(),
                "password" to password,
            )

        /** The form as sent (calls.json `encodedExample`): URL-encoded, spaces as `+`. */
        fun encode(
            user: String,
            password: String,
        ): String = fields(user, password).joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }

        /** The Cookie later calls send: every Set-Cookie's `name=value`, attributes dropped, joined by `; `. */
        fun cookie(setCookies: List<String>): String? =
            setCookies
                .mapNotNull { h -> h.substringBefore(';').trim().takeIf { it.contains('=') && !it.startsWith('=') } }
                .takeIf { it.isNotEmpty() }
                ?.joinToString("; ")

        private fun retryAfter(h: String?): Long? = h?.trim()?.toLongOrNull()

        private fun obj(body: String): JsonObject? = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()

        private fun res(o: JsonObject?): String? = (o?.get("res") as? JsonPrimitive)?.takeIf { it.isString }?.content

        fun parseLogin(
            http: Int,
            body: String,
            setCookies: List<String>,
            retryAfterS: Long? = null,
        ): EvLogin =
            when {
                http == 401 || http == 403 -> {
                    EvLogin(EvOutcome.Refused)
                }

                http == 429 -> {
                    EvLogin(EvOutcome.RateLimited, retryAfterS = retryAfterS)
                }

                http != 200 -> {
                    EvLogin(EvOutcome.Server)
                }

                else -> {
                    val r = res(obj(body))
                    when {
                        r == null -> EvLogin(EvOutcome.Server)
                        r != "OK" -> EvLogin(EvOutcome.Refused)
                        else -> cookie(setCookies)?.let { EvLogin(EvOutcome.Ok, it) } ?: EvLogin(EvOutcome.Server)
                    }
                }
            }

        fun parseStatus(
            http: Int,
            body: String,
            retryAfterS: Long? = null,
        ): EvStatus =
            when {
                http == 401 || http == 403 -> {
                    EvStatus(EvOutcome.Expired)
                }

                http == 429 -> {
                    EvStatus(EvOutcome.RateLimited, retryAfterS = retryAfterS)
                }

                http != 200 -> {
                    EvStatus(EvOutcome.Server)
                }

                else -> {
                    val o = obj(body)
                    when (res(o)) {
                        null -> EvStatus(EvOutcome.Server)
                        "OK" -> EvStatus(EvOutcome.Ok, o)
                        else -> EvStatus(EvOutcome.Expired)
                    }
                }
            }

        private fun list(body: JsonObject): List<JsonObject> =
            (body["monitorlist"] as? JsonArray)
                ?.mapNotNull { it as? JsonObject }
                .orEmpty()

        private fun uid(p: JsonObject): String? =
            (p["uid"] as? JsonPrimitive)
                ?.takeIf { !it.isString && it.booleanOrNull == null }
                ?.doubleOrNull
                ?.toLong()
                ?.toString()

        /** monitor.json `people`. */
        fun people(body: JsonObject): List<EvPerson> =
            list(body).mapNotNull { p ->
                val id = uid(p) ?: return@mapNotNull null
                val name =
                    (p["real_name"] as? JsonPrimitive)
                        ?.takeIf { it.isString }
                        ?.content
                        ?.trim()
                        .orEmpty()
                EvPerson(id, name, p["pump_status"] is JsonObject)
            }

        /** monitor.json `pick`: the saved one while listed, else the only one with a pump, else null. */
        fun pick(
            people: List<EvPerson>,
            saved: String?,
        ): String? {
            if (saved != null && people.any { it.uid == saved }) return saved
            return people.filter { it.pump }.singleOrNull()?.uid
        }

        /** The picked person's `pump_status`, null = none. */
        fun pumpStatus(
            body: JsonObject,
            uid: String,
        ): JsonObject? = list(body).firstOrNull { uid(it) == uid }?.get("pump_status") as? JsonObject
    }
}

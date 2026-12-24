// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.dexcomshare

import app.mauri.sukrara.core.model.AnswerNumber
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.Locale

/**
 * Where an account lives: the person says it (the Dexcom app calls it their country of residence). The server can't be
 * asked: a wrong region answers exactly like a wrong password. [applicationId] names the Share service itself (docs/56 D9).
 */
enum class DexcomRegion(
    val id: String,
    val host: String,
    val applicationId: String,
) {
    UnitedStates("us", "share2.dexcom.com", "d89443d2-327c-4a6f-89e5-496bbb0317db"),
    Elsewhere("ous", "shareous1.dexcom.com", "d89443d2-327c-4a6f-89e5-496bbb0317db"),
    Japan("jp", "share.dexcom.jp", "d8665ade-9673-4e27-9ff6-92db4ce13d13"),
    ;

    companion object {
        private val US = setOf("US", "PR", "GU", "VI", "AS", "MP")

        /** The region offered first, from the device's own [country] (an ISO code; null = unknown). */
        fun of(country: String?): DexcomRegion =
            when (country?.uppercase(Locale.ROOT)) {
                in US -> UnitedStates
                "JP" -> Japan
                else -> Elsewhere
            }

        fun byId(id: String?): DexcomRegion? = entries.firstOrNull { it.id == id }
    }
}

/** One of Share's three calls, all POST. */
enum class DexcomCall(val path: String) {
    Authenticate("General/AuthenticatePublisherAccount"),
    Login("General/LoginPublisherAccountById"),
    Read("Publisher/ReadPublisherLatestGlucoseValues"),
}

/** What one answer of Share means (contracts/sources/dexcomshare: signin.json, readings.json). */
sealed interface DexcomAnswer {
    /** A sign-in call's id: the account's, then the session's. */
    data class Id(val id: String) : DexcomAnswer {
        override fun toString() = "Id(***)"
    }

    /** The readings, oldest first; none = signed in and nothing there (Share off, no follower, another account). */
    data class Readings(val readings: List<Reading>) : DexcomAnswer

    /** The name, the password or the region is wrong: Dexcom never says which. */
    data object Refused : DexcomAnswer

    /** Too many refusals: the account is locked for a while, in the Dexcom app too. */
    data object Locked : DexcomAnswer

    data class RateLimited(val retryAfterS: Long?) : DexcomAnswer

    /** The service is gone. */
    data object Retired : DexcomAnswer

    /** The session is over: sign in again. */
    data object Expired : DexcomAnswer

    /** The server's own trouble, or a sign-in's answer that isn't Share's. */
    data object Server : DexcomAnswer

    /** The readings call answered something nobody knows: trouble, or the end of a session as no client has told of it. */
    data object Odd : DexcomAnswer

    /** No answer. */
    data object Network : DexcomAnswer
}

/** How much a call asks for. */
data class DexcomAsk(
    val minutes: Int,
    val maxCount: Int,
)

/**
 * THE Dexcom Share client (docs/56, contracts/sources/dexcomshare): what the Dexcom app shares with its followers, read
 * with the wearer's own account. Pure parsing in the companion (both apps pass the same fixtures); [call] does one HTTP
 * call, https only, never following a redirect, no cookies. Never logs a name, a password, an id or a URL (the readings
 * call carries the session in it).
 */
class DexcomShare(
    http: OkHttpClient,
    /** A test server's base for every region (`<server>/<region id>`), null = Dexcom's own. */
    private val server: () -> String? = { null },
) {
    private val client =
        http
            .newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(TIMEOUT)
            .readTimeout(TIMEOUT)
            .callTimeout(TIMEOUT)
            .build()

    fun authenticate(
        region: DexcomRegion,
        name: String,
        password: String,
    ): DexcomAnswer = signIn(region, DexcomCall.Authenticate, "accountName" to accountName(name), password)

    fun login(
        region: DexcomRegion,
        account: String,
        password: String,
    ): DexcomAnswer = signIn(region, DexcomCall.Login, "accountId" to account, password)

    fun read(
        region: DexcomRegion,
        session: String,
        ask: DexcomAsk,
    ): DexcomAnswer =
        post(
            region,
            DexcomCall.Read,
            "",
            listOf("sessionId" to session, "minutes" to "${ask.minutes}", "maxCount" to "${ask.maxCount}"),
            ::parseReadings,
        )

    private fun signIn(
        region: DexcomRegion,
        call: DexcomCall,
        who: Pair<String, String>,
        password: String,
    ): DexcomAnswer {
        val fields = listOf(who, "password" to password, "applicationId" to region.applicationId)
        return post(region, call, JsonObject(fields.associate { (k, v) -> k to JsonPrimitive(v) }).toString(), emptyList(), ::parseId)
    }

    private fun post(
        region: DexcomRegion,
        call: DexcomCall,
        body: String,
        query: List<Pair<String, String>>,
        parse: (Int, String, Long?) -> DexcomAnswer,
    ): DexcomAnswer {
        val base = server()?.let { "$it/${region.id}" } ?: "https://${region.host}"
        val url = "$base$PATH${call.path}".toHttpUrl().newBuilder()
        query.forEach { (k, v) -> url.addQueryParameter(k, v) }
        val request =
            Request
                .Builder()
                .url(url.build())
                .header("Accept", "application/json")
                .post(body.toByteArray().toRequestBody(JSON))
                .build()
        return try {
            client.newCall(request).execute().use { r ->
                parse(r.code, r.body?.string().orEmpty(), r.header("Retry-After")?.trim()?.toLongOrNull())
            }
        } catch (e: IOException) {
            DexcomAnswer.Network
        }
    }

    companion object {
        const val PATH = "/ShareWebServices/Services/"
        val TIMEOUT: Duration = Duration.ofSeconds(30)

        /** 24 h: the most Share gives, and as many readings of a 5-minute sensor. */
        const val MINUTES_MAX = 1440
        const val COUNT_MAX = 288

        /** The whole day once an hour: a phone or watch that was away uploads its past readings late. */
        const val FULL_EVERY_S = 3600L
        const val MINUTES_MIN = 60
        const val MINUTES_SLACK = 10

        /** One reading uploaded by a phone and a watch, up to a second apart, is one. */
        const val DOUBLE_S = 30L

        /** Below it a sensor's error code, no glucose. */
        const val LOWEST = 13

        private const val ZERO = "00000000-0000-0000-0000-000000000000"
        private val UUID = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
        private val PHONE = Regex("\\+[0-9 ().-]+")
        private val DATE = Regex("/?Date\\(([0-9]+)([+-][0-9]{4})?\\)/?")
        private val JSON = "application/json".toMediaType()
        private val json = Json { ignoreUnknownKeys = true }

        private val REFUSED =
            setOf("AccountPasswordInvalid", "SSO_AuthenticateAccountNotFound", "SSO_AuthenticatePasswordInvalid", "AccountNotFound")
        private val EXPIRED = setOf("SessionIdNotFound", "SessionNotValid")

        /** Older servers send the arrow's number, newer ones its name. */
        private val TRENDS =
            listOf(
                "none",
                "doubleup",
                "singleup",
                "fortyfiveup",
                "flat",
                "fortyfivedown",
                "singledown",
                "doubledown",
                "notcomputable",
                "rateoutofrange",
            )

        /** Dexcom's arrow as a rate, the middle of its band (mg/dL/min). */
        val RATE: Map<String, Double> =
            mapOf(
                "doubleup" to 3.5,
                "singleup" to 2.5,
                "fortyfiveup" to 1.5,
                "flat" to 0.0,
                "fortyfivedown" to -1.5,
                "singledown" to -2.5,
                "doubledown" to -3.5,
            )

        /**
         * The account name as it is sent: a username, an email, or a phone number with its + and country code. Spaces
         * around it (a phone's keyboard adds one) go; in a phone number also the ones inside. The password goes as typed.
         */
        fun accountName(typed: String): String {
            val t = typed.trim()
            return if (PHONE.matches(t)) t.filterNot { it in " ().-" } else t
        }

        /** [a] and [b] name one account, however they were typed. */
        fun sameAccount(
            a: String,
            b: String,
        ): Boolean = accountName(a).equals(accountName(b), ignoreCase = true)

        /** How much the call at [nowS] asks for: [newestS] the newest reading known, [lastFullS] the last whole day asked. */
        fun ask(
            nowS: Long,
            newestS: Long?,
            lastFullS: Long?,
        ): DexcomAsk {
            if (newestS == null || lastFullS == null || nowS - lastFullS >= FULL_EVERY_S) return DexcomAsk(MINUTES_MAX, COUNT_MAX)
            val behind = maxOf(0L, nowS - newestS + 59) / 60 + MINUTES_SLACK
            val minutes = behind.coerceIn(MINUTES_MIN.toLong(), MINUTES_MAX.toLong()).toInt()
            return DexcomAsk(minutes, minOf(COUNT_MAX, (minutes + 4) / 5 * 2))
        }

        /** One answer of either sign-in call: the account's id, then the session's. */
        fun parseId(
            code: Int,
            text: String,
            retryAfterS: Long?,
        ): DexcomAnswer {
            if (code == 200) {
                // newer accounts: an object with the id
                val said = parsed(text).let { (it as? JsonObject)?.get("accountId") ?: it }
                val id = said.string()
                if (id != null &&
                    UUID.matches(id)
                ) {
                    return if (id == ZERO) DexcomAnswer.Refused else DexcomAnswer.Id(id.lowercase(Locale.ROOT))
                }
            }
            return problem(code, text, signingIn = true, retryAfterS)
        }

        /** One answer of the readings call: oldest first, a reading uploaded twice once. */
        fun parseReadings(
            code: Int,
            text: String,
            retryAfterS: Long?,
        ): DexcomAnswer {
            if (code == 200) {
                // a session that is no session answers nothing at all
                if (text.isBlank()) return DexcomAnswer.Expired
                val rows = parsed(text) as? JsonArray
                val read = rows.orEmpty().mapNotNull(::reading)
                // rows and none that can be read: an answer nobody knows, never "no readings"
                if (rows?.isEmpty() == true || read.isNotEmpty()) {
                    val out = ArrayList<Reading>()
                    for (r in read.filter { (v, _) -> v >= LOWEST }.map { (_, r) -> r }.sortedBy { it.t }) {
                        val last = out.lastOrNull()
                        val double = last != null && r.mgdl == last.mgdl && r.t.epochSecond - last.t.epochSecond <= DOUBLE_S
                        if (!double) out += r
                    }
                    return DexcomAnswer.Readings(out)
                }
            }
            return problem(code, text, signingIn = false, retryAfterS)
        }

        /** What an answer that isn't the one asked for says. Share answers a refusal as HTTP 500 with a `Code`. */
        private fun problem(
            code: Int,
            text: String,
            signingIn: Boolean,
            retryAfterS: Long?,
        ): DexcomAnswer {
            if (code == 429) return DexcomAnswer.RateLimited(retryAfterS)
            if (code == 404 || code == 410) return DexcomAnswer.Retired
            val body = parsed(text) as? JsonObject
            // a server that is down (5xx without a code) says nothing of the session
            val odd = if (signingIn) DexcomAnswer.Server else DexcomAnswer.Odd
            if (code == 200 || body == null) return if (code < 500) odd else DexcomAnswer.Server
            val why = body["Code"].string().orEmpty()
            val message = body["Message"].string().orEmpty()
            return when {
                "MaxAttempts" in why || "Locked" in why -> DexcomAnswer.Locked
                why in EXPIRED -> DexcomAnswer.Expired
                why in REFUSED -> DexcomAnswer.Refused
                why == "SSO_InternalError" && "Cannot Authenticate by Account" in message -> DexcomAnswer.Refused
                why == "InvalidArgument" -> if (signingIn) DexcomAnswer.Refused else DexcomAnswer.Expired
                why.isNotEmpty() || code < 500 -> odd
                else -> DexcomAnswer.Server
            }
        }

        /**
         * One of Share's readings and the number it came with: `WT` (UTC) is its time; 39 is below the sensor's range and 401
         * above it (they travel as their numbers). Null = it can't be read.
         */
        private fun reading(e: JsonElement): Pair<Double, Reading>? {
            val m = e as? JsonObject ?: return null
            val ms =
                DATE
                    .matchEntire(m["WT"].string().orEmpty())
                    ?.groupValues
                    ?.get(1)
                    ?.toLongOrNull() ?: return null
            val v =
                AnswerNumber.sane((m["Value"] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull) ?: return null
            return v to Reading(Instant.ofEpochSecond(ms / 1000), (v + 0.5).toInt(), RATE[trend(m["Trend"])], SourceId.DexcomShare)
        }

        private fun trend(e: JsonElement?): String? {
            val p = e as? JsonPrimitive ?: return null
            if (!p.isString) return p.intOrNull?.let(TRENDS::getOrNull)
            return p.content.filterNot(Char::isWhitespace).lowercase(Locale.ROOT)
        }

        private fun parsed(text: String): JsonElement? = runCatching { json.parseToJsonElement(text) }.getOrNull()

        private fun JsonElement?.string(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.carelink

import app.mauri.sukrara.core.model.GlucoseRange
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor

/**
 * The endpoints of the person's CareLink region (contracts/sources/carelink/discovery.json): users/me and links/patients
 * under [careLink], display/message under [cumulus], the sign-in's SSO config at [sso].
 */
@Serializable
data class CareLinkRegion(
    val region: String,
    val careLink: String,
    val cumulus: String,
    val sso: String,
)

/** The sign-in endpoints and the public client an SSO config gives (discovery.json `sso`). */
@Serializable
data class CareLinkSignIn(
    val authorize: String,
    val token: String,
    val revoke: String? = null,
    val clientId: String,
    val scope: String,
    val audience: String,
    val redirect: String,
)

/** What discovery or the SSO config answered: the endpoints, or why not. */
sealed interface CareLinkFound<out T> {
    data class Ok<T>(
        val value: T,
    ) : CareLinkFound<T>

    /** CareLink doesn't serve the country: the person picks another. */
    data object UnsupportedCountry : CareLinkFound<Nothing>

    /** A field is gone: Medtronic changed it (said like `stopped`). */
    data object Changed : CareLinkFound<Nothing>

    /** An endpoint that isn't https on Medtronic's hosts: never followed. */
    data object BadHost : CareLinkFound<Nothing>
}

/** The tokens a token answer gives (auth.json `token` / `refresh`): what is stored. */
data class CareLinkTokens(
    val access: String,
    val refresh: String,
    /** A new refresh token replaced the old one: written to the secure store before the access token is used. */
    val rotated: Boolean,
    val expiresAtS: Long,
) {
    override fun toString() = "CareLinkTokens(***, rotated=$rotated, expiresAtS=$expiresAtS)"
}

/** A token answer: the tokens, or the outcome. */
sealed interface CareLinkTokenAnswer {
    data class Ok(
        val tokens: CareLinkTokens,
    ) : CareLinkTokenAnswer

    /** 400 / 401 / 403: sign in again (a reused or revoked refresh token, a code used twice). */
    data object SignedOut : CareLinkTokenAnswer

    data class RateLimited(
        val retryAfterS: Long?,
    ) : CareLinkTokenAnswer

    /** 5xx: keep the token, try later. */
    data object Server : CareLinkTokenAnswer

    /** An answer without what is needed (no refresh token: Sukrara can't stay signed in). */
    data object Changed : CareLinkTokenAnswer
}

/** Whose account signed in (calls.json `me`): the wearer's own login, or a care partner's. */
enum class CareLinkRole(
    val id: String,
) {
    Patient("patient"),
    CarePartner("carepartner"),
}

/** A call's outcome (calls.json `display`). */
enum class CareLinkCall {
    Ok,

    /** 401: refresh the access token once and ask again. */
    Refresh,
    SignedOut,
    Retired,
    RateLimited,
    Server,
    Changed,

    /** No answer (this phone's network, DNS, TLS, a timeout). */
    Network,
}

/** users/me's answer: the role, username and country, or the call's outcome. */
data class CareLinkMe(
    val call: CareLinkCall,
    val role: CareLinkRole? = null,
    val username: String = "",
    val country: String? = null,
)

/** Someone a care partner account follows (links/patients). */
@Serializable
data class CareLinkPatient(
    val username: String,
    val name: String,
)

/** Whose glucose a care partner reads (calls.json `patients`). */
data class CareLinkPick(
    val pick: String?,
    val why: Why?,
    val choices: List<String>,
) {
    enum class Why(
        val id: String,
    ) {
        Gone("gone"),
        Choose("choose"),

        /** Nobody shares with the care partner yet (or any more). */
        None("none"),
    }
}

/** One manual bolus or meal from the pump (D4: never an automatic dose): read-only. */
@Serializable
data class CareLinkTreatment(
    val id: String,
    /** Epoch s, anchored. */
    val t: Long,
    val kind: Kind,
    /** Units (rapid) or grams (carbs). */
    val amount: Double,
    /** A stopped bolus: what was programmed (null = delivered as programmed). */
    val programmed: Double? = null,
) {
    enum class Kind { Rapid, Carbs }
}

/** CareLink's `sensorState` (display.json `sensorStates`; another value = [Message]). */
enum class CareLinkSensorState(
    val id: String,
) {
    Warming("warming"),
    Ended("ended"),
    Active("active"),
    Message("message"),
}

/** The pump's sensor as CareLink says it: its end (the time left from the last upload) and id (a new id = a new sensor). */
@Serializable
data class CareLinkSensor(
    val id: String,
    /** Epoch s. */
    val end: Long,
    val state: CareLinkSensorState? = null,
)

/** The pump snapshot kept in the source's state, shown nowhere this round (docs/51 "Room for the pump round"). */
@Serializable
data class CareLinkPump(
    val iob: Double? = null,
    val smartGuard: String? = null,
    val reservoir: Double? = null,
    val pumpBattery: Double? = null,
    val phoneBattery: Double? = null,
    val lastAlarm: String? = null,
)

/** One display/message answer, anchored (display.json). */
data class CareLinkDisplay(
    /** Seconds added to the pump's zone-less times (whole minutes). */
    val offsetS: Long,
    /** MiniMed Mobile can't upload (the phone offline, the pump or sensor out of range): nothing new. */
    val blank: Boolean,
    /** The server time of the conduit's last upload (epoch s). */
    val lastUploadS: Long,
    /** Oldest first; the pump's arrow as the newest reading's sensor rate (D3). */
    val readings: List<Reading>,
    val treatments: List<CareLinkTreatment>,
    val sensor: CareLinkSensor?,
    val sensorState: CareLinkSensorState?,
    val pump: CareLinkPump?,
)

/**
 * THE CareLink client's pure rules (docs/51 "CareLink on Android", contracts/sources/carelink; the Mac's `CareLink`):
 * discovery, the tokens, the calls' answers, whose glucose, and display/message's readings, markers and sensor. Both apps
 * pass the same fixtures; [CareLink] does the I/O, [CareLinkAuth] the sign-in's PKCE and redirect.
 */
object CareLinkParse {
    /** What Sukrara says it is (poll.json `headers`): the server refuses an `appVersion` < 3.7. */
    const val APP_VERSION = "3.8.0"
    const val OS = "android"
    const val DISCOVER_VERSION = "3.6"

    /** Every host an answer names is one of these, or a subdomain. */
    val HOSTS = listOf("minimed.eu", "minimed.com")

    /** A sensor's end that moves less than this is the same sensor (display.json `newSensor_s`). */
    const val NEW_SENSOR_S = 3600L

    private val NAMESPACE = "SukraraCareLink!".toByteArray(Charsets.UTF_8)

    /** The pump's arrow as mg/dL/min (D3: Medtronic's 1–2 / 2–3 / >3 bands are Sukrara's ±1 / 2 / 3). */
    val TRENDS: Map<String, Double> =
        mapOf(
            "NONE" to 0.0,
            "UP" to 1.5,
            "DOWN" to -1.5,
            "UP_DOUBLE" to 2.5,
            "DOWN_DOUBLE" to -2.5,
            "UP_TRIPLE" to 3.5,
            "DOWN_TRIPLE" to -3.5,
        )

    /** CareLink's sensor states (a value not here = [CareLinkSensorState.Message]; `UNKNOWN` = none). */
    val SENSOR_STATES: Map<String, CareLinkSensorState?> =
        mapOf(
            "WARM_UP" to CareLinkSensorState.Warming,
            "CHANGE_SENSOR" to CareLinkSensorState.Ended,
            "SENSOR_END_OF_LIFE" to CareLinkSensorState.Ended,
            "NO_ERROR_MESSAGE" to CareLinkSensorState.Active,
            "UNKNOWN" to null,
        )

    private val json = Json { ignoreUnknownKeys = true }

    /** Discovery's address: the region's own cloud (`us` = Medtronic's US one, else the EU one). */
    fun discoverUrl(us: Boolean): String =
        "https://clcloud.minimed.${if (us) "com" else "eu"}/connect/carepartner/v13/discover/android/$DISCOVER_VERSION"

    /** Whether [country] is served from the US cloud (until discovery is read, the two CareLink knows there). */
    fun isUS(country: String): Boolean = country.uppercase() in setOf("US", "PR")

    /** https on one of [HOSTS] (the host itself or a subdomain; a look-alike is not). */
    fun hostOk(url: String?): Boolean {
        val u = url?.let { runCatching { java.net.URI(it) }.getOrNull() } ?: return false
        if (u.scheme != "https") return false
        val h = u.host?.lowercase() ?: return false
        return HOSTS.any { h == it || h.endsWith(".$it") }
    }

    /** The region for [country] (an ISO code, any case) in a discovery answer, and its endpoints. */
    fun discover(
        answer: JsonObject,
        country: String,
    ): CareLinkFound<CareLinkRegion> {
        val c = country.uppercase()
        var region: String? = null
        (answer["supportedCountries"] as? JsonArray)?.forEach { e ->
            ((e as? JsonObject)?.get(c) as? JsonObject)?.text("region")?.let { region = it }
        }
        val r = region
        if (r == null || c.isEmpty()) return CareLinkFound.UnsupportedCountry
        val x =
            (answer["CP"] as? JsonArray)
                ?.mapNotNull { it as? JsonObject }
                ?.firstOrNull { it.text("region")?.uppercase() == r.uppercase() }
                ?: return CareLinkFound.Changed
        val ssoKey = x.text("UseSSOConfiguration") ?: "Auth0SSOConfiguration"
        val a = x.text("baseUrlCareLink")
        val b = x.text("baseUrlCumulus")
        val s = x.text(ssoKey)
        if (a == null || b == null || s == null) return CareLinkFound.Changed
        if (!listOf(a, b, s).all(::hostOk)) return CareLinkFound.BadHost
        return CareLinkFound.Ok(CareLinkRegion(r, a, b, s))
    }

    /** The sign-in endpoints from an SSO config: https on Medtronic's hosts. */
    fun sso(config: JsonObject): CareLinkFound<CareLinkSignIn> {
        val s = config["server"] as? JsonObject ?: JsonObject(emptyMap())
        val c = config["client"] as? JsonObject ?: JsonObject(emptyMap())
        val e = config["system_endpoints"] as? JsonObject ?: JsonObject(emptyMap())
        val host = s.text("hostname")?.ifEmpty { null }
        val client = c.text("client_id")?.ifEmpty { null }
        val redirect = c.text("redirect_uri")?.ifEmpty { null }
        val authorize = e.text("authorization_endpoint_path")?.ifEmpty { null }
        val token = e.text("token_endpoint_path")?.ifEmpty { null }
        if (host == null || client == null || redirect == null || authorize == null || token == null) return CareLinkFound.Changed
        val base = "https://" + host + (s.text("prefix") ?: "")
        if (!hostOk(base)) return CareLinkFound.BadHost
        return CareLinkFound.Ok(
            CareLinkSignIn(
                authorize = base + authorize,
                token = base + token,
                revoke = e.text("token_revocation_endpoint_path")?.ifEmpty { null }?.let { base + it },
                clientId = client,
                scope = c.text("scope") ?: "",
                audience = c.text("audience") ?: "",
                redirect = redirect,
            ),
        )
    }

    /**
     * A token answer → what is stored (auth.json `token` / `refresh`): a refresh answer without a refresh token keeps the
     * old one ([oldRefresh]); a new one is `rotated`.
     */
    fun token(
        code: Int,
        body: String,
        nowS: Long,
        oldRefresh: String? = null,
        retryAfterS: Long? = null,
    ): CareLinkTokenAnswer =
        when (code) {
            200 -> {
                val o = parse(body)
                val access = o?.text("access_token")?.ifEmpty { null }
                val refresh = o?.text("refresh_token")?.ifEmpty { null } ?: oldRefresh
                if (access == null || refresh == null) {
                    CareLinkTokenAnswer.Changed
                } else {
                    CareLinkTokenAnswer.Ok(
                        CareLinkTokens(
                            access,
                            refresh,
                            rotated = oldRefresh != null && refresh != oldRefresh,
                            expiresAtS = nowS + (o.long("expires_in") ?: 0L),
                        ),
                    )
                }
            }

            400, 401, 403 -> {
                CareLinkTokenAnswer.SignedOut
            }

            429 -> {
                CareLinkTokenAnswer.RateLimited(retryAfterS)
            }

            in 500..599 -> {
                CareLinkTokenAnswer.Server
            }

            else -> {
                CareLinkTokenAnswer.Changed
            }
        }

    /** users/me (calls.json `me`): the role, username and country; or the call's outcome. */
    fun me(
        code: Int,
        body: String,
    ): CareLinkMe {
        if (code != 200) return CareLinkMe(call(code, body))
        val o = parse(body)
        val r = o?.text("role")?.uppercase().orEmpty()
        val role =
            when {
                "PARTNER" in r -> CareLinkRole.CarePartner
                "PATIENT" in r -> CareLinkRole.Patient
                else -> null
            }
        val username = o?.text("username")?.ifEmpty { null }
        if (role == null || username == null) return CareLinkMe(CareLinkCall.Changed)
        return CareLinkMe(CareLinkCall.Ok, role, username, o.text("country"))
    }

    /** The people a care partner follows (links/patients), the active ones, in their order. */
    fun patients(body: String): List<CareLinkPatient> {
        val list = runCatching { json.parseToJsonElement(body) as? JsonArray }.getOrNull() ?: return emptyList()
        return list.mapNotNull { it as? JsonObject }.mapNotNull { p ->
            val u = p.text("username")?.ifEmpty { null } ?: return@mapNotNull null
            if ((p.text("status") ?: "ACTIVE").uppercase() != "ACTIVE") return@mapNotNull null
            val name = listOfNotNull(p.text("firstName"), p.text("lastName")).filter { it.isNotBlank() }.joinToString(" ")
            CareLinkPatient(u, name)
        }
    }

    /** Whose glucose: the saved one while still linked (else gone), the only one, several = choose, none. */
    fun pick(
        patients: List<CareLinkPatient>,
        saved: String?,
    ): CareLinkPick {
        val names = patients.map { it.username }
        if (!saved.isNullOrEmpty()) {
            return if (saved in names) CareLinkPick(saved, null, names) else CareLinkPick(null, CareLinkPick.Why.Gone, names)
        }
        return when (names.size) {
            0 -> CareLinkPick(null, CareLinkPick.Why.None, emptyList())
            1 -> CareLinkPick(names[0], null, names)
            else -> CareLinkPick(null, CareLinkPick.Why.Choose, names)
        }
    }

    /** display/message's JSON body (calls.json `body`): a care partner adds the patient. */
    fun displayBody(
        role: CareLinkRole,
        username: String,
        patient: String?,
    ): Map<String, String> =
        buildMap {
            put("username", username)
            put("role", role.id)
            put("appVersion", APP_VERSION)
            put("os", OS)
            if (role == CareLinkRole.CarePartner) put("patientId", patient.orEmpty())
        }

    /** Any call's answer → its outcome (calls.json `display`): 401 → refresh once, then signedOut. */
    fun call(
        code: Int,
        body: String,
        refreshed: Boolean = false,
    ): CareLinkCall =
        when (code) {
            200 -> CareLinkCall.Ok
            401 -> if (refreshed) CareLinkCall.SignedOut else CareLinkCall.Refresh
            403 -> if ("upgrade application" in body.lowercase()) CareLinkCall.Retired else CareLinkCall.SignedOut
            429 -> CareLinkCall.RateLimited
            404 -> CareLinkCall.Retired
            in 500..599 -> CareLinkCall.Server
            else -> CareLinkCall.Changed
        }

    private val NAIVE = Regex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})")

    /** A pump-local time with no zone (`2026-12-12T20:14:00`, an optional `.000` and a trailing `Z` ignored) read as UTC. */
    fun naive(text: String?): Long? {
        var s = text?.takeIf { it.isNotEmpty() } ?: return null
        s = s.trimEnd('Z')
        s.indexOf('.').takeIf { it >= 0 }?.let { s = s.substring(0, it) }
        val m = NAIVE.matchEntire(s) ?: return null
        val (y, mo, d, h, mi, se) = m.destructured
        return runCatching {
            LocalDateTime.of(y.toInt(), mo.toInt(), d.toInt(), h.toInt(), mi.toInt(), se.toInt()).toEpochSecond(ZoneOffset.UTC)
        }.getOrNull()
    }

    /** A marker's id: UUID v5 of `carelink:<type>:<its own timestamp text>` (a re-read never duplicates it). */
    fun treatmentId(
        type: String,
        stamp: String,
    ): String {
        val h = MessageDigest.getInstance("SHA-1").digest(NAMESPACE + "carelink:$type:$stamp".toByteArray(Charsets.UTF_8))
        h[6] = ((h[6].toInt() and 0x0f) or 0x50).toByte()
        h[8] = ((h[8].toInt() and 0x3f) or 0x80).toByte()
        var msb = 0L
        var lsb = 0L
        for (i in 0 until 8) msb = (msb shl 8) or (h[i].toLong() and 0xff)
        for (i in 8 until 16) lsb = (lsb shl 8) or (h[i].toLong() and 0xff)
        return UUID(msb, lsb).toString()
    }

    /** One display/message answer ([body] = its text): see [display]. */
    fun display(
        body: String,
        previous: CareLinkSensor? = null,
    ): CareLinkDisplay? = parse(body)?.let { display(it, previous) }

    /**
     * One display/message answer ([body] = its whole object) → readings, treatments, sensor, pump; null = no anchor
     * (nothing is placed). [previous] = the sensor known before (its id stays while the end moves less than an hour).
     */
    fun display(
        body: JsonObject,
        previous: CareLinkSensor? = null,
    ): CareLinkDisplay? {
        val p = body["patientData"] as? JsonObject ?: JsonObject(emptyMap())
        val server = p.double("lastConduitUpdateServerDateTime")?.takeIf { it > 0 } ?: return null
        val conduit = naive(p.text("lastConduitDateTime")) ?: return null
        val offset = floor((server / 1000 - conduit) / 60 + 0.5).toLong() * 60
        val last = p["lastSG"] as? JsonObject ?: JsonObject(emptyMap())
        val lastT = naive(last.text("timestamp") ?: last.text("datetime"))
        val blank = (last.double("sg") ?: 0.0) == 0.0 || lastT == null
        val rate = p.text("lastSGTrend")?.let { TRENDS[it] }
        val readings = ArrayList<Reading>()
        (p["sgs"] as? JsonArray)?.forEach { e ->
            val s = e as? JsonObject ?: return@forEach
            val t = naive(s.text("timestamp") ?: s.text("datetime")) ?: return@forEach
            val sg = s.double("sg")?.takeIf { it > 0 } ?: return@forEach
            var mgdl = sg.toInt()
            var r = if (!blank && t == lastT && mgdl in GlucoseRange.FLOOR..GlucoseRange.CEILING) rate else null
            if (mgdl < GlucoseRange.FLOOR) {
                mgdl = GlucoseRange.LO
                r = null
            } else if (mgdl > GlucoseRange.CEILING) {
                mgdl = GlucoseRange.HI
                r = null
            }
            readings += Reading(java.time.Instant.ofEpochSecond(t + offset), mgdl, r, SourceId.CareLink)
        }
        readings.sortBy { it.t }
        val treatments = ArrayList<CareLinkTreatment>()
        (p["markers"] as? JsonArray)?.forEach { e ->
            val m = e as? JsonObject ?: return@forEach
            val type = m.text("type") ?: return@forEach
            val stamp = m.text("timestamp") ?: m.text("dateTime") ?: return@forEach
            val t = naive(stamp) ?: return@forEach
            // v13 nests each marker's values, most of them numeric strings
            val v = ((m["data"] as? JsonObject)?.get("dataValues") as? JsonObject) ?: JsonObject(emptyMap())
            if (type == "INSULIN") {
                // D4: automatic doses are not imported (they would mute highs all day)
                if ((v.text("activationType") ?: "") in setOf("AUTOCORRECTION", "AUTO_BASAL")) return@forEach
                val units = v.amount("deliveredFastAmount")?.takeIf { it > 0 } ?: return@forEach
                val programmed = v.amount("programmedFastAmount")
                treatments +=
                    CareLinkTreatment(
                        treatmentId(type, stamp),
                        t + offset,
                        CareLinkTreatment.Kind.Rapid,
                        units,
                        programmed.takeIf { it != units },
                    )
            } else if (type == "MEAL") {
                val grams = v.amount("amount")?.takeIf { it > 0 } ?: return@forEach
                treatments += CareLinkTreatment(treatmentId(type, stamp), t + offset, CareLinkTreatment.Kind.Carbs, grams)
            }
        }
        treatments.sortWith(compareBy({ it.t }, { it.kind.name.lowercase() }))
        val state =
            p.text("sensorState")?.takeIf { it.isNotEmpty() }?.let { s ->
                if (s in
                    SENSOR_STATES
                ) {
                    SENSOR_STATES[s]
                } else {
                    CareLinkSensorState.Message
                }
            }
        val lastUpload = floor(server / 1000).toLong()
        val leftMin = p.long("sensorDurationMinutes")?.takeIf { it >= 0 }
        val leftH = p.long("sensorDurationHours")?.takeIf { it >= 0 }
        val left = leftMin?.let { it * 60 } ?: leftH?.let { it * 3600 }
        val sensor =
            if (!blank && left != null) {
                val end = lastUpload + left
                val id = previous?.takeIf { abs(end - it.end) <= NEW_SENSOR_S }?.id ?: "carelink-$end"
                CareLinkSensor(id, end, state)
            } else {
                null
            }
        val pump =
            if (blank) {
                null
            } else {
                CareLinkPump(
                    iob = (p["activeInsulin"] as? JsonObject)?.double("amount")?.takeIf { it >= 0 },
                    smartGuard = (p["therapyAlgorithmState"] as? JsonObject)?.text("autoModeShieldState"),
                    reservoir = p.double("reservoirRemainingUnits"),
                    pumpBattery = p.double("pumpBatteryLevelPercent"),
                    phoneBattery = p.double("conduitBatteryLevel"),
                    lastAlarm = (p["lastAlarm"] as? JsonObject)?.text("type"),
                )
            }
        return CareLinkDisplay(offset, blank, lastUpload, readings, treatments, sensor, state, pump)
    }

    // MARK: JSON values

    fun parse(body: String): JsonObject? = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()

    private fun JsonObject.prim(k: String): JsonPrimitive? = (this[k] as? JsonPrimitive)?.takeIf { it != JsonNull }

    /** A string, or a number's text (never a boolean). */
    private fun JsonObject.text(k: String): String? = prim(k)?.let { if (!it.isString && it.booleanOrNull != null) null else it.content }

    /** A number (never a string or a boolean). */
    private fun JsonObject.double(k: String): Double? = prim(k)?.takeIf { !it.isString }?.doubleOrNull

    private fun JsonObject.long(k: String): Long? = double(k)?.takeIf { it == floor(it) }?.toLong()

    /** A marker's amount: a number or a decimal string ("0.2", "20.0"; never a boolean, an exponent or spaces). */
    private fun JsonObject.amount(k: String): Double? =
        prim(k)?.let { if (it.isString) it.content.takeIf(DECIMAL::matches)?.toDouble() else it.doubleOrNull }

    private val DECIMAL = Regex("-?[0-9]+(\\.[0-9]+)?")
}

/** When the CareLink channel asks again (contracts/sources/carelink/poll.json; the Mac's `CareLinkPoll`). */
object CareLinkPoll {
    /** MiniMed Mobile uploads each reading about 80 s after the sensor's, every 5 minutes. */
    const val CADENCE_S = 300L
    const val MARGIN_S = 90L
    const val MARGIN_UP_S = 10L
    const val MARGIN_MAX_S = 150L
    const val MIN_S = 120L

    /** While MiniMed Mobile's notification is live on the same phone: CareLink only fills gaps. */
    const val SLOW_S = 900L
    const val RENEW_BEFORE_S = 300L
    val BACKOFF_S = listOf(60L, 120L, 300L, 600L)
    const val RATE_LIMITED_MIN_S = 600L
    const val RETIRED_S = 3600L

    /** What a round ended in (poll.json `cases` `outcome`). */
    enum class Outcome(
        val id: String,
    ) {
        Ok("ok"),
        Network("network"),
        Server("server"),
        RateLimited("rateLimited"),
        Retired("retired"),
        SignedOut("signedOut"),

        /** A care partner's patient no longer shares (or none picked): the links are read again after the backoff. */
        NotShared("notShared"),
    }

    /** The next call (epoch s; null = only when the person signs in again) and the margin from then on. */
    data class Next(
        val atS: Long?,
        val marginS: Long,
    )

    /**
     * When to ask next after a round that ended in [outcome] at [nowS]. [fresh] = the answer brought a reading newer than
     * the last one; [newestS] = the newest reading's anchored time; [notificationLive] = MiniMed Mobile's notification
     * brings glucose on this phone (CareLink only fills gaps). (poll.json `cases`)
     */
    fun after(
        outcome: Outcome,
        nowS: Long,
        newestS: Long?,
        fresh: Boolean,
        marginS: Long,
        failures: Int,
        notificationLive: Boolean = false,
        retryAfterS: Long? = null,
    ): Next =
        when (outcome) {
            Outcome.Ok -> {
                if (notificationLive) {
                    Next(nowS + SLOW_S, marginS)
                } else {
                    val m = if (fresh) marginS else minOf(MARGIN_MAX_S, marginS + MARGIN_UP_S)
                    if (newestS != null && newestS + CADENCE_S + m > nowS) {
                        Next(maxOf(nowS + MIN_S, newestS + CADENCE_S + m), m)
                    } else {
                        Next(nowS + CADENCE_S, m)
                    }
                }
            }

            Outcome.SignedOut -> {
                Next(null, marginS)
            }

            Outcome.Retired -> {
                Next(nowS + RETIRED_S, marginS)
            }

            Outcome.RateLimited -> {
                Next(nowS + maxOf(RATE_LIMITED_MIN_S, retryAfterS ?: 0L), marginS)
            }

            Outcome.Network, Outcome.Server, Outcome.NotShared -> {
                Next(nowS + BACKOFF_S[(failures.coerceAtLeast(1) - 1).coerceAtMost(BACKOFF_S.size - 1)], marginS)
            }
        }

    /** The access token is refreshed before a call when it expires within [RENEW_BEFORE_S]. */
    fun renew(
        expiresAtS: Long,
        nowS: Long,
    ): Boolean = expiresAtS - RENEW_BEFORE_S <= nowS
}

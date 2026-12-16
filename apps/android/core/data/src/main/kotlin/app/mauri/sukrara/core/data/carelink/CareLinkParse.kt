// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.carelink

import app.mauri.sukrara.core.model.GlucoseRange
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.pump.AutoDose
import app.mauri.sukrara.core.model.pump.AutomaticDose
import app.mauri.sukrara.core.model.pump.BolusEnd
import app.mauri.sukrara.core.model.pump.PumpBolusDetail
import app.mauri.sukrara.core.model.pump.PumpRecord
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

/** One of the pump's banners now (`pumpBannerState`): its type and the minutes it says are left (null = none). */
@Serializable
data class CareLinkBanner(
    val type: String,
    val minutes: Int? = null,
)

/**
 * The pump's state now as one answer says it (display.json `pump`; [CareLinkPumpMap] maps it into the pump hub): [t] the
 * pump's last status on the server's clock, active insulin and its own anchored time, SmartGuard's shield, the banners,
 * whether delivery is suspended, the reservoir and both batteries (a negative or out-of-range level = none).
 */
@Serializable
data class CareLinkPump(
    val t: Long,
    val iob: Double? = null,
    val iobT: Long? = null,
    val shield: String? = null,
    val banners: List<CareLinkBanner> = emptyList(),
    val suspended: Boolean? = null,
    val reservoir: Double? = null,
    val pumpBattery: Double? = null,
    val phoneBattery: Double? = null,
)

/** The pump's clock as earlier answers placed it (display.json `clocks`; kept in the channel's state). */
@Serializable
data class CareLinkClocks(
    /** Each stamp's key (`SG|<naive s>|<mg/dL>`, `<type>|<naive s>|<amount × 1000>`) -> the time it was first given. */
    val pins: Map<String, Long> = emptyMap(),
    /** The offsets of recent answers, oldest first, each with the last upload it held for (epoch s). */
    val anchors: List<CareLinkAnchor> = emptyList(),
    /** Up to here (epoch s) an answer was on two clocks it couldn't tell apart: nothing not pinned is placed there. */
    val ambiguousUntilS: Long = 0,
)

@Serializable
data class CareLinkAnchor(
    val offsetS: Long,
    val lastS: Long,
)

/** One display/message answer, anchored (display.json). */
data class CareLinkDisplay(
    /** Seconds added to the pump's zone-less times: the phone's offset (whole minutes) and [zoneS]. */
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
    /** How far the pump's clock is from the phone's (a time zone's quarter hours, or the minutes it was set ahead by). */
    val zoneS: Long = 0,
    /** The span this answer speaks for (its pump entries there mirror it), null = none ([CareLinkParse.reconcile]). */
    val covers: LongRange? = null,
    val clocks: CareLinkClocks = CareLinkClocks(),
    /** The pump's automatic doses: auto basal pulses and SmartGuard's auto corrections (never treatments). */
    val doses: List<AutoDose> = emptyList(),
    /** Every pump bolus's details: hers beside their treatments, an unknown type unconfirmed (never a treatment). */
    val boluses: List<PumpBolusDetail> = emptyList(),
    /** The pump's suspends before / at a low (`LOW_GLUCOSE_SUSPENDED`): time, suspended. */
    val suspends: List<Pair<Long, Boolean>> = emptyList(),
    /** The newest auto basal's maximum (u/h). */
    val maxBasal: Double? = null,
    /** [covers] unless a pump row's clock is doubtful: the span whose doses, suspends and boluses the answer lists in full. */
    val pumpCovers: LongRange? = null,
)

/** The pump entries kept after an answer ([CareLinkParse.reconcile]). */
data class CareLinkReconciled(
    val kept: Map<String, CareLinkTreatment>,
    /** New or changed: stored. */
    val fresh: List<CareLinkTreatment>,
    /** No longer in CareLink's answer (a rewritten stamp's old copy): removed from the log. */
    val gone: List<String>,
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

    /** An answer's reading or entry may be this far past the upload that brought it, never more. */
    const val AHEAD_S = 300L

    /** The pump's clock and the phone's differ by whole quarter hours (time zones), plus drift. */
    const val ZONE_STEP_S = 900L

    /** Drift and upload delay left once that difference is rounded; more = set by hand, or unclear. */
    const val ZONE_SLACK_S = 180L

    /** An answer's clock this close to the last one's is the same clock: its rounding, its upload delay. */
    const val SAME_CLOCK_S = 90L
    const val ZONE_MAX_S = 26 * 3600L

    /** CareLink's 24 hours, and some. */
    const val PIN_KEEP_S = 26 * 3600L

    /** A rewritten stamp (a clock set to the second: 3601 s) lands within this of its first place. */
    const val SAME_ENTRY_S = 2L

    /** A reading this close to a pinned one (another stamp) would take its 5-min slot: not its place. */
    const val SLOT_S = 150L

    /** A stamp first seen now was written after the last answer's upload, give or take this. */
    const val SINCE_SLACK_S = 600L

    /** A stamp CareLink rewrote before the anchor shows the new clock: this far off its twin at most. */
    const val TWIN_MAX_S = 3 * 3600L
    const val ANCHORS_MAX = 4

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

    private val LIMIT = Regex("SG_(BELOW|ABOVE)_[0-9]+_MGDL")

    /**
     * The sensor's LO or HI when that is what a `sensorState` says (`SG_BELOW_40_MGDL`, `SG_ABOVE_400_MGDL`; an older
     * pump's `SG_BELOW_50_MGDL`), else null.
     */
    private fun limitOf(state: String?): Int? =
        LIMIT.matchEntire(state.orEmpty())?.let { if (it.groupValues[1] == "BELOW") GlucoseRange.LO else GlucoseRange.HI }

    /**
     * An `sgs` entry's mg/dL ([GlucoseRange.LO], [GlucoseRange.HI]), null = no reading: its number, else what its
     * `sensorState` says. Below 40 and above 400 come without a number: `sg` 0 and the state.
     */
    private fun glucose(s: JsonObject): Int? =
        s.double("sg")?.takeIf { it > 0 }?.let {
            when {
                it < GlucoseRange.FLOOR -> GlucoseRange.LO
                it > GlucoseRange.CEILING -> GlucoseRange.HI
                else -> it.toInt()
            }
        } ?: limitOf(s.text("sensorState"))

    private fun stamped(s: JsonObject): Long? = naive(s.text("timestamp") ?: s.text("datetime"))

    /**
     * The stamp and mg/dL of the pump's newest reading, null = none: `lastSG`; where the answer's own `sensorState` says
     * LO or HI, that at `lastSG`'s time, or the last `sgs` entry that says so when it is newer.
     */
    private fun newest(p: JsonObject): Pair<Long, Int>? {
        val last = p["lastSG"] as? JsonObject ?: JsonObject(emptyMap())
        var t = stamped(last)
        val now = limitOf(p.text("sensorState"))
        var v = glucose(last) ?: now
        if (now != null) {
            val said =
                (p["sgs"] as? JsonArray)
                    .orEmpty()
                    .mapNotNull { it as? JsonObject }
                    .lastOrNull { glucose(it) == now && stamped(it) != null }
                    ?.let(::stamped)
            if (said != null && (t == null || said > t)) {
                t = said
                v = now
            }
        }
        return if (t != null && v != null) t to v else null
    }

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

    /**
     * A pump entry's id: UUID v5 of `carelink:<type>:<its anchored epoch s>` (never its stamp text: CareLink rewrites
     * stamps after the pump's clock is set by hand, docs/51 "Clocks").
     */
    fun treatmentId(
        type: String,
        t: Long,
    ): String {
        val h = MessageDigest.getInstance("SHA-1").digest(NAMESPACE + "carelink:$type:$t".toByteArray(Charsets.UTF_8))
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
        clocks: CareLinkClocks = CareLinkClocks(),
    ): CareLinkDisplay? = parse(body)?.let { display(it, previous, clocks) }

    private fun r1000(x: Double): Long = floor(x * 1000 + 0.5).toLong()

    /**
     * How far the pump's clock is from the phone's (s): the pump's own clock at its last status
     * (`medicalDeviceTime`, ms of its local time read as UTC; else `activeInsulin.datetime`) against the server time that
     * status came in (`lastMedicalDeviceDataUpdateServerTime`, else the conduit's), minus the phone's offset. Whole
     * quarter hours (a time zone) when the rest is small (drift and delay). Else a pump ahead is ahead for sure, since a
     * delay only makes it look behind: whole minutes of it (#315: 5 minutes ahead, its newest readings were in the future
     * and the whole answer was left out). 0 when nothing tells, or a pump that looks behind by what may be the delay.
     */
    private fun zoneDiff(
        p: JsonObject,
        conduitOffset: Long,
        server: Double,
    ): Long {
        val pump =
            p.double("medicalDeviceTime")?.takeIf { it > 0 }?.let { it / 1000 }
                ?: naive((p["activeInsulin"] as? JsonObject)?.text("datetime"))?.toDouble()
                ?: return 0
        val srv = p.double("lastMedicalDeviceDataUpdateServerTime")?.takeIf { it > 0 } ?: server
        val raw = srv / 1000 - pump - conduitOffset
        val step = floor(raw / ZONE_STEP_S + 0.5).toLong() * ZONE_STEP_S
        if (abs(raw) > ZONE_MAX_S + ZONE_SLACK_S) return 0
        if (abs(raw - step) <= ZONE_SLACK_S) return step
        return if (raw < 0) floor(raw / 60 + 0.5).toLong() * 60 else 0
    }

    private class Pinned(
        val type: String,
        val value: Long,
        val t: Long,
    )

    /**
     * One display/message answer ([body] = its whole object) → readings, treatments, sensor, pump; null = no anchor
     * (nothing is placed). [previous] = the sensor known before (its id stays while the end moves less than an hour);
     * [clocks] = what earlier answers placed (docs/51 "Clocks"): a stamp seen before keeps its time; a new one goes on the
     * pump's clock now, else an earlier one (written before a clock change, first seen after it); never in the future.
     */
    fun display(
        body: JsonObject,
        previous: CareLinkSensor? = null,
        clocks: CareLinkClocks = CareLinkClocks(),
    ): CareLinkDisplay? {
        val p = body["patientData"] as? JsonObject ?: JsonObject(emptyMap())
        val server = p.double("lastConduitUpdateServerDateTime")?.takeIf { it > 0 } ?: return null
        val conduit = naive(p.text("lastConduitDateTime")) ?: return null
        val conduitOffset = floor((server / 1000 - conduit) / 60 + 0.5).toLong() * 60
        val now = conduitOffset + zoneDiff(p, conduitOffset, server)
        val offset =
            clocks.anchors
                .lastOrNull()
                ?.offsetS
                ?.takeIf { abs(it - now) <= SAME_CLOCK_S } ?: now
        val zone = offset - conduitOffset
        val lastUpload = floor(server / 1000).toLong()
        val limit = lastUpload + AHEAD_S
        val pins = clocks.pins
        val offsets = (listOf(offset) + clocks.anchors.asReversed().map { it.offsetS }).distinct()
        val since = clocks.anchors.lastOrNull()?.let { it.lastS - SINCE_SLACK_S }
        val pinnedSg = ArrayList<Pinned>()
        val pinnedMk = ArrayList<Pinned>()
        for ((k, v) in pins) {
            val f = k.split("|")
            val x = Pinned(f[0], f.getOrNull(2)?.toLongOrNull() ?: continue, v)
            if (f[0] == "SG") pinnedSg += x else pinnedMk += x
        }
        val lastT = newest(p)?.first
        val blank = lastT == null
        // no reading is newer than lastSG (the pump's newest, on its clock now)
        val newest = if (blank || lastT == null) limit else minOf(limit, lastT + offset + SAME_ENTRY_S)

        /**
         * The time for a stamp, and whether to pin it: pinned; or where it lands on a pinned twin (CareLink rewrote its
         * stamp); or the first clock that puts it after the last answer and not on another reading's slot; or the clock
         * now when it is free (an entry older than the last answer: its nearest twin a whole number of quarter hours
         * off, else unpinned, and the answer speaks for no span); null = nowhere (never in the future).
         */
        fun place(
            key: String,
            t0: Long,
            type: String,
            value: Long,
            pinned: List<Pinned>,
            taken: Boolean,
            top: Long,
        ): Pair<Long, Boolean>? {
            pins[key]?.let { return it to true }
            val cs = offsets.map { t0 + it }
            cs.firstOrNull { t -> pinned.any { it.type == type && it.value == value && abs(t - it.t) <= SAME_ENTRY_S } }?.let {
                return it to true
            }

            fun free(t: Long) = !taken || pinned.none { abs(t - it.t) < SLOT_S }
            cs.firstOrNull { t -> t <= top && (since == null || t >= since) && free(t) }?.let { return it to true }
            val t = cs[0]
            if (t > top || !free(t)) return null
            if (since != null && t < since && !taken) {
                // an entry first seen now that says it is older than the last answer: a stamp CareLink rewrote on a clock
                // this answer's anchor doesn't show yet lands a whole number of quarter hours off its pinned twin
                val twin =
                    pinned
                        .filter {
                            val d = abs(t - it.t)
                            it.type == type && it.value == value && d in 1..TWIN_MAX_S &&
                                minOf(d % ZONE_STEP_S, ZONE_STEP_S - d % ZONE_STEP_S) <= SAME_ENTRY_S
                        }.minWithOrNull(compareBy({ abs(t - it.t) }, { it.t }))
                return twin?.let { it.t to true } ?: (t to false)
            }
            return t to true
        }

        class Placed(
            val t: Long,
            val key: String,
            val was: Boolean,
            val t0: Long,
            val mgdl: Int,
        )

        val rate = p.text("lastSGTrend")?.let { TRENDS[it] }
        val newPins = HashMap<String, Long>()
        val window = ArrayList<Long>()
        var late = false
        var cut = clocks.ambiguousUntilS
        val placed = ArrayList<Placed>()
        (p["sgs"] as? JsonArray)?.forEach { e ->
            val s = e as? JsonObject ?: return@forEach
            val t0 = naive(s.text("timestamp") ?: s.text("datetime")) ?: return@forEach
            window += t0 + offset
            val mgdl = glucose(s) ?: return@forEach
            val key = "SG|$t0|$mgdl"
            val got = place(key, t0, "SG", mgdl.toLong(), pinnedSg, true, newest)
            if (got == null) {
                // newer than the newest on every clock known: a clock this answer can't tell
                if (offsets.all { t0 + it > newest }) cut = maxOf(cut, limit)
                return@forEach
            }
            placed += Placed(got.first, key, key in pins, t0, mgdl)
        }
        // one answer on two clocks (set back: an hour twice; forward, when nothing earlier is pinned: an hour missing)
        // shows as two readings on one slot, or a gap of whole quarter hours: nothing not pinned up to there is placed
        placed.sortWith(compareBy({ it.t }, { it.key }))
        for (i in 1 until placed.size) {
            val a = placed[i - 1]
            val b = placed[i]
            if (a.key != b.key && b.t - a.t < SLOT_S && !(a.mgdl == b.mgdl && b.t - a.t <= SAME_ENTRY_S)) {
                // up to the newest reading: the hour twice reaches now, and so does the doubt
                cut = maxOf(cut, if (b.t >= placed.last().t - 300) limit else b.t)
            }
            val gap = b.t - a.t - 300
            val steps = floor(gap.toDouble() / ZONE_STEP_S + 0.5).toLong() * ZONE_STEP_S
            if (pinnedSg.isEmpty() && steps > 0 && abs(gap - steps) <= SLOT_S) cut = maxOf(cut, a.t)
        }
        val readings = LinkedHashMap<Long, Reading>()
        for (x in placed) {
            if (!x.was && x.t <= cut) continue
            newPins[x.key] = x.t
            val r = if (!blank && x.t0 == lastT && x.mgdl in GlucoseRange.FLOOR..GlucoseRange.CEILING) rate else null
            if (x.t !in readings) readings[x.t] = Reading(java.time.Instant.ofEpochSecond(x.t), x.mgdl, r, SourceId.CareLink)
        }
        val treatments = LinkedHashMap<String, CareLinkTreatment>()
        val doses = LinkedHashMap<Pair<Long, Boolean>, AutoDose>()
        val boluses = LinkedHashMap<String, PumpBolusDetail>()
        val suspends = ArrayList<Pair<Long, Boolean>>()
        var maxBasal: Pair<Long, Double>? = null
        var pumpLate = false
        var seen = 0
        (p["markers"] as? JsonArray)?.forEach { e ->
            val m = e as? JsonObject ?: return@forEach
            val type = m.text("type")?.ifEmpty { null } ?: return@forEach
            val t0 = naive(m.text("timestamp") ?: m.text("dateTime")) ?: return@forEach
            seen++
            window += t0 + offset
            // v13 nests each marker's values, most of them numeric strings
            val v = ((m["data"] as? JsonObject)?.get("dataValues") as? JsonObject) ?: JsonObject(emptyMap())
            val value: Long
            var made: ((Long) -> CareLinkTreatment)? = null
            var row: ((Long) -> Unit)? = null
            when (type) {
                "INSULIN" -> {
                    val fast = v.amount("deliveredFastAmount")
                    val ext = v.amount("deliveredExtendedAmount")
                    val units = if (fast == null && ext == null) null else r6((fast ?: 0.0) + (ext ?: 0.0))
                    val pf = v.amount("programmedFastAmount")
                    val pe = v.amount("programmedExtendedAmount")
                    val programmed = if (pf == null && pe == null) null else r6((pf ?: 0.0) + (pe ?: 0.0))
                    val minutes = v.amount("programmedDuration")
                    val extUnits = (pe ?: ext)?.takeIf { minutes != null && minutes > 0 && ((pe ?: 0.0) != 0.0 || (ext ?: 0.0) != 0.0) }
                    val extMin = extUnits?.let { minutes!!.toInt() }
                    val done = (v["completed"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
                    val how = v.text("activationType")
                    when {
                        !AutomaticDose.careLink(how) -> {
                            // D4: only boluses she gave (contracts/pump/cases/automatic.json) are treatments
                            val u = units?.takeIf { it > 0 } ?: return@forEach
                            value = r1000(programmed ?: u)
                            made =
                                { t ->
                                    CareLinkTreatment(
                                        treatmentId(type, t),
                                        t,
                                        CareLinkTreatment.Kind.Rapid,
                                        u,
                                        programmed.takeIf {
                                            it !=
                                                u
                                        },
                                    )
                                }
                            val ended =
                                when {
                                    done != true -> null
                                    programmed == null || u >= programmed -> BolusEnd.Completed
                                    else -> BolusEnd.Cancelled
                                }
                            row =
                                { t ->
                                    bolus(
                                        boluses,
                                        PumpBolusDetail(recordId(type, t), t, treatmentId(type, t), u, programmed, extUnits, extMin, ended),
                                    )
                                }
                        }

                        how == AUTOCORRECTION -> {
                            // SmartGuard's auto correction: an automatic dose for the hub, never a treatment
                            val u = units?.takeIf { it > 0 } ?: return@forEach
                            value = r1000(u)
                            row = { t -> dose(doses, AutoDose(t, u, true)) }
                        }

                        else -> {
                            // a type the pump doesn't say she gave (UNDETERMINED, missing, unknown): an unconfirmed bolus
                            // for the hub (the ball pile), never a treatment, never an automatic dose
                            if ((units ?: 0.0) <= 0 && (programmed ?: 0.0) <= 0) return@forEach
                            value = r1000(programmed ?: units!!)
                            row = { t ->
                                bolus(
                                    boluses,
                                    PumpBolusDetail(recordId(type, t), t, null, units, programmed, extUnits, extMin, unconfirmed = true),
                                )
                            }
                        }
                    }
                }

                "MEAL" -> {
                    val grams = v.amount("amount")?.takeIf { it > 0 } ?: return@forEach
                    value = r1000(grams)
                    made = { t -> CareLinkTreatment(treatmentId(type, t), t, CareLinkTreatment.Kind.Carbs, grams) }
                }

                "AUTO_BASAL_DELIVERY" -> {
                    val u = v.amount("bolusAmount")?.takeIf { it >= 0 } ?: return@forEach
                    val mb = v.amount("maxAutoBasalRate")
                    value = r1000(u)
                    row = { t ->
                        dose(doses, AutoDose(t, u, false))
                        if (mb != null && (maxBasal == null || t >= maxBasal!!.first)) maxBasal = t to mb
                    }
                }

                "LOW_GLUCOSE_SUSPENDED" -> {
                    val on = (v["deliverySuspended"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: return@forEach
                    value = if (on) 1 else 0
                    row = { t -> suspends += t to on }
                }

                else -> {
                    return@forEach
                }
            }
            val key = "$type|$t0|$value"
            // on a span whose clock this answer can't tell: nowhere
            val got = place(key, t0, type, value, pinnedMk, false, limit)?.takeIf { key in pins || it.first > cut }
            // an entry after the upload that brought it, or older than the last answer: this answer's clock is doubtful
            if (got == null || !got.second) {
                if (made != null) late = true else pumpLate = true
            }
            if (got == null) return@forEach
            val t = got.first
            if (got.second) newPins[key] = t
            row?.invoke(t)
            val x = made?.invoke(t) ?: return@forEach
            val had = treatments[x.id]
            // the same entry twice (an old stamp and a rewritten one): one, the larger
            if (had == null || x.amount > had.amount) treatments[x.id] = x
        }
        val sortedTreatments = treatments.values.sortedWith(compareBy({ it.t }, { it.kind.name.lowercase() }))
        val keptPins = pins.filterValues { it >= lastUpload - PIN_KEEP_S } + newPins
        val anchors = clocks.anchors.filter { it.lastS >= lastUpload - PIN_KEEP_S }.toMutableList()
        if (anchors.lastOrNull()?.offsetS == offset) {
            anchors[anchors.size - 1] = CareLinkAnchor(offset, maxOf(anchors.last().lastS, lastUpload))
        } else {
            anchors += CareLinkAnchor(offset, lastUpload)
        }
        val state =
            p.text("sensorState")?.takeIf { it.isNotEmpty() }?.let { s ->
                when {
                    s in SENSOR_STATES -> SENSOR_STATES[s]

                    // it reads, beyond what it can measure
                    limitOf(s) != null -> CareLinkSensorState.Active

                    else -> CareLinkSensorState.Message
                }
            }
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
                val ai = p["activeInsulin"] as? JsonObject
                val iob = ai?.double("amount")?.takeIf { it >= 0 }
                val it = naive(ai?.text("datetime"))
                CareLinkPump(
                    t =
                        p.double("lastMedicalDeviceDataUpdateServerTime")?.takeIf { it > 0 }?.let { floor(it / 1000).toLong() }
                            ?: lastUpload,
                    iob = iob,
                    iobT = if (iob != null && it != null) minOf(it + offset, limit) else null,
                    shield = (p["therapyAlgorithmState"] as? JsonObject)?.prim("autoModeShieldState")?.takeIf { it.isString }?.content,
                    banners =
                        (p["pumpBannerState"] as? JsonArray).orEmpty().mapNotNull { b ->
                            val o = b as? JsonObject ?: return@mapNotNull null
                            val type = o.prim("type")?.takeIf { it.isString }?.content ?: return@mapNotNull null
                            CareLinkBanner(type, o.long("timeRemaining")?.takeIf { it > 0 }?.toInt())
                        },
                    suspended = p.prim("pumpSuspended")?.takeIf { !it.isString }?.booleanOrNull,
                    reservoir = level(p.double("reservoirRemainingUnits"), null),
                    pumpBattery = level(p.double("pumpBatteryLevelPercent"), 100.0),
                    phoneBattery = level(p.double("conduitBatteryLevel"), 100.0),
                )
            }
        // the span this answer speaks for: its pump entries there mirror it, never before CareLink's 24 hours
        val from = maxOf(window.minOrNull() ?: (limit + 1), lastUpload - 86_400)
        val covers = if (!blank && seen > 0 && !late && from <= limit) from..limit else null
        val pumpCovers = covers?.takeIf { !pumpLate }
        return CareLinkDisplay(
            offset,
            blank,
            lastUpload,
            readings.values.sortedBy { it.t },
            sortedTreatments,
            sensor,
            state,
            pump,
            zone,
            covers,
            CareLinkClocks(keptPins, anchors.takeLast(ANCHORS_MAX), cut),
            doses.values.sortedWith(compareBy({ it.t }, { it.bolus })),
            boluses.values.sortedWith(compareBy({ it.t }, { it.record })),
            suspends.sortedWith(compareBy({ it.first }, { it.second })),
            maxBasal?.second,
            pumpCovers,
        )
    }

    /** SmartGuard's auto correction (`activationType`): an automatic dose for the hub. */
    const val AUTOCORRECTION = "AUTOCORRECTION"

    /** The hub's record id of a pump entry: [PumpRecord.id] of `minimed` and `<type>:<its anchored epoch s>`. */
    fun recordId(
        type: String,
        t: Long,
    ): String = PumpRecord.id("minimed", "$type:$t")

    private fun dose(
        into: MutableMap<Pair<Long, Boolean>, AutoDose>,
        d: AutoDose,
    ) {
        val k = d.t to d.bolus
        into[k] = into[k]?.let { it.copy(units = r6(it.units + d.units)) } ?: d
    }

    private fun bolus(
        into: MutableMap<String, PumpBolusDetail>,
        b: PumpBolusDetail,
    ) {
        val had = into[b.record]
        if (had == null || (b.delivered ?: 0.0) > (had.delivered ?: 0.0)) into[b.record] = b
    }

    /** A pump level (units, %): a number from 0 (up to [top]); CareLink's -1 and anything else = none. */
    private fun level(
        v: Double?,
        top: Double?,
    ): Double? = v?.takeIf { it >= 0 && (top == null || it <= top) }

    private fun r6(x: Double): Double = Math.round(x * 1e6) / 1e6

    /**
     * The pump entries kept after an answer [d] (display.json `reconcile`, clock.json): each of its entries by its id,
     * or by a kept one of the same kind within [SAME_ENTRY_S] (that one's id and time stay); a kept entry inside the
     * answer's [CareLinkDisplay.covers] that it no longer lists is gone (CareLink rewrote its stamp, or a copy an older
     * build kept). Entries before [keepFromS] are dropped.
     */
    fun reconcile(
        kept: Map<String, CareLinkTreatment>,
        d: CareLinkDisplay,
        keepFromS: Long,
    ): CareLinkReconciled {
        val used = HashSet<String>()
        val out = ArrayList<CareLinkTreatment>()
        for (c0 in d.treatments) {
            var c = c0
            if (c.id !in kept) {
                kept.values
                    .sortedWith(compareBy({ abs(it.t - c0.t) }, { it.id }))
                    .firstOrNull { it.id !in used && it.kind == c0.kind && abs(it.t - c0.t) <= SAME_ENTRY_S }
                    ?.let { c = c0.copy(id = it.id, t = it.t) }
            }
            used += c.id
            out += c
        }
        val gone =
            d.covers
                ?.let { span ->
                    kept.values
                        .filter { it.id !in used && it.t in span }
                        .map { it.id }
                        .sorted()
                }.orEmpty()
        val fresh = out.filter { it.t >= keepFromS && kept[it.id] != it }
        val next = kept.filter { (id, k) -> id !in gone && k.t >= keepFromS }.toMutableMap()
        for (c in out) if (c.t >= keepFromS) next[c.id] = c
        return CareLinkReconciled(next, fresh, gone)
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

    const val RENEW_BEFORE_S = 300L
    val BACKOFF_S = listOf(60L, 120L, 300L, 600L)
    const val RATE_LIMITED_MIN_S = 600L
    const val RETIRED_S = 3600L

    /** MiniMed Mobile uploads about 10 s after its notification (docs/49): the wait after a post that says something new. */
    const val NEWS_DELAY_S = 15L
    const val NEWS_GAP_S = 45L
    const val NEWS_AGAIN_S = 75L
    const val NEWS_CHANGES_H = 6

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
     * the last one; [newestS] = the newest reading's anchored time. MiniMed Mobile's notification on the same phone
     * never makes it later, since the pump's doses and states come only from CareLink (docs/54 I2); a post that says
     * something new makes it sooner ([news]). (poll.json `cases`)
     */
    fun after(
        outcome: Outcome,
        nowS: Long,
        newestS: Long?,
        fresh: Boolean,
        marginS: Long,
        failures: Int,
        retryAfterS: Long? = null,
    ): Next =
        when (outcome) {
            Outcome.Ok -> {
                val m = if (fresh) marginS else minOf(MARGIN_MAX_S, marginS + MARGIN_UP_S)
                if (newestS != null && newestS + CADENCE_S + m > nowS) {
                    Next(maxOf(nowS + MIN_S, newestS + CADENCE_S + m), m)
                } else {
                    Next(nowS + CADENCE_S, m)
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

    /** MiniMed Mobile's notification said something new at [seenS]: the call planned at [plannedS] comes sooner (poll.json `news`). */
    fun news(
        seenS: Long,
        lastS: Long,
        plannedS: Long,
    ): Long = minOf(plannedS, maxOf(seenS + NEWS_DELAY_S, lastS + NEWS_GAP_S))

    /**
     * After the answer to a change seen at [seenS]: when to ask once more, since the pump's last status in it ([heardS],
     * null = none) is older than the change; [plannedS] when it knows it (poll.json `news.again`).
     */
    fun again(
        seenS: Long,
        heardS: Long?,
        nowS: Long,
        plannedS: Long,
    ): Long = if (heardS != null && heardS >= seenS) plannedS else minOf(plannedS, maxOf(nowS + NEWS_GAP_S, seenS + NEWS_AGAIN_S))

    /** The access token is refreshed before a call when it expires within [RENEW_BEFORE_S]. */
    fun renew(
        expiresAtS: Long,
        nowS: Long,
    ): Boolean = expiresAtS - RENEW_BEFORE_S <= nowS
}

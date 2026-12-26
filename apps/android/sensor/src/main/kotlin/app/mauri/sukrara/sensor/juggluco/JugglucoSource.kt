// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.juggluco

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.sensor.SensorInfo
import app.mauri.sukrara.sensor.SensorLife
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/** What the Juggluco source is doing (the UI words live in the sensor screens). */
sealed interface JugglucoStatus {
    data object FetchingHistory : JugglucoStatus

    data object Live : JugglucoStatus

    /** Juggluco's server isn't answering (not running, web server off, wrong mode); retried with backoff. */
    data class Unreachable(val why: String) : JugglucoStatus

    /**
     * Juggluco refused Sukrara (HTTP 401 / 403): its web server has an API secret and Sukrara's is missing or
     * different ([JugglucoSecret]). No readings until they match; retried with backoff (a secret saved meanwhile is
     * used at the next try).
     */
    data object Refused : JugglucoStatus
}

/** Juggluco has no such page (another version, or a server like it). */
internal class JugglucoNoPageException : Exception("HTTP 404")

/** Juggluco answered 401 / 403: the API secret is missing or wrong. */
internal class JugglucoRefusedException : Exception("refused: API secret")

/** One Juggluco reading with the sensor it came from: its [serial] and the sensor's own minute counter ([lifeCount]). */
data class JugglucoEntry(
    val reading: Reading,
    val serial: String,
    val lifeCount: Int,
)

/** Juggluco's live value: the reading, Juggluco's sensor index ([sensorId], -1 = none) and the sensor's minute counter. */
data class JugglucoLive(
    val reading: Reading,
    val sensorId: Int,
    val lifeCount: Int,
)

/** Where the Juggluco source sends what it learns. */
internal interface JugglucoSink {
    /** [live] = Juggluco's current value from the stream; false = history. */
    fun onReadings(readings: List<Reading>, live: Boolean)

    /** The same readings with their sensor and life count, where Juggluco names them (the LibreView upload's records). */
    fun onSensorReadings(entries: List<JugglucoEntry>, live: Boolean) = Unit

    fun onStatus(status: JugglucoStatus)

    fun onSensor(info: SensorInfo)

    /** Whose readings these are, and the other sensor Juggluco reads now (#374). */
    fun onPair(pair: JugglucoPair?) = Unit

    /** Whose readings counted and from when, to be remembered over a restart. */
    fun onTurns(turns: JugglucoTurns) = Unit
}

/** A page of the read-back: how many entries Juggluco [sent], its [oldest] one, and the readings that count. */
internal data class JugglucoPage(
    val sent: Int,
    val oldest: Instant?,
    val readings: List<Reading>,
)

/**
 * Glucose from Juggluco's web server on this phone ("Local only" mode, loopback cleartext): GET /api/v1/entries.json
 * for history (at the first connection the current sensor's whole life, so the phone holds all of it even when Sukrara
 * came mid-sensor; after a reconnect the last 3 h), then hold GET /x/live (SSE) open — push, no polling. Reconnects
 * with backoff 5 s → 60 s. [run] loops until its coroutine is cancelled; cancelling also cancels the open call. With an
 * API secret ([secret], read again at every connection) every request carries `api-secret: sha1hex(secret)`; a refusal
 * is [JugglucoStatus.Refused].
 *
 * **Two sensors at once** (#374). While the next sensor is already on, Juggluco reads both and its live stream sends each
 * new value of either, with Juggluco's number for the sensor and no serial; its history has one sensor's values at a time,
 * the one that read last. So whose readings count is decided here ([JugglucoSensors], THE rule [TwoSensors]) and the
 * other's go no further: nothing behind this class ever sees them. Each time a value of another sensor comes, Juggluco's
 * list of both (`/x/stream`) is read: it also has the values of the first that the live stream left out.
 */
internal class JugglucoSource(
    http: OkHttpClient,
    private val baseUrl: String = LOCAL_URL,
    private val secret: suspend () -> String? = { null },
    private val now: () -> Long = { System.currentTimeMillis() / 1000 },
    /** The person's wear length for a sensor read through Juggluco (schema `source.jugglucoWear`, minutes; 0 = the default). */
    private val wearMin: () -> Int = { 0 },
    /** Whose readings counted until now ([JugglucoTurns]), read at the start of [run]. */
    private val remembered: suspend () -> JugglucoTurns = { JugglucoTurns() },
    /** The clock that runs on through the phone's sleep and never jumps (s). */
    elapsed: () -> Long = now,
    private val zone: () -> ZoneId,
) {
    companion object {
        /** Juggluco's default web-server port on this phone. Loopback only (never leaves the device). */
        const val LOCAL_URL = "http://127.0.0.1:17580"
        const val FIRST_BACKOFF_MS = 5_000L
        const val MAX_BACKOFF_MS = 60_000L

        /** History asked for at the first connection without a known sensor, and after a reconnect (minutes). */
        const val FIRST_COUNT = 1600
        const val AGAIN_COUNT = 180

        /** The longest sensor life read back (a 15-day sensor and a day of margin), minutes. */
        const val MAX_LIFE_MIN = 16 * 24 * 60

        /** One page of the read-back of everything ([JugglucoHistory]): readings, newest first. */
        const val HISTORY_PAGE = 5000

        /**
         * The read-back's readings at least this far apart (s): Juggluco's own default thinning, about one every 5
         * minutes as every other history (the live stream and a connection's history keep every minute).
         */
        const val HISTORY_INTERVAL_S = 270

        /** Juggluco's list of both sensors: a day back at a connection, the last half hour while two are on (s). */
        const val STREAM_FIRST_S = 24 * 3600L
        const val STREAM_S = 30 * 60L

        /** The longest a short question may take (s). */
        const val QUICK_S = 10L
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404
        private val json = Json { ignoreUnknownKeys = true }

        /**
         * Nightscout entries → readings. Refuses entries whose device is "Sukrara": if anything of ours ever holds
         * Juggluco's port, re-publishing our own values as fresh would be fake data.
         */
        fun parseEntries(body: String): List<Reading> = parseHistory(body).first

        /**
         * [parseEntries], and the readings whose `_id` names their sensor (Juggluco writes `SERIAL#lifeCount`) as
         * [JugglucoEntry]s.
         */
        fun parseHistory(body: String): Pair<List<Reading>, List<JugglucoEntry>> {
            val arr = json.parseToJsonElement(body) as JsonArray
            val entries = arr.map { it.jsonObject }
            check(entries.none { it.str("device") == "Sukrara" }) { "port 17580 is served by Sukrara, not Juggluco" }
            val readings = ArrayList<Reading>(entries.size)
            val named = ArrayList<JugglucoEntry>(entries.size)
            for (e in entries) {
                val t = e["date"]?.jsonPrimitive?.longOrNull ?: continue
                val mgdl = e["sgv"]?.jsonPrimitive?.intOrNull ?: continue
                val delta = e["delta"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.doubleOrNull
                val rate = if (e.str("direction").isNullOrEmpty() || delta == null) null else delta / 5.0
                val r = reading(t / 1000, mgdl, rate)
                readings += r
                val id = e.str("_id").orEmpty()
                val serial = id.substringBefore('#', "")
                val life = id.substringAfter('#', "").toIntOrNull()
                if (serial.isNotEmpty() && life != null && life >= 0) named += JugglucoEntry(r, serial, life)
            }
            return readings to named
        }

        /** One SSE `glucose` event's data → the reading, Juggluco's sensor index (-1 = none) and the life count (-1). */
        fun parseLive(data: String): JugglucoLive? {
            val j = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: return null
            val t = j["timestamp"]?.jsonPrimitive?.longOrNull ?: return null
            val mgdl = j["glucoseMgDl"]?.jsonPrimitive?.intOrNull ?: return null
            val rate = j["rateMgDlPerMinute"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.doubleOrNull
            return JugglucoLive(
                reading(t, mgdl, rate),
                j["sensorId"]?.jsonPrimitive?.intOrNull ?: -1,
                j["recordId"]?.jsonPrimitive?.intOrNull ?: -1,
            )
        }

        /**
         * The history request: at the [first] connection with the current sensor's start known ([startEpoch]), its whole
         * life, every minute; else the last [FIRST_COUNT] minutes, or after a reconnect everything since the newest
         * reading this run got ([newestEpoch]: Juggluco unreachable for hours), [AGAIN_COUNT] to [MAX_LIFE_MIN] minutes.
         */
        fun historyPath(first: Boolean, startEpoch: Long?, nowEpoch: Long, newestEpoch: Long? = null): String {
            val again =
                newestEpoch?.let { ((nowEpoch - it) / 60 + 10).coerceIn(AGAIN_COUNT.toLong(), MAX_LIFE_MIN.toLong()) } ?: AGAIN_COUNT
            val start =
                startEpoch?.takeIf { first && it in (nowEpoch - MAX_LIFE_MIN * 60L)..nowEpoch }
                    ?: return "/api/v1/entries.json?count=${if (first) FIRST_COUNT.toLong() else again}&interval=0"
            val count = (nowEpoch - start) / 60 + 60
            return "/api/v1/entries.json?count=$count&interval=0&find[date][\$gte]=${start * 1000}"
        }

        /**
         * A page of everything Juggluco holds before [beforeMs] (epoch ms; Juggluco compares whole seconds, `$lt` leaves
         * that second out), every sensor it stored (Juggluco's `getitems` walks them all, newest first), [HISTORY_PAGE]
         * readings at most, [HISTORY_INTERVAL_S] apart.
         */
        fun historyPagePath(beforeMs: Long): String =
            "/api/v1/entries.json?count=$HISTORY_PAGE&interval=$HISTORY_INTERVAL_S&find[date][\$lt]=$beforeMs"

        /** Every value of every sensor from [fromEpoch] on, in mg/dL whatever Juggluco shows ([JugglucoSensors.parseStream]). */
        fun streamPath(fromEpoch: Long, nowEpoch: Long): String =
            "/x/stream?header&mg/dL&starttime=${fromEpoch.coerceAtLeast(1)}&endtime=${nowEpoch + 60}"

        /**
         * Juggluco's `sensor_status` (watchserver.cpp `firstdata`): `"dd-mm-yy HH:MM (3d 5h)"`, the start in the phone's
         * local time; the serial is the entry's `_id` before `#`. No wear length published → the person's [wearMin]
         * (Settings › Sensor › *Lasts*), else the Libre 3 Plus default.
         */
        fun parseSensorStatus(body: String, zone: ZoneId, wearMin: Int = 0): SensorInfo? =
            runCatching {
                val e = (json.parseToJsonElement(body) as JsonArray).first().jsonObject
                val st = e.str("sensor_status")?.takeIf { it.length >= 14 } ?: return null
                val start =
                    LocalDateTime
                        .parse(st.substring(0, 14), DateTimeFormatter.ofPattern("dd-MM-yy HH:mm"))
                        .atZone(zone)
                        .toEpochSecond()
                SensorLife.fromStart(e.str("_id").orEmpty().substringBefore('#'), start, wearMin)
            }.getOrNull()

        private fun JsonObject.str(key: String) = this[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull

        private fun reading(epochSec: Long, mgdl: Int, rate: Double?) =
            Reading(Instant.ofEpochSecond(epochSec), mgdl, rate, SourceId.Juggluco)
    }

    private val http =
        http
            .newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS) // > Juggluco's 20 s SSE keep-alive: a silent stream fails and reconnects
            .build()

    /** Short questions while the live stream is open: a Juggluco that hangs on one must not hold the readings up. */
    private val quick =
        this.http
            .newBuilder()
            .callTimeout(QUICK_S, TimeUnit.SECONDS)
            .build()

    @Volatile private var call: Call? = null

    @Volatile private var liveCall: Call? = null

    /** The read-back's open request ([historyPage]): cancelled with the others. */
    @Volatile private var backCall: Call? = null

    /** [cancelCall] was called: a request made just after it ends at once too (this source is never run again). */
    @Volatile private var cancelled = false

    /** The `api-secret` header value of this connection, null without a secret. */
    @Volatile private var hashed: String? = null

    /** Juggluco's sensors and whose readings count; only under its own lock (the reader, and [use]). */
    private val sensors = JugglucoSensors(now, elapsed)

    /** Whose life [JugglucoSink.onSensor] got last. */
    private var told: String? = null

    /** This Juggluco has no list of both sensors ([stream]): its history has to tell. */
    private var listless = false

    /** The first sensor's turn has no beginning yet (the first history failed). */
    private var undated = false

    /** The pair as last shown. */
    private var shown: JugglucoPair? = null

    /** The turns as last remembered. */
    private var saved: JugglucoTurns? = null

    /** The newest reading this run got (epoch s): a reconnect reads everything since. */
    @Volatile private var newest: Long? = null

    /** Cancels the open requests, the live stream included (the coroutine running [run] must be cancelled too). */
    fun cancelCall() {
        cancelled = true
        call?.cancel()
        liveCall?.cancel()
        backCall?.cancel()
    }

    /**
     * One page of the read-back ([historyPagePath]). Blocking; the API secret as at the last connection; a refusal or any
     * failure throws.
     */
    fun historyPage(beforeMs: Long): JugglucoPage {
        val req = request(historyPagePath(beforeMs)).build()
        http.newCall(req).also { backCall = it }.execute().use { resp ->
            answered(resp.code)
            check(resp.isSuccessful) { "HTTP ${resp.code}" }
            val body = resp.body?.string().orEmpty()
            val sent = (json.parseToJsonElement(body) as JsonArray).size
            val (readings, named) = parseHistory(body)
            return JugglucoPage(sent, readings.minOfOrNull { it.t }, synchronized(sensors) { without(named.filterNot(::counts), readings) })
        }
    }

    suspend fun run(sink: JugglucoSink) {
        val known = remembered()
        saved = known
        synchronized(sensors) { sensors.turns = known }
        var first = true
        var backoff = FIRST_BACKOFF_MS
        while (currentCoroutineContext().isActive) {
            try {
                hashed = secret()?.let(JugglucoSecret::header)
                sink.onStatus(JugglucoStatus.FetchingHistory)
                synchronized(sensors) { connect(sink, first) }
                first = false
                live(sink) { backoff = FIRST_BACKOFF_MS }
                sink.onStatus(JugglucoStatus.Unreachable("live stream ended"))
            } catch (e: JugglucoRefusedException) {
                if (!currentCoroutineContext().isActive) break
                sink.onStatus(JugglucoStatus.Refused)
            } catch (e: Exception) {
                if (!currentCoroutineContext().isActive) break
                sink.onStatus(JugglucoStatus.Unreachable("${e.javaClass.simpleName}: ${e.message?.take(80)}"))
            }
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF_MS)
        }
    }

    /** *Use the other one*: [serial]'s readings count from now on, while it gives them. Blocking. */
    fun use(serial: String, sink: JugglucoSink) {
        synchronized(sensors) {
            if (sensors.pair()?.other != serial) return
            change(serial, sink, byHand = true)
            settled(sink)
        }
    }

    // MARK: a connection's history

    /** Whose readings count now, and its history: whole at the [first] connection, else since its newest reading. */
    private fun connect(sink: JugglucoSink, first: Boolean) {
        sensors.forgetNumbers()
        // the sensor that read last, with its start: the first history reaches back to it
        val info = sensor()
        val stream = stream(STREAM_FIRST_S)
        if (stream != null && sensors.another(stream.mapTo(HashSet()) { it.serial })) sensors.turns = JugglucoTurns()
        if (sensors.counts == null) undated = true
        if (stream != null) {
            sensors.learn(stream)
            sensors.due()?.let { sensors.change(it) }
        } else if (!listless) {
            // it didn't answer this time: no reason to change
            sensors.heard()
        }
        val counted = sensors.counts
        val start = if (counted == null || info?.serial == counted) info?.startEpoch else sensors.startEpoch
        val (readings, named) = get(historyPath(first, start, now(), newest), ::parseHistory)
        if (sensors.counts == null || (stream == null && listless)) {
            // no list of both: Juggluco's history names the one that read last
            sensors.learn(named)
            sensors.due()?.let { sensors.change(it) }
        }
        if (undated && sensors.counts != null) {
            sensors.sinceItsStart()
            undated = false
        }
        // Juggluco answers with the sensor that read last: from its first reading on, the one that counts is missing
        val others = named.filterNot(::counts)
        val missing =
            others.minOfOrNull { it.reading.t.epochSecond }?.let { from ->
                val both = stream(now() - from + 60)
                // it had one a moment ago: connecting again brings what is missing
                check(both != null || stream == null) { "no list of both sensors" }
                both?.filter { it.reading.t.epochSecond >= from && counts(it) }
            }
        val all = without(others, readings) + missing.orEmpty().map { it.reading }
        sink.onReadings(all, live = false)
        all.maxOfOrNull { it.t.epochSecond }?.let { t -> newest = maxOf(newest ?: t, t) }
        val entries = named.filter(::counts) + missing.orEmpty()
        if (entries.isNotEmpty()) sink.onSensorReadings(entries, live = false)
        if (info != null && (sensors.counts == null || info.serial == sensors.counts)) tell(info, sink)
        settled(sink)
    }

    /** Whether a reading was taken while its sensor's readings counted. */
    private fun counts(e: JugglucoEntry) = sensors.turns.counts(e.serial, e.reading.t.epochSecond)

    private fun without(others: List<JugglucoEntry>, readings: List<Reading>): List<Reading> {
        if (others.isEmpty()) return readings
        val not = others.mapTo(HashSet()) { it.reading }
        return readings.filterNot { it in not }
    }

    private fun tell(info: SensorInfo, sink: JugglucoSink) {
        told = info.serial
        sink.onSensor(info)
    }

    /** What was decided is remembered and shown. */
    private fun settled(sink: JugglucoSink) {
        if (sensors.turns != saved) {
            saved = sensors.turns
            sink.onTurns(sensors.turns)
        }
        val pair = sensors.pair()
        if (pair != shown) {
            shown = pair
            sink.onPair(pair)
        }
    }

    // MARK: live, with one sensor or two

    /** A live value: it counts, or it is the other sensor's. */
    private fun onLive(live: JugglucoLive, sink: JugglucoSink) {
        val known = sensors.nameOf(live)
        val asked = if (known == null) ask(live) else null
        val serial = known ?: asked?.first ?: (JugglucoTurns.UNNAMED + live.sensorId)
        val entry = JugglucoEntry(live.reading, serial, live.lifeCount)
        if (sensors.counts == null) {
            sensors.learn(listOf(entry), live = true)
            sensors.change(serial)
        }
        if (serial == sensors.counts) {
            sensors.learn(listOf(entry), live = true)
            // the reading first: a sensor without one would show as warming up, and nothing may hold it up
            deliver(listOf(entry), sink)
            // its life isn't known while another one had read last until now
            if (told != serial) (asked?.second ?: lastSensor(live))?.takeIf { it.serial == serial }?.let { tell(it, sink) }
        } else {
            both(entry, sink)
        }
        settled(sink)
    }

    /** The sensor of a live value: the one Juggluco says read last, with its life, else by Juggluco's list; null = not said. */
    private fun ask(live: JugglucoLive): Pair<String, SensorInfo?>? {
        val info = lastSensor(live)
        val name =
            info?.serial?.takeIf { it.isNotEmpty() }
                ?: stream(STREAM_S)?.firstOrNull { it.lifeCount == live.lifeCount && it.reading.t == live.reading.t }?.serial
                ?: return null
        sensors.name(live.sensorId, name)
        return name to info
    }

    /** The sensor that read last, when it is [live]'s (a value of the other one may have come meanwhile). */
    private fun lastSensor(live: JugglucoLive): SensorInfo? {
        val (info, life) = sensorAndLife() ?: return null
        return info.takeIf { life == null || live.lifeCount < 0 || life == live.lifeCount }
    }

    /**
     * Two sensors are on: Juggluco's list of both, which also has what the live stream left out of the one that counts (it
     * sends only the newest value of the two); then the other's turn may have come. [entry] = the other's value that came.
     */
    private fun both(entry: JugglucoEntry?, sink: JugglucoSink) {
        val fresh = sensors.learn(stream(STREAM_S).orEmpty())
        // also when the list lacks it
        entry?.let { sensors.learn(listOf(it), live = true) }
        deliver(fresh.filter { it.serial == sensors.counts }, sink)
        sensors.due()?.let { change(it, sink, came = entry) }
    }

    /** [serial]'s turn: its readings from there on, and its life. [came] = its value that is here already. */
    private fun change(serial: String, sink: JugglucoSink, byHand: Boolean = false, came: JugglucoEntry? = null) {
        sensors.change(serial, byHand)
        val from =
            sensors.turns.turns
                .last()
                .from
        val list = (stream(now() - from + 60).orEmpty() + listOfNotNull(came)).distinctBy { it.serial to it.lifeCount }
        deliver(list.filter { it.serial == serial && counts(it) }, sink)
        sensor()?.takeIf { it.serial == serial }?.let { tell(it, sink) }
    }

    /** New [entries] of the sensor that counts, the newest one live. */
    private fun deliver(entries: List<JugglucoEntry>, sink: JugglucoSink) {
        val sorted = entries.sortedBy { it.reading.t }
        val last = sorted.lastOrNull() ?: return
        val before = sorted.dropLast(1)
        newest = maxOf(newest ?: 0, last.reading.t.epochSecond)
        if (before.isNotEmpty()) sink.onReadings(before.map { it.reading }, live = false)
        sink.onReadings(listOf(last.reading), live = true)
        val named = sorted.filter { !it.serial.startsWith(JugglucoTurns.UNNAMED) && it.lifeCount >= 0 }
        if (named.size > 1) sink.onSensorReadings(named.dropLast(1), live = false)
        named.lastOrNull()?.let { sink.onSensorReadings(listOf(it), live = true) }
    }

    /** Juggluco's list of every sensor's values of the last [seconds]; null = it doesn't give one Sukrara can read. */
    private fun stream(seconds: Long): List<JugglucoEntry>? =
        try {
            get(streamPath(now() - seconds, now()), JugglucoSensors::parseStream, if (seconds > STREAM_FIRST_S) http else quick)
                .also { listless = it == null }
        } catch (e: JugglucoRefusedException) {
            throw e
        } catch (e: JugglucoNoPageException) {
            listless = true
            null
        } catch (e: Exception) {
            null
        }

    private fun request(path: String): Request.Builder =
        Request.Builder().url("$baseUrl$path").apply { hashed?.let { header(JugglucoSecret.HEADER, it) } }

    private fun Call.unlessCancelled() = also { if (cancelled) cancel() }

    private fun answered(code: Int) {
        if (code == HTTP_UNAUTHORIZED || code == HTTP_FORBIDDEN) throw JugglucoRefusedException()
    }

    private fun <T> get(path: String, parse: (String) -> T, client: OkHttpClient = http): T {
        val req = request(path).build()
        client.newCall(req).also { call = it }.unlessCancelled().execute().use { resp ->
            answered(resp.code)
            if (resp.code == HTTP_NOT_FOUND) throw JugglucoNoPageException()
            check(resp.isSuccessful) { "HTTP ${resp.code}" }
            return parse(resp.body?.string().orEmpty())
        }
    }

    /** The sensor that read last; a refusal (the API secret) is the source's, anything else just leaves it unknown. */
    private fun sensor(): SensorInfo? = sensorAndLife()?.first

    /** [sensor] and its reading's minute (null = not said). */
    private fun sensorAndLife(): Pair<SensorInfo, Int?>? =
        try {
            get("/sgv.json?count=1&sensor=Y", { body ->
                parseSensorStatus(body, zone(), wearMin())?.let { it to parseHistory(body).second.firstOrNull()?.lifeCount }
            }, quick)
        } catch (e: JugglucoRefusedException) {
            throw e
        } catch (e: Exception) {
            null
        }

    private fun live(sink: JugglucoSink, onData: () -> Unit) {
        val req = request("/x/live").header("Accept", "text/event-stream").build()
        http.newCall(req).also { liveCall = it }.unlessCancelled().execute().use { resp ->
            answered(resp.code)
            check(resp.isSuccessful) { "HTTP ${resp.code}" }
            sink.onStatus(JugglucoStatus.Live)
            val src = checkNotNull(resp.body).source()
            var event = ""
            while (true) {
                val line = src.readUtf8Line() ?: return
                when {
                    line.isEmpty() -> {
                        event = ""
                    }

                    line.startsWith("event:") -> {
                        event = line.substring(6).trim()
                    }

                    line.startsWith("data:") && event == "glucose" -> {
                        val live = parseLive(line.substring(5).trim()) ?: continue
                        onData()
                        synchronized(sensors) { onLive(live, sink) }
                    }

                    // Juggluco sends a line every 20 s, also with nothing to say: the other's turn may have come meanwhile
                    line.startsWith(":") -> {
                        synchronized(sensors) {
                            if (sensors.due() != null) both(null, sink)
                            settled(sink)
                        }
                    }
                }
            }
        }
    }
}

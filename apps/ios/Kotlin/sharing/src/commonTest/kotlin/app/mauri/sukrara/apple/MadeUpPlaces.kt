// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.time.Instant
import java.time.ZoneId
import kotlin.coroutines.resume

/** An iPhone's own files, its Keychain and its clock. */
internal class MadeUpIPhone(var time: Long = 1_798_200_000) : Histories, Clock {
    val disk = mutableMapOf<String, String>()
    val chain = mutableMapOf<String, String>()

    /** By history: minute (epoch s) → mg/dL. */
    val readings = mutableMapOf<String, MutableMap<Long, Int>>()
    val entries = mutableMapOf<String, MutableMap<String, Pair<Treatment, String?>>>()

    /** Entries of a pen whose read isn't over. */
    val held = mutableSetOf<String>()

    /** Said when a file is asked for. */
    var asked: () -> Unit = {}

    override fun now(): Instant = Instant.ofEpochSecond(time)

    override val zone: ZoneId = ZoneId.of("Europe/Madrid")

    val files =
        object : Files {
            override fun read(name: String) = disk[name]

            override fun write(name: String, text: String): Boolean {
                disk[name] = text
                return true
            }
        }

    val secrets =
        object : Secrets {
            override fun read(name: String) = Secret(chain[name], locked = false, damaged = false)

            override fun write(name: String, text: String): Boolean {
                chain[name] = text
                return true
            }

            override fun remove(name: String): Boolean {
                chain.remove(name)
                return true
            }
        }

    override fun readings(history: String, from: Long, to: Long, answer: (List<KeptReading>) -> Unit) {
        val all = readings[history].orEmpty().filterKeys { it * 1000 in from until to }.toList().sortedBy { it.first }.map { (at, mgdl) -> KeptReading(at * 1000, mgdl, 0.5, 1.2, 1) }
        asked()
        answer(all)
    }

    override fun entries(history: String, since: Long, answer: (List<KeptEntry>) -> Unit) =
        answer(
            entries[history].orEmpty().values.filter { it.first.modifiedAt.toEpochMilli() >= since }.map { (t, via) ->
                KeptEntry(SwiftLog.entry(TreatmentRecord(t)), via, t.id in held)
            },
        )

    /** A reading a minute, the newest now. */
    fun reads(history: String, minutes: Int, mgdl: Int = 120) =
        repeat(minutes) {
            time += 60
            readings.getOrPut(history) { linkedMapOf() }[time] = mgdl + it % 50
        }

    /** What a service knew already when it was asked first: a reading every 5 minutes, half a minute beside the sensor's. */
    fun knew(history: String, minutes: Int, mgdl: Int = 200) =
        (5..minutes step 5).forEach { readings.getOrPut(history) { linkedMapOf() }[time - it * 60 + 30] = mgdl }

    /** [history] was read until now, and another one is opened. */
    fun before(history: String, kind: String = "sensor", reader: String = "libre3", site: String = "") = Earlier(history, kind, reader, time + 1, site)

    fun logs(history: String, id: String, kind: TreatmentKind, amount: Double, note: String = "", via: String? = null, deleted: Boolean = false, at: Long = time) {
        val t = Treatment(id, kind, amount, Instant.ofEpochSecond(at), note, Instant.ofEpochMilli(time * 1000 + 1), deleted, TreatmentOrigin.Phone)
        entries.getOrPut(history) { linkedMapOf() }[id] = t to via
    }

    companion object {
        /** Ids are UUIDs, as the log's. */
        fun id(n: Int) = "00000000-0000-4000-8000-${n.toString().padStart(12, '0')}"
    }
}

internal suspend fun over(what: (() -> Unit) -> Unit) {
    suspendCancellableCoroutine { c -> what { c.resume(Unit) } }
    // the state is told from another thread
    delay(5)
}

internal suspend fun asked(what: ((UploadAnswer) -> Unit) -> Unit): UploadAnswer =
    suspendCancellableCoroutine { c -> what { c.resume(it) } }.also { delay(5) }

private fun ok(body: String = "{}", vararg headers: Pair<String, String>) = Answered(200, body, headers.toMap(), null)

private fun no(code: Int, vararg headers: Pair<String, String>) = Answered(code, "", headers.toMap(), null)

private fun JsonObject.text(k: String) = (this[k] as? JsonPrimitive)?.content

/** One Nightscout site, version 15, by API v1: a document for each identifier. */
internal class MadeUpNightscout : Web {
    var isThere = true
    var isBusy = false
    var takes = true
    var asked = 0

    /** Identifier → the entry; how often one was sent. */
    val entries = linkedMapOf<String, JsonObject>()
    val sent = mutableListOf<Long>()
    val treatments = linkedMapOf<String, JsonObject>()
    val battery = mutableListOf<JsonObject>()

    /** `date` (ms) → the device of somebody else's entries. */
    val others = mutableMapOf<Long, String>()

    fun minutes() = entries.values.map { it.getValue("date").jsonPrimitive.long / 60_000 }

    override fun ask(method: String, url: String, headers: Map<String, String>, body: String?, answer: (Answered) -> Unit) {
        if (!isThere) return answer(Answered(0, "", emptyMap(), WebFailure.CantConnect))
        asked++
        answer(say(method, url.removePrefix(BASE), headers, body))
    }

    private fun say(method: String, path: String, headers: Map<String, String>, body: String?): Answered {
        if (path.startsWith("/api/v2/authorization/request/")) {
            return if (takes && path.endsWith(TOKEN)) ok("""{"token":"jwt","exp":4000000000}""") else no(401)
        }
        if (!takes || headers["Authorization"] != "Bearer jwt") return no(401)
        if (isBusy) return no(503, "retry-after" to "1")
        val docs = body?.let { (Json.parseToJsonElement(it) as? JsonArray)?.map { d -> d.jsonObject } }.orEmpty()
        return when {
            path == "/api/v1/status.json" -> ok("""{"version":"15.0.3"}""")
            path.startsWith("/api/v1/entries/sgv.json") -> {
                val all = entries.values.map { it.getValue("date").jsonPrimitive.long to it.text("device") } + others.toList()
                ok(all.joinToString(",", "[", "]") { (d, dev) -> """{"date":$d,"device":"$dev"}""" })
            }

            path == "/api/v1/entries" && method == "POST" -> {
                for (d in docs) {
                    entries[d.text("identifier")!!] = d
                    sent += d.getValue("date").jsonPrimitive.long / 60_000
                }
                ok("[]")
            }

            path == "/api/v1/treatments" && method == "POST" -> {
                for (d in docs) treatments[d.text("identifier")!!] = d
                ok("[]")
            }

            path.startsWith("/api/v1/treatments/") && method == "DELETE" -> {
                treatments.remove(path.substringAfterLast('/'))
                ok()
            }

            path.startsWith("/api/v1/treatments.json") -> {
                val of = path.substringAfter("find[identifier]=", "").substringBefore('&')
                val all = if (of.isEmpty()) treatments.values else listOfNotNull(treatments[of])
                ok(all.joinToString(",", "[", "]") { """{"_id":"${it.text("identifier")}",${it.toString().drop(1)}""" })
            }

            path == "/api/v1/devicestatus" -> ok().also { battery += docs }
            else -> no(404)
        }
    }

    companion object {
        const val BASE = "http://127.0.0.1:1337"
        const val TOKEN = "sukrara-0123456789abcdef"
    }
}

/** Tidepool with one account: an upload record's data by its origin id, as its deduplicator keeps them. */
internal class MadeUpTidepool : Web {
    var isThere = true
    var isOpen = true
    var asked = 0

    /** Every password that came. */
    val passwords = mutableListOf<String>()
    private val tokens = mutableSetOf<String>()

    /** Record → its device. */
    val records = linkedMapOf<String, String>()
    val data = linkedMapOf<Pair<String, String>, JsonObject>()
    val sent = mutableListOf<String>()
    val notes = linkedMapOf<String, String>()

    /** What the account has had for long, of other devices: each with its `time`, or `timestamp` of a note. */
    var kept = listOf<JsonObject>()

    /** Told with each question for a part of it. */
    var onHistory: (Instant) -> Unit = {}

    private fun kept(of: String, time: String, from: String, to: String): List<JsonObject> {
        val range = Instant.parse(from)..Instant.parse(to)
        return kept.filter { (it.text("type") == null) == (of == "notes") && it.text(time)?.let(Instant::parse)?.let { t -> t in range } == true }
    }

    fun of(type: String) = data.values.filter { it.text("type") == type }

    override fun ask(method: String, url: String, headers: Map<String, String>, body: String?, answer: (Answered) -> Unit) {
        if (!isThere) return answer(Answered(0, "", emptyMap(), WebFailure.TimedOut))
        asked++
        answer(say(method, url.removePrefix(BASE), headers, body))
    }

    fun ends() {
        tokens.clear()
        isOpen = false
    }

    private fun token() = "t$asked".also { tokens += it }

    private fun say(method: String, path: String, headers: Map<String, String>, body: String?): Answered {
        val token = headers["X-Tidepool-Session-Token"]
        if (path == "/auth/login" && method == "POST") {
            val (mail, password) = kotlin.io.encoding.Base64.decode(headers.getValue("Authorization").removePrefix("Basic ")).decodeToString().split(":")
            passwords += password
            return if (mail == "alex@example.org" && password == "secret") ok("""{"userid":"u1"}""", "x-tidepool-session-token" to token()) else no(401)
        }
        if (path == "/auth/login") return if (isOpen && token != null) ok("", "x-tidepool-session-token" to token()) else no(401)
        if (token !in tokens) return no(401)
        val record = path.removePrefix("/v1/data_sets/").substringBefore('/')
        val asked = path.substringAfter('?', "").split('&').associate { it.substringBefore('=') to it.substringAfter('=') }
        return when {
            path.startsWith("/data/u1?") -> {
                onHistory(Instant.parse(asked.getValue("startDate")))
                ok(kept("data", "time", asked.getValue("startDate"), asked.getValue("endDate")).joinToString(",", "[", "]"))
            }

            path.startsWith("/message/notes/u1?") -> ok("""{"messages":${kept("notes", "timestamp", asked.getValue("starttime"), asked.getValue("endtime")).joinToString(",", "[", "]")}}""")
            path == "/auth/logout" -> ok().also { tokens -= token!! }
            path.startsWith("/v1/users/u1/data_sets?") -> ok(records.entries.joinToString(",", "[", "]") { """{"uploadId":"${it.key}","deviceId":"${it.value}"}""" })
            path == "/v1/users/u1/data_sets" -> {
                val id = "ds${records.size + 1}"
                records[id] = Json.parseToJsonElement(body!!).jsonObject.text("deviceId")!!
                ok("""{"data":{"uploadId":"$id"}}""")
            }

            path == "/v1/data_sets/$record/data" -> {
                for (d in Json.parseToJsonElement(body!!).jsonArray) {
                    val origin = d.jsonObject.getValue("origin").jsonObject.text("id")!!
                    if (method == "DELETE") data.remove(record to origin) else data[record to origin] = d.jsonObject.also { sent += origin }
                }
                ok()
            }

            path == "/message/send/u1" -> {
                val id = "m${notes.size + 1}"
                notes[id] = Json.parseToJsonElement(body!!).jsonObject.getValue("message").jsonObject.text("messagetext")!!
                ok("""{"id":"$id"}""")
            }

            path.startsWith("/message/remove/") -> ok().also { notes.remove(path.substringAfterLast('/')) }
            else -> no(404)
        }
    }

    companion object {
        const val BASE = "http://127.0.0.1:1338"
    }
}

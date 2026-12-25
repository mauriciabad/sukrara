// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.integrations.nightscout.NsDocs
import app.mauri.sukrara.integrations.nightscout.site.FakeSite
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.InetSocketAddress
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Nightscout sites on this machine, each by its own name: `--nightscout` brings whatever is asked of `https://<name>` here. What a site has
 * is kept as Android's own tests keep it ([FakeSite]).
 */
internal class FakeNightscout : AutoCloseable {
    /** One site, with a reading a minute of [mgdl] in the last half hour and one every 5 min in the [days] before. */
    inner class OneSite(
        val name: String,
        @Volatile var mgdl: Int,
        /** Its documents: another address of the same site has the same. */
        val has: FakeSite,
    ) {
        val url = "https://$name"

        @Volatile var token = TOKEN

        @Volatile var days = 0

        /** The active insulin of the loop that uploads to it; null = no pump. */
        @Volatile var iob: Double? = null

        /** Its answer to everything, instead of its own; null = it is up. */
        @Volatile var down: Int? = null

        /** How long it takes to answer (ms). */
        @Volatile var slow = 0L

        /** Its entries are rows that nobody can read. */
        @Volatile var rubbish = false

        /** What it was asked, and how often for entries. */
        val asked = AtomicInteger()
        val read = AtomicInteger()

        /** The amounts of what it has of [field], the smallest first. */
        fun amounts(field: String): List<Double> = synchronized(has) { has.treatments.mapNotNull { (it[field] as? JsonPrimitive)?.doubleOrNull }.sorted() }

        /** The ids this PC gave what it has. */
        fun ids(): List<String> = synchronized(has) { has.treatments.mapNotNull { (it["identifier"] as? JsonPrimitive)?.contentOrNull } }

        /** Another app logs [grams] there. */
        fun carbs(grams: Double) =
            synchronized(has) {
                val made = mapOf("_id" to has.objectId(), "eventType" to "Carb Correction", "enteredBy" to "xDrip", "created_at" to NsDocs.isoUtc(Instant.now().minusSeconds(900)))
                has.treatments += JsonObject(made.mapValues { JsonPrimitive(it.value) } + ("carbs" to JsonPrimitive(grams)))
            }

        fun answer(x: HttpExchange): Pair<Int, String> {
            asked.incrementAndGet()
            val body = x.requestBody.readBytes()
            Thread.sleep(slow)
            down?.let { return it to "" }
            val path = x.requestURI.path
            if (path.startsWith(EXCHANGE)) {
                val until = Instant.now().epochSecond + 3_600
                return if (path.removePrefix(EXCHANGE) == token) 200 to """{"token":"jwt-$token","exp":$until}""" else 401 to "{}"
            }
            if (x.requestHeaders.getFirst("Authorization") != "Bearer jwt-$token") return 401 to "{}"
            if (path == "/api/v1/devicestatus.json") return 200 to iob?.let { "[${loop(it)}]" }.orEmpty().ifEmpty { "[]" }
            if (path.startsWith("/api/v1/entries")) {
                read.incrementAndGet()
                if (rubbish) return 200 to """[{"_id":"e1","type":"sgv","sgv":"?","date":"?"}]"""
            }
            val r = Request.Builder().url("$url${x.requestURI}".toHttpUrl())
            r.method(x.requestMethod, body.toRequestBody().takeIf { x.requestMethod == "POST" })
            return synchronized(has) {
                has.entries = entries()
                has.answer(r.build()).let { it.code to it.body!!.string() }
            }
        }

        private fun entries(): List<JsonObject> {
            val now = Instant.now().epochSecond / 60 * 60
            return ((0L..30).map { now - it * 60 } + (1L..days * 288L).map { now - 1_800 - it * 300 }).map { t ->
                JsonObject(
                    mapOf(
                        "_id" to JsonPrimitive("e$t"), "type" to JsonPrimitive("sgv"), "sgv" to JsonPrimitive(mgdl),
                        "date" to JsonPrimitive(t * 1_000), "device" to JsonPrimitive("xDrip"),
                    ),
                )
            }
        }
    }

    private val sites = ConcurrentHashMap<String, OneSite>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val threads = Executors.newCachedThreadPool()
    val url get() = "http://127.0.0.1:${server.address.port}"

    /** What was asked of any of them, and of names nobody has. */
    val asked = AtomicInteger()

    init {
        server.executor = threads
        server.createContext("/") { x ->
            asked.incrementAndGet()
            val (code, body) = sites[x.requestHeaders.getFirst("Host")]?.answer(x) ?: (404 to "")
            val bytes = body.encodeToByteArray()
            x.responseHeaders.add("Content-Type", "application/json")
            x.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            x.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    fun site(
        name: String,
        mgdl: Int,
        has: FakeSite = FakeSite().apply { clock = { Instant.now() } },
    ) = OneSite(name, mgdl, has).also { sites[name] = it }

    override fun close() {
        server.stop(0)
        threads.shutdownNow()
    }

    companion object {
        /** Made up, in the form Nightscout gives them. */
        const val TOKEN = "sukrara-0123456789abcdef"
        private const val EXCHANGE = "/api/v2/authorization/request/"

        /** A loop's word of its pump now (contracts/sources/nightscout/devicestatus.json, Trio's). */
        private fun loop(iob: Double): String {
            val now = NsDocs.isoUtc(Instant.now())
            return """{"_id":"d1","device":"Trio","created_at":"$now","openaps":{"iob":{"iob":$iob,"activity":0.01,"basaliob":0.1,"bolusiob":$iob,"time":"$now"},""" +
                """"version":"1.0.2","dosingMode":"open"},"pump":{"clock":"$now","status":{"status":"normal","bolusing":false,"suspended":false,"timestamp":"$now"}}}"""
        }
    }
}

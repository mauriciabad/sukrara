// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.sensor.juggluco.JugglucoSecret
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentSkipListMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * A home network of this machine: at each of its addresses a phone with Juggluco's web server, something else, or nobody. The shapes are
 * watchserver.cpp's and exports.cpp's, as in Android's `FakeJuggluco`.
 */
class FakePhones(
    vararg addresses: String,
) : AutoCloseable {
    /** A sensor on from [start] to [end] (epoch s), with a reading a minute from its first hour on, taken [second] s into the minute: [flat] and up to 6 more. */
    class Worn(
        val serial: String,
        val start: Long,
        val flat: Int,
        val second: Int = 0,
        val end: Long = Long.MAX_VALUE,
    )

    class Asked(
        val path: String,
        val secret: String?,
    )

    class Phone(
        vararg worn: Worn,
        val secret: String? = null,
        /** It names its sensors; one that doesn't has no list of them either. */
        val names: Boolean = true,
    ) {
        val sensors = CopyOnWriteArrayList(worn.toList())
        val asked = CopyOnWriteArrayList<Asked>()

        /** Its last reading: it is on the network, and reads no sensor any more. */
        @Volatile var until: Long? = null
        private val extra = ConcurrentSkipListMap<Long, Int>()

        /**
         * The newest sensor reads [mgdl] now; no phone has two readings of one second. It is its newest for [STANDS_S]: given at the end of
         * a minute, the regular value of the next one took its place before the phone had sent it, and a test waited for it in vain.
         */
        fun reads(mgdl: Int) {
            while ((latest()?.second ?: 0) >= now()) Thread.sleep(50)
            extra[now()] = mgdl
        }

        /** A reading of the newest sensor stamped later than now, and its time. */
        @Volatile var ahead: Pair<Long, Int>? = null

        fun values() = sensors.flatMap { it.flat..it.flat + 6 }.toSet()

        /** What sensor [i] gave until now, newest first. */
        private fun taken(i: Int): List<Pair<Long, Int>> {
            val s = sensors[i]
            val first = (s.start + 3_600 + 59) / 60 * 60 + s.second
            val last = minOf(now(), until ?: Long.MAX_VALUE, s.end)
            val each = generateSequence(first + Math.floorDiv(last - first, 60L) * 60) { it - 60 }.takeWhile { it >= first }.map { it to s.flat + (it / 60 % 7).toInt() }.toList()
            val own = if (i == sensors.lastIndex) each.filter { (t, _) -> extra.lowerKey(t).let { it == null || t - it > STANDS_S } } else each
            val more = if (i == sensors.lastIndex) extra.entries.filter { it.key <= last }.map { it.key to it.value } + listOfNotNull(ahead) else emptyList()
            return if (more.isEmpty()) each else (more + own).distinctBy { it.first }.sortedByDescending { it.first }
        }

        /** The sensor that read last, and its reading. */
        internal fun latest(): Triple<Int, Long, Int>? =
            sensors.indices.mapNotNull { i -> taken(i).firstOrNull()?.let { (t, v) -> Triple(i, t, v) } }.maxByOrNull { it.second }

        private fun minute(
            i: Int,
            t: Long,
        ) = (t - sensors[i].start) / 60

        /** The one that read last back to its first reading, then those before it: never two side by side. */
        internal fun entries(
            count: Int,
            every: Long,
            from: Long,
            before: Long,
            status: Boolean = false,
        ): String {
            val out = ArrayList<String>()
            var next = before
            for (i in (latest()?.first ?: return "[]") downTo 0) {
                for ((t, v) in taken(i)) {
                    if (t >= next || (out.isNotEmpty() && next - t < every)) continue
                    if (t < from || out.size >= count) return out.joinToString(",", "[", "]")
                    val start = START.format(Instant.ofEpochSecond(sensors[i].start).atOffset(ZoneOffset.UTC))
                    val said = if (status && out.isEmpty()) ""","sensor_status":"$start (1d 2h)"""" else ""
                    val id = if (names) """"_id":"${sensors[i].serial}#${minute(i, t)}",""" else ""
                    out += """{$id"device":"Juggluco","date":${t}000,"sgv":$v,"delta":0.000,"direction":"Flat"$said}"""
                    next = t
                }
            }
            return out.joinToString(",", "[", "]")
        }

        /** Every value of every sensor. */
        internal fun list(
            from: Long,
            to: Long,
        ): String =
            sensors.indices.flatMap { i -> taken(i).filter { it.first in from..to }.map { Triple(i, it.first, it.second) } }.sortedBy { it.second }
                .joinToString("", "Sensorid\tnr\tUnixTime\tYYYY-mm-ddTHH:MM:SS\tTZ\tMin\tmg/dL\tRate\tChangeLabel\n") { (i, t, v) ->
                    "${sensors[i].serial}\t1\t$t\t2026-12-24T00:00:00\t1\t${minute(i, t)}\t$v\t+0\tStable\n"
                }

        internal fun event(
            i: Int,
            t: Long,
            v: Int,
        ) = """{"schemaVersion":1,"timestamp":$t,"sensorId":$i,"recordId":${minute(i, t)},"glucoseMgDl":$v,"rateMgDlPerMinute":0.000}"""
    }

    /** What stands at an address. */
    class Place(
        internal val server: HttpServer,
    ) {
        @Volatile var phone: Phone? = null

        /** Something else than Juggluco: it answers everything with this. */
        @Volatile var other: ((HttpExchange) -> Unit)? = null

        /** Every request that came to it, whoever was there. */
        val asked = CopyOnWriteArrayList<Asked>()
    }

    private val threads = Executors.newCachedThreadPool { r -> Thread(r).apply { isDaemon = true } }
    private val places =
        addresses.associateWith {
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            Place(server).also { place ->
                server.executor = threads
                server.createContext("/") { x -> x.use { answer(place, it) } }
                server.start()
            }
        }

    /** The process' `--juggluco`. */
    val argument = places.entries.joinToString(",") { (at, place) -> "$at=http://127.0.0.1:${place.server.address.port}" }

    fun at(address: String) = places.getValue(address)

    operator fun get(address: String) = at(address).phone

    operator fun set(
        address: String,
        phone: Phone?,
    ) {
        at(address).phone = phone
    }

    private fun answer(
        place: Place,
        x: HttpExchange,
    ) {
        val query = x.requestURI.rawQuery.orEmpty()
        val asked = Asked(x.requestURI.path + "?" + query, x.requestHeaders.getFirst(JugglucoSecret.HEADER))
        place.asked += asked
        place.other?.let { return it(x) }
        val phone = place.phone ?: return // nobody: closed without a word
        phone.asked += asked
        if (phone.secret != null && asked.secret != JugglucoSecret.header(phone.secret)) return x.say("", 401)

        fun number(name: String) = Regex("(?:^|&)$name=(\\d+)").find(java.net.URLDecoder.decode(query, "UTF-8"))?.groupValues?.get(1)?.toLong()
        when (x.requestURI.path) {
            "/api/v1/status.json" -> x.say("""{"status":"ok","name":"juggluco","version":"12.0.5"}""")
            "/sgv.json" -> x.say(phone.entries(1, 0, 0, Long.MAX_VALUE, status = true))
            "/api/v1/entries.json" -> {
                val before = number("find\\[date]\\[\\\$lt]")?.div(1000) ?: Long.MAX_VALUE
                x.say(phone.entries(number("count")!!.toInt(), number("interval") ?: 0, number("find\\[date]\\[\\\$gte]")?.div(1000) ?: 0, before))
            }
            "/x/stream" -> if (!phone.names) x.say("", 404) else x.say(phone.list(number("starttime")!!, number("endtime")!!))
            "/x/live" -> x.live(place, phone)
            else -> x.say("", 404)
        }
    }

    /** A value when there is a newer one, and a line now and then, as long as the phone is there. */
    private fun HttpExchange.live(
        place: Place,
        phone: Phone,
    ) {
        responseHeaders.add("Content-Type", "text/event-stream")
        sendResponseHeaders(200, 0)
        var sent: Long? = null
        var quiet = 0
        while (place.phone === phone && place.other == null) {
            val newest = phone.latest()
            val text =
                when {
                    newest != null && newest.second != sent -> "event: glucose\ndata: ${phone.event(newest.first, newest.second, newest.third)}\n\n"
                    ++quiet % 50 == 0 -> ": keep-alive\n\n"
                    else -> null
                }
            sent = newest?.second
            if (text != null) {
                responseBody.write(text.encodeToByteArray())
                responseBody.flush()
            }
            Thread.sleep(100)
        }
    }

    override fun close() {
        places.values.forEach {
            it.phone = null
            it.server.stop(0)
        }
        threads.shutdownNow()
    }

    companion object {
        const val DAY = 86_400L
        private const val STANDS_S = 20
        private val START: DateTimeFormatter = DateTimeFormatter.ofPattern("dd-MM-yy HH:mm")

        fun now() = System.currentTimeMillis() / 1000

        fun HttpExchange.say(
            body: String,
            code: Int = 200,
        ) {
            val bytes = body.encodeToByteArray()
            sendResponseHeaders(code, if (bytes.isEmpty()) -1L else bytes.size.toLong())
            if (bytes.isNotEmpty()) responseBody.write(bytes)
        }
    }
}

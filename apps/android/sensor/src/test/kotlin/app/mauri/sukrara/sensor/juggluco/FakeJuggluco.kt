// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.juggluco

import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Juggluco's web server (12.0.5, read from its source, nothing of it tried with two real sensors) without a network and
 * without waiting: reading the live stream moves the time on. What matters here is what it does with two sensors on:
 *
 * - `/x/live` (`getlatestlivereading`): every second the newest value of the two newest sensors, when it is another one
 *   than the last sent. It has Juggluco's number for the sensor and the sensor's minute, no serial. A value that is older
 *   than the other sensor's newest is never sent.
 * - `entries.json`, `sgv.json` (`getitems.hpp`): the values of the sensor that read last back to its first one, then the
 *   sensors before it. Never two side by side.
 * - `/x/stream` (`exports.cpp`): every value of every sensor in a period, with its serial.
 */
internal class FakeJuggluco(
    /** The time (epoch s) on a clock that never jumps: it moves while the live stream is read, up to [end]. */
    var real: Long,
    var end: Long,
    private vararg val sensors: Sensor,
) : Interceptor {
    /** The phone's clock is changed by this much (s) at [clockChangedAt] ([real]). */
    var clockChange = 0L
    var clockChangedAt = Long.MAX_VALUE

    private fun wall(real: Long) = if (real >= clockChangedAt) real + clockChange else real

    /** The phone's clock (epoch s). */
    val now: Long get() = wall(real)

    /**
     * A sensor on since [start]: a value every [every] s from its first hour on, taken [second] s into the minute and in
     * Juggluco [late] s after that, while [gives]. [flat] tells its values from the other's; they stay there, or climb from it
     * and start over ([climbs]).
     */
    class Sensor(
        val serial: String,
        val start: Long,
        val flat: Int,
        val second: Int = 0,
        val late: Int = 0,
        val every: Int = 60,
        private val climbs: Boolean = false,
        val gives: (Long) -> Boolean = { true },
    ) {
        fun value(real: Long) = if (climbs) flat + minute(real) % 40 else flat

        fun minute(real: Long) = ((real - start) / 60).toInt()

        /** When it took the values Juggluco has at [real], newest first. */
        fun taken(real: Long): Sequence<Long> {
            val first = start + 3600 + second
            val newest = first + Math.floorDiv(real - late - first, every.toLong()) * every
            return generateSequence(newest) { it - every }.takeWhile { it >= first }.filter(gives)
        }
    }

    /** Every request's path and query, the live stream's too. */
    val asked = ArrayList<String>()

    /** Whether it has `/x/stream` (404 without). */
    var lists = true

    /** The next answers of `/x/stream` that fail. */
    var listFailures = 0

    /** A sensor `/x/stream` leaves out. */
    var unlisted: String? = null

    /** Called with each second that passes. */
    var onSecond: (Long) -> Unit = {}

    val http: OkHttpClient get() = OkHttpClient.Builder().addInterceptor(this).build()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        asked += url.encodedPath + url.encodedQuery?.let { "?$it" }.orEmpty()

        fun number(name: String) = url.queryParameter(name)?.toLong()
        return when (url.encodedPath) {
            "/x/live" -> {
                if (real >= end) request.answer("", 503) else request.live()
            }

            "/x/stream" -> {
                if (listFailures > 0) {
                    listFailures--
                    return request.answer("", 500)
                }
                if (lists) request.answer(list(number("starttime")!!, number("endtime")!!)) else request.answer("", 404)
            }

            "/sgv.json" -> {
                request.answer(entries(1, 0, Long.MAX_VALUE, status = true))
            }

            "/api/v1/entries.json" -> {
                val from = number("find[date][\$gte]")?.div(1000) ?: 0
                val before = number("find[date][\$lt]")?.div(1000) ?: Long.MAX_VALUE
                request.answer(entries(number("count")!!.toInt(), from, before))
            }

            else -> {
                request.answer("", 404)
            }
        }
    }

    private fun Request.answer(body: String, code: Int = 200): Response =
        Response
            .Builder()
            .request(this)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("")
            .body(body.toResponseBody())
            .build()

    /** The two newest sensors' newest value, the newest of both: the sensor's number and when it was taken. */
    private fun latest(): Pair<Int, Long>? =
        sensors
            .withIndex()
            .mapNotNull { (i, s) -> s.taken(real).firstOrNull()?.let { i to it } }
            .takeLast(2)
            .asReversed()
            .maxByOrNull { wall(it.second) }

    private fun entries(count: Int, from: Long, before: Long, status: Boolean = false): String {
        val first = latest()?.first ?: return "[]"
        val out = ArrayList<String>()
        var next = before
        for (i in first downTo 0) {
            for (t in sensors[i].taken(real)) {
                val stamp = wall(t)
                if (stamp >= next) continue
                if (stamp < from || out.size >= count) return out.joinToString(",\n", "[", "]")
                val start = STATUS.format(Instant.ofEpochSecond(sensors[i].start).atOffset(ZoneOffset.UTC))
                val said = if (status && out.isEmpty()) ""","sensor_status":"$start (1d 2h)"""" else ""
                out +=
                    """{"_id":"${sensors[i].serial}#${sensors[i].minute(t)}","device":"Juggluco","date":${stamp}000,""" +
                    """"sgv":${sensors[i].value(t)},"delta":0.000,"direction":"Flat"$said}"""
                next = stamp
            }
        }
        return out.joinToString(",\n", "[", "]")
    }

    private fun list(from: Long, to: Long): String {
        val rows =
            sensors
                .filter { it.serial != unlisted }
                .flatMap { s ->
                    s
                        .taken(real)
                        .takeWhile { wall(it) >= from - 7200 }
                        .filter { wall(it) in from..to }
                        .map { s to it }
                        .toList()
                }.sortedBy { it.second }
        return rows.joinToString("", "Sensorid\tnr\tUnixTime\tYYYY-mm-ddTHH:MM:SS\tTZ\tMin\tmg/dL\tRate\tChangeLabel\n") { (s, t) ->
            "${s.serial}\t1\t${wall(t)}\t2026-12-24T00:00:00\t1\t${s.minute(t)}\t${s.value(t)}\t+0\tStable\n"
        }
    }

    /** The live stream: a value when there is another newest one, else a line every 20 s. */
    private fun Request.live(): Response {
        var sent: Pair<Int, Long>? = null
        var quiet = real
        val lines =
            object : Source {
                override fun read(sink: Buffer, byteCount: Long): Long {
                    while (true) {
                        val newest = latest()
                        val text =
                            if (newest != null && newest != sent) {
                                sent = newest
                                val (i, t) = newest
                                val minute = sensors[i].minute(t)
                                "id: $i:$minute\nevent: glucose\ndata: {\"schemaVersion\":1,\"timestamp\":${wall(t)},\"sensorId\":$i," +
                                    "\"recordId\":$minute,\"glucoseMgDl\":${sensors[i].value(t)},\"rateMgDlPerMinute\":0.000}\n\n"
                            } else if (real - quiet >= 20) {
                                ": keep-alive\n\n"
                            } else {
                                null
                            }
                        if (text != null) {
                            quiet = real
                            sink.writeUtf8(text)
                            return text.length.toLong()
                        }
                        if (real >= end) return -1
                        real++
                        onSecond(real)
                    }
                }

                override fun timeout() = Timeout.NONE

                override fun close() = Unit
            }.buffer()
        val body =
            object : ResponseBody() {
                override fun contentType(): MediaType? = null

                override fun contentLength() = -1L

                override fun source(): BufferedSource = lines
            }
        return Response
            .Builder()
            .request(this)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("")
            .body(body)
            .build()
    }

    private companion object {
        val STATUS: DateTimeFormatter = DateTimeFormatter.ofPattern("dd-MM-yy HH:mm")
    }
}

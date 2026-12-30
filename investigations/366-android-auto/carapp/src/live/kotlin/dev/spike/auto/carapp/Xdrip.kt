// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.carapp

import app.mauri.sukrara.core.model.GlucoseRange
import app.mauri.sukrara.graph.TrendAngle
import app.mauri.sukrara.graph.stats.GlucosePoint
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.Proxy
import java.util.concurrent.TimeUnit

/** Sukrara's local xDrip+ server. Full rows include the device name. Brief rows from another app can look identical. */
internal class Xdrip(port: Int = 17580) {
    private val request = Request.Builder().url(url(port)).build()
    private val client =
        OkHttpClient
            .Builder()
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .retryOnConnectionFailure(false)
            .callTimeout(5, TimeUnit.SECONDS)
            .build()

    fun ask(answer: (Result<List<GlucosePoint>>) -> Unit): Call {
        val call = client.newCall(request)
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) = answer(Result.failure(e))

                override fun onResponse(call: Call, response: Response) {
                    val result =
                        runCatching {
                            response.use {
                                if (it.code != 200) throw IOException()
                                val body = requireNotNull(it.body)
                                require(body.contentType()?.subtype == "json")
                                val source = body.source()
                                require(!source.request(MAX_BYTES + 1))
                                parse(source.readUtf8(), System.currentTimeMillis() / 1000)
                            }
                        }
                    answer(result)
                }
            },
        )
        return call
    }

    companion object {
        private const val MAX_BYTES = 256L * 1024

        // At Sukrara's default spacing (at least 270 s), 321 points cover its full 24 h window.
        private const val COUNT = 321

        private fun url(port: Int): HttpUrl = "http://127.0.0.1:$port/sgv.json?count=$COUNT".toHttpUrl()

        private val directions = (-3..3).associateBy(TrendAngle::nightscout)

        private fun JsonObject.numeric(key: String): JsonPrimitive = getValue(key).jsonPrimitive.also { require(!it.isString) }

        /** Decode the wire order strictly. Never promote an older row past a bad newest row. */
        fun parse(json: String, nowS: Long): List<GlucosePoint> {
            val rows = Json.parseToJsonElement(json).jsonArray
            require(rows.size <= COUNT)
            var previous = Long.MAX_VALUE
            return rows
                .mapIndexed { i, element ->
                    val row = element.jsonObject
                    require(row["device"] == JsonPrimitive("Sukrara") && row["type"] == JsonPrimitive("sgv"))
                    if (i == 0 || "units_hint" in row) require(row["units_hint"] == JsonPrimitive("mgdl"))
                    val ms = row.numeric("date").long
                    val time = ms / 1000
                    require(ms % 1000 == 0L && time in (nowS - 86_400 - 5)..nowS && time < previous)
                    previous = time
                    val mgdl = row.numeric("sgv").int
                    require(mgdl in GlucoseRange.LO..GlucoseRange.HI)
                    val rate = if ("delta" in row) row.numeric("delta").double / 5 else null
                    val direction = row.getValue("direction").jsonPrimitive.content
                    val band =
                        if (rate == null) {
                            require(direction == "NONE")
                            null
                        } else {
                            require(rate.isFinite() && mgdl in GlucoseRange.FLOOR..GlucoseRange.CEILING)
                            directions.getValue(direction).also { require(it * rate >= 0.0) }
                        }
                    GlucosePoint(time, mgdl, rate, band)
                }.reversed()
        }
    }
}

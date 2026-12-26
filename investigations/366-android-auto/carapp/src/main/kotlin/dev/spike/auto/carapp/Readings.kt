// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.carapp

import android.os.Handler
import android.os.Looper
import android.util.Log
import app.mauri.sukrara.graph.stats.GlucosePoint
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The readings on the car: made up ([Demo], always marked "demo"), or Sukrara's, read on this phone from its xDrip+ server (Settings › Apps
 * on this phone › xDrip+ server; loopback only, the last 24 hours). The two never mix. Main thread only.
 */
object Readings {
    private const val EVERY_MS = 15_000L
    private const val FROM = "http://127.0.0.1:17580/sgv.json?count=288&brief_mode=Y"

    private val main = Handler(Looper.getMainLooper())
    private val reader = Executors.newSingleThreadExecutor()
    private val listeners = LinkedHashSet<() -> Unit>()
    private val again = Runnable(::ask)
    private var real: List<GlucosePoint> = emptyList()

    /** What went wrong with the last question, for the phone's page; null = an answer. */
    var trouble: String? = null
        private set

    var demo = Demo()
        set(v) {
            field = v
            changed()
        }

    fun listen(l: () -> Unit) {
        val first = listeners.isEmpty()
        listeners += l
        if (first) ask()
    }

    fun forget(l: () -> Unit) {
        listeners -= l
        if (listeners.isEmpty()) main.removeCallbacks(again)
    }

    private fun changed() = listeners.toList().forEach { it() }

    fun at(nowS: Long): List<GlucosePoint> = if (Choices.real) real else demo.at(nowS)

    private fun ask() {
        main.removeCallbacks(again)
        if (listeners.isEmpty()) return
        main.postDelayed(again, EVERY_MS)
        if (!Choices.real) {
            // nothing of the person's stays behind the made-up ones
            real = emptyList()
            return changed()
        }
        reader.execute {
            val answer = runCatching(::read)
            main.post {
                if (!Choices.real) return@post
                trouble = answer.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" }
                // without an answer the last readings stay and grow old by themselves
                answer.onSuccess { real = it }.onFailure { Log.w(TAG, "no readings from Sukrara", it) }
                changed()
            }
        }
    }

    private fun read(): List<GlucosePoint> {
        val c = URL(FROM).openConnection() as HttpURLConnection
        c.connectTimeout = 3_000
        c.readTimeout = 5_000
        return try {
            parse(c.inputStream.bufferedReader().readText())
        } finally {
            c.disconnect()
        }
    }

    /** xDrip+'s list, newest first; its `delta` is mg/dL in 5 minutes. */
    fun parse(json: String): List<GlucosePoint> {
        val a = JSONArray(json)
        return (0 until a.length())
            .map(a::getJSONObject)
            .map { o: JSONObject -> GlucosePoint(o.getLong("date") / 1000, o.getInt("sgv"), if (o.has("delta")) o.getDouble("delta") / 5 else null) }
            .sortedBy { it.t }
    }
}

/**
 * Made-up readings that end with [mgdl], moving by [rate] mg/dL a minute, [ageMin] minutes old. [live]: a new one every minute; else the
 * last one grows old.
 */
data class Demo(
    val mgdl: Int = 124,
    val rate: Double = 0.7,
    val ageMin: Int = 0,
    val live: Boolean = true,
    val madeS: Long = System.currentTimeMillis() / 1000,
) {
    fun at(nowS: Long): List<GlucosePoint> {
        val end = (if (live) nowS - nowS % 60 else madeS) - ageMin * 60L
        return (0..DAYS * 288).map { i ->
            val t = end - i * 300L
            // the last hour runs into the value at its pace, which grows gentler the further back
            val near = mgdl - rate * TURN * (1 - exp(-i * 5 / TURN))
            val mix = exp(-(i / 11.0) * (i / 11.0))
            val v = max(48.0, near * mix + day(t) * (1 - mix)).roundToInt()
            if (i == 0) GlucosePoint(t, mgdl, rate) else GlucosePoint(t, v, null)
        }.reversed()
    }

    /** A day with three meals, each day a little different. */
    private fun day(t: Long): Double {
        val h = t / 3600.0
        val meals =
            listOf(8.2 to 62.0, 14.0 to 78.0, 21.0 to 70.0).sumOf { (at, high) ->
                (-1..0).sumOf { d ->
                    val x = (h % 24) - at - d * 24
                    val day = h.toInt() / 24 + d
                    if (x <= 0 || x > 7) 0.0 else high * (0.75 + 0.35 * sin(day * 2.3 + at)) * x * exp(1 - x / 1.05) / 1.05
                }
            }
        return 104 + meals + 7 * sin(h * 2 * PI / 5.3) + 3 * sin(h * 2 * PI / 1.7)
    }

    private companion object {
        const val DAYS = 8
        const val TURN = 35.0
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.carapp

import android.os.Handler
import android.os.Looper
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.stats.GlucosePoint
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** Only the bench build can simulate readings. It never contacts the phone server. */
object Readings {
    private val main = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashSet<() -> Unit>()
    private val again = Runnable(::ask)
    var demo = Demo()
        set(value) {
            field = value
            changed()
        }

    fun frame(nowS: Long, inCar: Boolean) = Frame(demo.at(nowS), GraphConfig(), "demo")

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

    private fun ask() {
        main.removeCallbacks(again)
        if (listeners.isEmpty()) return
        main.postDelayed(again, 15_000)
        changed()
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
        return (0..DAYS * 288)
            .map { i ->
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

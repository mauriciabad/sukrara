// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.carapp

import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.mauri.sukrara.graph.Freshness
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.RingSpec
import app.mauri.sukrara.graph.stats.GlucosePoint
import okhttp3.Call
import java.io.IOException

internal val Readings = LiveFeed()

/** One request at a time across the phone preview and all car surfaces. All state belongs to the main thread. */
internal class LiveFeed(private val server: Xdrip = Xdrip()) {
    enum class Mode { OFF, PHONE, CAR }

    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableMapOf<() -> Unit, Boolean>()
    private val refresh = Runnable(::ask)
    private var request: Call? = null
    private var generation = 0L
    private var points = emptyList<GlucosePoint>()
    private var notice = R.string.checking

    // The local service sends only the last day. Never report that as a week or a month.
    private val config = GraphConfig(slots = listOf(RingSpec(86_400, faded = false)), appMetrics = 1)

    // A grant belongs to this parked trial. Never write it to disk, even alongside the saved layout.
    private var selected = Mode.OFF
    private var until = 0L
    private val expire = Runnable { change(Mode.OFF) }
    val mode: Mode get() = if (selected == Mode.CAR && SystemClock.elapsedRealtime() >= until) Mode.OFF else selected
    val endTimeS: Long get() = (System.currentTimeMillis() + until - SystemClock.elapsedRealtime()) / 1000

    private val active: Boolean get() =
        listeners.isNotEmpty() &&
            (mode == Mode.CAR || (mode == Mode.PHONE && listeners.containsValue(true)))

    fun change(to: Mode) {
        if (to == selected) return
        if (to == Mode.CAR && (mode != Mode.PHONE || !canShare(System.currentTimeMillis() / 1000))) return
        val alreadyReading = active
        main.removeCallbacks(expire)
        selected = to
        if (to == Mode.CAR) {
            val duration = 20 * 60_000L
            until = SystemClock.elapsedRealtime() + duration
            main.postDelayed(expire, duration)
        }
        // The feed is the same when the phone grants or revokes the car. Only the audience changes.
        if (alreadyReading && active) changed() else restart()
    }

    fun canShare(nowS: Long): Boolean {
        val latest = points.lastOrNull() ?: return false
        return latest.t <= nowS && Freshness.of(latest, nowS) in listOf(Freshness.FRESH, Freshness.LATE)
    }

    fun frame(nowS: Long, inCar: Boolean): Frame {
        val message =
            when {
                mode == Mode.OFF || (inCar && mode != Mode.CAR) -> R.string.off
                points.isEmpty() -> notice
                points.last().t > nowS -> R.string.invalid
                else -> null
            }
        return Frame(if (message == null) points else emptyList(), config, config.unit.symbol, message)
    }

    fun listen(l: () -> Unit, phone: Boolean = false) {
        val before = active
        listeners[l] = phone
        if (!before && active) restart()
    }

    fun forget(l: () -> Unit) {
        listeners.remove(l)
        if (!active) clear()
    }

    private fun changed() = listeners.keys.toList().forEach { it() }

    private fun clear() {
        generation++
        request?.cancel()
        request = null
        main.removeCallbacks(refresh)
        points = emptyList()
        notice = R.string.checking
    }

    fun restart() {
        clear()
        changed()
        if (active) ask()
    }

    private fun ask() {
        if (selected == Mode.CAR && mode == Mode.OFF) return change(Mode.OFF)
        if (!active || request != null) return
        if (!installed()) {
            finish(emptyList(), R.string.missing)
            return
        }
        val ticket = generation
        request =
            server.ask { result ->
                main.post {
                    if (ticket != generation) return@post
                    if (selected == Mode.CAR && mode == Mode.OFF) return@post change(Mode.OFF)
                    if (!active) return@post
                    request = null
                    val message =
                        when (result.exceptionOrNull()) {
                            null -> R.string.empty
                            is IOException -> R.string.unavailable
                            else -> R.string.invalid
                        }
                    finish(result.getOrNull().orEmpty(), message)
                }
            }
    }

    private fun finish(result: List<GlucosePoint>, message: Int) {
        points = result
        notice = message
        main.postDelayed(refresh, 15_000)
        changed()
    }

    private fun installed() =
        try {
            Choices.packages.getApplicationInfo("app.mauri.sukrara", PackageManager.ApplicationInfoFlags.of(0)).enabled
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
}

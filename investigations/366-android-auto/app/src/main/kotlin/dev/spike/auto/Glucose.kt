// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** The two sources never mix: each has its own history, and only the chosen one is shown. */
enum class Source { DEMO, SUKRARA }

enum class Trend(
    val sign: String,
    val deg: Float,
) {
    UP("↑", -90f),
    UP45("↗", -45f),
    FLAT("→", 0f),
    DOWN45("↘", 45f),
    DOWN("↓", 90f),
    ;

    companion object {
        /** xDrip+'s limits (mg/dL/min), without the double arrows. */
        fun of(rate: Double) =
            when {
                rate >= 2.0 -> UP
                rate >= 1.0 -> UP45
                rate > -1.0 -> FLAT
                rate > -2.0 -> DOWN45
                else -> DOWN
            }
    }
}

data class Point(
    val t: Long,
    val mgdl: Int,
)

/** What every surface draws: the newest reading, its trend, the active insulin (null = not known) and the history. */
data class Snap(
    val source: Source,
    val now: Point?,
    val trend: Trend?,
    val iob: Double?,
    val history: List<Point>,
) {
    /** Older than 10 minutes (or none): struck through and grey, no arrow, with its time; never looks current. */
    val old get() = now == null || System.currentTimeMillis() - now.t > OLD_MS
    val demo get() = source == Source.DEMO

    /** "120 ↗", or "–" when old. */
    val text get() = if (old) "–" else "${now!!.mgdl}${trend?.let { " " + it.sign } ?: ""}"
    val iobText get() = iob?.takeIf { !old }?.let { "%.1f U".format(it) }

    /** "120 ↗ · 1.2 U", or "No reading since 8:59 PM". */
    val line
        get() =
            when {
                now == null -> "No reading"
                old -> "No reading since ${clock(now.t)}"
                else -> listOfNotNull(text, iobText).joinToString(" · ")
            }

    companion object {
        const val OLD_MS = 10 * 60_000L

        fun clock(t: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(t))
    }
}

/** The newest reading of the chosen source, and who wants to know. Main thread only. */
object Hub {
    private const val DEMO_POINTS = 36
    private const val STEP_MS = 5 * 60_000L
    private const val KEEP_MS = 3 * 3_600_000L

    private lateinit var store: SharedPreferences
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val real = ArrayList<Point>()
    private var realRate: Double? = null
    private var tick = 20

    /** adb's fixed value; null = the made-up series moves on. */
    var held: Held? = null

    data class Held(
        val mgdl: Int,
        val trend: Trend?,
        val iob: Double?,
        val ageMin: Int,
    )

    lateinit var snap: Snap
        private set

    fun init(context: Context) {
        store = context.getSharedPreferences("readings", Context.MODE_PRIVATE)
        store.getString("points", null)?.let { text ->
            val a = JSONArray(text)
            for (i in 0 until a.length()) a.getJSONArray(i).let { real += Point(it.getLong(0), it.getInt(1)) }
        }
        realRate = store.getFloat("rate", Float.NaN).toDouble().takeIf { !it.isNaN() }
        snap = build()
    }

    fun listen(l: () -> Unit) {
        listeners += l
    }

    fun forget(l: () -> Unit) {
        listeners -= l
    }

    /** The next made-up reading. */
    fun step() {
        if (held == null) tick++
        publish()
    }

    fun publish() {
        snap = build()
        listeners.forEach { it() }
    }

    /** A reading from Sukrara's broadcast; the same one arrives as two broadcasts. */
    fun onReal(
        p: Point,
        rate: Double?,
    ) = main.post {
        val now = System.currentTimeMillis()
        if (p.mgdl !in 20..600 || p.t > now + 60_000 || now - p.t > KEEP_MS) return@post
        val last = real.lastOrNull()
        if (last != null && p.t <= last.t) return@post
        real += p
        real.removeAll { now - it.t > KEEP_MS }
        realRate = rate
        store
            .edit()
            .putString("points", JSONArray(real.map { JSONArray(listOf(it.t, it.mgdl)) }).toString())
            .putFloat("rate", (rate ?: Double.NaN).toFloat())
            .apply()
        if (Lab.source == Source.SUKRARA) publish()
    }

    /** Real readings don't outlive the switch. */
    fun clearReal() {
        real.clear()
        realRate = null
        store.edit().clear().apply()
    }

    private fun build(): Snap =
        when (Lab.source) {
            Source.SUKRARA -> Snap(Source.SUKRARA, real.lastOrNull(), realRate?.let(Trend::of), null, real.toList())
            Source.DEMO -> demo()
        }

    private fun demo(): Snap {
        val now = System.currentTimeMillis()
        val h = held
        if (h == null) {
            val pts = (0 until DEMO_POINTS).map { Point(now - (DEMO_POINTS - 1 - it) * STEP_MS, wave(tick - DEMO_POINTS + 1 + it)) }
            return Snap(Source.DEMO, pts.last(), Trend.of((wave(tick) - wave(tick - 1)) / 5.0), insulin(tick), pts)
        }
        // the last half hour runs into the fixed value at its trend's pace; before that, the usual wave
        val end = now - h.ageMin * 60_000L
        val pace = mapOf(Trend.UP to 12.0, Trend.UP45 to 7.0, Trend.DOWN45 to -7.0, Trend.DOWN to -12.0)[h.trend] ?: 0.0
        val pts =
            (0 until DEMO_POINTS).map { i ->
                val back = DEMO_POINTS - 1 - i
                val ramp = h.mgdl - pace * back
                val mix = (back / 8.0).coerceAtMost(1.0)
                Point(end - back * STEP_MS, max(40.0, ramp * (1 - mix) + wave(tick - back) * mix).roundToInt())
            }
        return Snap(Source.DEMO, pts.last(), h.trend, h.iob, pts)
    }

    private fun wave(i: Int) = (142 + 58 * sin(i * 0.23) + 34 * sin(i * 0.071 + 1) + 3 * sin(i * 1.7)).roundToInt().coerceIn(45, 320)

    private fun insulin(i: Int) = ((1.9 + 1.7 * sin(i * 0.23 - 1.1)) * 10).roundToInt() / 10.0
}

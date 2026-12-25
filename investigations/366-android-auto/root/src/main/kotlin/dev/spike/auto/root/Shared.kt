// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.root

import android.app.BroadcastOptions
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

const val TAG = "AutoRoot"
const val GEARHEAD = "com.google.android.projection.gearhead"
const val LAB = "dev.spike.auto.root"

/** The broadcasts between the app and its module inside Android Auto. */
object Wire {
    /** App → module: the readings. The module takes it only from a holder of [PERMISSION], and that is only the app. */
    const val READINGS = "$LAB.READINGS"
    const val PERMISSION = "$LAB.permission.CAR"

    /** Module → app: a part starts (send me the readings); what it found; the card was dragged; [Brake] stopped it. */
    const val HELLO = "$LAB.HELLO"
    const val REPORT = "$LAB.REPORT"
    const val MOVED = "$LAB.MOVED"
    const val BRAKED = "$LAB.BRAKED"

    /** To the other side only, with the sender's name in it (`sentFromPackage`). */
    fun send(
        context: Context,
        to: String,
        action: String,
        fill: Intent.() -> Unit = {},
    ) {
        val intent = Intent(action).setPackage(to).addFlags(Intent.FLAG_RECEIVER_FOREGROUND).apply(fill)
        // the app's receiver has no filter: named
        if (to == LAB) intent.setClassName(LAB, "$LAB.CarReceiver")
        context.sendBroadcast(intent, null, BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle())
    }
}

/** What the made-up value does. OLD: the same value, 12 minutes old. */
enum class DemoKind {
    MOVING,
    LOW,
    HIGH,
    OLD,
    ;

    companion object {
        fun of(name: String?) = entries.find { it.name.equals(name, ignoreCase = true) }
    }
}

/**
 * Every switch, read from the app's preferences: the app's own copy, or LSPosed's copy of it inside Android Auto. With
 * nothing set (or no preferences at all) everything is off.
 */
class Setup(
    p: SharedPreferences?,
) {
    val on = p?.getBoolean(ON, false) ?: false

    /** When the main switch was last turned on: [Brake] counts from there. */
    val since = p?.getLong(SINCE, 0L) ?: 0L

    /** One card for the music instead of two, and which ([OneCard]). It needs no readings: the cover is Sukrara's own. */
    val one = Keep.of(p?.getString(ONE, null)).takeIf { on }
    val cover = on && one == null && p?.getBoolean(COVER, false) ?: false
    val bar = on && p?.getBoolean(BAR, false) ?: false
    val card = on && p?.getBoolean(CARD, false) ?: false
    val widgets = on && p?.getBoolean(WIDGETS, false) ?: false
    val widgetsMore = widgets && p?.getBoolean(WIDGETS_MORE, false) ?: false

    /** The parts that need a car: without any of them the module doesn't even look for one. */
    val inCar = cover || bar || card

    val real = p?.getBoolean(REAL, false) ?: false
    val demo = DemoKind.of(p?.getString(DEMO, null)) ?: DemoKind.MOVING
    val demoUntil = p?.getLong(DEMO_UNTIL, 0L) ?: 0L

    /** The bar's other end: left instead of right, bottom instead of top. */
    val barOther = p?.getBoolean(BAR_OTHER, false) ?: false
    val cardDisplay = p?.getString(CARD_DISPLAY, null) ?: "Dashboard"
    val cardX = p?.getFloat(CARD_X, 0.5f) ?: 0.5f
    val cardY = p?.getFloat(CARD_Y, 0.1f) ?: 0.1f
    val cardDp = (p?.getInt(CARD_DP, 200) ?: 200).coerceIn(100, 480)
    val cardWindow = p?.getBoolean(CARD_WINDOW, false) ?: false

    /** The classes [Finder] found, and the Android Auto they belong to. */
    val flagClasses = p?.getString(FLAG_CLASSES, null).orEmpty().split(';').filter { it.isNotBlank() }
    val flagBuild = p?.getString(FLAG_BUILD, null).orEmpty()

    /** The made-up value to show at [at]; null when none was chosen in the last hour, or real readings are on. */
    fun demoAt(at: Long) = demo.takeIf { !real && demoUntil - at in 1L..DEMO_MS }

    /** What every place shows at [at]. Null: nobody chose where the values come from, and nothing of ours is shown. */
    fun snap(
        at: Long,
        readings: () -> Snap,
    ): Snap? = if (real) readings() else demoAt(at)?.let { Demo.at(at, it) }

    companion object {
        /** How long made-up values last: a switch forgotten after a trial must not invent a number on the next drive. */
        const val DEMO_MS = 3_600_000L

        const val PREFS = "car"
        const val ON = "on"
        const val SINCE = "since"
        const val ONE = "one"
        const val COVER = "cover"
        const val BAR = "bar"
        const val CARD = "card"
        const val WIDGETS = "widgets"
        const val WIDGETS_MORE = "widgetsMore"
        const val REAL = "real"
        const val DEMO = "demo"
        const val DEMO_UNTIL = "demoUntil"
        const val BAR_OTHER = "barOther"
        const val CARD_DISPLAY = "cardDisplay"
        const val CARD_X = "cardX"
        const val CARD_Y = "cardY"
        const val CARD_DP = "cardDp"
        const val CARD_WINDOW = "cardWindow"
        const val FLAG_CLASSES = "flagClasses"
        const val FLAG_BUILD = "flagBuild"
    }
}

enum class Trend(
    val deg: Float,
) {
    UP(-90f),
    UP45(-45f),
    FLAT(0f),
    DOWN45(45f),
    DOWN(90f),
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

/** What every place draws. [demo]: made up, and every picture says so. */
data class Snap(
    val points: List<Point>,
    val trend: Trend?,
    val demo: Boolean,
) {
    val now get() = points.lastOrNull()

    /**
     * Sukrara's steps (core/graph Freshness.kt), counted from the reading's own time. Old: more than 5 minutes, none at
     * all, or from the future (a clock was changed: its age isn't known). Then it is grey and struck through, without an
     * arrow: it never looks current.
     */
    fun old(at: Long) = now.let { it == null || at - it.t !in -FUTURE_MS..OLD_MS }

    /** More than 20 minutes away: no number at all. */
    fun gone(at: Long) = now.let { it == null || abs(at - it.t) > GONE_MS }

    /** The number as Sukrara writes it: LO and HI outside the sensor's 40 to 400 mg/dL. */
    fun number(at: Long) =
        now?.takeIf { !gone(at) }?.mgdl.let {
            when {
                it == null -> "–"
                it < 40 -> "LO"
                it > 400 -> "HI"
                else -> "$it"
            }
        }

    companion object {
        const val OLD_MS = 5 * 60_000L
        const val GONE_MS = 20 * 60_000L
        const val FUTURE_MS = 60_000L
        const val KEEP_MS = 3 * 3_600_000L
    }
}

/** Made-up readings, from the clock alone: the app doesn't have to run. */
object Demo {
    private const val STEP_MS = 5 * 60_000L
    private const val EVERY_MS = 10_000L

    fun at(
        now: Long,
        kind: DemoKind,
    ): Snap {
        val end = now - now % EVERY_MS - if (kind == DemoKind.OLD) 12 * 60_000L else 0L
        val tick = (now / EVERY_MS % 100_000).toInt()
        return when (kind) {
            DemoKind.MOVING -> Snap(series(end) { wave(tick - it) }, Trend.of((wave(tick) - wave(tick - 1)) / 5.0), true)
            DemoKind.LOW -> Snap(series(end) { (58 + it * 6).coerceAtMost(135) }, Trend.DOWN45, true)
            DemoKind.HIGH -> Snap(series(end) { (287 - it * 9).coerceAtLeast(120) }, Trend.UP, true)
            DemoKind.OLD -> Snap(series(end) { 142 - max(0, 9 - it) * 2 }, Trend.FLAT, true)
        }
    }

    private fun series(
        end: Long,
        value: (Int) -> Int,
    ) = (35 downTo 0).map { Point(end - it * STEP_MS, value(it)) }

    private fun wave(i: Int) = (142 + 58 * sin(i * 0.23) + 34 * sin(i * 0.071 + 1) + 3 * sin(i * 1.7)).roundToInt().coerceIn(45, 320)
}

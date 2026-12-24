// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.root

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.Handler
import android.view.Display
import android.view.View
import android.view.inspector.WindowInspector

/**
 * One drive, inside Android Auto: from the car's first display to its last. Android Auto draws the car's screen on
 * private displays of its own, one per region, with names such as `GhFacetBar` (the taskbar) and `Dashboard`. While one
 * is there, this keeps the readings coming and every place filled; when the last goes, everything of ours goes too.
 */
class Session(
    private val app: Context,
    private val main: Handler,
    private val cover: Cover,
    private val setup: () -> Setup,
    private val hello: () -> Unit,
    private val say: (String) -> Unit,
) {
    private val manager = app.getSystemService(DisplayManager::class.java)
    private val draw by lazy { Draw.of(app) }
    private var running = false
    @Volatile private var real = Snap(emptyList(), null, demo = false)
    private val places = Places({ snap() }, { draw }, ::moved, say)
    private var shown: Any? = null

    /** Waits for a car. Until then this is one listener. */
    fun watch() {
        manager.registerDisplayListener(
            object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(id: Int) = soon()

                override fun onDisplayRemoved(id: Int) = soon()

                override fun onDisplayChanged(id: Int) = Unit
            },
            main,
        )
        soon()
    }

    fun settingsChanged() {
        main.post { guarded("settings") { look() } }
    }

    /** A display comes before its window: now, and twice again. */
    private fun soon() {
        for (wait in listOf(0L, 700L, 2_500L)) main.postDelayed({ guarded("look") { look() } }, wait)
    }

    private fun look() {
        val displays = manager.displays.filter(::ofTheCar)
        val car = displays.isNotEmpty() && setup().inCar
        if (car && !running) begin()
        if (!car && running) end()
        if (!running) return
        val windows = WindowInspector.getGlobalWindowViews().filter { !places.owns(it) }
        for (d in displays) {
            val roots = windows.filter { it.display?.displayId == d.displayId }
            say("display: ${d.name} · ${size(d)} · ${roots.joinToString { "${it.javaClass.simpleName} ${it.width}x${it.height}" }.ifEmpty { "no window of this process" }}")
        }
        places.fill(app, setup(), displays, windows)
        redraw()
    }

    @Suppress("DEPRECATION") // the display's own size is what's wanted, whatever window asks
    private fun size(d: Display): String {
        val m = android.util.DisplayMetrics().also(d::getRealMetrics)
        return "${m.widthPixels}x${m.heightPixels} at ${m.densityDpi} dpi"
    }

    private val tick =
        object : Runnable {
            override fun run() {
                if (!running) return
                guarded("tick") { look() }
                main.postDelayed(this, TICK_MS)
            }
        }

    private fun begin() {
        running = true
        say("car: connected")
        app.registerReceiver(feed, IntentFilter(Wire.READINGS), Wire.PERMISSION, main, Context.RECEIVER_EXPORTED)
        hello()
        cover.start { if (setup().cover) Cover.Look(draw, snap(), setup().coverLook) else null }
        main.postDelayed(tick, TICK_MS)
    }

    private fun end() {
        running = false
        say("car: gone")
        main.removeCallbacks(tick)
        runCatching { app.unregisterReceiver(feed) }
        places.clear()
        cover.stop()
        shown = null
        real = Snap(emptyList(), null, demo = false)
    }

    private val feed =
        object : BroadcastReceiver() {
            override fun onReceive(
                c: Context,
                i: Intent,
            ) = guarded("readings") {
                // the permission is the first lock, this the second
                if (sentFromPackage != LAB) return@guarded say("readings from ${sentFromPackage ?: "nobody known"}: ignored")
                Readings.read(i)?.let { real = it }
                redraw()
            }
        }

    private fun snap() = setup().let { if (it.real) real else Demo.at(System.currentTimeMillis(), it.demo) }

    /** Draws again when what a place shows changed: a new reading, or the last one became old. */
    private fun redraw() {
        val s = snap()
        val now = listOf(s.points.lastOrNull(), s.trend, s.old(System.currentTimeMillis()), s.demo, setup().cover, setup().coverLook)
        if (now == shown) return
        shown = now
        places.redraw()
        cover.refresh()
    }

    /** The card was dragged on the car's screen: the app keeps where. */
    private fun moved(
        x: Float,
        y: Float,
    ) = guarded("moved") { Wire.send(app, LAB, Wire.MOVED) { putExtra("x", x).putExtra("y", y) } }

    private inline fun guarded(
        what: String,
        block: () -> Unit,
    ) {
        try {
            block()
        } catch (t: Throwable) {
            say("$what failed: $t")
        }
    }

    companion object {
        /** How long a new window of Android Auto's (day and night change them) can be without ours. */
        const val TICK_MS = 5_000L

        /** Private displays are seen by their owner only, so here they are Android Auto's own. */
        fun ofTheCar(d: Display) =
            d.displayId != Display.DEFAULT_DISPLAY && (d.flags and Display.FLAG_PRIVATE != 0 || BAR in d.name || "Dashboard" in d.name)

        const val BAR = "GhFacetBar"
    }
}

/** The readings in a broadcast, app → module. */
object Readings {
    fun write(
        i: Intent,
        s: Snap,
    ) {
        i.putExtra("t", s.points.map { it.t }.toLongArray())
        i.putExtra("v", s.points.map { it.mgdl }.toIntArray())
        i.putExtra("trend", s.trend?.name)
    }

    fun read(i: Intent): Snap? {
        val t = i.getLongArrayExtra("t") ?: return null
        val v = i.getIntArrayExtra("v") ?: return null
        if (t.size != v.size) return null
        return Snap(t.indices.map { Point(t[it], v[it]) }, Trend.entries.find { it.name == i.getStringExtra("trend") }, demo = false)
    }
}

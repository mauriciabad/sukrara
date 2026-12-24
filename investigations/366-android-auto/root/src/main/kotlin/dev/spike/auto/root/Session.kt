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
    @Volatile private var running = false
    @Volatile private var real = Snap(emptyList(), null, demo = false)
    private val places = Places(::snap, { draw }, ::moved, say)

    /** What the cover showed at the last look. Null: the player's own. */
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
        main.post { step() }
    }

    /** A display comes before its window: now, and twice again. */
    private fun soon() {
        for (wait in listOf(0L, 700L, 2_500L)) main.postDelayed(::step, wait)
    }

    /** What is on the screen first: whatever fails while looking for places, no value of ours stays current by mistake. */
    private fun step() {
        guarded("drawing again") { redraw() }
        guarded("look") { look() }
    }

    private fun look() {
        val displays = manager.displays.filter(::ofTheCar)
        val wanted = setup().inCar && setup().snap(System.currentTimeMillis()) { real } != null
        if (displays.isNotEmpty() && wanted && !running) begin()
        if (running && !(displays.isNotEmpty() && wanted)) end(if (wanted) "car: gone" else "car: nothing to show (no part on, or no values chosen)")
        if (!running) return
        val windows = WindowInspector.getGlobalWindowViews().filter { !places.owns(it) }
        for (d in displays) {
            val roots = windows.filter { it.display?.displayId == d.displayId }
            say("display: ${d.name} · ${size(d)} · ${roots.joinToString { "${it.javaClass.simpleName} ${it.width}x${it.height}" }.ifEmpty { "no window of this process" }}")
        }
        places.fill(app, setup(), displays, windows)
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
                step()
                main.postDelayed(this, TICK_MS)
            }
        }

    private fun begin() {
        running = true
        // first of all: with it every failure below is looked at again, and what is shown goes on ageing
        main.postDelayed(tick, TICK_MS)
        say("car: connected")
        app.registerReceiver(feed, IntentFilter(Wire.READINGS), Wire.PERMISSION, main, Context.RECEIVER_EXPORTED)
        hello()
        cover.start { snap()?.takeIf { setup().cover }?.let { Cover.Look(draw, it) } }
        redraw()
    }

    private fun end(why: String) {
        running = false
        say(why)
        main.removeCallbacks(tick)
        runCatching { app.unregisterReceiver(feed) }
        places.clear()
        guarded("the real cover") {
            cover.stop()
            // on now, or at the last look: Android Auto may have ours
            if (shown != null || setup().cover) cover.refresh()
        }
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

    /** What every place shows now. Null: nothing, and that is also what a place left behind by mistake draws after the drive. */
    private fun snap(): Snap? = if (running) setup().snap(System.currentTimeMillis()) { real } else null

    /**
     * Our own views at every look: they are small, and it costs nothing. The cover only when what it shows changed (a new
     * reading, the last one became old, its switch): Android Auto takes each [Cover.refresh] for the player's news. So
     * with the cover off it hears nothing, except once when it was on at the last look: the real cover comes back.
     */
    private fun redraw() {
        if (!running) return
        places.redraw()
        val at = System.currentTimeMillis()
        val now = snap()?.takeIf { setup().cover }?.let { listOf(it.now, it.trend, it.old(at), it.gone(at), it.demo) }
        if (now == shown) return
        cover.refresh()
        shown = now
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

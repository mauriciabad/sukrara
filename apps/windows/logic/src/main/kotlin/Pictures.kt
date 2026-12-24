// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import android.graphics.Canvas
import app.mauri.sukrara.graph.CardPart
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.ChartView
import app.mauri.sukrara.graph.GlucoseCard
import app.mauri.sukrara.graph.GraphPalette
import app.mauri.sukrara.graph.MetricsCache
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.cardModelOf
import com.sun.jna.Native
import com.sun.jna.Pointer
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Surface
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel.MapMode.READ_WRITE

/**
 * The card's pictures for the window, drawn straight into a file both processes map. Two frames take turns, so the window
 * never reads the one being drawn; a `frame` message says which is ready.
 */
class Pictures(file: File, private val logic: Logic) {
    private val map = RandomAccessFile(file, "rw").use { it.channel.map(READ_WRITE, 0, 2L * MOST) }
    private val address = Pointer.nativeValue(Native.getDirectBufferPointer(map))
    private var turn = 0

    /** Draws [part] at [w] x [h] pixels, [d] pixels a dp; [endS] scrolls the chart (null = now). Returns the frame's offset. */
    fun draw(w: Int, h: Int, d: Float, dark: Boolean, part: CardPart, nowS: Long, endS: Long?, spanS: Long?): Int {
        require(w > 0 && h > 0 && 4L * w * h <= MOST) { "no room for $w x $h" }
        turn = 1 - turn
        val at = turn * MOST
        val state = logic.hub.state.value
        val c = logic.config.value
        val treatments = logic.shownTreatments
        val model =
            cardModelOf(state, treatments, java.time.Instant.ofEpochSecond(nowS), logic.cardWords, pump = PumpCard.forCard(logic.pumpHub.state.value, nowS, treatments))
        Surface.makeRasterDirect(ImageInfo.makeN32Premul(w, h), address + at, w * 4).use { s ->
            s.canvas.clear(0)
            GlucoseCard.draw(
                Canvas(s.canvas), w.toFloat(), h.toFloat(), model, c.appPanelStyle(), GraphPalette.of(dark), d, CardSurface.APP_PANEL, part,
                view = if (endS == null && spanS == null) null else ChartView(endS ?: nowS, spanS = spanS),
            )
        }
        return at
    }

    companion object {
        /** A frame of 4K's height by half its width. */
        const val MOST = 4 * 2160 * 2160
    }
}

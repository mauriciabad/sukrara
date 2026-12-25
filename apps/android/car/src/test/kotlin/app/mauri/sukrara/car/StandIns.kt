// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.graphics.Bitmap
import app.mauri.sukrara.core.model.GlucoseState
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay

/** The music of a script. */
internal class Watch : MusicWatch {
    var now: Music? = null
    var allowed = true
    var broken = false
    var way: KeyWay? = KeyWay(null)
    var listener: MusicWatch.Listener? = null

    override fun wakes() = way

    override fun start(listener: MusicWatch.Listener): Boolean {
        if (broken) error("a phone that fails")
        if (!allowed) return false
        this.listener = listener
        listener.music(now)
        return true
    }

    override fun stop() {
        listener = null
    }
}

/** Draws in [takes] ms; [broken] = it can't; [hangs] = never comes back. */
internal class Painter : CoverPainter {
    var takes = 0L
    var broken = false
    var hangs = false
    val asked = mutableListOf<CoverRequest>()

    override suspend fun paint(request: CoverRequest): Covers? {
        asked += request
        if (hangs) awaitCancellation()
        delay(takes)
        if (broken) return null
        val picture = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        if (request.hasGlucose) GLUCOSE[picture] = request.glucose.latest?.mgdl
        val own = request.song?.cover ?: DARK
        val number = request.wheel?.let { Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).also { p -> WHEEL[p] = request.glucose } }
        return Covers(picture, number ?: own, accent = 1.takeIf { request.hasGlucose }, request.wheel)
    }

    companion object {
        /** The pictures that have glucose on them, and which. */
        val GLUCOSE = mutableMapOf<Bitmap?, Int?>()

        /** The pictures for the car's own screens with a number on them, and whose, of when. */
        val WHEEL = mutableMapOf<Bitmap?, GlucoseState>()
    }
}

internal class NoRemote : MusicRemote {
    override fun send(command: CarCommand) = Unit
}

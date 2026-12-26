// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.carapp

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import android.util.Log
import android.view.Surface
import app.mauri.sukrara.graph.CarPane
import app.mauri.sukrara.graph.CardModel
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.Freshness
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.PaneLook
import app.mauri.sukrara.graph.RoundedFont
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Something on a car's surface. [area]: the part that nothing of the car's covers; null = all of it. */
interface OnCar {
    fun show(
        dark: Boolean,
        area: Rect?,
    )

    /** Nothing of it stays on the surface that could look current. */
    fun close()
}

/** Pictures for a car's surface, without one: the phone's page and the tests use them too. */
class Pictures(
    context: Context,
) {
    private val words: CardWords

    init {
        RoundedFont.init(context)
        words = CardWords.of(context.resources)
    }

    /** What [Show.look] draws at [nowS], and the second at which it looks different without a new reading; null = never. */
    fun glucose(
        cv: Canvas,
        w: Int,
        h: Int,
        area: Rect?,
        place: Place,
        look: PaneLook,
        dark: Boolean,
        nowS: Long,
    ): Long? {
        val model = CardModel(Readings.at(nowS), emptyList(), nowS, words)
        val free = area?.takeIf { !it.isEmpty }?.let(::RectF) ?: RectF(0f, 0f, w.toFloat(), h.toFloat())
        // beside the map the car keeps the row of the template's button free, which only takes its right end
        val button = if (place == Place.CENTRE) free.top else 0f
        if (place == Place.CENTRE) free.top = 0f
        // behind the wheel black, as the dials around it
        val ground = if (place == Place.WHEEL && dark) Color.BLACK else null
        CarPane.draw(cv, w.toFloat(), h.toFloat(), free, button, model, GraphConfig(), look, dark, ground, "demo".takeIf { !Choices.real })
        return Freshness.nextChangeAt(model.latest, nowS)
    }

    /** A letter as large as [area], and when it was drawn: a car that keeps an old picture shows it by the time. */
    fun letter(
        cv: Canvas,
        w: Int,
        h: Int,
        area: Rect?,
        nowMs: Long,
    ) {
        val n = (nowMs / LETTER_MS % 26).toInt()
        cv.drawColor(Color.HSVToColor(floatArrayOf(n * 137f % 360, 0.65f, 0.45f)))
        val free = area?.takeIf { !it.isEmpty }?.let(::RectF) ?: RectF(0f, 0f, w.toFloat(), h.toFloat())
        val p =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, 700, false)
                textSize = free.height() * 0.82f
            }
        cv.drawText(('A' + n).toString(), free.centerX(), free.top + free.height() * 0.7f, p)
        p.textSize = free.height() * 0.15f
        cv.drawText(SimpleDateFormat("h:mm:ss a", Locale.US).format(Date(nowMs)), free.centerX(), free.bottom - free.height() * 0.06f, p)
        // the edge of what the car leaves free, to be compared with what is seen of it
        p.style = Paint.Style.STROKE
        p.strokeWidth = 4f
        cv.drawRect(RectF(free).apply { inset(2f, 2f) }, p)
    }

    companion object {
        const val LETTER_MS = 10_000L
    }
}

/**
 * The same surface once more, to draw one picture and let go of it. A canvas stays connected until its surface is released, and Android Auto's
 * surface then takes nothing from anybody else, not even once the app is dead ("connect: already connected", seen on the bench): the last number
 * stood there for good, and neither [Wiper] nor the restarted app could replace it.
 */
internal fun Surface.copy(): Surface {
    val p = Parcel.obtain()
    return try {
        writeToParcel(p, 0)
        p.setDataPosition(0)
        Surface.CREATOR.createFromParcel(p)
    } finally {
        p.recycle()
    }
}

/** A picture on the car's [surface], drawn anew at each reading, at each step of an old one's age, and by the car's day and night. */
class Painted(
    private val context: Context,
    private val surface: Surface,
    private val width: Int,
    private val height: Int,
    private val place: Place,
) : OnCar {
    // the phone's language, not the phone's night
    private val pictures = Pictures(context.createConfigurationContext(Configuration(context.resources.configuration)))
    private val main = Handler(Looper.getMainLooper())
    private val redraw = Runnable(::paint)
    private val changed: () -> Unit = ::paint
    private var dark = true
    private var watchedDark: Boolean? = null
    private var area: Rect? = null
    private var open = true

    init {
        Readings.listen(changed)
        Choices.listen(changed)
    }

    override fun show(
        dark: Boolean,
        area: Rect?,
    ) {
        if (watchedDark != dark) {
            watchedDark = dark
            Wiper.watch(context, place.key + width, surface, dark)
        }
        this.dark = dark
        this.area = area
        paint()
    }

    private fun paint() {
        if (!open) return
        main.removeCallbacks(redraw)
        val show = Choices.show(place)
        val now = System.currentTimeMillis()
        val next =
            onto { cv ->
                val look = show.look
                if (look == null) {
                    pictures.letter(cv, width, height, area, now)
                    now - now % Pictures.LETTER_MS + Pictures.LETTER_MS
                } else {
                    pictures.glucose(cv, width, height, area, place, look, dark, now / 1000)?.times(1000)
                }
            } ?: return
        main.postDelayed(redraw, (next - System.currentTimeMillis()).coerceIn(250, 60_000))
    }

    private fun <T> onto(draw: (Canvas) -> T): T? {
        if (!surface.isValid) return null
        val once = surface.copy()
        return try {
            val cv = once.lockCanvas(null)
            try {
                draw(cv)
            } finally {
                once.unlockCanvasAndPost(cv)
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "$place: the car took the surface back", e)
            null
        } finally {
            once.release()
        }
    }

    override fun close() {
        if (!open) return
        open = false
        main.removeCallbacks(redraw)
        Readings.forget(changed)
        Choices.forget(changed)
        Wiper.forget(place.key + width)
        val wiped = onto { it.drawColor(if (dark) Color.BLACK else Color.WHITE) } != null
        Log.i(TAG, "$place: closed, wiped: $wiped")
    }
}

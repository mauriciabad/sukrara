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
import app.mauri.sukrara.graph.stats.GlucosePoint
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

/** One immutable answer for both the phone preview and the Android Auto renderer. */
data class Frame(
    val points: List<GlucosePoint>,
    val config: GraphConfig,
    val mark: String,
    val notice: Int? = null,
)

/** Pictures for a car's surface, without one: the phone's page and the tests use them too. */
class Pictures(
    private val context: Context,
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
        frame: Frame = Readings.frame(nowS, inCar = false),
    ): Long? {
        val model = CardModel(frame.points, emptyList(), nowS, words)
        val free = area?.takeIf { !it.isEmpty }?.let(::RectF) ?: RectF(0f, 0f, w.toFloat(), h.toFloat())
        frame.notice?.let {
            cv.drawColor(if (dark) Color.BLACK else Color.WHITE)
            val text = context.getString(it)
            val paint =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (dark) Color.WHITE else Color.BLACK
                    textSize = minOf(free.width() / 12, free.height() / 6)
                    textAlign = Paint.Align.CENTER
                    textSize *= minOf(1f, 0.9f * free.width() / measureText(text))
                }
            cv.drawText(text, free.centerX(), free.centerY() - (paint.ascent() + paint.descent()) / 2, paint)
            return null
        }
        // The lab can explore the top inset. A live reading, unit and time stay inside the visible area.
        val button = if (BuildConfig.DEBUG && place == Place.CENTRE) free.top else 0f
        if (button > 0) free.top = 0f
        // behind the wheel black, as the dials around it
        val ground = if (place == Place.WHEEL && dark) Color.BLACK else null
        CarPane.draw(cv, w.toFloat(), h.toFloat(), free, button, model, frame.config, look, dark, ground, frame.mark)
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
    private val key = "${place.key}-${nextId++}"
    private val redraw = Runnable(::paint)
    private val changed: () -> Unit = ::paint
    private var dark = true
    private var watchedDark: Boolean? = null
    private var area: Rect? = null
    private var open = true

    private companion object {
        var nextId = 0L
    }

    private val needsReadings = place == Place.CENTRE || BuildConfig.DEBUG

    init {
        if (needsReadings) Readings.listen(changed)
        Choices.listen(changed)
    }

    override fun show(
        dark: Boolean,
        area: Rect?,
    ) {
        if (watchedDark != dark) {
            watchedDark = dark
            Wiper.watch(context, key, surface, dark)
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
        var next: Long? = null
        val posted =
            onto { cv ->
                val look = show.look
                next =
                    if (look == null) {
                        pictures.letter(cv, width, height, area, now)
                        now - now % Pictures.LETTER_MS + Pictures.LETTER_MS
                    } else {
                        pictures
                            .glucose(
                                cv,
                                width,
                                height,
                                area,
                                place,
                                look,
                                dark,
                                now / 1000,
                                Readings.frame(now / 1000, inCar = true),
                            )?.times(1000)
                    }
            }
        val delay = paintDelay(posted, next, System.currentTimeMillis()) ?: return
        main.postDelayed(redraw, delay)
    }

    private fun onto(draw: (Canvas) -> Unit): Boolean {
        if (!surface.isValid) return false
        return try {
            val once = surface.copy()
            try {
                val cv = once.lockCanvas(null)
                try {
                    draw(cv)
                } catch (e: RuntimeException) {
                    cv.drawColor(if (dark) Color.BLACK else Color.WHITE)
                    throw e
                } finally {
                    once.unlockCanvasAndPost(cv)
                }
                true
            } finally {
                once.release()
            }
        } catch (_: Exception) {
            false
        }
    }

    override fun close() {
        if (!open) return
        open = false
        main.removeCallbacks(redraw)
        if (needsReadings) Readings.forget(changed)
        Choices.forget(changed)
        Wiper.forget(key)
        val wiped = onto { it.drawColor(if (dark) Color.BLACK else Color.WHITE) }
        Log.i(TAG, "$place: closed, wiped: $wiped")
    }
}

// A failed clear needs its own retry. Revoking sharing can also stop the last source of callbacks.
internal fun paintDelay(posted: Boolean, next: Long?, now: Long): Long? =
    if (!posted) 500L else next?.let { (it - now).coerceIn(250, 60_000) }

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import kotlin.math.max

/** What of the glucose stands on a music cover ([GlucoseCover]); [key] = as a setting stores it. */
enum class CoverLook(
    val key: String,
    /** The most metrics it has room for. */
    val metrics: Int,
) {
    /** The number as wide as the cover; the arrow, the mini graph and the metrics around it. */
    NUMBER("number", 2),

    /** The mini graph under the number and its arrow, the metrics beside it: the default. */
    MINI("mini", 2),

    /** The app's graph with its own time shown instead of the mini graph. */
    GRAPH("graph", 2),

    /** Everything on the lower half; the cover's upper half stays as it is. */
    HALF("half", 1),

    /** The number and its arrow on a corner; most of the cover stays. */
    CORNER("corner", 0),
    ;

    companion object {
        /** A stored key; anything else is the default. */
        fun of(key: String?): CoverLook = entries.firstOrNull { it.key == key } ?: MINI
    }
}

/** The person's choices for the cover. */
data class CoverOptions(
    val look: CoverLook = CoverLook.MINI,
    /** How many of the person's metrics stand on it at most, main first (fewer where the look has less room). */
    val metrics: Int = 2,
    /** The mini graph's axis labels: where the range starts and ends, how long ago. Only on [CoverShape.WHOLE]. */
    val labels: Boolean = false,
)

/** Where the car shows the cover, which decides its form and what of it surely stays in view. */
enum class CoverShape(
    /** Its height over its width. */
    val aspect: Float,
    /** The part of its width that surely stays in view, from its left edge. */
    internal val left: Float,
    internal val right: Float,
    /** The same down its height. */
    internal val top: Float,
    internal val bottom: Float,
) {
    /** A square shown whole and at full strength: the full player, Android Auto's redesign, the instrument cluster. */
    WHOLE(1f, left = 0.03f, right = 0.97f, top = 0.02f, bottom = 0.98f),

    /**
     * A tall one for the older side card, which fills itself with it under a grey veil (about 27 % of the picture's
     * strength is left) and puts its title and buttons on the lower part. The number has a lighter tint of its range's
     * colour, and everything stands in the picture's middle square, in its upper 64 %.
     */
    TALL(700f / 410f, left = 0.03f, right = 0.97f, top = 0.21f, bottom = 0.59f),

    /**
     * A square for when it isn't known where the car takes it: everything stands in the middle 54 % of its width and in
     * its upper 62 %, in [TALL]'s colours, so the older card's crop and veil leave it whole too.
     */
    CROPPED(1f, left = 0.23f, right = 0.77f, top = 0.05f, bottom = 0.62f),
    ;

    /** The older card's veil may lie over it: lighter colours, on black. */
    internal val veiled: Boolean get() = this != WHOLE

    /** The picture's height, px, for a [width]. */
    fun height(width: Int): Int = Math.round(width * aspect)
}

/**
 * The glucose on a song's cover (#366, surface `music-cover`): the music card in the car shows the player's cover, so
 * Sukrara gives it this one. The value, its arrow, the metrics, the freshness steps and the colours are the card's
 * (`GlucoseCard`); here is only where each stands on a cover and how dark the cover gets under it.
 *
 * A cover always says its reading's clock time, a fresh one's too, as the *Graph only* widget does: a car may keep showing an
 * old picture, and then only the time tells.
 *
 * Pure and safe on any thread: nothing is kept between calls, and the returned bitmap is the caller's to keep or hand
 * over. Draw a new one at each reading and each song, and when [Freshness.nextChangeAt] says that an old reading looks
 * different. `RoundedFont.init` must have run once (the app's start does).
 */
object GlucoseCover {
    /** The width of a cover that is sharp in every place known so far, px (and a 140 dp card's at 5.7 px per dp). */
    const val WIDTH = 800

    /**
     * The cover [art] (the player's: null = none, any size and form, see-through or not; never changed) with [model]'s
     * glucose on it, [width] px wide and [CoverShape.height] tall, opaque. [config] = the person's graph settings (ranges,
     * unit, arrow, metrics, pump, time shown); [surface] = who shows it (the settings' preview names its own).
     */
    fun image(
        art: Bitmap?,
        model: CardModel,
        config: GraphConfig,
        options: CoverOptions = CoverOptions(),
        shape: CoverShape = CoverShape.WHOLE,
        width: Int = WIDTH,
        surface: CardSurface = CardSurface.MUSIC_COVER,
    ): Bitmap {
        val w = width.coerceAtLeast(MIN_WIDTH)
        val bmp = Bitmap.createBitmap(w, shape.height(w), Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp), w.toFloat(), bmp.height.toFloat(), art, model, config, options, shape, surface)
        return bmp
    }

    /**
     * The colour of [model]'s newest value by [config]'s ranges, for what the car draws around the cover (the play button);
     * null = there is none, or it is old: nothing in the car may look current then.
     */
    fun accent(
        model: CardModel,
        config: GraphConfig,
    ): Int? {
        val latest = model.latest ?: return null
        val sensor = SensorBadge.look(model.sensor, model.nowS, latest.t, model.words)
        val look = GlucoseCard.face(latest, model.nowS, sensor, CardSurface.MUSIC_COVER, config.unit, model.words.locale)
        return if (look.shown && !look.strike) GraphPalette.DARK.at(config.bands.sane(), latest.sgv) else null
    }

    /** [image] into a canvas of [w] × [h] px; returns what was laid out, in px of the whole cover. */
    internal fun draw(
        cv: Canvas,
        w: Float,
        h: Float,
        art: Bitmap?,
        model: CardModel,
        config: GraphConfig,
        options: CoverOptions,
        shape: CoverShape,
        surface: CardSurface,
    ): CardLayout {
        val picture = art?.let(::readable)
        drawArt(cv, picture, w, h)
        val face = CoverFace(cv, w, h, model, style(config, options), options, shape, surface)
        face.draw { shade -> darken(cv, picture, w, h, shade, if (shape.veiled) VEILED_GROUND else GROUND) }
        return face.rec.also { GlucoseCard.observer?.invoke(it) }
    }

    /**
     * The card style behind the cover: the app's own settings with the metrics the look has room for. What can't be read at a
     * glance or done something about while driving stays off: the pills, the range's word (its colour and place on the graph
     * say it), the last treatment, the treatments and extra lines on the graph, the sensor's time, the rings' laurels.
     */
    internal fun style(
        config: GraphConfig,
        options: CoverOptions,
    ): CardStyle {
        val graph =
            config.graphStyle(config.hours(GraphPlace.APP), GraphPlace.APP).copy(
                side = false,
                treatments = false,
                lines = emptyList(),
                pumpArea = false,
                pumpLine = emptySet(),
                pumpParts = emptySet(),
            )
        val card =
            CardStyle(
                graph = graph.takeIf { options.look == CoverLook.GRAPH },
                badge = false,
                rangeSaid = true,
                sensorTime = false,
                bands = config.bands,
                unit = config.unit,
                arrows = config.arrows,
                pumpShape = config.pump.shape,
                pumpScale = config.pump.scale,
                pumpModeNames = config.pump.modeNames,
            )
        val all = config.beside(card, GraphPlace.APP, shown = options.metrics.coerceIn(0, options.look.metrics))
        return all.copy(last = null, rings = all.rings.map { it.copy(marks = false) })
    }

    /** The parts the card itself draws on a [w] px wide [CoverShape.WHOLE] (an old value's, and the graph), and where. */
    internal fun cardBoxes(w: Float): List<Pair<CardPart, RectF>> = CoverFace.cardBoxes(w)

    /** The narrowest cover drawn, px: under it nothing on it can be read. */
    private const val MIN_WIDTH = 64

    /** What a missing cover, or the clear parts of one, are filled with: the card's own dark ground. */
    private val BLANK = GraphPalette.DARK.bg

    /**
     * The lightest the cover gets under the glucose, 0–255 per channel. [GROUND]: every range's colour, the dark red of very
     * low too, keeps 3:1 on it (WCAG 1.4.11). [VEILED_GROUND]: black, since every step of contrast counts under the older
     * card's grey veil, and nothing that dark of the cover would be seen through it.
     */
    private const val GROUND = 0x1F
    private const val VEILED_GROUND = 0x00

    /** How much black darkens a cover at least, and at most, so that some of it still shows. */
    private const val LEAST_DARK = 0.5f
    private const val MOST_DARK = 0.92f

    /**
     * [art] as a software canvas can draw it: one that lives in graphics memory is copied out; null = it is gone, or can't
     * be copied.
     */
    private fun readable(art: Bitmap): Bitmap? =
        when {
            art.isRecycled -> null
            art.config == Bitmap.Config.HARDWARE -> art.copy(Bitmap.Config.ARGB_8888, false)
            else -> art
        }

    /** [art] over the card's ground, filling [w] × [h] px from its middle. */
    private fun drawArt(
        cv: Canvas,
        art: Bitmap?,
        w: Float,
        h: Float,
    ) {
        cv.drawColor(BLANK)
        if (art == null) return
        val scale = max(w / art.width, h / art.height)
        val fill =
            Matrix().apply {
                setScale(scale, scale)
                postTranslate((w - art.width * scale) / 2, (h - art.height * scale) / 2)
            }
        cv.drawBitmap(art, fill, Paint(Paint.FILTER_BITMAP_FLAG))
    }

    /**
     * The cover made dark where the glucose stands ([shade]), its picture still there: black over it by how bright its
     * bright parts are, then what still shines (a moon on a night sky) held down to [ground] too.
     */
    private fun darken(
        cv: Canvas,
        art: Bitmap?,
        w: Float,
        h: Float,
        shade: CoverShade,
        ground: Int,
    ) {
        val light = brightness(art, w, h, shade)
        val dark = (1 - ground / max(light, 1f)).coerceIn(LEAST_DARK, MOST_DARK)
        val from = shade.top - shade.soft
        val to = shade.bottom + shade.soft
        val stops =
            floatArrayOf(0f, (shade.top - from) / (to - from), (shade.bottom - from) / (to - from), 1f)

        fun fill(
            edge: Int,
            inside: Int,
            blend: BlendMode,
        ) {
            val paint =
                Paint().apply {
                    shader = LinearGradient(0f, from, 0f, to, intArrayOf(edge, inside, inside, edge), stops, Shader.TileMode.CLAMP)
                    blendMode = blend
                }
            cv.drawRect(0f, 0f, w, h, paint)
        }
        fill(Color.TRANSPARENT, ColorUtils.setAlphaComponent(Color.BLACK, (255 * dark).toInt()), BlendMode.SRC_OVER)
        fill(Color.WHITE, Color.rgb(ground, ground, ground), BlendMode.DARKEN)
    }

    /** How bright the bright parts of the cover are (its 95th percentile, 0–255) in the rows of [shade], from a small copy. */
    private fun brightness(
        art: Bitmap?,
        w: Float,
        h: Float,
        shade: CoverShade,
    ): Float {
        val cols = SAMPLE
        val rows = Math.round(SAMPLE * h / w)
        val small = Bitmap.createBitmap(cols, rows, Bitmap.Config.ARGB_8888)
        drawArt(Canvas(small), art, cols.toFloat(), rows.toFloat())
        val px = IntArray(cols * rows)
        small.getPixels(px, 0, cols, 0, 0, cols, rows)
        small.recycle()
        val first = (shade.top / h * rows).toInt().coerceIn(0, rows - 1)
        val last = (shade.bottom / h * rows).toInt().coerceIn(first + 1, rows)
        val count = IntArray(256)
        for (i in first * cols until last * cols) {
            val c = px[i]
            count[(Color.red(c) * 30 + Color.green(c) * 59 + Color.blue(c) * 11) / 100]++
        }
        var left = ((last - first) * cols * 0.05f).toInt()
        var level = 255
        while (level > 0 && left >= count[level]) left -= count[level--]
        return level.toFloat()
    }

    /** The small copy's width, px. */
    private const val SAMPLE = 32
}

/** Where the cover gets dark: from [top] to [bottom] px, fading out over [soft] px past each. */
internal class CoverShade(
    val top: Float,
    val bottom: Float,
    val soft: Float,
)

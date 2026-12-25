// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.CoverSize
import java.time.Instant
import java.time.ZoneId

/** What the car shows for the person's choices ([cover]): what [GlucoseCover.image] takes. */
data class CarCover(
    val options: CoverOptions,
    val shape: CoverShape,
)

/** The form of the cover for *Fits wide screens*. [CoverShape.TALL] once it is known that the older card takes it (docs/58). */
private val WIDE = CoverShape.CROPPED

/** Needs the *Whole cover*: on the older card it would lie where that cuts the cover or writes over it. */
val CoverLook.wholeOnly: Boolean get() = this == CoverLook.HALF || this == CoverLook.CORNER

/**
 * THE one reading of Settings › Android Auto's choices: the car and the page's preview both draw this, so they can't differ.
 * A choice that the others leave no room for waits: with *Fits wide screens*, a [wholeOnly] look shows as the default one
 * and the axis labels stay off, as they do on every look but the mini graph.
 */
fun CarChoices.cover(config: GraphConfig): CarCover {
    val whole = size == CoverSize.WHOLE
    val chosen = CoverLook.of(look)
    val shown = if (whole || !chosen.wholeOnly) chosen else CoverLook.of(CarChoices.LOOK)
    return CarCover(
        CoverOptions(
            look = shown,
            metrics = (metrics ?: config.appMetrics).coerceIn(0, shown.metrics),
            // the other looks' mini graph is too low for them, and the page says so
            labels = axisLabels && whole && shown == CoverLook.MINI,
        ),
        if (whole) CoverShape.WHOLE else WIDE,
    )
}

/**
 * What stands behind the wheel, whatever the look on the card: on a cover some 2 cm wide the number has to be as large as it can. In the
 * card's own form, because Android Auto's card may show this picture too for a moment, and cut its sides (docs/58).
 */
fun CarCover.wheel(): CarCover = copy(options = CoverOptions(CoverLook.NUMBER, metrics = 0))

/**
 * The title of a song whose cover has a number behind the wheel (docs/58 "Behind the wheel"): *Van Gogh · 16:45 · 25 Dec 2026*. A car may
 * keep one picture for each title for good, so the reading's time alone would bring an old number back on another day.
 */
object WheelTitle {
    /** What the title gets for a reading at [t] (epoch s): another one each minute, also of another day or year. */
    fun stamp(t: Long): String {
        val year = Instant.ofEpochSecond(t).atZone(ZoneId.systemDefault()).year
        return ClockText.time(t) + BETWEEN + ClockText.dayLabel(t) + " " + year
    }

    /**
     * [song] with [stamp] after it. A long song's name is cut, never the stamp: a car that looks only at the beginning of a title would
     * take two for the same one.
     */
    fun of(
        song: String,
        stamp: String,
    ): String {
        val end = BETWEEN + stamp
        val room = MOST_BYTES - end.toByteArray().size
        if (song.toByteArray().size <= room) return song + end
        var cut = song
        while (cut.isNotEmpty() && (cut + CUT).toByteArray().size > room) cut = cut.substring(0, cut.offsetByCodePoints(cut.length, -1))
        return cut.trimEnd() + CUT + end
    }

    /** The longest such title, bytes in UTF-8: a guess, under the 64 that software often keeps for a text. Only short ones were tried. */
    const val MOST_BYTES = 60

    private const val BETWEEN = " · "
    private const val CUT = "…"
}

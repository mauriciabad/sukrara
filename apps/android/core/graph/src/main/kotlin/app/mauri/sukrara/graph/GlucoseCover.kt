// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap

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
) {
    /** A square shown whole and at full strength: the full player, Android Auto's redesign, the instrument cluster. */
    WHOLE(1f),

    /**
     * A tall one for the older side card, which fills itself with it under a grey veil (about 27 % of the picture's
     * strength is left) and puts its title and buttons on the lower part. The number is white, and everything stands in
     * the picture's middle square, in its upper 64 %.
     */
    TALL(700f / 410f),

    /**
     * A square for when it isn't known where the car takes it: everything stands in the middle 54 % of its width and in
     * its upper 62 %, white as [TALL]'s, so the older card's crop and veil leave it whole too.
     */
    CROPPED(1f),
    ;

    /** The picture's height, px, for a [width]. */
    fun height(width: Int): Int = Math.round(width * aspect)
}

/**
 * The glucose on a song's cover (#366, surface `music-cover`): the music card in the car shows the player's cover, so
 * Sukrara gives it this one. The value, its arrow, the metrics, the freshness steps and the colours are the card's
 * (`GlucoseCard`); here is only where each stands on a cover and how dark the cover gets under it.
 *
 * Pure and safe on any thread: nothing is kept between calls, and the returned bitmap is the caller's to keep or hand
 * over. Draw a new one at each reading and each song, and when [Freshness.nextChangeAt] says that an old reading looks
 * different. `RoundedFont.init` must have run once (the app's start does).
 */
object GlucoseCover {
    /** The width of a cover that is sharp in every place known so far, px. */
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
    ): Bitmap = TODO("#366: the drawing comes in the next commit")
}

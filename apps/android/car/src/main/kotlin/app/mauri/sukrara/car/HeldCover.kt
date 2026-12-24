// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

/**
 * The picture that the car's card holds, as far as it can be told: the last one whose address it opened. Pure.
 *
 * Android Auto opens a card's covers only while that card is in front. One that was swiped away keeps the last picture it loaded, and
 * shows it, in full colour, in the moment the driver swipes back, until the newest one is there (docs/58 "A card that was swiped
 * away"). So a glucose that the car holds, and a newer one that it doesn't open, mean two things: another card is in front, and an old
 * number waits behind it.
 */
internal data class HeldCover(
    /** All that the held picture shows besides the song; null = no glucose on it, or none opened yet. */
    private val held: Any? = null,
    /** The same of the one posted last. */
    private val newest: Any? = null,
    /** Since when the newest says something else than the held glucose, ms; null = it doesn't. */
    val behindMs: Long? = null,
    /** The music played then: the driver put another card in front, not a call that stopped the music. */
    val whilePlaying: Boolean = false,
) {
    /** A cover with [glucose] was posted. A song that changes alone makes no number old. */
    fun posted(
        glucose: Any?,
        nowMs: Long,
        playing: Boolean,
    ): HeldCover = copy(newest = glucose).since(behindMs ?: nowMs, if (behindMs == null) playing else whilePlaying)

    /** The car opened the cover with [glucose]. */
    fun opened(
        glucose: Any?,
        nowMs: Long,
        playing: Boolean,
    ): HeldCover = copy(held = glucose).since(nowMs, playing)

    /**
     * Another card is in front, and ours holds an old number. [starting] = the music starts now, which would bring ours to the front with
     * it: what is known by then has to do.
     */
    fun away(
        nowMs: Long,
        starting: Boolean = false,
    ): Boolean = behindMs != null && nowMs - behindMs >= if (starting) START_MS else AWAY_MS

    private fun since(
        ms: Long,
        playing: Boolean,
    ) = if (held == null || held == newest) copy(behindMs = null, whilePlaying = false) else copy(behindMs = ms, whilePlaying = playing)

    companion object {
        /** A card in front opened each cover within 1.5 s, on a very busy computer: after so long it isn't in front, ms. */
        const val AWAY_MS = 10_000L

        /** The same where it can't be waited for, ms. */
        const val START_MS = 3_000L
    }
}

/**
 * What happens once [HeldCover.away]. A release build knows only [Waits]; the other two are there for the bench to compare (a debug
 * build's `CAR --es away`), and go once it has decided.
 */
enum class AwayCard {
    /** Nothing, as before 24 December: swiped back, the old number stands until the new cover is there. */
    Stays,

    /** No card of ours until the music starts or resumes. */
    Gone,

    /**
     * A new one behind the driver's: it holds no picture, and says "paused" so that it stays there, until the car shows that it is
     * looked at.
     */
    Waits,
}

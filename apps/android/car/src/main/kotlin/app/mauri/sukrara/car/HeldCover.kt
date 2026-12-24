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
    /** In a call then, which has the car's screen: no choice of the driver's. */
    val inCall: Boolean = false,
) {
    /** A cover with [glucose] was posted. A song that changes alone makes no number old. */
    fun posted(
        glucose: Any?,
        nowMs: Long,
        inCall: Boolean = false,
    ): HeldCover = copy(newest = glucose).since(behindMs ?: nowMs, if (behindMs == null) inCall else this.inCall)

    /** The car opened the cover with [glucose]. */
    fun opened(
        glucose: Any?,
        nowMs: Long,
        inCall: Boolean = false,
    ): HeldCover = copy(held = glucose).since(nowMs, inCall)

    /**
     * The music starts now, which would bring ours to the front: with an old number, as far as can be told by then. Without a start there
     * is time until [AWAY_MS].
     */
    fun oldAtStart(nowMs: Long): Boolean = behindMs != null && nowMs - behindMs >= START_MS

    private fun since(
        ms: Long,
        inCall: Boolean,
    ) = if (held == null || held == newest) copy(behindMs = null, inCall = false) else copy(behindMs = ms, inCall = inCall)

    companion object {
        /**
         * A card in front opened each cover within 2.5 s, on a very busy computer: one that hasn't for so long isn't in front, ms. Counted
         * from [behindMs].
         */
        const val AWAY_MS = 10_000L

        /** The same where it can't be waited for, ms. */
        const val START_MS = 5_000L
    }
}

/**
 * What happens to a card that holds an old number behind another one ([HeldCover]). A release build knows only [Waits]; the other two
 * are there for the bench to compare (a debug build's `CAR --es away`), and go once it has decided.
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

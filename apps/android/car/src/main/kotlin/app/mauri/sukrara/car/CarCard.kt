// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.media.session.PlaybackState

/** Everything that decides what Sukrara has on the car's screen. */
data class CarInputs(
    /** *Glucose in the car* is on. */
    val on: Boolean,
    /** Android Auto shows on a car's screen now. */
    val connected: Boolean,
    /** The monitoring service runs: without it nothing would bring the next reading. */
    val monitoring: Boolean,
    /** Notification access: what plays can be seen and its buttons passed on. */
    val access: Boolean,
    /** *Sukrara's card*, for when there is no music, is on, and it costs the headphones' *play* nothing ([MusicWatch.wakes]). */
    val ownCard: Boolean,
    val music: Music?,
    /** Where a glucose value may go in this car ([CarFaces]). */
    val faces: Faces,
    /** The parked check shows a letter now, which needs no permission of [faces]: it is no value. */
    val checking: Boolean = false,
)

/** Sukrara's card in the car. Pure: [of] is the only place that decides it. */
sealed interface CarCard {
    /** No media session at all: the car shows the music app's own card, as if Sukrara weren't there. */
    data object None : CarCard

    /** Sukrara's own, without music. */
    data object Own : CarCard

    /** The music's card again, with the glucose on its cover. */
    data class OnMusic(
        val music: Music,
    ) : CarCard

    companion object {
        fun of(i: CarInputs): CarCard =
            when {
                !i.on || !i.connected || !i.monitoring -> None

                // a card without glucose is worth nothing, and would only stand between the driver and the music
                !i.checking && i.faces.address == Face.Plain && i.faces.bitmap == Face.Plain -> None

                i.access && i.music != null -> OnMusic(i.music)

                i.ownCard -> Own

                else -> None
            }
    }
}

/**
 * What our session says after the music's said [Play]. Android Auto puts the card that started last in front and gives the wheel's
 * keys to it, so ours has to start after the music's, each time.
 */
object PlayPosts {
    /**
     * The states to post, in this order. [posted] = the last one we posted and [of] the session it was of (null = none yet).
     * Going from one music app that plays to another, ours says "paused" first: without it ours never starts again, and the new
     * app's card would stay in front.
     */
    fun after(
        posted: Play?,
        of: Any?,
        session: Any,
        now: Play,
    ): List<Play> =
        if (posted?.active == true && now.active && of != session) {
            listOf(now.copy(state = PlaybackState.STATE_PAUSED, speed = 0f), now)
        } else {
            listOf(now)
        }
}

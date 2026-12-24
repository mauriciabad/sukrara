// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.graphics.Bitmap
import android.media.session.PlaybackState

/** What the music app says that plays, as its media session has it (docs/58 "What our session says"). */
data class Music(
    /** Its session's token: another session of the same app is other music. */
    val session: Any,
    val app: String,
    val song: Song,
    val play: Play,
    /** Its own buttons (like, shuffle…) that have a picture of ours; one we would have to guess is left out. */
    val buttons: List<MusicButton> = emptyList(),
)

/** What identifies a song for the car, copied word for word: a glucose value never goes in here. */
data class Song(
    val title: String,
    val artist: String?,
    val album: String?,
    val durationMs: Long,
    /** The song's own cover; null = it gave none, or only an address on the internet (Sukrara never loads one). */
    val cover: Bitmap?,
)

data class MusicButton(
    /** The other session's own action, sent back as it came. */
    val action: String,
    val name: String,
    /** One of our drawables. */
    val icon: Int,
)

/** A playback state, passed on as it is: [state] is one of [PlaybackState]'s, [atMs] counts as `elapsedRealtime`. */
data class Play(
    val state: Int,
    val positionMs: Long,
    val speed: Float,
    val atMs: Long,
    /** Only what we can pass on ([FORWARDED]). */
    val actions: Long,
) {
    /** It plays, or is about to (between two songs, loading). */
    val active: Boolean get() = state in ACTIVE

    companion object {
        /** What the car's buttons may ask of the other session through ours. Searching and browsing aren't among them. */
        const val FORWARDED =
            PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_STOP or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND or PlaybackState.ACTION_SEEK_TO

        private val ACTIVE =
            setOf(
                PlaybackState.STATE_PLAYING,
                PlaybackState.STATE_BUFFERING,
                PlaybackState.STATE_CONNECTING,
                PlaybackState.STATE_FAST_FORWARDING,
                PlaybackState.STATE_REWINDING,
                PlaybackState.STATE_SKIPPING_TO_NEXT,
                PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
                PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM,
            )

        /** Sukrara's own card: never "playing", so it never takes the wheel's keys from the music. */
        val OWN =
            Play(PlaybackState.STATE_PAUSED, 0, 0f, 0, PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_PAUSE)
    }
}

/** Another app's media session, as far as choosing one needs it. Sukrara's own are never in the list. */
data class Candidate(
    val session: Any,
    val app: String,
    val active: Boolean,
    val hasTitle: Boolean,
    /** It plays on this phone, not on a speaker it casts to. */
    val local: Boolean,
)

/** Which session is the music. Pure. */
object MusicChoice {
    /**
     * [keys] = the session Android gives the media keys to: the app that last made a sound
     * (`MediaSessionManager.getMediaKeyEventSession`). It decides, because an app can say "playing" in silence: another glucose
     * app's card, or a lyrics app that mirrors us as we would mirror it. [shown] = the one on the card now.
     */
    fun of(
        all: List<Candidate>,
        keys: Any?,
        shown: Any?,
    ): Candidate? {
        val usable = all.filter { it.hasTitle && it.local }
        val anyActive = usable.any { it.active }
        return usable.firstOrNull { it.session == keys }
            ?: usable.firstOrNull { it.session == shown && (it.active || !anyActive) }
            ?: usable.firstOrNull { it.active }
            ?: usable.firstOrNull()
    }
}

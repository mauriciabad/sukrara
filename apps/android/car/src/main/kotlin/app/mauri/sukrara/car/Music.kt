// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.app.PendingIntent
import android.graphics.Bitmap
import android.media.session.PlaybackState

/** What the music app says that plays, as its media session has it (docs/58 "What our session says"). */
data class Music(
    /** Its session's token: another session of the same app is other music. */
    val session: Any,
    val app: String,
    val song: Song,
    val play: Play,
    /** The way to it for a media key once nobody has a session ([CardSession.open]); null = it has none that Sukrara could name. */
    val keys: PendingIntent? = null,
)

/**
 * What identifies a song for the car, copied word for word: a glucose value never goes in here. Only on its way out does a title get the
 * time and date of a number behind the wheel ([CarPictures.stamp]). Two songs with the same words and another [Bitmap] object are
 * different here; [SessionWatch] doesn't pass one on that looks the same.
 */
data class Song(
    val title: String,
    val artist: String?,
    val album: String?,
    val durationMs: Long,
    /**
     * The song's own cover; null = it gave none, or only an address: Sukrara loads nothing from the internet, and Android hides
     * most other apps' files from it.
     */
    val cover: Bitmap?,
    /** No [cover], but an address of one: many apps say a new song so, and give the picture itself a moment later. */
    val coverComes: Boolean = false,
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
    /** The app's own buttons (like, shuffle…) that have a picture of ours; one we would have to guess is left out. */
    val buttons: List<MusicButton> = emptyList(),
) {
    /** It plays, or is about to (between two songs, loading). */
    val active: Boolean get() = state in ACTIVE

    /** The same, said at [nowMs] (`elapsedRealtime`): where it is by then. */
    fun saidAt(nowMs: Long): Play {
        val since = if (active) ((nowMs - atMs) * speed).toLong() else 0
        return copy(positionMs = (positionMs + since).coerceAtLeast(0), atMs = nowMs)
    }

    /** Paused where it is at [nowMs]: the music app went without a word. */
    fun paused(nowMs: Long): Play = saidAt(nowMs).copy(state = PlaybackState.STATE_PAUSED, speed = 0f)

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
) {
    /** A car could show it. A call's session has no title. */
    val usable: Boolean get() = hasTitle && local
}

/** Which session is the music. Pure. */
object MusicChoice {
    /**
     * [keys] = the session Android gives the media keys to: the app that last made a sound
     * (`MediaSessionManager.getMediaKeyEventSession`). It decides, because an app can say "playing" in silence: another glucose
     * app's card, or a lyrics app that mirrors us as we would mirror it. While Android gives them to a call or, after Sukrara's own
     * alarm, to Sukrara, [keys] stays the music app that had them last. [shown] = the one on the card now: while it plays it
     * stays, also when it says no title for a while (a radio between two songs), or its buttons would go with the title.
     */
    fun of(
        all: List<Candidate>,
        keys: Any?,
        shown: Any?,
    ): Candidate? {
        val usable = all.filter { it.usable || (it.session == shown && it.active && it.local) }
        val anyActive = usable.any { it.active }
        return usable.firstOrNull { it.session == keys }
            ?: usable.firstOrNull { it.session == shown && (it.active || !anyActive) }
            ?: usable.firstOrNull { it.active }
            ?: usable.firstOrNull()
    }
}

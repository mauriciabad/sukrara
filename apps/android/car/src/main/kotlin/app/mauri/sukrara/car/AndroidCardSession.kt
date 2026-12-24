// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.SystemClock
import android.view.KeyEvent
import app.mauri.sukrara.core.model.Survived

/**
 * [CardSession] with the framework's own `MediaSession`: every state goes out exactly as it is posted, and there is no service, no
 * notification and nothing to browse. On [handler]'s thread, the car's. [gone] = the session ended.
 */
internal class AndroidCardSession(
    private val context: Context,
    private val handler: Handler,
    private val shelf: CoverShelf,
    private val gone: () -> Unit,
) : CardSession {
    private var session: MediaSession? = null
    private var song: Song? = null
    private var play: Play? = null

    /** The buttons' way now: a session that is opened again during its goodbye gets the new drive's. */
    private var remote: MusicRemote? = null
    private val end =
        Runnable {
            val s = session
            session = null
            song = null
            play = null
            s?.let(::release)
        }

    @Suppress("DEPRECATION") // the one that replaced it names only Sukrara's own receivers
    override fun open(
        tap: PendingIntent?,
        keys: PendingIntent?,
        remote: MusicRemote,
    ) {
        handler.removeCallbacks(end)
        this.remote = remote
        val s = session ?: MediaSession(context, TAG).also { it.setCallback(Buttons(), handler) }
        session = s
        // first: Android may give this session the media keys, and remember its way, from the moment it is there
        s.setMediaButtonReceiver(keys)
        s.setSessionActivity(tap)
    }

    override fun post(play: Play) {
        val s = session ?: return
        this.play = play
        s.setPlaybackState(stateOf(play))
        show(s)
    }

    override fun post(
        song: Song,
        pictures: CarPictures,
    ) {
        val s = session ?: return
        this.song = song
        s.setMetadata(metadataOf(song, pictures))
        show(s)
    }

    /** Android Auto puts a card in front as it starts: never one without its song. */
    private fun show(s: MediaSession) {
        if (!s.isActive && song != null && play != null) s.isActive = true
    }

    override fun close() {
        if (session == null) return
        // first: it ends whatever fails below
        handler.removeCallbacks(end)
        handler.postDelayed(end, CardSession.GOODBYE_MS)
        play?.let { post(it.paused(SystemClock.elapsedRealtime())) }
        song?.let { post(it, plainPictures(it, shelf)) }
    }

    override fun leave() {
        val old = session ?: return
        // first: it ends whatever fails below
        handler.removeCallbacks(end)
        handler.postDelayed({ release(old) }, CardSession.GOODBYE_MS)
        val last = song
        session = null
        song = null
        play = null
        last?.let { old.setMetadata(metadataOf(it, plainPictures(it, shelf))) }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun release(old: MediaSession) {
        try {
            old.isActive = false
            old.release()
        } catch (e: Throwable) {
            Survived.report("car session", e)
        }
        // after leave() another one may stand by now, with its own pictures and the same way for its buttons
        if (session != null) return
        remote = null
        gone()
    }

    /**
     * What the car presses. Each goes to the music; what the music then says changes our card, never the press. Nothing here
     * reaches Sukrara's alerts: a car answers none (contracts/alerts/SPEC.md §4).
     */
    private inner class Buttons : MediaSession.Callback() {
        /** Handed on as it came, so that a double press means what the music app says. */
        override fun onMediaButtonEvent(intent: Intent): Boolean {
            val key = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java) ?: return false
            send(CarCommand.Key(key))
            return true
        }

        override fun onPlay() = send(CarCommand.Play)

        override fun onPause() = send(CarCommand.Pause)

        override fun onStop() = send(CarCommand.Stop)

        override fun onSkipToNext() = send(CarCommand.Next)

        override fun onSkipToPrevious() = send(CarCommand.Previous)

        override fun onFastForward() = send(CarCommand.Forward)

        override fun onRewind() = send(CarCommand.Back)

        override fun onSeekTo(pos: Long) = send(CarCommand.SeekTo(pos))

        override fun onCustomAction(
            action: String,
            extras: Bundle?,
        ) = send(CarCommand.Button(action))

        @Suppress("TooGenericExceptionCaught")
        private fun send(command: CarCommand) {
            try {
                remote?.send(command)
            } catch (e: Throwable) {
                Survived.report("car buttons", e)
            }
        }
    }

    internal companion object {
        /** The session's name in `dumpsys media_session`. */
        const val TAG = "SukraraCar"

        /** `androidx.car.app.mediaextensions.MetadataExtras`: the play button's and the progress's colour, by day and by night. */
        const val ACCENT = "androidx.car.app.mediaextensions.KEY_MEDIA_ACCENT_COLOR"
        const val ACCENT_DARK = "androidx.car.app.mediaextensions.KEY_MEDIA_ACCENT_COLOR_DARK"

        /** Where Android Auto may look for a picture's address: media3 fills the same three. */
        val ADDRESSES =
            listOf(
                MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI,
                MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
                MediaMetadata.METADATA_KEY_ART_URI,
            )

        /** Where a car may look for the picture itself. */
        val BITMAPS = listOf(MediaMetadata.METADATA_KEY_DISPLAY_ICON, MediaMetadata.METADATA_KEY_ALBUM_ART)

        fun metadataOf(
            song: Song,
            pictures: CarPictures,
        ): MediaMetadata =
            MediaMetadata
                .Builder()
                .apply {
                    putString(MediaMetadata.METADATA_KEY_TITLE, song.title)
                    song.artist?.let { putString(MediaMetadata.METADATA_KEY_ARTIST, it) }
                    song.album?.let { putString(MediaMetadata.METADATA_KEY_ALBUM, it) }
                    if (song.durationMs > 0) putLong(MediaMetadata.METADATA_KEY_DURATION, song.durationMs)
                    ADDRESSES.forEach { putString(it, pictures.address.toString()) }
                    BITMAPS.forEach { putBitmap(it, pictures.bitmap) }
                    pictures.accent?.let { c ->
                        // the same in both: the colour says the range, and by day it lies on the same dark button
                        putLong(ACCENT, c.toLong() and 0xFFFFFFFFL)
                        putLong(ACCENT_DARK, c.toLong() and 0xFFFFFFFFL)
                    }
                }.build()

        fun stateOf(play: Play): PlaybackState =
            PlaybackState
                .Builder()
                .setState(play.state, play.positionMs, play.speed, play.atMs)
                .setActions(play.actions)
                .apply { play.buttons.forEach { addCustomAction(PlaybackState.CustomAction.Builder(it.action, it.name, it.icon).build()) } }
                .build()
    }
}

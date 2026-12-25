// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.SystemClock
import android.view.KeyEvent
import app.mauri.sukrara.core.model.Survived
import java.util.concurrent.Executor

/** The music app that played last, from one drive to the next, in memory only: what plays is never stored. */
internal class LastMusic {
    var app: String? = null
}

/**
 * The music on this phone ([MusicWatch]) and its buttons ([MusicRemote]), through the media sessions that Sukrara's notification
 * access lets it see. Everything runs on [handler]'s thread, the car's: a state goes from the music's callback to our session in the
 * order it was said.
 *
 * Commands go to the music on the card, never to "whoever gets the media keys now": after Sukrara's own alarm that may be Sukrara
 * itself (#372), and in a call it is the call.
 */
internal class SessionWatch(
    private val context: Context,
    private val access: MusicAccess,
    private val handler: Handler,
    private val last: LastMusic,
    private val log: (String) -> Unit,
) : MusicWatch,
    MusicRemote {
    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private var listener: MusicWatch.Listener? = null

    /** The other apps' sessions, the most recent first. */
    private var heard = emptyList<Heard>()

    /** The one on the card. */
    private var shown: Heard? = null

    /** The one that was on it until just now and still has its session: the buttons are its for the seconds the card waits. */
    private var leaving: Heard? = null

    /** The one on it as [stop] came: our card says goodbye for some seconds more, and its buttons are this one's until it ends. */
    private var parting: Heard? = null

    /** The music app that had the media keys last ([MusicChoice.of]). */
    private var keys: MediaSession.Token? = null

    private val changed = MediaSessionManager.OnActiveSessionsChangedListener { safely { hear(it.orEmpty()) } }
    private val keysChanged = MediaSessionManager.OnMediaKeyEventSessionChangedListener { _, _ -> safely(::choose) }
    private val onThread = Executor { handler.post(it) }
    private val gone =
        Runnable {
            leaving = null
            safely { listener?.music(null) }
        }

    override fun start(listener: MusicWatch.Listener): Boolean {
        try {
            sessions.addOnActiveSessionsChangedListener(changed, access.listener, handler)
            sessions.addOnMediaKeyEventSessionChangedListener(onThread, keysChanged)
            this.listener = listener
            parting = null
            hear(sessions.getActiveSessions(access.listener))
        } catch (e: SecurityException) {
            // taken away since it was asked for
            log("no access to the music")
            stop()
            return false
        }
        if (shown == null) listener.music(null)
        return true
    }

    override fun stop() {
        listener = null
        handler.removeCallbacks(gone)
        sessions.removeOnActiveSessionsChangedListener(changed)
        sessions.removeOnMediaKeyEventSessionChangedListener(keysChanged)
        heard.forEach(Heard::leave)
        parting = music() ?: parting
        heard = emptyList()
        shown = null
        leaving = null
        keys = null
    }

    private fun hear(active: List<MediaController>) {
        if (listener == null) return
        val theirs = active.filter { it.packageName != context.packageName }
        val before = heard.associateBy { it.session }
        val now = theirs.map { before[it.sessionToken] ?: Heard(it) }
        (heard - now.toSet()).forEach(Heard::leave)
        heard = now
        choose()
    }

    private fun choose() {
        val to = listener ?: return
        // while Android gives them to a call or to Sukrara's own alarm, they stay the music's
        val all = heard.map(Heard::candidate)
        keyed()?.let { k -> if (all.any { it.session == k && it.usable }) keys = k }
        val pick = MusicChoice.of(all, keys, shown?.session)
        val now = heard.firstOrNull { it.session == pick?.session }
        val was = shown
        if (now === was) return
        shown = now
        leaving = null
        handler.removeCallbacks(gone)
        if (now != null) {
            last.app = now.controller.packageName
            now.music()?.let(to::music)
            return
        }
        leaving = was
        // it ended while it played: it can't say "paused" any more, and ours must not go on alone
        if (was != null && was !in heard) was.play.takeIf { it.active }?.let { to.play(it.paused(SystemClock.elapsedRealtime())) }
        handler.postDelayed(gone, MusicWatch.LINGER_MS)
    }

    private fun keyed(): MediaSession.Token? =
        try {
            sessions.mediaKeyEventSession
        } catch (e: SecurityException) {
            null
        }

    private fun music() = shown ?: leaving?.takeIf { it in heard }

    override fun send(command: CarCommand) {
        val music = music() ?: parting ?: return wake(command)
        val c = music.controller
        val t = c.transportControls
        when (command) {
            is CarCommand.Key -> c.dispatchMediaButtonEvent(command.event)
            CarCommand.Play -> t.play()
            CarCommand.Pause -> t.pause()
            CarCommand.Stop -> t.stop()
            CarCommand.Next -> t.skipToNext()
            CarCommand.Previous -> t.skipToPrevious()
            CarCommand.Forward -> t.fastForward()
            CarCommand.Back -> t.rewind()
            is CarCommand.SeekTo -> t.seekTo(command.ms)
            is CarCommand.Button -> music.custom(command.action)?.let { t.sendCustomAction(it, it.extras) }
        }
    }

    /** No music on the card: *play* wakes the app Android would give the key to, unless that is a call or Sukrara. */
    private fun wake(command: CarCommand) {
        val events =
            when (command) {
                CarCommand.Play -> listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).map { KeyEvent(it, KeyEvent.KEYCODE_MEDIA_PLAY) }
                is CarCommand.Key -> listOf(command.event).filter { it.keyCode in PLAYS }
                else -> emptyList()
            }
        if (events.isEmpty()) return
        // it can't be told: the key could come back here without end
        val to = keysPackage().orEmpty()
        if (to.isEmpty() || to == context.packageName || inCall()) {
            log("play goes nowhere: no music app has the keys")
            return
        }
        events.forEach(audio::dispatchMediaKeyEvent)
    }

    /** As the alerts ask it (`:monitor`'s `AndroidRingPhone.inCall`): some apps leave the phone in that mode without a call. */
    private fun inCall(): Boolean =
        when (audio.mode) {
            AudioManager.MODE_NORMAL -> false
            AudioManager.MODE_IN_COMMUNICATION -> talking()
            else -> true
        }

    private fun talking() =
        audio.activeRecordingConfigurations.isNotEmpty() ||
            audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_VOICE_COMMUNICATION }

    /** Who Android gives a media key to now, or would wake with it; "" = nobody, null = no access. */
    private fun keysPackage(): String? =
        try {
            sessions.mediaKeyEventSessionPackageName
        } catch (e: SecurityException) {
            null
        }

    override fun wakes(): KeyWay? {
        val to = keysPackage() ?: return null
        if (to.isEmpty()) return KeyWay(null)
        // Sukrara itself, after its own alarm: the music app from before is the one to give them back to
        if (to == context.packageName) return last.app?.let(::keysOf)?.let(::KeyWay)
        // a call has them now, or an app without a way: no session of ours
        val keys = keysOf(to) ?: return null
        last.app = to
        return KeyWay(keys)
    }

    /**
     * What wakes [app] with a media key: its own receiver, the one Android's media libraries declare. Mutable, because Android puts
     * the key in; it names the one receiver it goes to. Null = it has none that another app may name.
     */
    private fun keysOf(app: String): PendingIntent? {
        val press = Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(app)
        val receiver =
            context.packageManager
                .queryBroadcastReceivers(press, PackageManager.ResolveInfoFlags.of(0))
                .firstOrNull { it.activityInfo.exported && it.activityInfo.permission == null }
                ?.activityInfo ?: return null
        val named = Intent(Intent.ACTION_MEDIA_BUTTON).setComponent(ComponentName(receiver.packageName, receiver.name))
        return PendingIntent.getBroadcast(context, 0, named, PendingIntent.FLAG_MUTABLE)
    }

    /** One other app's session. */
    private inner class Heard(
        val controller: MediaController,
    ) : MediaController.Callback() {
        val session: MediaSession.Token = controller.sessionToken
        private var local = true

        /** The last song it named, also while it names none ([titled]). */
        private var song: Song? = null
        private var titled = false
        private var custom = emptyList<PlaybackState.CustomAction>()
        var play: Play = NOTHING
            private set

        init {
            // first: what it says from here on is heard, also while it is read
            controller.registerCallback(this, handler)
            read(controller.playbackState)
            song = songOf(controller.metadata)
            titled = song != null
            local = isLocal(controller.playbackInfo)
        }

        fun leave() = controller.unregisterCallback(this)

        fun candidate() = Candidate(session, controller.packageName, play.active, titled, local)

        fun music(): Music? {
            val app = controller.packageName
            return song?.let { Music(session, app, it, play, keysOf(app)) }
        }

        fun custom(action: String) = custom.firstOrNull { it.action == action }

        override fun onPlaybackStateChanged(state: PlaybackState?) =
            safely {
                read(state)
                if (this === shown) listener?.play(play)
                choose()
            }

        override fun onMetadataChanged(metadata: MediaMetadata?) =
            safely {
                val now = songOf(metadata)
                titled = now != null
                if (now != null && !now.looksAs(song)) {
                    song = now
                    if (this === shown) listener?.song(now)
                }
                choose()
            }

        override fun onAudioInfoChanged(info: MediaController.PlaybackInfo) =
            safely {
                local = isLocal(info)
                choose()
            }

        override fun onSessionDestroyed() =
            safely {
                leave()
                heard = heard - this
                choose()
            }

        private fun read(state: PlaybackState?) {
            custom = state?.customActions.orEmpty()
            play = state?.let(::playOf) ?: NOTHING
        }
    }

    /** Nothing that fails here may end the process: the alerts ring in it. */
    @Suppress("TooGenericExceptionCaught")
    private inline fun safely(work: () -> Unit) {
        try {
            work()
        } catch (e: Throwable) {
            Survived.report("car music", e)
        }
    }

    private companion object {
        /** A session that has said nothing yet. */
        val NOTHING = Play(PlaybackState.STATE_PAUSED, 0, 0f, 0, 0)

        /** The keys that mean *play* where nothing plays. */
        val PLAYS = setOf(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK)

        fun isLocal(info: MediaController.PlaybackInfo?) = info?.playbackType != MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE
    }
}

/**
 * [state] for our session. What isn't playing is "paused" there: a stopped or failed player would take our card away or put an error
 * on it, and *play* still asks the music app.
 */
internal fun playOf(state: PlaybackState): Play {
    val active = Play(state.state, 0, 0f, 0, 0).active
    val own = state.customActions.orEmpty()
    val buttons = MusicButtons.of(own)
    return Play(
        state = if (active) state.state else PlaybackState.STATE_PAUSED,
        positionMs = state.position,
        speed = if (active) state.playbackSpeed else 0f,
        atMs = state.lastPositionUpdateTime.takeIf { it > 0 } ?: SystemClock.elapsedRealtime(),
        actions = (state.actions and Play.FORWARDED).let { if (own.isNotEmpty() && buttons.isEmpty()) skipping(it) else it },
        buttons = buttons,
    )
}

/**
 * [actions] of an app whose own buttons all stay behind. Android Auto draws 10 s back and forward in place of previous and next on a card
 * that can be moved in and has no button of its own (seen in a real car, #403), so Spotify's songs couldn't be skipped on ours, as they
 * can on its own. Without the moving they can. What can't be skipped, as some podcasts, keeps the 10 s.
 */
private fun skipping(actions: Long): Long {
    val skips = PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
    return if (actions and skips != 0L) actions and PlaybackState.ACTION_SEEK_TO.inv() else actions
}

/** What [metadata] says of a song, word for word; null = no title, so nothing a car could show. */
internal fun songOf(metadata: MediaMetadata?): Song? {
    metadata ?: return null

    fun text(vararg keys: String) = keys.firstNotNullOfOrNull { k -> metadata.getText(k)?.toString()?.takeIf(String::isNotBlank) }
    val title = text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE) ?: return null
    val covers = listOf(MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON)
    val cover = covers.firstNotNullOfOrNull(metadata::getBitmap)
    val addresses =
        listOf(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
    return Song(
        title = title,
        artist =
            text(
                MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE,
                MediaMetadata.METADATA_KEY_ARTIST,
                MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
            ),
        album = text(MediaMetadata.METADATA_KEY_ALBUM),
        durationMs = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION),
        cover = cover,
        coverComes = cover == null && addresses.any { !metadata.getString(it).isNullOrBlank() },
    )
}

/** The same words and a cover with the same pixels: apps say the same song again and again, each time with a new copy of its cover. */
private fun Song.looksAs(other: Song?): Boolean =
    other != null && copy(cover = null) == other.copy(cover = null) && same(cover, other.cover)

private fun same(
    a: Bitmap?,
    b: Bitmap?,
) = a === b || (a != null && b != null && a.sameAs(b))

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto

import android.content.ComponentName
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.util.Log

/**
 * Experiment 4: watches the other apps' media sessions (a notification listener may) and gives the one that plays to
 * [Cards]. It never reads the notifications themselves.
 */
class Mirror : NotificationListenerService() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var sessions: MediaSessionManager
    private var controllers = emptyList<MediaController>()
    private var current: MediaController? = null

    private val callback =
        object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) = pick()

            override fun onMetadataChanged(metadata: MediaMetadata?) = pick()

            override fun onSessionDestroyed() = watch(null)
        }
    private val changed = MediaSessionManager.OnActiveSessionsChangedListener { watch(it) }

    private val me get() = ComponentName(this, Mirror::class.java)

    override fun onListenerConnected() {
        sessions = getSystemService(MediaSessionManager::class.java)
        sessions.addOnActiveSessionsChangedListener(changed, me, main)
        watch(null)
        live = this
        Log.i(TAG, "mirror: connected")
    }

    /** What only an app with notification access can know (#372): another listener's mute, and whether a post was heard. */
    override fun onListenerHintsChanged(hints: Int) {
        Log.i(TAG, "listener hints=$hints (2 = notifications make no sound)")
    }

    override fun onNotificationRankingUpdate(rankingMap: RankingMap) {
        val r = Ranking()
        rankingMap.orderedKeys.filter { "dev.spike.auto|" in it || "app.mauri.sukrara|" in it }.forEach { k ->
            if (rankingMap.getRanking(k, r) && heard.put(k, r.lastAudiblyAlertedMillis) != r.lastAudiblyAlertedMillis) {
                Log.i(TAG, "last heard $k: ${r.lastAudiblyAlertedMillis}")
            }
        }
    }

    private val heard = HashMap<String, Long>()

    override fun onListenerDisconnected() {
        if (live === this) live = null
        if (!::sessions.isInitialized) return
        sessions.removeOnActiveSessionsChangedListener(changed)
        controllers.forEach { it.unregisterCallback(callback) }
        controllers = emptyList()
        current = null
        Cards.mirrored = null
    }

    private fun watch(list: List<MediaController>?) {
        controllers.forEach { it.unregisterCallback(callback) }
        controllers = (list ?: sessions.getActiveSessions(me)).filter { it.packageName != packageName }
        controllers.forEach { it.registerCallback(callback, main) }
        pick()
    }

    /** The one that plays; else the one shown so far; else the most recent. */
    private fun pick() {
        val was = current
        val now =
            controllers.find { it.playbackState?.isActive == true }
                ?: controllers.find { it.sessionToken == was?.sessionToken }
                ?: controllers.firstOrNull()
        current = now
        if (now?.sessionToken != was?.sessionToken) Log.i(TAG, "mirror: ${now?.packageName}")
        Cards.mirrored = now?.let(::read)
    }

    private fun read(c: MediaController): Cards.Mirrored {
        val m = c.metadata
        val st = c.playbackState
        val playing = st?.isActive == true
        val actions = st?.actions ?: 0
        val speed = st?.playbackSpeed?.takeIf { it > 0 } ?: 1f
        val since = if (playing) ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * speed).toLong() else 0

        fun text(vararg keys: String) = keys.firstNotNullOfOrNull { k -> m?.getText(k)?.toString()?.takeIf { it.isNotBlank() } }

        fun art(vararg keys: String): Bitmap? = keys.firstNotNullOfOrNull { k -> m?.getBitmap(k) }
        val content =
            Content(
                title = text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE) ?: "Unknown",
                subtitle =
                    text(
                        MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE,
                        MediaMetadata.METADATA_KEY_ARTIST,
                        MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
                    ) ?: "",
                album = text(MediaMetadata.METADATA_KEY_ALBUM),
                playing = playing,
                durationMs = m?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0,
                positionMs = ((st?.position ?: 0) + since).coerceAtLeast(0),
                speed = speed,
                canSkip = actions and (PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0L,
                canSeek = actions and PlaybackState.ACTION_SEEK_TO != 0L,
                extras = st?.customActions.orEmpty().mapIndexed { i, a -> Extra(a.name.toString(), i) },
            )
        return Cards.Mirrored(
            content,
            art(MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON),
            Buttons(c),
        )
    }

    private class Buttons(
        private val c: MediaController,
    ) : Behind {
        private val t = c.transportControls

        override fun play(on: Boolean) = if (on) t.play() else t.pause()

        override fun skip(next: Boolean) = if (next) t.skipToNext() else t.skipToPrevious()

        override fun seek(ms: Long) = t.seekTo(ms)

        override fun extra(index: Int) {
            c.playbackState
                ?.customActions
                ?.getOrNull(index)
                ?.let { t.sendCustomAction(it, it.extras) }
        }

        override fun queue() =
            c.queue.orEmpty().map {
                Triple(it.queueId, it.description.title?.toString() ?: "", it.description.subtitle?.toString() ?: "")
            }

        override fun queue(id: Long) = t.skipToQueueItem(id)
    }

    companion object {
        private var live: Mirror? = null

        /**
         * Asks Android for the mute that Android Auto asks for while a car is connected (#372): no sound and no vibration
         * for any notification but a call. For emulators that can't run the real Android Auto (an image with root, Android
         * 17). It ends with [on] = false, or when this listener is gone.
         */
        fun muteAsAndroidAuto(on: Boolean) {
            val listener = live ?: return Log.w(TAG, "mute: no notification access, nothing asked").let { }
            listener.requestListenerHints(if (on) HINT_HOST_DISABLE_NOTIFICATION_EFFECTS else 0)
            Log.i(TAG, "mute: asked, on=$on")
        }
    }
}

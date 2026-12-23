// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.player

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaController
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import java.io.ByteArrayOutputStream
import kotlin.math.sin

private class Track(
    val id: String,
    val title: String,
    val artist: String,
    val seconds: Int,
    val from: Int,
    val to: Int,
)

private val TRACKS =
    listOf(
        Track("1", "Night Drive", "The Generated", 214, 0xFF1B2A6B.toInt(), 0xFFE0457B.toInt()),
        Track("2", "Long Way Home", "Paper Lanterns", 187, 0xFF0F6B5C.toInt(), 0xFFF2C230.toInt()),
        Track("3", "Coast Road", "Salt & Static", 251, 0xFFB5402A.toInt(), 0xFFFFE3B3.toInt()),
    )

/**
 * "Another music player" for the bench: real playback with the audio focus, three made-up tracks with covers, a like
 * button of its own, and no sound at all.
 */
@OptIn(UnstableApi::class)
class PlayerService : MediaLibraryService() {
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaLibrarySession
    private var liked = false
    private val like = SessionCommand("dev.spike.auto.player.LIKE", Bundle.EMPTY)

    override fun onCreate() {
        super.onCreate()
        val audio =
            AudioAttributes
                .Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build()
        player =
            ExoPlayer
                .Builder(this, Silence())
                .setAudioAttributes(audio, true)
                .setHandleAudioBecomingNoisy(true)
                .build()
        player.setMediaItems(TRACKS.map(::item))
        player.repeatMode = ExoPlayer.REPEAT_MODE_ALL
        player.prepare()
        session =
            MediaLibrarySession
                .Builder(this, player, Library())
                .setMediaButtonPreferences(listOf(button()))
                .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        session.release()
        player.release()
        super.onDestroy()
    }

    private fun button() =
        CommandButton
            .Builder(if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
            .setDisplayName(if (liked) "Unlike" else "Like")
            .setSessionCommand(like)
            .build()

    /** Every item plays as silence of its track's length. */
    private class Silence : MediaSource.Factory {
        override fun setDrmSessionManagerProvider(p: DrmSessionManagerProvider) = this

        override fun setLoadErrorHandlingPolicy(p: LoadErrorHandlingPolicy) = this

        override fun getSupportedTypes() = intArrayOf(C.CONTENT_TYPE_OTHER)

        override fun createMediaSource(mediaItem: MediaItem): MediaSource {
            val s = TRACKS.first { it.id == mediaItem.mediaId }.seconds
            return SilenceMediaSource
                .Factory()
                .setDurationUs(s * 1_000_000L)
                .createMediaSource()
                .also { it.updateMediaItem(mediaItem) }
        }
    }

    private inner class Library : MediaLibrarySession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult
                .AcceptedResultBuilder(session)
                .setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                        .buildUpon()
                        .add(like)
                        .build(),
                ).build()

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            liked = !liked
            session.setMediaButtonPreferences(listOf(button()))
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val meta =
                MediaMetadata
                    .Builder()
                    .setTitle("Tracks")
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .build()
            val root =
                MediaItem
                    .Builder()
                    .setMediaId("root")
                    .setMediaMetadata(meta)
                    .build()
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            Futures.immediateFuture(
                LibraryResult.ofItemList(if (page > 0) ImmutableList.of() else ImmutableList.copyOf(TRACKS.map(::item)), params),
            )

        /** The car sends only the id: give it back with everything. */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> =
            Futures.immediateFuture(mediaItems.mapNotNull { m -> TRACKS.find { it.id == m.mediaId }?.let(::item) })
    }
}

private fun item(t: Track): MediaItem =
    MediaItem
        .Builder()
        .setMediaId(t.id)
        .setMediaMetadata(
            MediaMetadata
                .Builder()
                .setTitle(t.title)
                .setArtist(t.artist)
                .setAlbumTitle("Test player")
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setDurationMs(t.seconds * 1000L)
                .setArtworkData(cover(t), MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                .build(),
        ).build()

/** A cover with something in every corner, so that a badge over it is judged fairly. */
private fun cover(t: Track): ByteArray {
    val k = 512
    val b = Bitmap.createBitmap(k, k, Bitmap.Config.ARGB_8888)
    val cv = Canvas(b)
    cv.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, k.toFloat(), k.toFloat(), t.from, t.to, Shader.TileMode.CLAMP) })
    val p =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x55FFFFFF
            style = Paint.Style.STROKE
            strokeWidth = 14f
        }
    for (i in 0..9) cv.drawCircle(k * (.5f + .3f * sin(i * 1.3f + t.seconds)), k * i / 9f, 40f + i * 14, p)
    cv.drawText(
        t.title.uppercase(),
        k * .07f,
        k * .14f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = k * .085f
            isFakeBoldText = true
        },
    )
    return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}

/** Plays on opening; `--ez play false` pauses, `--ez next true` skips. */
class PlayerActivity : Activity() {
    private var controller: MediaController? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(
            TextView(this).apply {
                text = "Test player: three silent tracks, for the car's media card."
                setPadding(48, 200, 48, 48)
            },
        )
        val ready = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlayerService::class.java))).buildAsync()
        ready.addListener({
            controller = ready.get()
            command(intent)
        }, MoreExecutors.directExecutor())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        command(intent)
    }

    private fun command(i: Intent) {
        val c = controller ?: return
        if (i.getBooleanExtra("next", false)) c.seekToNextMediaItem()
        if (i.getBooleanExtra("play", true)) c.play() else c.pause()
    }

    override fun onDestroy() {
        controller?.release()
        super.onDestroy()
    }
}

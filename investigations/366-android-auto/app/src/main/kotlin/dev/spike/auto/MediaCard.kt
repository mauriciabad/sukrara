// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.annotation.OptIn
import androidx.car.app.mediaextensions.MetadataExtras
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaController
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.ByteArrayOutputStream
import java.io.File

/** One of the other player's own buttons (like, shuffle…): its name and its place in its list. */
data class Extra(
    val name: String,
    val index: Int,
)

/** What the media card shows and allows, from our own player or from the mirrored one. */
data class Content(
    val title: String,
    val subtitle: String,
    val album: String?,
    val playing: Boolean,
    val durationMs: Long = C.TIME_UNSET,
    val positionMs: Long = 0,
    val speed: Float = 1f,
    val canSkip: Boolean = false,
    val canSeek: Boolean = false,
    val extras: List<Extra> = emptyList(),
)

/** What the card's buttons do to the player behind it. */
interface Behind {
    fun play(on: Boolean)

    fun skip(next: Boolean)

    fun seek(ms: Long)

    fun extra(index: Int)

    /** The other player's queue: id → title and subtitle. */
    fun queue(): List<Triple<Long, String, String>>

    fun queue(id: Long)
}

/**
 * Experiments 3 and 4: one media session for the car's media card. It outlives the services, because the icon experiment
 * replaces the service at every change. No notification of its own: the phone already shows the real player's.
 */
@OptIn(UnstableApi::class)
object Cards {
    private lateinit var app: Context
    private lateinit var draw: Draw
    private var session: MediaLibrarySession? = null
    private var player: CardPlayer? = null
    private var buttons: ListenableFuture<MediaController>? = null
    private var ownPlaying = false
    private var silence: AudioTrack? = null

    /** The mirrored player, while the notification listener has one ([Mirror]). */
    var mirrored: Mirrored? = null
        set(v) {
            field = v
            refresh()
        }

    class Mirrored(
        val content: Content,
        val cover: Bitmap?,
        val behind: Behind,
    )

    private var drawn: Any? = null
    private var version = 0L
    private var uri: Uri? = null
    private var bytes: ByteArray? = null

    fun init(context: Context) {
        app = context
        draw = Draw(context)
    }

    val mirroring get() = Lab.has(Exp.MEDIA_MIRROR)

    /** The session, made when a car first asks for it. */
    fun session(): MediaLibrarySession? {
        if (!Lab.media) return null
        return session ?: run {
            val p = CardPlayer().also { player = it }
            MediaLibrarySession
                .Builder(app, p, Library())
                .setId("glucose")
                .build()
                .also {
                    session = it
                    // media3 puts the extra buttons on the phone's own session only for this controller; a service
                    // connects one by itself, a session alone doesn't
                    buttons =
                        MediaController
                            .Builder(app, it.token)
                            .setConnectionHints(Bundle().apply { putBoolean(MediaController.KEY_MEDIA_NOTIFICATION_CONTROLLER_FLAG, true) })
                            .buildAsync()
                    refresh()
                }
        }
    }

    fun play(on: Boolean) {
        if (mirroring) {
            mirrored?.behind?.play(on)
        } else {
            ownPlaying = on
            refresh()
        }
    }

    /** What the card says now. */
    fun content(): Content {
        val s = Hub.snap
        if (!mirroring) {
            return own(s)
        }
        // no player to mirror: the glucose alone
        val m = mirrored?.content ?: return own(s)
        return when (Lab.text) {
            CardText.NONE -> m
            CardText.TITLE -> m.copy(title = "${s.text} · ${m.title}")
            CardText.SUBTITLE -> m.copy(subtitle = "${s.line} · ${m.subtitle}")
        }
    }

    /** The progress bar is the reading's age, full after the 10 minutes it counts as current. */
    private fun own(s: Snap) =
        Content(
            title = s.line,
            subtitle = if (s.demo) "Glucose · demo" else "Glucose",
            album = null,
            playing = ownPlaying,
            durationMs = Snap.OLD_MS,
            positionMs = s.now?.let { (System.currentTimeMillis() - it.t).coerceIn(0, Snap.OLD_MS) } ?: Snap.OLD_MS,
        )

    /** Draws the cover again when the reading, the other cover or the look changed, and tells the session. */
    fun refresh() {
        if (!Lab.media) {
            silent(false)
            buttons?.let(MediaController::releaseFuture)
            buttons = null
            session?.release()
            player?.release()
            session = null
            player = null
            return
        }
        // the car lists a session of its own accord only once it exists: make it as soon as the switch is on
        val now = session() ?: return
        val s = Hub.snap
        val cover = if (mirroring) mirrored?.cover else null
        val key = listOf(s.now, s.trend, s.iob, s.old, s.source, cover, Lab.art, Lab.artBitmap, Lab.artSize, Lab.ground)
        if (key != drawn) {
            drawn = key
            val out = ByteArrayOutputStream()
            draw.art(Lab.artSize.first, Lab.artSize.second, s, cover, Lab.art, Lab.ground).compress(Bitmap.CompressFormat.PNG, 100, out)
            version = System.currentTimeMillis()
            bytes = out.toByteArray()
            // a new address for every picture: the car keeps what it loaded from an old one
            uri = ArtProvider.put(app, version, bytes!!)
        }
        silent(Lab.sound && !mirroring && ownPlaying)
        now.setMediaButtonPreferences(content().extras.take(ACTIONS.size).map(::button))
        player?.refresh()
    }

    private fun button(e: Extra) =
        CommandButton
            .Builder(icon(e.name))
            .setDisplayName(e.name)
            .setSessionCommand(ACTIONS[e.index])
            .build()

    /** Another app's button pictures can't be passed on: the nearest standard one by its name. */
    private fun icon(name: String): Int {
        val n = name.lowercase()
        return when {
            "shuffle" in n -> CommandButton.ICON_SHUFFLE_ON
            "repeat" in n -> CommandButton.ICON_REPEAT_ALL
            "unlike" in n || "remove" in n || "saved" in n -> CommandButton.ICON_HEART_FILLED
            "like" in n || "love" in n || "save" in n || "heart" in n || "add" in n -> CommandButton.ICON_HEART_UNFILLED
            "radio" in n -> CommandButton.ICON_RADIO
            "speed" in n -> CommandButton.ICON_PLAYBACK_SPEED
            else -> CommandButton.ICON_STAR_UNFILLED
        }
    }

    fun metadata(c: Content): MediaMetadata {
        val s = Hub.snap
        val tint = Draw.Look(dark = true).of(s).toLong() and 0xFFFFFFFFL
        val ink = Draw.Look(dark = false).of(s).toLong() and 0xFFFFFFFFL
        return MediaMetadata
            .Builder()
            .setTitle(c.title)
            .setArtist(c.subtitle)
            .setAlbumTitle(c.album)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .apply { if (Lab.artBitmap) setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER) else setArtworkUri(uri) }
            // the play button and the progress bar in the value's colour (Car App Library 1.9)
            .setExtras(
                Bundle().apply {
                    putLong(MetadataExtras.KEY_MEDIA_ACCENT_COLOR, tint)
                    putLong(MetadataExtras.KEY_MEDIA_ACCENT_COLOR_DARK, ink)
                },
            ).build()
    }

    /** Real (silent) audio without asking for the audio focus, so that the other player isn't paused. */
    private fun silent(on: Boolean) {
        if (on == (silence != null)) return
        if (!on) {
            silence?.release()
            silence = null
            return
        }
        val rate = 8000
        val zeros = ByteArray(rate * 2)
        silence =
            AudioTrack
                .Builder()
                .setAudioAttributes(
                    AudioAttributes
                        .Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                ).setAudioFormat(
                    AudioFormat
                        .Builder()
                        .setSampleRate(rate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                ).setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(zeros.size)
                .build()
                .apply {
                    write(zeros, 0, zeros.size)
                    setLoopPoints(0, rate, -1)
                    play()
                }
    }

    private val ACTIONS = (0..3).map { SessionCommand("dev.spike.auto.EXTRA_$it", Bundle.EMPTY) }
    private const val ROOT = "root"

    /**
     * What the car browses: our card (tap to play) and the other player's queue. Never a value: Android Auto copies
     * these titles to its suggestions once and doesn't refresh them, and an old glucose would look current.
     */
    private class Library : MediaLibrarySession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            Log.i(TAG, "media controller: ${controller.packageName}")
            return MediaSession.ConnectionResult
                .AcceptedResultBuilder(session)
                .setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                        .buildUpon()
                        .addSessionCommands(ACTIONS)
                        .build(),
                ).build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            val i = ACTIONS.indexOfFirst { it.customAction == customCommand.customAction }
            if (i >= 0) mirrored?.behind?.extra(i)
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val meta =
                MediaMetadata
                    .Builder()
                    .setTitle("Glucose")
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .build()
            return Futures.immediateFuture(
                LibraryResult.ofItem(
                    MediaItem
                        .Builder()
                        .setMediaId(ROOT)
                        .setMediaMetadata(meta)
                        .build(),
                    params,
                ),
            )
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            if (page > 0) return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.of(), params))
            val now =
                MediaItem
                    .Builder()
                    .setMediaId("now")
                    .setMediaMetadata(
                        MediaMetadata
                            .Builder()
                            .setTitle("Glucose")
                            .setIsPlayable(true)
                            .setIsBrowsable(false)
                            .build(),
                    ).build()
            val queue =
                if (!mirroring) {
                    emptyList()
                } else {
                    mirrored?.behind?.queue().orEmpty().take(30).map { (id, title, subtitle) ->
                        MediaItem
                            .Builder()
                            .setMediaId("queue:$id")
                            .setMediaMetadata(
                                MediaMetadata
                                    .Builder()
                                    .setTitle(title)
                                    .setArtist(subtitle)
                                    .setIsPlayable(true)
                                    .setIsBrowsable(false)
                                    .build(),
                            ).build()
                    }
                }
            return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.copyOf(listOf(now) + queue), params))
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> = Futures.immediateFuture(mediaItems)
    }
}

/** A player without audio: it says what [Cards.content] says and hands every button to the player behind it. */
@OptIn(UnstableApi::class)
class CardPlayer : SimpleBasePlayer(Looper.getMainLooper()) {
    fun refresh() = invalidateState()

    override fun getState(): State {
        val c = Cards.content()
        val commands =
            Player.Commands
                .Builder()
                .addAll(
                    COMMAND_PLAY_PAUSE,
                    COMMAND_PREPARE,
                    COMMAND_STOP,
                    COMMAND_SET_MEDIA_ITEM,
                    COMMAND_CHANGE_MEDIA_ITEMS,
                    COMMAND_GET_CURRENT_MEDIA_ITEM,
                    COMMAND_GET_METADATA,
                    COMMAND_RELEASE,
                ).addIf(COMMAND_SEEK_TO_NEXT, c.canSkip)
                .addIf(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, c.canSkip)
                .addIf(COMMAND_SEEK_TO_PREVIOUS, c.canSkip)
                .addIf(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, c.canSkip)
                .addIf(COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, c.canSeek)
                .build()
        // a neighbour on each side, or the base class drops "next" and "previous" before they reach handleSeek
        val list = listOf(side("before"), current(c), side("after"))
        return State
            .Builder()
            .setAvailableCommands(commands)
            .setPlaylist(list)
            .setCurrentMediaItemIndex(1)
            .setPlaybackState(Player.STATE_READY)
            .setPlayWhenReady(c.playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setContentPositionMs(
                if (c.playing) PositionSupplier.getExtrapolating(c.positionMs, c.speed) else PositionSupplier.getConstant(c.positionMs),
            ).build()
    }

    private fun current(c: Content) =
        MediaItemData
            .Builder("now")
            .setMediaItem(
                MediaItem
                    .Builder()
                    .setMediaId("now")
                    .setMediaMetadata(Cards.metadata(c))
                    .build(),
            ).setIsSeekable(c.canSeek)
            .setDurationUs(if (c.durationMs > 0) c.durationMs * 1000 else C.TIME_UNSET)
            .build()

    private fun side(id: String) =
        MediaItemData
            .Builder(id)
            .setMediaItem(MediaItem.Builder().setMediaId(id).build())
            .build()

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        Cards.play(playWhenReady)
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleStop(): ListenableFuture<*> {
        Cards.play(false)
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()

    /** A tap in the browse list: a queue entry goes to the other player; the value itself just plays. */
    override fun handleSetMediaItems(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<*> {
        mediaItems
            .firstOrNull()
            ?.mediaId
            ?.removePrefix("queue:")
            ?.toLongOrNull()
            ?.let { Cards.mirrored?.behind?.queue(it) }
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        seekCommand: Int,
    ): ListenableFuture<*> {
        val behind = Cards.mirrored?.behind.takeIf { Cards.mirroring }
        when (seekCommand) {
            COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> behind?.skip(next = true)
            COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> behind?.skip(next = false)
            else -> if (positionMs != C.TIME_UNSET) behind?.seek(positionMs)
        }
        return Futures.immediateVoidFuture()
    }
}

/** The component the car binds to; it only hands out the one session ([Cards]). */
@OptIn(UnstableApi::class)
class CardService : MediaLibraryService() {
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        Log.i(TAG, "media service asked by ${controllerInfo.packageName}")
        return Cards.session()
    }

    /** No media notification: [LabService] keeps the process, and the phone shows the real player's. */
    override fun onUpdateNotification(
        session: MediaSession,
        startInForegroundRequired: Boolean,
    ) = Unit
}

/** The covers, for the apps that draw media cards; nobody else gets a picture of the glucose. */
class ArtProvider : ContentProvider() {
    override fun onCreate() = true

    override fun getType(uri: Uri) = "image/png"

    override fun openFile(
        uri: Uri,
        mode: String,
    ): ParcelFileDescriptor? {
        val c = context ?: return null
        if (callingPackage !in READERS + c.packageName) throw SecurityException("not for $callingPackage")
        val id = uri.lastPathSegment?.removeSuffix(".png")?.toLongOrNull() ?: return null
        val f = File(dir(c), "$id.png").takeIf { it.exists() } ?: return null
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<out String>?,
    ) = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ) = 0

    companion object {
        private const val KEEP = 8
        private val READERS =
            setOf("com.google.android.projection.gearhead", "com.google.android.gms", "com.android.systemui", "com.android.shell")

        private fun dir(c: Context) = File(c.cacheDir, "art").apply { mkdirs() }

        fun put(
            c: Context,
            id: Long,
            png: ByteArray,
        ): Uri {
            File(dir(c), "$id.png").writeBytes(png)
            dir(c).listFiles()?.sortedByDescending { it.name }?.drop(KEEP)?.forEach { it.delete() }
            return Uri.parse("content://${c.packageName}.art/$id.png")
        }
    }
}

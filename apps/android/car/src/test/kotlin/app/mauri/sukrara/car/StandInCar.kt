// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.app.PendingIntent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Our media session and what Android Auto makes of it, as the bench saw it (docs/58): a card has the last picture that was opened for it,
 * stays on the list for [KEEPS_MS] after its session ended, and a new session of ours that comes meanwhile takes it over, picture and all.
 */
internal class StandInCar(
    private val scope: CoroutineScope,
    private val shelf: MemoryShelf,
    /** Another session of ours, the same car. */
    val wheel: StandInWheel = StandInWheel(),
) : CardSession {
    private class Listed(
        var picture: Bitmap? = null,
    )

    /** What the session was told, one line each: `playing`, `One +g` (with glucose), `One` (its own cover), `list`, `end`. */
    private val told = mutableListOf<String>()
    val songs = mutableListOf<Song>()
    val plays = mutableListOf<Play>()
    var keys: PendingIntent? = null
        private set
    var remote: MusicRemote? = null
        private set

    /** Our card is in front: every cover is opened, [slowMs] after it was posted. False = Android Auto's page *For you* is, and none is. */
    var inFront = true
    var slowMs = 0L

    /** Our card on Android Auto's list, also of a session that has ended. */
    private var card: Listed? = null

    /** This session has its card. */
    private var listed = false
    private var newest: Uri? = null
    private var removal: Job? = null

    /** How many cards of ours there were, and how many of them were an ended one's. */
    var cards = 0
        private set
    var takenOver = 0
        private set

    /** The picture on our card now. */
    val picture: Bitmap? get() = card?.picture

    fun new(): List<String> = told.toList().also { told.clear() }

    override fun open(
        keys: PendingIntent?,
        remote: MusicRemote,
    ) {
        told += "open"
        this.keys = keys
        this.remote = remote
    }

    override fun post(play: Play) {
        plays += play
        told += if (play.active) "playing" else "paused"
    }

    override fun post(
        song: Song,
        pictures: CarPictures,
    ) {
        songs += song
        told += song.title + if (pictures.accent != null) " +g" else ""
        AndroidCardSession.metadataOf(song, pictures).run {
            wheel.gets(getString(MediaMetadata.METADATA_KEY_TITLE)!!, getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)!!)
        }
        if (!listed) list()
        val address = pictures.address
        newest = address
        if (!inFront) return
        if (slowMs == 0L) {
            opens(address)
        } else {
            scope.launch {
                delay(slowMs)
                opens(address)
            }
        }
    }

    private fun list() {
        listed = true
        removal?.cancel()
        if (card != null) takenOver++
        cards++
        card = card ?: Listed()
    }

    private fun opens(address: Uri) {
        // an address that is gone leaves what stands there
        shelf.open(address)?.let { card?.picture = it }
    }

    override fun listAgain() {
        told += "list"
    }

    override fun end() {
        told += "end"
        listed = false
        removal =
            scope.launch {
                delay(KEEPS_MS)
                card = null
            }
    }

    /** The driver swipes back to our card: the car opens the newest cover. @return the picture that stands until that is drawn. */
    fun swipedBack(): Bitmap? {
        val first = picture
        inFront = true
        newest?.let(::opens)
        return first
    }

    companion object {
        /** The longest that the bench saw was 6.7 s. */
        const val KEEPS_MS = 7_000L
    }
}

/**
 * The screen behind the wheel, as a real one was (docs/58 "In a real car"), and no better: it keeps the first picture that it gets with a
 * title, for good and in every drive, and brings it back with that title. An end of a title that is only a space, a full stop or an
 * invisible character makes it no other one. Worse than what was seen: of a long title it looks only at the first [LOOKS_AT] bytes.
 */
internal class StandInWheel {
    private val kept = HashMap<String, Bitmap>()

    /** The title that stands there now, null = none yet. */
    var title: String? = null
        private set

    /** Every title that it got. */
    val titles = mutableListOf<String>()

    val picture: Bitmap? get() = title?.let { kept[key(it)] }

    fun gets(
        title: String,
        picture: Bitmap,
    ) {
        kept.putIfAbsent(key(title), picture)
        if (title != this.title) titles += title
        this.title = title
    }

    private fun key(title: String) =
        String(
            title
                .replace("\u200B", "")
                .trimEnd(' ', '.')
                .toByteArray()
                .let { it.copyOf(minOf(it.size, LOOKS_AT)) },
            Charsets.ISO_8859_1,
        )

    private companion object {
        const val LOOKS_AT = 63
    }
}

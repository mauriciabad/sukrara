// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowMediaSession
import java.time.Duration

/** Our own media session as Android gets it (#366). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], shadows = [AndroidCardSessionTest.Told::class])
class AndroidCardSessionTest {
    @Implements(MediaSession::class)
    class Told : ShadowMediaSession() {
        private var active = false

        @Implementation
        fun setPlaybackState(state: PlaybackState?) {
            told += "state ${state?.state}"
            last = state
        }

        @Implementation
        fun setMetadata(metadata: MediaMetadata?) {
            told += "song"
            words = metadata
        }

        @Implementation
        fun setActive(active: Boolean) {
            this.active = active
            told += if (active) "active" else "inactive"
        }

        @Implementation
        fun isActive(): Boolean = active

        @Implementation
        fun setCallback(
            callback: MediaSession.Callback?,
            handler: Handler?,
        ) {
            buttons = callback
        }

        @Implementation
        fun setMediaButtonReceiver(keys: PendingIntent?) {
            wakes = keys
        }

        @Implementation
        fun release() {
            told += "released"
        }

        companion object {
            val told = mutableListOf<String>()
            var last: PlaybackState? = null
            var words: MediaMetadata? = null
            var buttons: MediaSession.Callback? = null

            /** What Android sends a media key to once nobody has a session. */
            var wakes: PendingIntent? = null

            fun forget() {
                told.clear()
                last = null
                words = null
                buttons = null
                wakes = null
            }
        }
    }

    private val told get() = Told.told
    private val last get() = Told.last
    private val words get() = Told.words
    private val buttons get() = Told.buttons

    private val app = RuntimeEnvironment.getApplication()
    private val shelf = MemoryShelf("test")
    private var gone = 0
    private val session = AndroidCardSession(app, Handler(Looper.getMainLooper()), shelf) { gone++ }
    private val sent = mutableListOf<CarCommand>()
    private val remote =
        object : MusicRemote {
            override fun send(command: CarCommand) {
                sent += command
            }
        }

    private val cover = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
    private val drawn = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
    private val song = Song("Title", "Artist", "Album", 200_000, cover)
    private val playing =
        Play(
            PlaybackState.STATE_PLAYING,
            1_000,
            1f,
            5_000,
            PlaybackState.ACTION_PAUSE,
            listOf(MusicButton("like", "Like", R.drawable.car_ic_heart)),
        )

    @Before fun setUp() = Told.forget()

    private fun new() = told.toList().also { told.clear() }

    private fun up(accent: Int? = 0xFF3DD47A.toInt()): Uri {
        session.open(null, null, remote)
        session.post(playing)
        val address = shelf.put(drawn)
        session.post(song, CarPictures(address, cover, accent))
        return address
    }

    @Test fun `the car sees it only once it has a state and a song`() {
        session.open(null, null, remote)
        session.post(playing)
        assertEquals(listOf("state ${PlaybackState.STATE_PLAYING}"), new())
        session.post(song, CarPictures(shelf.put(drawn), cover, null))
        assertEquals(listOf("song", "active"), new())
        session.post(playing)
        assertEquals("once", listOf("state ${PlaybackState.STATE_PLAYING}"), new())
    }

    @Test fun `the glucose goes to the address, the bitmap is the song's own cover`() {
        val address = up()
        val m = words!!
        for (k in AndroidCardSession.ADDRESSES) assertEquals(k, address.toString(), m.getString(k))
        for (k in AndroidCardSession.BITMAPS) assertTrue(k, m.getBitmap(k)!!.sameAs(cover))
        assertSame(drawn, shelf.open(address))
        assertEquals(0xFF3DD47AL, m.getLong(AndroidCardSession.ACCENT))
        assertEquals("Title", m.getString(MediaMetadata.METADATA_KEY_TITLE))
        assertEquals("Artist", m.getString(MediaMetadata.METADATA_KEY_ARTIST))
        assertEquals("Album", m.getString(MediaMetadata.METADATA_KEY_ALBUM))
        val known =
            AndroidCardSession.ADDRESSES + AndroidCardSession.BITMAPS + AndroidCardSession.ACCENT + AndroidCardSession.ACCENT_DARK +
                MediaMetadata.METADATA_KEY_TITLE + MediaMetadata.METADATA_KEY_ARTIST + MediaMetadata.METADATA_KEY_ALBUM +
                MediaMetadata.METADATA_KEY_DURATION
        assertEquals("nothing else is said", known.toSet(), m.keySet())
        up(accent = null)
        assertFalse("an old value has no colour", words!!.containsKey(AndroidCardSession.ACCENT))
    }

    @Test fun `the state is the music's, with its buttons`() {
        up()
        val s = last!!
        assertEquals(PlaybackState.STATE_PLAYING, s.state)
        assertEquals(1_000L, s.position)
        assertEquals(5_000L, s.lastPositionUpdateTime)
        assertEquals(PlaybackState.ACTION_PAUSE, s.actions)
        assertEquals(listOf("like"), s.customActions.map { it.action })
        assertNull(s.extras)
    }

    @Test fun `closing takes the glucose off first and ends two seconds later`() {
        val address = up()
        new()
        session.close()
        assertEquals(listOf("state ${PlaybackState.STATE_PAUSED}", "song"), new())
        val now = Uri.parse(words!!.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI))
        assertTrue("another address", now != address)
        assertSame("with the song's own cover", cover, shelf.open(now))
        assertFalse(words!!.containsKey(AndroidCardSession.ACCENT))
        assertEquals(0, gone)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CardSession.GOODBYE_MS + 100))
        assertEquals(listOf("inactive", "released"), new())
        assertEquals(1, gone)
        session.post(playing)
        session.post(song, CarPictures(address, cover, null))
        assertEquals("a late picture finds nothing", emptyList<String>(), new())
    }

    @Test fun `opened again during the goodbye it stays`() {
        up()
        session.close()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CardSession.GOODBYE_MS / 2))
        up()
        new()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CardSession.GOODBYE_MS * 2))
        assertEquals(emptyList<String>(), new())
        assertEquals(0, gone)
    }

    @Test fun `one that is left ends for good, and what is pressed meanwhile still goes to the music`() {
        up()
        new()
        val old = buttons!!
        session.leave()
        assertEquals("without the glucose; it goes on saying what plays, so that a press means that", listOf("song"), new())
        assertFalse(words!!.containsKey(AndroidCardSession.ACCENT))
        assertSame(cover, shelf.open(Uri.parse(words!!.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI))))
        old.onPause()
        assertEquals(listOf<CarCommand>(CarCommand.Pause), sent)
        session.post(playing)
        assertEquals("nothing more is said by it", emptyList<String>(), new())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CardSession.GOODBYE_MS + 100))
        assertEquals(listOf("inactive", "released"), new())
        assertEquals(1, gone)
        session.close()
        assertEquals("there is none", emptyList<String>(), new())
    }

    @Test fun `opened again while one that was left still ends, it is another, and keeps its pictures`() {
        up()
        val old = buttons!!
        session.leave()
        new()
        val address = up()
        assertTrue("another session", buttons !== old)
        assertEquals(listOf("state ${PlaybackState.STATE_PLAYING}", "song", "active"), new())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CardSession.GOODBYE_MS + 100))
        assertEquals("the one that was left", listOf("inactive", "released"), new())
        assertEquals("nobody clears the shelf under the new one", 0, gone)
        assertSame(drawn, shelf.open(address))
        old.onPause()
        buttons!!.onSkipToNext()
        assertEquals(listOf<CarCommand>(CarCommand.Pause, CarCommand.Next), sent)
    }

    @Test fun `opened again with another drive's music, the buttons are that one's`() {
        up()
        session.close()
        val before = sent.size
        val next = mutableListOf<CarCommand>()
        session.open(
            null,
            null,
            object : MusicRemote {
                override fun send(command: CarCommand) {
                    next += command
                }
            },
        )
        buttons!!.onSkipToNext()
        assertEquals(listOf<CarCommand>(CarCommand.Next), next)
        assertEquals(before, sent.size)
    }

    @Test fun `it names the music app for the media keys, also when that changes`() {
        fun way(action: String) = PendingIntent.getBroadcast(app, 0, Intent(action), PendingIntent.FLAG_IMMUTABLE)
        session.open(null, way("a"), remote)
        assertEquals(way("a"), Told.wakes)
        session.open(null, way("b"), remote)
        assertEquals(way("b"), Told.wakes)
    }

    @Test fun `a goodbye that fails ends the session all the same`() {
        up()
        new()
        val broken = AndroidCardSession(app, Handler(Looper.getMainLooper()), NoShelf) { gone++ }
        broken.open(null, null, remote)
        broken.post(playing)
        broken.post(song, CarPictures(Uri.parse("content://a/b"), cover, null))
        assertThrows(IllegalStateException::class.java) { broken.close() }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CardSession.GOODBYE_MS + 100))
        assertEquals("released", new().last())
        assertEquals(1, gone)
        broken.open(null, null, remote)
        broken.post(song, CarPictures(Uri.parse("content://a/b"), cover, null))
        assertThrows(IllegalStateException::class.java) { broken.leave() }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CardSession.GOODBYE_MS + 100))
        assertEquals("released", new().last())
        assertEquals(2, gone)
    }

    private object NoShelf : CoverShelf {
        override fun put(picture: Bitmap): Uri = error("full")

        override val opened = emptyFlow<Uri>()

        override fun clear() = Unit
    }

    @Test fun `every press goes to the music and changes nothing here`() {
        up()
        new()
        val b = buttons!!
        b.onPlay()
        b.onPause()
        b.onStop()
        b.onSkipToNext()
        b.onSkipToPrevious()
        b.onFastForward()
        b.onRewind()
        b.onSeekTo(7)
        b.onCustomAction("like", null)
        val key = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_HEADSETHOOK)
        assertTrue(b.onMediaButtonEvent(Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, key)))
        assertFalse(b.onMediaButtonEvent(Intent(Intent.ACTION_MEDIA_BUTTON)))
        assertEquals(
            listOf(
                CarCommand.Play,
                CarCommand.Pause,
                CarCommand.Stop,
                CarCommand.Next,
                CarCommand.Previous,
                CarCommand.Forward,
                CarCommand.Back,
                CarCommand.SeekTo(7),
                CarCommand.Button("like"),
            ),
            sent.dropLast(1),
        )
        assertEquals(KeyEvent.KEYCODE_HEADSETHOOK, (sent.last() as CarCommand.Key).event.keyCode)
        // nothing to search, browse or pick from is answered
        b.onPlayFromSearch("anything", null)
        b.onPlayFromMediaId("1", null)
        assertEquals(10, sent.size)
        assertEquals(emptyList<String>(), new())
    }
}

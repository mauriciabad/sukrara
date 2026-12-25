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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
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

/** Our own media session as Android gets it, and when it ends ([CardLife], on Android's own clock) (#366). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33, 36], shadows = [AndroidCardSessionTest.Told::class])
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
    private val handler = Handler(Looper.getMainLooper())
    private val thread = CoroutineScope(handler.asCoroutineDispatcher())
    private val session = AndroidCardSession(app, handler)
    private val life = CardLife(thread, session, shelf)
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
        life.open(null, remote)
        life.post(playing)
        val address = shelf.put(drawn)
        life.post(song, CarPictures(address, cover, accent))
        return address
    }

    private fun passes(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun `the car sees it only once it has a state and a song`() {
        session.open(null, remote)
        session.post(playing)
        assertEquals(listOf("state ${PlaybackState.STATE_PLAYING}"), new())
        session.post(song, CarPictures(shelf.put(drawn), cover, null))
        assertEquals(listOf("song", "active"), new())
        session.post(playing)
        assertEquals("once", listOf("state ${PlaybackState.STATE_PLAYING}"), new())
    }

    @Test fun `the list is told again by a session that is gone at once, ours stays as it is`() {
        life.listAgain()
        assertEquals("no card, no list", emptyList<String>(), new())
        up()
        new()
        life.listAgain()
        assertEquals("never active, so on no list itself", listOf("released"), new())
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
        life.close()
        assertEquals(listOf("state ${PlaybackState.STATE_PAUSED}", "song"), new())
        val now = Uri.parse(words!!.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI))
        assertTrue("another address", now != address)
        assertSame("with the song's own cover", cover, shelf.open(now))
        assertFalse(words!!.containsKey(AndroidCardSession.ACCENT))
        passes(CardLife.GOODBYE_MS + 100)
        assertEquals(listOf("inactive", "released"), new())
        session.post(playing)
        session.post(song, CarPictures(address, cover, null))
        assertEquals("a late picture finds nothing", emptyList<String>(), new())
        assertTrue("a car that asks late still gets the song's cover", shelf.has(now))
        passes(CardLife.REST_MS)
        assertFalse(shelf.has(now))
    }

    @Test fun `opened again during the goodbye it is the same one, and stays`() {
        up()
        new()
        life.close()
        passes(CardLife.GOODBYE_MS / 2)
        assertEquals(0L, life.restsMs())
        new()
        val address = up()
        assertEquals(listOf("state ${PlaybackState.STATE_PLAYING}", "song"), new())
        passes(CardLife.GOODBYE_MOST_MS + CardLife.REST_MS)
        assertEquals("nothing of the goodbye comes any more", emptyList<String>(), new())
        assertSame(drawn, shelf.open(address))
        buttons!!.onPause()
        assertEquals(listOf<CarCommand>(CarCommand.Pause), sent)
    }

    @Test fun `dropped, it ends at once, and the next one is another, some seconds later`() {
        up()
        new()
        life.drop()
        assertEquals(listOf("inactive", "released"), new())
        life.drop()
        life.close()
        session.post(playing)
        assertEquals("there is none", emptyList<String>(), new())
        assertEquals(CardLife.REST_MS, life.restsMs())
        passes(CardLife.REST_MS)
        assertEquals(0L, life.restsMs())
        val address = up()
        assertEquals(listOf("state ${PlaybackState.STATE_PLAYING}", "song", "active"), new())
        passes(CardLife.REST_MS)
        assertEquals(emptyList<String>(), new())
        assertSame("the shelf isn't emptied under it", drawn, shelf.open(address))
    }

    @Test fun `one that the car never listed ends at once, and the next one needn't wait`() {
        life.open(null, remote)
        life.post(playing)
        new()
        life.close()
        assertEquals(listOf("inactive", "released"), new())
        assertEquals(0L, life.restsMs())
    }

    @Test fun `opened again with another drive's music, the buttons are that one's`() {
        up()
        life.close()
        val before = sent.size
        val next = mutableListOf<CarCommand>()
        life.open(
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
        session.open(way("a"), remote)
        assertEquals(way("a"), Told.wakes)
        session.open(way("b"), remote)
        assertEquals(way("b"), Told.wakes)
    }

    @Test fun `a goodbye that fails ends the session all the same`() {
        val broken = CardLife(thread, session, NoShelf)
        broken.open(null, remote)
        broken.post(playing)
        broken.post(song, CarPictures(Uri.parse("content://a/b"), cover, null))
        assertThrows(IllegalStateException::class.java) { broken.close() }
        passes(CardLife.GOODBYE_MS + 100)
        assertEquals("released", new().last())
    }

    private object NoShelf : CoverShelf {
        override fun put(
            picture: Bitmap,
            of: CoverRequest?,
        ): Uri = error("full")

        override val held = MutableStateFlow<HeldCover?>(null)

        override fun takeGlucose() = Unit

        override fun cardGone() = Unit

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

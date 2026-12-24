// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.shadows.ShadowMediaController
import org.robolectric.shadows.ShadowMediaSessionManager
import java.time.Duration
import java.util.concurrent.Executor

/** The other apps' media sessions as they are heard, and where the car's buttons go (#366). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], shadows = [SessionWatchTest.Phone::class, SessionWatchTest.Player::class, SessionWatchTest.Controls::class])
class SessionWatchTest {
    /** Android's side: who has the media keys, and whether Sukrara may know. */
    @Implements(MediaSessionManager::class)
    class Phone : ShadowMediaSessionManager() {
        @Implementation
        fun getMediaKeyEventSession(): MediaSession.Token? = if (allowed) keys else throw SecurityException("no access")

        @Implementation
        fun getMediaKeyEventSessionPackageName(): String = if (allowed) keysOf else throw SecurityException("no access")

        @Implementation
        fun addOnMediaKeyEventSessionChangedListener(
            executor: Executor,
            listener: MediaSessionManager.OnMediaKeyEventSessionChangedListener,
        ) {
            if (!allowed) throw SecurityException("no access")
            changed = { executor.execute { listener.onMediaKeyEventSessionChanged(keysOf, keys) } }
        }

        @Implementation
        fun removeOnMediaKeyEventSessionChangedListener(listener: MediaSessionManager.OnMediaKeyEventSessionChangedListener) {
            changed = null
        }

        companion object {
            var allowed = true
            var keys: MediaSession.Token? = null
            var keysOf = ""
            var changed: (() -> Unit)? = null
        }
    }

    @Implements(MediaController::class)
    class Player : ShadowMediaController() {
        @Implementation
        fun dispatchMediaButtonEvent(event: KeyEvent): Boolean {
            pressed += "key ${event.keyCode} ${event.action}"
            return true
        }
    }

    @Implements(MediaController.TransportControls::class)
    class Controls {
        @Implementation fun play() = said("play")

        @Implementation fun pause() = said("pause")

        @Implementation fun skipToNext() = said("next")

        @Implementation fun seekTo(pos: Long) = said("seek $pos")

        @Implementation
        fun sendCustomAction(
            action: PlaybackState.CustomAction,
            args: Bundle?,
        ) = said("custom ${action.action} ${args?.getString("id")}")

        private fun said(what: String) {
            pressed += what
        }
    }

    private val app: Application = RuntimeEnvironment.getApplication()
    private val sessions = app.getSystemService(MediaSessionManager::class.java)
    private val audio = app.getSystemService(AudioManager::class.java)
    private val access =
        object : MusicAccess {
            override val listener = ComponentName(app, "Listener")

            override fun granted() = true

            override fun restriction() = AccessRestriction.None

            override fun openPage() = Unit

            override fun openAppInfo() = Unit
        }
    private val log = mutableListOf<String>()
    private val watch = SessionWatch(app, access, Handler(Looper.getMainLooper())) { log += it }

    /** What was heard, one line each. */
    private val heard = mutableListOf<String>()
    private val songs = mutableListOf<Song>()
    private val listener =
        object : MusicWatch.Listener {
            override fun music(now: Music?) {
                heard += now?.let { "${it.app}: ${it.song.title}, ${said(it.play)}" } ?: "none"
            }

            override fun play(now: Play) {
                heard += said(now)
            }

            override fun song(now: Song) {
                heard += now.title
                songs += now
            }
        }

    private fun said(p: Play) = if (p.active) "playing" else "paused"

    @Before fun setUp() {
        Phone.allowed = true
        Phone.keys = null
        Phone.keysOf = ""
        Phone.changed = null
        pressed.clear()
    }

    private fun new(): List<String> {
        shadowOf(Looper.getMainLooper()).idle()
        return heard.toList().also { heard.clear() }
    }

    private fun state(
        state: Int,
        vararg custom: PlaybackState.CustomAction,
    ): PlaybackState =
        PlaybackState
            .Builder()
            .setState(state, 1_000, if (state == PlaybackState.STATE_PLAYING) 1f else 0f, 1)
            .setActions(PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY_FROM_SEARCH or PlaybackState.ACTION_SET_RATING)
            .apply { custom.forEach(::addCustomAction) }
            .build()

    private fun words(
        title: String?,
        cover: Bitmap? = null,
    ): MediaMetadata =
        MediaMetadata
            .Builder()
            .apply { title?.let { putString(MediaMetadata.METADATA_KEY_TITLE, it) } }
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "Ana")
            .apply { cover?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) } }
            .build()

    private fun player(
        pkg: String,
        state: Int = PlaybackState.STATE_PLAYING,
        title: String? = "Song of $pkg",
    ): MediaController {
        val c = MediaController(app, MediaSession(app, pkg).sessionToken)
        shadowOf(c).setPackageName(pkg)
        shadowOf(c).setPlaybackState(state(state))
        shadowOf(c).setMetadata(words(title))
        return c
    }

    private fun starts(c: MediaController) = shadowOf(sessions).addController(c)

    private fun givesKeys(
        c: MediaController?,
        pkg: String = c?.packageName.orEmpty(),
    ) {
        Phone.keys = c?.sessionToken
        Phone.keysOf = pkg
        Phone.changed?.invoke()
    }

    private val playing = PlaybackState.STATE_PLAYING
    private val paused = PlaybackState.STATE_PAUSED

    @Test fun `it says the music there is before it returns, and every state after it in order`() {
        val a = player("com.a")
        starts(a)
        assertTrue(watch.start(listener))
        assertEquals("without waiting", listOf("com.a: Song of com.a, playing"), heard.toList())
        new()
        for (s in listOf(paused, playing, paused, playing)) shadowOf(a).executeOnPlaybackStateChanged(state(s))
        assertEquals(listOf("paused", "playing", "paused", "playing"), new())
        shadowOf(a).executeOnMetadataChanged(words("Another"))
        assertEquals(listOf("Another"), new())
    }

    @Test fun `no music says so at once, and Sukrara's own session is none`() {
        starts(player(app.packageName))
        assertTrue(watch.start(listener))
        assertEquals(listOf("none"), new())
    }

    @Test fun `no access is no music and no crash`() {
        Phone.allowed = false
        starts(player("com.a"))
        assertFalse(watch.start(listener))
        assertEquals(emptyList<String>(), new())
        assertEquals(1, log.size)
    }

    @Test fun `the app that makes the sound is the music, also when a silent one says playing`() {
        val music = player("com.music")
        val lyrics = player("com.lyrics")
        starts(music)
        givesKeys(music)
        watch.start(listener)
        starts(lyrics)
        assertEquals(listOf("com.music: Song of com.music, playing"), new())
        // Sukrara's alarm: the music pauses, and Android gives the keys to Sukrara (#372)
        shadowOf(music).executeOnPlaybackStateChanged(state(paused))
        givesKeys(null, app.packageName)
        assertEquals("the lyrics app isn't taken for the music", listOf("paused"), new())
        watch.send(CarCommand.Play)
        assertEquals("and play goes to the music", listOf("play"), pressed)
        shadowOf(music).executeOnPlaybackStateChanged(state(playing))
        givesKeys(music)
        assertEquals(listOf("playing"), new())
        givesKeys(lyrics)
        assertEquals("it sounds now", listOf("com.lyrics: Song of com.lyrics, playing"), new())
    }

    @Test fun `in a call the card stays the music's, whoever says playing`() {
        val music = player("com.music")
        starts(music)
        starts(player("com.lyrics"))
        givesKeys(music)
        watch.start(listener)
        new()
        shadowOf(music).executeOnPlaybackStateChanged(state(paused))
        val call = player("com.android.server.telecom", title = null)
        starts(call)
        givesKeys(call)
        assertEquals(listOf("paused"), new())
    }

    @Test fun `a player that ends while it plays is paused at once and gone three seconds later`() {
        val a = player("com.a")
        starts(a)
        watch.start(listener)
        new()
        shadowOf(a).executeOnSessionDestroyed()
        assertEquals(listOf("paused"), new())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(MusicWatch.LINGER_MS - 100))
        assertEquals(emptyList<String>(), new())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        assertEquals(listOf("none"), new())
    }

    @Test fun `an app that makes a new session between two songs is never gone`() {
        val a = player("com.a")
        starts(a)
        watch.start(listener)
        new()
        shadowOf(a).executeOnSessionDestroyed()
        new()
        shadowOf(sessions).clearControllers()
        starts(player("com.a", title = "Next"))
        assertEquals(listOf("com.a: Next, playing"), new())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(MusicWatch.LINGER_MS * 2))
        assertEquals(emptyList<String>(), new())
    }

    @Test fun `the same song said again with a copy of its cover is no news`() {
        val a = player("com.a")
        starts(a)
        watch.start(listener)
        new()

        fun picture() = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }
        shadowOf(a).executeOnMetadataChanged(words("Song", picture()))
        shadowOf(a).executeOnMetadataChanged(words("Song", picture()))
        assertEquals(listOf("Song"), new())
        shadowOf(a).executeOnMetadataChanged(words("Song", null))
        assertEquals("another cover is", listOf("Song"), new())
    }

    @Test fun `after stop nothing is heard`() {
        val a = player("com.a")
        starts(a)
        watch.start(listener)
        new()
        shadowOf(a).executeOnPlaybackStateChanged(state(paused))
        new()
        watch.stop()
        assertEquals(emptyList<Any>(), shadowOf(a).callbacks)
        starts(player("com.b"))
        givesKeys(null, "com.b")
        assertEquals(emptyList<String>(), new())
    }

    @Test fun `only what can be passed on is offered, and a stopped or failed player reads as paused`() {
        assertEquals(PlaybackState.ACTION_PLAY_PAUSE, playOf(state(playing)).actions)
        for (s in listOf(PlaybackState.STATE_NONE, PlaybackState.STATE_STOPPED, PlaybackState.STATE_ERROR)) {
            assertEquals(paused, playOf(state(s)).state)
        }
        assertEquals(PlaybackState.STATE_BUFFERING, playOf(state(PlaybackState.STATE_BUFFERING)).state)
    }

    private fun button(
        action: String,
        icon: Int?,
    ): PlaybackState.CustomAction {
        val extras = Bundle().apply { putString("id", "7") }
        if (icon != null) extras.putInt(MusicButtons.ICON_KEY, icon)
        return PlaybackState.CustomAction
            .Builder(action, "Like", 1)
            .setExtras(extras)
            .build()
    }

    @Test fun `a button whose picture is known is passed on, one we would have to guess is not`() {
        val play = playOf(state(playing, button("like", 59517), button("radio", null), button("odd", 12)))
        assertEquals(listOf(MusicButton("like", "Like", R.drawable.car_ic_heart)), play.buttons)
    }

    @Test fun `the car's buttons and keys reach the music as they came`() {
        val a = player("com.a")
        shadowOf(a).setPlaybackState(state(playing, button("like", 59517)))
        starts(a)
        watch.start(listener)
        new()
        watch.send(CarCommand.Pause)
        watch.send(CarCommand.Next)
        watch.send(CarCommand.SeekTo(5_000))
        watch.send(CarCommand.Button("like"))
        watch.send(CarCommand.Button("gone"))
        watch.send(CarCommand.Key(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_HEADSETHOOK)))
        val hook = "key ${KeyEvent.KEYCODE_HEADSETHOOK} ${KeyEvent.ACTION_DOWN}"
        assertEquals(listOf("pause", "next", "seek 5000", "custom like 7", hook), pressed)
        assertEquals("a press says nothing of the state", emptyList<String>(), new())
        assertTrue(shadowOf(audio).dispatchedMediaKeyEvents.isEmpty())
    }

    @Test fun `without music only play goes on, to the app Android would wake, never to Sukrara or a call`() {
        watch.start(listener)

        fun sent(): List<Pair<Int, Int>> {
            val events = shadowOf(audio).dispatchedMediaKeyEvents.map { it.keyCode to it.action }
            shadowOf(audio).clearDispatchedMediaKeyEvents()
            return events
        }
        val key = CarCommand.Key(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        givesKeys(null, "com.a")
        watch.send(CarCommand.Play)
        val play = KeyEvent.KEYCODE_MEDIA_PLAY
        assertEquals(listOf(play to KeyEvent.ACTION_DOWN, play to KeyEvent.ACTION_UP), sent())
        watch.send(key)
        assertEquals(1, sent().size)
        watch.send(CarCommand.Next)
        watch.send(CarCommand.Pause)
        watch.send(CarCommand.Key(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT)))
        assertEquals(emptyList<Any>(), sent())

        fun nothing(why: String) {
            watch.send(CarCommand.Play)
            watch.send(key)
            assertEquals(why, emptyList<Any>(), sent())
        }
        givesKeys(null, app.packageName)
        nothing("it would come back here without end")
        givesKeys(null, "")
        nothing("nobody has them")
        givesKeys(null, "com.a")
        audio.mode = AudioManager.MODE_IN_CALL
        nothing("a call has them")
        audio.mode = AudioManager.MODE_NORMAL
        Phone.allowed = false
        nothing("it can't be told")
    }

    private companion object {
        val pressed = mutableListOf<String>()
    }
}

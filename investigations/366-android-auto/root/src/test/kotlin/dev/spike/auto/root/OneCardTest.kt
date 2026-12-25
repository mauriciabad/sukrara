// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.root

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager.OnActiveSessionsChangedListener
import android.net.Uri
import android.os.Handler
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

private const val SPOTIFY = "com.spotify.music"
private const val THEIRS = "content://com.spotify.mobile.android.mediaapi/spotify%3Aimage%3Aab67?transformation=NONE"
private const val OURS = "content://app.mauri.sukrara.carcover/"

/** The music's two cards, as a stand-in Android Auto hears of them. */
@RunWith(RobolectricTestRunner::class)
class OneCardTest {
    private val app: Context = RuntimeEnvironment.getApplication()
    private val said = ArrayList<String>()
    private val hooks = FakeHooks()
    private val cover = Cover { said += it }
    private val one = OneCard({ said += it }, cover::refresh)

    private fun pass() = shadowOf(Looper.getMainLooper()).idle()

    private fun player(
        name: String,
        metadata: MediaMetadata,
    ) = MediaController(app, MediaSession(app, name).sessionToken).also {
        shadowOf(it).setPackageName(name)
        shadowOf(it).setMetadata(metadata)
    }

    private val picture = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)

    private fun song(
        title: String,
        address: String?,
    ): MediaMetadata =
        MediaMetadata
            .Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, picture)
            .apply { address?.let { putString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, it) } }
            .build()

    private val spotify = player(SPOTIFY, song("A song", THEIRS))
    private val sukrara = player(OneCard.SUKRARA, song("A song", "${OURS}first"))
    private val youtube = player("com.google.android.youtube", song("A film", null))

    /** Android Auto's listener for the list of players, and for one player's songs. */
    private class AndroidAuto :
        MediaController.Callback(),
        OnActiveSessionsChangedListener {
        val lists = ArrayList<List<String>>()
        val addresses = ArrayList<String?>()
        lateinit var dress: (MediaMetadata?) -> MediaMetadata?
        lateinit var only: (List<MediaController>) -> List<MediaController>

        override fun onActiveSessionsChanged(controllers: List<MediaController>?) {
            lists += only(controllers.orEmpty()).map { it.packageName }
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            addresses += dress(metadata)?.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
        }
    }

    private val auto = AndroidAuto()

    private fun before(
        name: String,
        self: Any?,
        vararg args: Any?,
    ): List<Any?> = hooks.before.entries.first { it.key.name == name && it.key.parameterCount == args.size }.value(self, args.toList())

    /** What `getActiveSessions` answers Android Auto when Android says [list]. */
    private fun asked(vararg list: MediaController) =
        (hooks.after.entries.single { it.key.name == "getActiveSessions" }.value(null, listOf(ComponentName("a", "b")), list.toList()) as List<*>)
            .map { (it as MediaController).packageName }

    /** Android tells its list, as a player comes or goes. */
    private fun told(vararg list: MediaController): List<String> {
        auto.onActiveSessionsChanged(list.toList())
        pass()
        return auto.lists.last()
    }

    /** Android Auto is up, and listens. */
    private fun start(keep: Keep?) {
        cover.one = one
        cover.install(hooks)
        one.install(hooks)
        @Suppress("UNCHECKED_CAST")
        auto.only = { list -> before("onActiveSessionsChanged", auto, list).single() as List<MediaController> }
        auto.dress = { md -> cover.dress(SPOTIFY, md) }
        before("addOnActiveSessionsChangedListener", null, auto, null)
        before("registerCallback", spotify, auto, Handler(Looper.getMainLooper()))
        one.choose(keep)
        pass()
        auto.addresses.clear()
    }

    private fun coverOf(md: MediaMetadata) = cover.dress(SPOTIFY, md)!!.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)

    /** What opening [address] opens. */
    private fun opened(address: String?) = before("openInputStream", app.contentResolver, Uri.parse(address)).single().toString()

    /** Sukrara posts another cover, or another song. */
    private fun sukraraSays(md: MediaMetadata) {
        shadowOf(sukrara).setMetadata(md)
        shadowOf(sukrara).callbacks.toList().forEach { it.onMetadataChanged(md) }
        pass()
    }

    @Test fun `the music app's card stays, with the cover that Sukrara drew`() {
        start(Keep.PLAYER)
        assertEquals(listOf(SPOTIFY, "com.google.android.youtube"), asked(sukrara, spotify, youtube))
        pass()
        val dressed = coverOf(song("A song", THEIRS))
        // Android Auto loads only addresses of the app they come from
        assertEquals("com.spotify.mobile.android.mediaapi", Uri.parse(dressed).authority)
        assertEquals("NONE", Uri.parse(dressed).getQueryParameter("transformation"))
        assertEquals("${OURS}first", opened(dressed))
        assertEquals(THEIRS, opened(THEIRS))
        // told what it has already
        assertEquals(dressed, auto.addresses.last())
    }

    @Test fun `the picture itself stays the song's, for the car's own screens`() {
        start(Keep.PLAYER)
        told(sukrara, spotify)
        assertSame(picture, cover.dress(SPOTIFY, song("A song", THEIRS))!!.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART))
    }

    @Test fun `the play button gets the range's colour, and no glucose is in any text`() {
        start(Keep.PLAYER)
        shadowOf(sukrara).setMetadata(MediaMetadata.Builder(song("A song", "${OURS}low")).putLong(OneCard.COLOURS[0], 0xFFF0524FL).build())
        told(sukrara, spotify)
        val dressed = cover.dress(SPOTIFY, song("A song", THEIRS))!!
        assertEquals(0xFFF0524FL, dressed.getLong(OneCard.COLOURS[0]))
        assertFalse(dressed.containsKey(OneCard.COLOURS[1]))
        assertEquals("A song", dressed.getString(MediaMetadata.METADATA_KEY_TITLE))
    }

    @Test fun `each new cover reaches the music app's card once, and dressing twice changes nothing`() {
        start(Keep.PLAYER)
        told(sukrara, spotify)
        auto.addresses.clear()
        sukraraSays(song("A song", "${OURS}second"))
        assertEquals(1, auto.addresses.size)
        assertEquals("${OURS}second", opened(auto.addresses.single()))
        val dressed = cover.dress(SPOTIFY, song("A song", THEIRS))!!
        assertSame(dressed, cover.dress(SPOTIFY, dressed))
    }

    @Test fun `no song gets another one's cover`() {
        start(Keep.PLAYER)
        told(sukrara, spotify)
        val next = song("Another song", THEIRS)
        // Sukrara still has the song before: the real cover, and still one card
        assertSame(next, cover.dress(SPOTIFY, next))
        assertEquals(listOf(SPOTIFY), asked(sukrara, spotify))
        sukraraSays(song("Another song", "${OURS}next"))
        assertEquals("${OURS}next", opened(coverOf(next)))
        // another player's card is never touched
        val film = song("Another song", null)
        assertSame(film, cover.dress("com.google.android.youtube", film))
    }

    @Test fun `when Sukrara's copy goes, the real cover comes back`() {
        start(Keep.PLAYER)
        told(sukrara, spotify)
        assertEquals("${OURS}first", opened(auto.addresses.last()))
        assertEquals(listOf(SPOTIFY), told(spotify))
        assertEquals(THEIRS, auto.addresses.last())
        assertTrue(said.last(), said.contains("one card: both are the real ones again"))
        // and it doesn't listen to it any more
        assertTrue(shadowOf(sukrara).callbacks.isEmpty())
    }

    @Test fun `Sukrara's card without music stays, and the copy hides once a song is there`() {
        start(Keep.PLAYER)
        shadowOf(sukrara).setMetadata(song("Glucose", "${OURS}own"))
        assertEquals(listOf(OneCard.SUKRARA, SPOTIFY), told(sukrara, spotify))
        sukraraSays(song("A song", "${OURS}first"))
        // told again by the module: Android wouldn't
        assertEquals(listOf(SPOTIFY), auto.lists.last())
        assertEquals("${OURS}first", opened(auto.addresses.last()))
    }

    @Test fun `with the copy chosen the music app's player leaves the list, and is back when the copy goes`() {
        start(Keep.COPY)
        assertEquals(listOf(OneCard.SUKRARA, "com.google.android.youtube"), told(sukrara, spotify, youtube))
        val song = song("A song", THEIRS)
        assertSame(song, cover.dress(SPOTIFY, song))
        assertEquals(listOf(SPOTIFY, "com.google.android.youtube"), told(spotify, youtube))
    }

    @Test fun `changed or turned off while the car is connected, it acts at once`() {
        start(null)
        assertEquals(listOf(OneCard.SUKRARA, SPOTIFY), told(sukrara, spotify))
        one.choose(Keep.PLAYER)
        pass()
        assertEquals(listOf(SPOTIFY), auto.lists.last())
        assertEquals("${OURS}first", opened(auto.addresses.last()))
        one.off()
        pass()
        assertEquals(listOf(OneCard.SUKRARA, SPOTIFY), auto.lists.last())
        assertEquals(THEIRS, auto.addresses.last())
        one.choose(Keep.PLAYER)
        pass()
        assertEquals("off until this process ends", listOf(OneCard.SUKRARA, SPOTIFY), asked(sukrara, spotify))
    }

    @Test fun `our mark leads to Sukrara's covers only`() {
        start(Keep.PLAYER)
        val bad = "$THEIRS&${OneCard.MARK}=${Uri.encode("content://com.android.contacts/1")}"
        assertEquals(bad, opened(bad))
        assertFalse(said.toString(), said.any { "failed" in it })
        assertNull(cover.dress(SPOTIFY, null))
    }

    @Test fun `a player without an address gets Sukrara's own, and the log says so`() {
        start(Keep.PLAYER)
        shadowOf(spotify).setMetadata(song("A song", null))
        told(sukrara, spotify)
        assertEquals("${OURS}first", coverOf(song("A song", null)))
        assertTrue(said.any { it.startsWith("one card: $SPOTIFY gives no address") })
    }
}

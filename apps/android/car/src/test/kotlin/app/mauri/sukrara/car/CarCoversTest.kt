// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.content.pm.ProviderInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.ParcelFileDescriptor
import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.cover
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowPausedAsyncTask
import java.io.FileNotFoundException
import java.time.Instant

/** The covers by address: to Android Auto alone, the newest two, and nothing once they are cleared (#366). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33, 36])
class CarCoversTest {
    private val authority = "app.mauri.sukrara.carcover"
    private val shelf = MemoryShelf(authority)
    private val provider =
        Robolectric
            .buildContentProvider(CarCoverProvider::class.java)
            .create(ProviderInfo().also { it.authority = authority })
            .get()

    private fun held() = shelf.held.value?.address

    /** A cover with the glucose on it, or with a letter instead. */
    private fun request(letter: Char? = null): CoverRequest {
        val r = Reading(Instant.ofEpochSecond(1_000), 124, null, SourceId.Libre3)
        val config = GraphConfig()
        return CoverRequest(
            glucose = GlucoseState.Initial.copy(spec = SourceSpec.YourSensor, latest = r, recent = listOf(r)),
            treatments = emptyList(),
            pump = PumpState.None,
            config = config,
            stored = emptyList(),
            older = emptyList(),
            cover = CarChoices().cover(config),
            song = null,
            faces = Faces(Face.Glucose, Face.Plain),
            wheel = null,
            step = null,
            oldAt = 1_301,
            written = "",
            letter = letter,
        )
    }

    private fun picture() = Bitmap.createBitmap(6, 6, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }

    @Before fun setUp() {
        CarCoverProvider.shelf = shelf
        shadowOf(provider).setCallingPackage(AndroidCarLink.ANDROID_AUTO)
        // the pipe is a file here: written before it is read
        ShadowPausedAsyncTask.overrideExecutor { it.run() }
    }

    @After fun tearDown() {
        CarCoverProvider.shelf = null
    }

    @Test fun `every picture has an address of its own that says nothing`() {
        val picture = picture()
        val addresses = List(20) { shelf.put(picture) }
        assertEquals(20, addresses.toSet().size)
        for (a in addresses) {
            assertEquals("content", a.scheme)
            assertEquals(authority, a.authority)
            assertTrue(a.pathSegments.single(), a.pathSegments.single().matches(Regex("[0-9a-f-]{36}")))
        }
    }

    @Test fun `only the newest two are kept, none after clearing`() {
        val (old, before, newest) = List(3) { shelf.put(picture()) }
        assertNull(shelf.open(old))
        assertTrue(shelf.open(before) != null && shelf.open(newest) != null)
        assertEquals(newest, held())
        shelf.clear()
        assertNull("nothing is held of a card that is gone", held())
        assertThrows(FileNotFoundException::class.java) { provider.openFile(newest, "r") }
        assertNull(provider.getType(newest))
    }

    @Test fun `Android Auto reads the picture`() {
        val address = shelf.put(picture())
        assertEquals("image/png", provider.getType(address))
        val read = ParcelFileDescriptor.AutoCloseInputStream(provider.openFile(address, "r")).use { BitmapFactory.decodeStream(it) }
        assertEquals(6, read.width)
        assertEquals(address, held())
        val lines = ShadowLog.getLogsForTag(CAR_TAG).map { it.msg }
        assertEquals(listOf("cover ${address.short} opened after 0 s"), lines)
    }

    @Test fun `nobody else does, nobody writes, and nothing is listed`() {
        val address = shelf.put(picture())
        assertThrows(SecurityException::class.java) { provider.openFile(address, "rw") }
        for (caller in listOf("com.other", null, "app.mauri.sukrara")) {
            shadowOf(provider).setCallingPackage(caller)
            assertThrows(SecurityException::class.java) { provider.openFile(address, "r") }
        }
        assertNull(held())
        val refused = ShadowLog.getLogsForTag(CAR_TAG).map { it.msg }
        assertEquals(listOf("com.other", "null", "app.mauri.sukrara").map { "cover refused to $it" }, refused)
        assertNull(provider.query(Uri.parse("content://$authority"), null, null, null, null))
    }

    @Test fun `what the car holds is the newest that it opened, with what stands on it`() {
        val glucose = request()
        val first = shelf.put(picture(), glucose)
        val then = shelf.put(picture())
        shelf.open(first)
        assertSame(glucose.glucose, shelf.held.value!!.glucose)
        assertEquals(1_301L, shelf.held.value!!.oldAt)
        shelf.open(then)
        assertEquals(then, held())
        assertNull("the song's own cover", shelf.held.value!!.glucose)
        assertNull(shelf.held.value!!.oldAt)
        val late = shelf.put(picture(), glucose)
        val newest = shelf.put(picture(), request(letter = 'A'))
        shelf.open(newest)
        shelf.open(late)
        assertEquals("one that is opened after a newer one isn't what the car shows", newest, held())
        assertNull("a letter is no glucose", shelf.held.value!!.glucose)
    }

    @Test fun `as a card goes its last cover stays, and no glucose can be opened any more`() {
        val glucose = shelf.put(picture(), request())
        val own = shelf.put(picture())
        shelf.open(glucose)
        shelf.takeGlucose()
        assertThrows(FileNotFoundException::class.java) { provider.openFile(glucose, "r") }
        assertTrue(shelf.has(own))
        assertEquals("the car has it all the same", glucose, held())
        shelf.cardGone()
        assertNull(held())
        assertTrue(shelf.open(own) != null)
    }

    @Test fun `a song without glucose has its own cover twice, without one a dark picture`() {
        val cover = picture()
        val own = plainPictures(Song("Song", null, null, 0, cover), shelf)
        assertSame(cover, own.bitmap)
        assertSame(cover, shelf.open(own.address))
        assertNull(own.accent)
        val none = plainPictures(Song("Song", null, null, 0, null), shelf)
        assertSame(DARK, none.bitmap)
    }
}

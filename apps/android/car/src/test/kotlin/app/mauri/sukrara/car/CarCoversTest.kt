// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.content.pm.ProviderInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.flow.SharedFlow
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

    private fun opened(): List<Uri> = (shelf.opened as SharedFlow<Uri>).replayCache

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
        shelf.open(newest)
        assertEquals("each once, in order", listOf(before, newest), opened())
        shelf.clear()
        assertThrows(FileNotFoundException::class.java) { provider.openFile(newest, "r") }
        assertNull(provider.getType(newest))
    }

    @Test fun `Android Auto reads the picture`() {
        val address = shelf.put(picture())
        assertEquals("image/png", provider.getType(address))
        val read = ParcelFileDescriptor.AutoCloseInputStream(provider.openFile(address, "r")).use { BitmapFactory.decodeStream(it) }
        assertEquals(6, read.width)
        assertEquals(listOf(address), opened())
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
        assertEquals(emptyList<Uri>(), opened())
        val refused = ShadowLog.getLogsForTag(CAR_TAG).map { it.msg }
        assertEquals(listOf("com.other", "null", "app.mauri.sukrara").map { "cover refused to $it" }, refused)
        assertNull(provider.query(Uri.parse("content://$authority"), null, null, null, null))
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

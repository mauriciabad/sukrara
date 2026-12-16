// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.help

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.ceil
import kotlin.random.Random

/** What is covered isn't in the picture that goes, and nothing the original file said beside its pixels is either. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class PicturesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun picture() = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }

    @Test
    fun `every pixel a box touches is black, the rest is as it was`() {
        val out = Pictures.covered(picture(), listOf(CoverBox(10.6f, 10.2f, 20.3f, 20.9f)))
        for (x in 0 until 40) {
            for (y in 0 until 40) {
                val under = x in 10..20 && y in 10..20
                assertEquals("$x,$y", if (under) Color.BLACK else Color.RED, out.getPixel(x, y))
            }
        }
    }

    @Test
    fun `the file that goes is a new one with the pixels alone`() {
        // a JPEG with a place in its EXIF, as a camera writes it
        val photo = File(tmp.root, "photo.jpg")
        photo.outputStream().use { picture().compress(Bitmap.CompressFormat.JPEG, 95, it) }
        val exif = "Exif\u0000\u0000II*\u0000SECRET-PLACE 41.38N 2.17E".encodeToByteArray()
        val bytes = photo.readBytes()
        val segment = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), 0, (exif.size + 2).toByte()) + exif
        photo.writeBytes(bytes.copyOfRange(0, 2) + segment + bytes.copyOfRange(2, bytes.size))

        val read = checkNotNull(Pictures.read(photo))
        val sent = checkNotNull(Pictures.write(Pictures.covered(read, emptyList()), File(tmp.root, "draft"), "picture-1"))
        assertEquals("png", sent.extension)
        assertEquals(-1, String(sent.readBytes(), Charsets.ISO_8859_1).indexOf("SECRET-PLACE"))
        assertNotNull(Pictures.read(sent))
    }

    /** The file itself, read back: nothing of the picture under either box, whole or at its edges; a photo's JPEG too. */
    @Test
    fun `in the saved file there is nothing under a box`() {
        val boxes = listOf(CoverBox(10.6f, 10.2f, 90.3f, 30.9f), CoverBox(200f, 150f, 280f, 190f))
        val secret = Random(7)
        for (side in listOf(400, 1_400)) {
            // noise: what a PNG or a JPEG can hide least
            val b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            b.setPixels(
                IntArray(side * side) { Color.rgb(secret.nextInt(128, 256), secret.nextInt(128, 256), 255) },
                0,
                side,
                0,
                0,
                side,
                side,
            )
            val file = checkNotNull(Pictures.write(Pictures.covered(b, boxes), File(tmp.root, "sent"), "picture-$side"))
            assertEquals(if (side == 400) "png" else "jpg", file.extension)
            val read = checkNotNull(Pictures.read(file))
            for (box in boxes) {
                for (x in box.left.toInt() until ceil(box.right).toInt()) {
                    for (y in box.top.toInt() until ceil(box.bottom).toInt()) {
                        val edge = x < box.left + EDGE || x > box.right - EDGE || y < box.top + EDGE || y > box.bottom - EDGE
                        val p = read.getPixel(x, y)
                        // a JPEG blurs its 16-pixel blocks: light from outside may reach over an edge, never from under it
                        if (file.extension ==
                            "png"
                        ) {
                            assertEquals("$x,$y", Color.BLACK, p)
                        } else if (!edge) {
                            assertTrue("$x,$y", Color.red(p) < 8)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `what isn't a picture is refused`() {
        val text = File(tmp.root, "x.png").apply { writeText("not a picture") }
        assertNull(Pictures.read(text))
        assertNull(Pictures.read(context, android.net.Uri.fromFile(text)))
    }

    private companion object {
        const val EDGE = 16
    }
}

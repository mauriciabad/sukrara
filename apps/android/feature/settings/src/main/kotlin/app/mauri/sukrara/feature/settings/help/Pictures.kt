// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.help

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.net.Uri
import java.io.File
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

/**
 * The pictures of a report. The person's own file is only read, once; what is kept and sent is a new image made from
 * the pixels after the boxes are painted into them, so neither what is under a box nor what the file says beside the
 * picture (the place, the time, the camera) is in it.
 */
object Pictures {
    /** The longest side kept: a whole phone screenshot, or a photo small enough for an email. */
    private const val LONGEST = 2_600

    /** A bigger PNG than this (a photo) is kept as a JPEG. */
    private const val BIG = 3L * 1024 * 1024
    private const val QUALITY = 88

    /** [uri]'s picture, at most [LONGEST] pixels long; null when it can't be read as one. */
    @Suppress("TooGenericExceptionCaught") // whatever another app hands over
    fun read(
        context: Context,
        uri: Uri,
    ): Bitmap? =
        try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                val longest = max(info.size.width, info.size.height)
                if (longest > LONGEST) {
                    val by = LONGEST.toFloat() / longest
                    decoder.setTargetSize(max(1, (info.size.width * by).toInt()), max(1, (info.size.height * by).toInt()))
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }

    /** A picture of the report's own. */
    fun read(file: File): Bitmap? =
        runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { d, _, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }
        }.getOrNull()

    /** A new picture of [picture]'s pixels with each of [boxes] black, whole pixels outwards: nothing shows at an edge. */
    fun covered(
        picture: Bitmap,
        boxes: List<CoverBox>,
    ): Bitmap {
        val out = Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        // transparent parts of a picture may hide pixels of another colour: on white, like every viewer shows them
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(picture, 0f, 0f, null)
        val black =
            Paint().apply {
                color = Color.BLACK
                isAntiAlias = false
                style = Paint.Style.FILL
            }
        for (b in boxes) canvas.drawRect(floor(b.left), floor(b.top), ceil(b.right), ceil(b.bottom), black)
        return out
    }

    /** Writes [picture] into [dir] as `<name>.png` (a photo: `.jpg`); returns the file, null when it can't be written. */
    fun write(
        picture: Bitmap,
        dir: File,
        name: String,
    ): File? =
        runCatching {
            dir.mkdirs()
            val png = File(dir, "$name.png")
            png.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (png.length() <= BIG) return@runCatching png
            png.delete()
            File(dir, "$name.jpg").also { f -> f.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) } }
        }.getOrNull()
}

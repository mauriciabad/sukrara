// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.buildlogic

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What a screenshot golden keeps in git instead of its picture (`goldens/<name>.txt`, two lines):
 *
 *     <machine> <sha256 of the pixels>
 *     <w>x<h>:<base64 of the deflated mean colour (RGBA, 0–255) of every CELL × CELL px cell>
 *
 * The same machine (`linux-amd64` on CI) draws every golden to the same pixels, so there the hash decides: any changed
 * pixel fails, as Roborazzi's own comparison did. Another machine draws antialiasing and blending ±1–2 levels apart, so
 * there the cells decide: a golden changed when a cell's channel moved by [MOVED] or more, which a moved, recoloured or
 * missing element does and machine noise never does (docs/DEVELOPMENT.md "Screenshot goldens" has the numbers).
 */
data class GoldenFingerprint(val machine: String, val hash: String, val cells: Cells) {
    fun text() = "$machine $hash\n${encode(cells)}\n"

    class Cells(val width: Int, val height: Int, val values: ByteArray) {
        val columns get() = (width + CELL - 1) / CELL
        val rows get() = (height + CELL - 1) / CELL

        fun at(column: Int, row: Int, channel: Int) = values[(row * columns + column) * 4 + channel].toInt() and 0xff
    }

    companion object {
        const val CELL = 8
        const val MOVED = 4

        /** The machine CI records and verifies on (ubuntu-latest): its hashes are the ones a recording keeps. */
        const val CI = "linux-amd64"

        /** [CI], `mac-aarch64`…: pixels are compared exactly only on the machine that recorded them. */
        val MACHINE: String =
            System.getProperty("os.name").lowercase().let { if (it.startsWith("mac")) "mac" else it.substringBefore(' ') } +
                "-" + System.getProperty("os.arch")

        fun of(image: BufferedImage, machine: String = MACHINE) = GoldenFingerprint(machine, hash(image), cells(image))

        fun parse(text: String): GoldenFingerprint {
            val lines = text.lines()
            val (machine, hash) = lines[0].split(' ', limit = 2)
            return GoldenFingerprint(machine, hash, decode(lines[1]))
        }

        fun hash(image: BufferedImage): String {
            val md = MessageDigest.getInstance("SHA-256")
            md.update("${image.width}x${image.height}".toByteArray())
            val row = IntArray(image.width)
            val bytes = ByteArray(row.size * 4)
            for (y in 0 until image.height) {
                image.getRGB(0, y, image.width, 1, row, 0, image.width)
                for (i in row.indices) {
                    bytes[i * 4] = (row[i] ushr 24).toByte()
                    bytes[i * 4 + 1] = (row[i] shr 16).toByte()
                    bytes[i * 4 + 2] = (row[i] shr 8).toByte()
                    bytes[i * 4 + 3] = row[i].toByte()
                }
                md.update(bytes)
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        fun cells(image: BufferedImage): Cells {
            val w = image.width
            val h = image.height
            val columns = (w + CELL - 1) / CELL
            val rows = (h + CELL - 1) / CELL
            val sums = LongArray(columns * rows * 4)
            val counts = IntArray(columns * rows)
            val row = IntArray(w)
            for (y in 0 until h) {
                image.getRGB(0, y, w, 1, row, 0, w)
                val base = (y / CELL) * columns
                for (x in 0 until w) {
                    val argb = row[x]
                    val c = base + x / CELL
                    sums[c * 4] += (argb shr 16 and 0xff).toLong()
                    sums[c * 4 + 1] += (argb shr 8 and 0xff).toLong()
                    sums[c * 4 + 2] += (argb and 0xff).toLong()
                    sums[c * 4 + 3] += (argb ushr 24).toLong()
                    counts[c]++
                }
            }
            return Cells(w, h, ByteArray(sums.size) { (sums[it].toDouble() / counts[it / 4]).roundToInt().toByte() })
        }

        fun encode(cells: Cells): String {
            val deflater = Deflater(Deflater.BEST_COMPRESSION)
            deflater.setInput(cells.values)
            deflater.finish()
            val out = ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf))
            deflater.end()
            return "${cells.width}x${cells.height}:" + Base64.getEncoder().encodeToString(out.toByteArray())
        }

        fun decode(text: String): Cells {
            val (size, data) = text.trim().split(':', limit = 2)
            val (w, h) = size.split('x').map(String::toInt)
            val expected = ((w + CELL - 1) / CELL) * ((h + CELL - 1) / CELL) * 4
            val inflater = Inflater()
            inflater.setInput(Base64.getDecoder().decode(data))
            val values = ByteArray(expected)
            var n = 0
            while (n < expected && !inflater.finished()) n += inflater.inflate(values, n, expected - n)
            inflater.end()
            require(n == expected) { "cells of ${w}x$h with $n of their $expected values" }
            return Cells(w, h, values)
        }

        /** The cells whose colour moved by [MOVED] or more, as (column, row); null when the sizes differ. */
        fun changed(want: Cells, got: Cells): List<Pair<Int, Int>>? {
            if (want.width != got.width || want.height != got.height) return null
            val out = mutableListOf<Pair<Int, Int>>()
            for (r in 0 until want.rows) {
                for (c in 0 until want.columns) {
                    if ((0 until 4).any { abs(want.at(c, r, it) - got.at(c, r, it)) >= MOVED }) out += c to r
                }
            }
            return out
        }

        /** The reference as its cells keep it: every cell filled with its mean colour. */
        fun picture(cells: Cells): BufferedImage {
            val out = BufferedImage(cells.width, cells.height, BufferedImage.TYPE_INT_ARGB)
            for (y in 0 until cells.height) {
                for (x in 0 until cells.width) {
                    val c = x / CELL
                    val r = y / CELL
                    val argb = (cells.at(c, r, 3) shl 24) or (cells.at(c, r, 0) shl 16) or (cells.at(c, r, 1) shl 8) or
                        cells.at(c, r, 2)
                    out.setRGB(x, y, argb)
                }
            }
            return out
        }

        /** [actual] faded to grey, with the [changed] cells in red: where to look. */
        fun diff(actual: BufferedImage, changed: List<Pair<Int, Int>>): BufferedImage {
            val out = BufferedImage(actual.width, actual.height, BufferedImage.TYPE_INT_ARGB)
            for (y in 0 until actual.height) {
                for (x in 0 until actual.width) {
                    val p = actual.getRGB(x, y)
                    val faded = 192 + ((p shr 16 and 0xff) + (p shr 8 and 0xff) + (p and 0xff)) / 12
                    out.setRGB(x, y, (0xff shl 24) or (faded shl 16) or (faded shl 8) or faded)
                }
            }
            for ((c, r) in changed) {
                for (y in r * CELL until minOf(actual.height, (r + 1) * CELL)) {
                    for (x in c * CELL until minOf(actual.width, (c + 1) * CELL)) {
                        val g = out.getRGB(x, y) and 0xff
                        out.setRGB(x, y, (0xff shl 24) or (0xe0 shl 16) or ((g / 3) shl 8) or (g / 3))
                    }
                }
            }
            return out
        }
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.nio

/** Big-endian, as the JDK's is by default. Past its end it throws, as there. */
class ByteBuffer private constructor(private val bytes: ByteArray) {
    private var at = 0

    val short: Short get() = ((next() shl 8) or next()).toShort()

    private fun next(): Int = bytes[at++].toInt() and 0xFF

    fun putShort(v: Short): ByteBuffer = put(byteArrayOf((v.toInt() shr 8).toByte(), v.toByte()), 0, 2)

    fun put(from: ByteArray, offset: Int, length: Int): ByteBuffer {
        from.copyInto(bytes, at, offset, offset + length)
        at += length
        return this
    }

    fun array(): ByteArray = bytes

    companion object {
        fun allocate(size: Int) = ByteBuffer(ByteArray(size))

        fun wrap(bytes: ByteArray) = ByteBuffer(bytes)
    }
}

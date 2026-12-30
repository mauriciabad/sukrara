// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.nio

/** Big-endian, as the JDK's is by default. Past its end it throws, as there. */
class ByteBuffer private constructor(private val bytes: ByteArray, private var at: Int, private val end: Int) {
    val short: Short get() = ((next() shl 8) or next()).toShort()

    val int: Int get() = (next() shl 24) or (next() shl 16) or (next() shl 8) or next()

    private fun next(): Int = get().toInt() and 0xFF

    private fun room(length: Int) {
        if (length > end - at) throw IndexOutOfBoundsException("$length bytes at $at of $end")
    }

    fun get(): Byte {
        room(1)
        return bytes[at++]
    }

    fun get(into: ByteArray): ByteBuffer {
        room(into.size)
        bytes.copyInto(into, 0, at, at + into.size)
        at += into.size
        return this
    }

    fun put(v: Byte): ByteBuffer = put(byteArrayOf(v))

    fun putShort(v: Short): ByteBuffer = put(byteArrayOf((v.toInt() shr 8).toByte(), v.toByte()))

    fun putInt(v: Int): ByteBuffer = putShort((v shr 16).toShort()).putShort(v.toShort())

    fun put(from: ByteArray): ByteBuffer = put(from, 0, from.size)

    fun put(from: ByteArray, offset: Int, length: Int): ByteBuffer {
        room(length)
        from.copyInto(bytes, at, offset, offset + length)
        at += length
        return this
    }

    fun position(): Int = at

    fun position(to: Int): ByteBuffer {
        require(to in 0..end) { "position $to of $end" }
        at = to
        return this
    }

    fun capacity(): Int = bytes.size

    fun remaining(): Int = end - at

    fun hasRemaining(): Boolean = at < end

    fun array(): ByteArray = bytes

    companion object {
        fun allocate(size: Int) = wrap(ByteArray(size))

        fun wrap(bytes: ByteArray) = ByteBuffer(bytes, 0, bytes.size)

        fun wrap(bytes: ByteArray, offset: Int, length: Int) = ByteBuffer(bytes, offset, offset + length)
    }
}

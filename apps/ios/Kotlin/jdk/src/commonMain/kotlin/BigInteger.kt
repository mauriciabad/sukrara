// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.math

/**
 * Whole numbers from 0 up, by their bytes: enough to look at a key ([signum], [compareTo]) and to make a short code of a hash
 * ([mod]). Nothing secret is calculated with it.
 */
class BigInteger private constructor(private val bytes: ByteArray) : Comparable<BigInteger> {
    constructor(signum: Int, magnitude: ByteArray) : this(magnitude.dropWhile { it == 0.toByte() }.toByteArray()) {
        require(signum == 1)
    }

    constructor(text: String, radix: Int) : this(1, text.also { require(radix == 16) }.hexToByteArray())

    fun signum(): Int = if (bytes.isEmpty()) 0 else 1

    fun mod(m: BigInteger): BigInteger = m.long().let { by -> valueOf(bytes.fold(0L) { r, b -> (r * 256 + (b.toInt() and 0xFF)) % by }) }

    private fun long(): Long = bytes.also { check(it.size < 7) { "too large" } }.fold(0L) { r, b -> r * 256 + (b.toInt() and 0xFF) }

    override fun compareTo(other: BigInteger): Int {
        if (bytes.size != other.bytes.size) return bytes.size.compareTo(other.bytes.size)
        for (i in bytes.indices) if (bytes[i] != other.bytes[i]) return bytes[i].toUByte().compareTo(other.bytes[i].toUByte())
        return 0
    }

    override fun equals(other: Any?): Boolean = other is BigInteger && other.bytes.contentEquals(bytes)

    override fun hashCode(): Int = bytes.contentHashCode()

    override fun toString(): String = long().toString()

    companion object {
        fun valueOf(v: Long): BigInteger {
            require(v >= 0)
            return BigInteger(1, ByteArray(8) { (v shr (56 - 8 * it)).toByte() })
        }
    }
}

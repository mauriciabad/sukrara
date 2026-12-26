// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.lang

import platform.Foundation.NSDate
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSThread
import platform.Foundation.timeIntervalSince1970
import kotlin.math.floor as down
import kotlin.math.pow as raised

/** Never thrown: on Apple's systems a stack that ends ends the app. */
class StackOverflowError : Error()

object System {
    fun currentTimeMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

    /** Goes on evenly, whatever is done to the clock. */
    fun nanoTime(): Long = (NSProcessInfo.processInfo.systemUptime * 1_000_000_000).toLong()
}

object Thread {
    fun sleep(ms: Long) = NSThread.sleepForTimeInterval(ms / 1000.0)
}

@kotlin.native.concurrent.ThreadLocal
private object OfThisThread {
    val values = HashMap<Any, Any?>()
}

/** One value for each thread. */
class ThreadLocal<T> {
    @Suppress("UNCHECKED_CAST")
    fun get(): T? = OfThisThread.values[this] as T?

    fun set(v: T?) {
        if (v == null) OfThisThread.values.remove(this) else OfThisThread.values[this] = v
    }
}

object Integer {
    fun toHexString(v: Int): String = v.toUInt().toString(16)
}

object Math {
    fun floor(x: Double): Double = down(x)

    /** A half goes up, also below zero. Not a number is 0. */
    fun round(x: Double): Long = down(x).let { if (x - it >= 0.5) it + 1 else it }.toLong()

    fun pow(x: Double, y: Double): Double = x.raised(y)

    fun floorMod(a: Long, b: Long): Long = a.mod(b)

    fun floorMod(a: Int, b: Int): Int = a.mod(b)

    fun floorDiv(a: Long, b: Long): Long = a.floorDiv(b)

    fun random(): Double = kotlin.random.Random.nextDouble()
}

object Character {
    const val FORMAT: Byte = 16

    fun codePointAt(s: CharSequence, i: Int): Int {
        val high = s[i]
        val low = s.getOrNull(i + 1)
        return if (high.isHighSurrogate() && low != null && low.isLowSurrogate()) {
            0x10000 + ((high.code - 0xD800) shl 10) + (low.code - 0xDC00)
        } else {
            high.code
        }
    }

    fun charCount(cp: Int): Int = if (cp >= 0x10000) 2 else 1

    fun toChars(cp: Int): CharArray =
        if (cp < 0x10000) {
            charArrayOf(cp.toChar())
        } else {
            charArrayOf((0xD800 + ((cp - 0x10000) shr 10)).toChar(), (0xDC00 + ((cp - 0x10000) and 0x3FF)).toChar())
        }

    fun isISOControl(c: Char): Boolean = c.isISOControl()

    /** Only [FORMAT] is told apart. */
    fun getType(c: Char): Int = if (c.category == CharCategory.FORMAT) FORMAT.toInt() else 0
}

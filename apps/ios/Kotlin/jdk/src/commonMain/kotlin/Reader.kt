// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.io

/** Text that is read a part at a time. */
abstract class Reader : AutoCloseable {
    /** How many characters came into [into] from [from] on, at most [count]; -1: it is over. */
    abstract fun read(into: CharArray, from: Int, count: Int): Int

    fun read(into: CharArray): Int = read(into, 0, into.size)

    override fun close() = Unit
}

class StringReader(private val text: String) : Reader() {
    private var at = 0

    override fun read(into: CharArray, from: Int, count: Int): Int {
        if (at >= text.length) return if (count == 0) 0 else -1
        val n = minOf(count, text.length - at)
        text.toCharArray(into, from, at, at + n)
        at += n
        return n
    }
}

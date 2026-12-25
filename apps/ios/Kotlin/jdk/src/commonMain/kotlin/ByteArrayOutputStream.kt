// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.io

class ByteArrayOutputStream(size: Int = 32) {
    private var bytes = ByteArray(size)
    private var used = 0

    fun size(): Int = used

    fun reset() {
        used = 0
    }

    fun write(b: Int) = write(byteArrayOf(b.toByte()))

    fun write(b: ByteArray) {
        if (used + b.size > bytes.size) bytes = bytes.copyOf(maxOf(bytes.size * 2, used + b.size))
        b.copyInto(bytes, used)
        used += b.size
    }

    fun toByteArray(): ByteArray = bytes.copyOf(used)
}

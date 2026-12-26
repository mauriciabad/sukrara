// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.io

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSize
import platform.Foundation.NSNumber
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread

/** A file of the app's own, by its path. */
class File(val path: String) {
    /** Bytes; 0 = there is none. */
    fun length(): Long = (NSFileManager.defaultManager.attributesOfItemAtPath(path, null)?.get(NSFileSize) as? NSNumber)?.longLongValue ?: 0

    fun delete(): Boolean = NSFileManager.defaultManager.removeItemAtPath(path, null)

    /** All of it. */
    fun readBytes(): ByteArray {
        val file = fopen(path, "rb") ?: throw IOException("no file")
        try {
            val out = ByteArrayOutputStream()
            val part = ByteArray(1 shl 16)
            while (true) {
                val n = part.usePinned { fread(it.addressOf(0), 1.convert(), part.size.convert(), file) }.toInt()
                if (n <= 0) return out.toByteArray()
                out.write(part.copyOf(n))
            }
        } finally {
            fclose(file)
        }
    }
}

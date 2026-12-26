// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.io

import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.stringWithContentsOfFile

/** Only to read a contract. */
class File(private val path: String) {
    @OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
    fun readText(): String = checkNotNull(NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, null)) { "no $path" }
}

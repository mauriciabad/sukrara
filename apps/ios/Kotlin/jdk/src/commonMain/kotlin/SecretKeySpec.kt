// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package javax.crypto.spec

class SecretKeySpec(internal val key: ByteArray, algorithm: String) {
    init {
        require(algorithm == "HmacSHA256") { "no $algorithm" }
        // the JDK refuses an empty one too
        require(key.isNotEmpty()) { "Empty key" }
    }
}

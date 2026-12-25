// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package javax.crypto

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.refTo
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CCHmac
import platform.CoreCrypto.kCCHmacAlgSHA256

/** Apple's own HMAC-SHA256. */
class Mac private constructor() {
    private var key = ByteArray(0)

    fun init(spec: javax.crypto.spec.SecretKeySpec) {
        key = spec.key
    }

    fun doFinal(data: ByteArray): ByteArray {
        val out = UByteArray(32)
        out.usePinned { o ->
            CCHmac(
                kCCHmacAlgSHA256,
                if (key.isEmpty()) null else key.refTo(0),
                key.size.convert(),
                if (data.isEmpty()) null else data.refTo(0),
                data.size.convert(),
                o.addressOf(0),
            )
        }
        return out.asByteArray()
    }

    companion object {
        fun getInstance(name: String): Mac = Mac().also { require(name == "HmacSHA256") { "no $name" } }
    }
}

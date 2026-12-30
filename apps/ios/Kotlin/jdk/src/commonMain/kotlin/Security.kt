// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.security

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.refTo
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CC_MD5
import platform.CoreCrypto.CC_SHA1
import platform.CoreCrypto.CC_SHA256
import platform.Security.SecRandomCopyBytes
import platform.Security.kSecRandomDefault

/** Apple's own SHA-256, SHA-1 and MD5: the last two only where a service asks for them. */
class MessageDigest private constructor(
    private val size: Int,
    private val hash: (CPointer<ByteVar>?, UInt, CPointer<UByteVar>) -> Unit,
) {
    fun digest(bytes: ByteArray): ByteArray {
        val out = UByteArray(size)
        out.usePinned { o ->
            if (bytes.isEmpty()) hash(null, 0u, o.addressOf(0)) else bytes.usePinned { hash(it.addressOf(0), bytes.size.convert(), o.addressOf(0)) }
        }
        return out.asByteArray()
    }

    companion object {
        fun getInstance(name: String): MessageDigest =
            when (name) {
                "SHA-256" -> MessageDigest(32) { p, n, o -> CC_SHA256(p, n, o) }
                "SHA-1" -> MessageDigest(20) { p, n, o -> CC_SHA1(p, n, o) }
                "MD5" -> MessageDigest(16) { p, n, o -> CC_MD5(p, n, o) }
                else -> error("no $name")
            }
    }
}

/** iOS's generator for keys. */
class SecureRandom : java.util.Random() {
    override fun nextBytes(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        check(SecRandomCopyBytes(kSecRandomDefault, bytes.size.convert(), bytes.refTo(0)) == 0) { "no randomness" }
    }
}

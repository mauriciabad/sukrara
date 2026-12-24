// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.platform

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Collections
import java.util.EnumMap
import java.util.IdentityHashMap
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

actual fun String.format(vararg args: Any?): String = java.lang.String.format(this, *args)

actual fun String.formatRoot(vararg args: Any?): String = java.lang.String.format(java.util.Locale.ROOT, this, *args)

actual fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

actual fun hmacSha256(
    key: ByteArray,
    data: ByteArray,
): ByteArray =
    Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256"))
        doFinal(data)
    }

private val rng = SecureRandom()

actual fun secureRandom(size: Int): ByteArray = ByteArray(size).also(rng::nextBytes)

actual fun nameUuid(bytes: ByteArray): String = UUID.nameUUIDFromBytes(bytes).toString()

actual class Lock

actual inline fun <T> locked(
    lock: Lock,
    block: () -> T,
): T = synchronized(lock, block)

actual typealias TreeMap<K, V> = java.util.TreeMap<K, V>

actual fun <K, V> TreeMap<K, V>.between(
    from: K,
    to: K,
): Map<K, V> = subMap(from, true, to, true)

actual fun <K : Any, V> identityMap(): MutableMap<K, V> = IdentityHashMap()

actual fun <T : Any> identitySet(): MutableSet<T> = Collections.newSetFromMap(IdentityHashMap())

actual inline fun <reified K : Enum<K>, V> enumMap(): MutableMap<K, V> = EnumMap(K::class.java)

actual typealias Uuid = UUID

actual fun uuidOf(text: String): Uuid = UUID.fromString(text)

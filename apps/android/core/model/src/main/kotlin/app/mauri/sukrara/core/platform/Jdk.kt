// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.platform

import kotlin.math.floor

/** `%d %s %0Nx %.Nf` and their `%1$…` forms, in the person's locale. */
expect fun String.format(vararg args: Any?): String

/** The same for a machine: plain digits and a point. */
expect fun String.formatRoot(vararg args: Any?): String

expect fun sha256(bytes: ByteArray): ByteArray

expect fun hmacSha256(
    key: ByteArray,
    data: ByteArray,
): ByteArray

expect fun secureRandom(size: Int): ByteArray

/** A version 3 (MD5) UUID, as java.util.UUID.nameUUIDFromBytes makes it. */
expect fun nameUuid(bytes: ByteArray): String

fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

/** This big-endian unsigned number modulo [m]. */
fun ByteArray.mod(m: Int): Int = fold(0L) { r, b -> (r * 256 + (b.toInt() and 0xFF)) % m }.toInt()

expect class Lock()

expect inline fun <T> locked(
    lock: Lock,
    block: () -> T,
): T

expect class TreeMap<K, V>() : MutableMap<K, V> {
    fun floorKey(key: K): K?

    fun ceilingKey(key: K): K?
}

/** The entries from [from] to [to], both included. */
expect fun <K, V> TreeMap<K, V>.between(
    from: K,
    to: K,
): Map<K, V>

/** By identity, not equality. */
expect fun <K : Any, V> identityMap(): MutableMap<K, V>

expect fun <T : Any> identitySet(): MutableSet<T>

/** In the enum's order. */
expect inline fun <reified K : Enum<K>, V> enumMap(): MutableMap<K, V>

expect class Uuid

expect fun uuidOf(text: String): Uuid

/** java.lang.Math.round: a half goes up, also below zero. Not a number is 0. */
fun Double.roundHalfUp(): Long = floor(this).let { if (this - it >= 0.5) it + 1 else it }.toLong()

/** Every value replaced by what [with] makes of it. */
inline fun <K, V> MutableMap<K, V>.replaceValues(with: (V) -> V) {
    for (e in entries) e.setValue(with(e.value))
}

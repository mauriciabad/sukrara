// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)

package app.mauri.sukrara.core.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.refTo
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CCHmac
import platform.CoreCrypto.CC_MD5
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.kCCHmacAlgSHA256
import platform.Foundation.NSLocale
import platform.Foundation.NSRecursiveLock
import platform.Foundation.currentLocale
import platform.Security.SecRandomCopyBytes
import platform.Security.kSecRandomDefault
import kotlin.experimental.ExperimentalNativeApi
import kotlin.math.abs
import kotlin.native.identityHashCode

private val SPEC = Regex("""%(?:(\d+)\$)?(0?)(\d*)(?:\.(\d+))?([dsxf%])""")

/** java.util.Formatter's answers for the few forms the modules use (a half rounds up on the shortest decimal, as there). */
actual fun String.formatRoot(vararg args: Any?): String = write(this, args, '.')

actual fun String.format(vararg args: Any?): String = write(this, args, decimalSeparator(NSLocale.currentLocale))

private fun write(
    form: String,
    args: Array<out Any?>,
    point: Char,
): String {
    var next = 0
    return SPEC.replace(form) { m ->
        val (pos, zero, width, places, kind) = m.destructured
        if (kind == "%") return@replace "%"
        val a = args[if (pos.isEmpty()) next++ else pos.toInt() - 1]
        val s =
            when (kind) {
                "x" -> if (a is Long) a.toULong().toString(16) else if (a is Byte) a.toUByte().toString(16) else (a as Int).toUInt().toString(16)
                "f" -> fixed((a as Number).toDouble(), places.ifEmpty { "6" }.toInt()).replace('.', point)
                else -> a.toString()
            }
        s.padStart(width.ifEmpty { "0" }.toInt(), if (zero.isEmpty()) ' ' else '0')
    }
}

/** [v] with [places] decimals, half up over the digits the number prints with. */
private fun fixed(v: Double, places: Int): String {
    if (v.isNaN() || v.isInfinite()) return v.toString()
    val (mantissa, exp) = abs(v).toString().split('E', 'e').let { it[0] to (it.getOrNull(1)?.toInt() ?: 0) }
    val point = mantissa.indexOf('.').let { if (it < 0) mantissa.length else it }
    val digits = "0" + mantissa.replace(".", "")
    val cut = 1 + point + exp + places
    val padded = if (cut < 1) "0".repeat(1 - cut) + digits else digits
    val at = maxOf(cut, 1)
    val kept = padded.take(at).padEnd(at, '0').toCharArray()
    if ((padded.getOrNull(at) ?: '0') >= '5') {
        var i = kept.size - 1
        while (kept[i] == '9') kept[i--] = '0'
        kept[i]++
    }
    val s = kept.concatToString().trimStart('0').padStart(places + 1, '0')
    val out = if (places == 0) s else s.dropLast(places) + "." + s.takeLast(places)
    return if (v < 0 || 1 / v < 0) "-$out" else out
}

private inline fun digest(bytes: ByteArray, size: Int, block: (kotlinx.cinterop.CPointer<kotlinx.cinterop.ByteVar>?, UInt, kotlinx.cinterop.CPointer<kotlinx.cinterop.UByteVar>) -> Unit): ByteArray {
    val out = UByteArray(size)
    out.usePinned { o ->
        if (bytes.isEmpty()) block(null, 0u, o.addressOf(0)) else bytes.usePinned { block(it.addressOf(0), bytes.size.convert(), o.addressOf(0)) }
    }
    return out.asByteArray()
}

actual fun sha256(bytes: ByteArray): ByteArray = digest(bytes, 32) { p, n, o -> CC_SHA256(p, n, o) }

actual fun hmacSha256(
    key: ByteArray,
    data: ByteArray,
): ByteArray =
    digest(data, 32) { p, n, o ->
        CCHmac(kCCHmacAlgSHA256, if (key.isEmpty()) null else key.refTo(0), key.size.convert(), p, n.convert(), o)
    }

actual fun secureRandom(size: Int): ByteArray =
    ByteArray(size).also { b -> check(SecRandomCopyBytes(kSecRandomDefault, size.convert(), b.refTo(0)) == 0) { "no randomness" } }

actual fun nameUuid(bytes: ByteArray): String {
    val b = digest(bytes, 16) { p, n, o -> CC_MD5(p, n, o) }
    b[6] = ((b[6].toInt() and 0x0F) or 0x30).toByte()
    b[8] = ((b[8].toInt() and 0x3F) or 0x80).toByte()
    val h = b.toHex()
    return listOf(h.substring(0, 8), h.substring(8, 12), h.substring(12, 16), h.substring(16, 20), h.substring(20)).joinToString("-")
}

actual class Lock {
    @PublishedApi internal val lock = NSRecursiveLock()
}

actual inline fun <T> locked(
    lock: Lock,
    block: () -> T,
): T {
    lock.lock.lock()
    try {
        return block()
    } finally {
        lock.lock.unlock()
    }
}

/** A sorted list of entries: the maps here hold a few days of readings and are written nearly in order. */
actual class TreeMap<K, V> actual constructor() : AbstractMutableMap<K, V>(), MutableMap<K, V> {
    private class E<K, V>(override val key: K, override var value: V) : MutableMap.MutableEntry<K, V> {
        override fun setValue(newValue: V): V = value.also { value = newValue }

        override fun equals(other: Any?): Boolean = other is Map.Entry<*, *> && other.key == key && other.value == value

        override fun hashCode(): Int = key.hashCode() xor value.hashCode()
    }

    private val list = ArrayList<E<K, V>>()

    @Suppress("UNCHECKED_CAST")
    private fun find(key: K): Int = list.binarySearch { (it.key as Comparable<K>).compareTo(key) }

    private fun from(key: K, inclusive: Boolean): Int = find(key).let { if (it < 0) -it - 1 else if (inclusive) it else it + 1 }

    override val size: Int get() = list.size

    override fun get(key: K): V? = find(key).let { if (it < 0) null else list[it].value }

    override fun containsKey(key: K): Boolean = find(key) >= 0

    override fun put(key: K, value: V): V? {
        val i = find(key)
        if (i >= 0) return list[i].setValue(value)
        list.add(-i - 1, E(key, value))
        return null
    }

    override fun remove(key: K): V? = find(key).let { if (it < 0) null else list.removeAt(it).value }

    override fun clear() = list.clear()

    actual fun subMap(
        from: K,
        fromInclusive: Boolean,
        to: K,
        toInclusive: Boolean,
    ): MutableMap<K, V> = LinkedHashMap<K, V>().also { m -> for (i in from(from, fromInclusive) until from(to, !toInclusive)) m[list[i].key] = list[i].value }

    actual fun floorKey(key: K): K? = list.getOrNull(from(key, false) - 1)?.key

    actual fun ceilingKey(key: K): K? = list.getOrNull(from(key, true))?.key

    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> =
        object : AbstractMutableSet<MutableMap.MutableEntry<K, V>>() {
            override val size: Int get() = list.size

            override fun add(element: MutableMap.MutableEntry<K, V>): Boolean = put(element.key, element.value) == null

            @Suppress("UNCHECKED_CAST")
            override fun iterator(): MutableIterator<MutableMap.MutableEntry<K, V>> = list.iterator() as MutableIterator<MutableMap.MutableEntry<K, V>>
        }
}

private class Same(val of: Any) {
    override fun equals(other: Any?): Boolean = other is Same && other.of === of

    override fun hashCode(): Int = of.identityHashCode()
}

private class IdentityMap<K : Any, V> : AbstractMutableMap<K, V>() {
    private val map = LinkedHashMap<Same, V>()

    override fun get(key: K): V? = map[Same(key)]

    override fun containsKey(key: K): Boolean = Same(key) in map

    override fun put(key: K, value: V): V? = map.put(Same(key), value)

    override fun remove(key: K): V? = map.remove(Same(key))

    @Suppress("UNCHECKED_CAST")
    override val entries: MutableSet<MutableMap.MutableEntry<K, V>>
        get() = map.entries.mapTo(LinkedHashSet()) { e ->
            object : MutableMap.MutableEntry<K, V> {
                override val key: K get() = e.key.of as K
                override val value: V get() = e.value

                override fun setValue(newValue: V): V = e.setValue(newValue)
            }
        }
}

private class IdentitySet<T : Any> : AbstractMutableSet<T>() {
    private val set = LinkedHashSet<Same>()
    override val size: Int get() = set.size

    override fun add(element: T): Boolean = set.add(Same(element))

    override fun remove(element: T): Boolean = set.remove(Same(element))

    override fun contains(element: T): Boolean = Same(element) in set

    override fun iterator(): MutableIterator<T> {
        val i = set.iterator()
        return object : MutableIterator<T> {
            override fun hasNext() = i.hasNext()

            @Suppress("UNCHECKED_CAST")
            override fun next(): T = i.next().of as T

            override fun remove() = i.remove()
        }
    }
}

actual fun <K : Any, V> identityMap(): MutableMap<K, V> = IdentityMap()

actual fun <T : Any> identitySet(): MutableSet<T> = IdentitySet()

/** An enum compares by its order. */
actual inline fun <reified K : Enum<K>, V> enumMap(): MutableMap<K, V> = TreeMap()

actual typealias Uuid = kotlin.uuid.Uuid

actual fun uuidOf(text: String): Uuid = kotlin.uuid.Uuid.parse(text)

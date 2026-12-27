// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.util

import platform.Foundation.NSLocale
import platform.Foundation.currentLocale
import platform.Foundation.decimalSeparator
import kotlin.native.identityHashCode

internal fun floorDiv(a: Long, b: Long): Long = a.floorDiv(b)

internal fun floorMod(a: Long, b: Long): Long = a.mod(b)

/** What numbers are written with: only the decimal separator is asked of it. */
class Locale internal constructor(internal val of: NSLocale?) {
    companion object {
        /** For machines: a point. */
        val ROOT = Locale(null)
        val US = Locale(null)

        fun getDefault(): Locale = Locale(NSLocale.currentLocale)

        fun forLanguageTag(tag: String): Locale = Locale(NSLocale(tag))
    }
}

fun Locale.point(): Char = of?.decimalSeparator?.firstOrNull() ?: '.'

class UUID private constructor(private val text: String) {
    constructor(high: Long, low: Long) : this(dashed("${high.toHexString()}${low.toHexString()}"))

    override fun toString(): String = text

    override fun equals(other: Any?): Boolean = other is UUID && other.text == text

    override fun hashCode(): Int = text.hashCode()

    companion object {
        private val FORM = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")

        /** Only the full form: the JDK also takes groups with zeros left out, which none of the shared files write. */
        fun fromString(s: String): UUID = UUID(s.lowercase().also { require(FORM.matches(it)) { "not a UUID" } })

        fun randomUUID(): UUID = of(ByteArray(16).also(java.security.SecureRandom()::nextBytes), 4)

        fun nameUUIDFromBytes(name: ByteArray): UUID = of(java.security.MessageDigest.getInstance("MD5").digest(name), 3)

        private fun of(b: ByteArray, version: Int): UUID {
            b[6] = ((b[6].toInt() and 0x0F) or (version shl 4)).toByte()
            b[8] = ((b[8].toInt() and 0x3F) or 0x80).toByte()
            return UUID(dashed(b.toHexString()))
        }

        private fun dashed(h: String) = "${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-${h.substring(16, 20)}-${h.substring(20)}"
    }
}

open class Random {
    open fun nextBytes(bytes: ByteArray) {
        kotlin.random.Random.nextBytes(bytes)
    }

    fun nextInt(): Int = kotlin.random.Random.nextInt()

    fun nextInt(until: Int): Int = kotlin.random.Random.nextInt(until)
}

object Base64 {
    private val form = kotlin.io.encoding.Base64.UrlSafe

    class Decoder internal constructor() {
        fun decode(s: String): ByteArray = form.withPadding(kotlin.io.encoding.Base64.PaddingOption.PRESENT_OPTIONAL).decode(s)
    }

    class Encoder internal constructor(private val padded: Boolean, private val form: kotlin.io.encoding.Base64 = Base64.form) {
        fun withoutPadding(): Encoder = Encoder(false, form)

        fun encodeToString(b: ByteArray): String =
            (if (padded) form else form.withPadding(kotlin.io.encoding.Base64.PaddingOption.ABSENT)).encode(b)
    }

    fun getUrlDecoder(): Decoder = Decoder()

    fun getUrlEncoder(): Encoder = Encoder(true)

    fun getEncoder(): Encoder = Encoder(true, kotlin.io.encoding.Base64.Default)
}

/** A sorted list of entries: the maps here hold a few days of readings and are written nearly in order. */
class TreeMap<K, V> : AbstractMutableMap<K, V>() {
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

    /** A copy, not the JDK's view: the shared files only read it. */
    fun subMap(from: K, fromInclusive: Boolean, to: K, toInclusive: Boolean): Map<K, V> =
        LinkedHashMap<K, V>().also { m -> for (i in from(from, fromInclusive) until from(to, !toInclusive)) m[list[i].key] = list[i].value }

    fun subMap(from: K, to: K): Map<K, V> = subMap(from, true, to, false)

    /** What is before [to]: to be cleared. */
    fun headMap(to: K): Head = Head(to)

    inner class Head internal constructor(private val to: K) {
        fun clear() = list.subList(0, from(to, true)).clear()
    }

    fun firstEntry(): Map.Entry<K, V>? = list.firstOrNull()

    /** Takes it out. */
    fun pollFirstEntry(): Map.Entry<K, V>? = list.removeFirstOrNull()

    fun lastKey(): K = list.lastOrNull()?.key ?: throw NoSuchElementException()

    fun lastEntry(): Map.Entry<K, V>? = list.lastOrNull()

    fun lowerKey(key: K): K? = list.getOrNull(from(key, true) - 1)?.key

    fun floorKey(key: K): K? = list.getOrNull(from(key, false) - 1)?.key

    fun ceilingKey(key: K): K? = list.getOrNull(from(key, true))?.key

    fun higherKey(key: K): K? = list.getOrNull(from(key, false))?.key

    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> =
        object : AbstractMutableSet<MutableMap.MutableEntry<K, V>>() {
            override val size: Int get() = list.size

            override fun add(element: MutableMap.MutableEntry<K, V>): Boolean = put(element.key, element.value) == null

            @Suppress("UNCHECKED_CAST")
            override fun iterator(): MutableIterator<MutableMap.MutableEntry<K, V>> =
                list.iterator() as MutableIterator<MutableMap.MutableEntry<K, V>>
        }
}

class TreeSet<T>(of: Collection<T> = emptyList()) : AbstractMutableSet<T>() {
    private val map = TreeMap<T, Unit>().also { m -> of.forEach { m[it] = Unit } }

    override val size: Int get() = map.size

    override fun add(element: T): Boolean = map.put(element, Unit) == null

    override fun remove(element: T): Boolean = map.remove(element) != null

    override fun contains(element: T): Boolean = map.containsKey(element)

    override fun iterator(): MutableIterator<T> = map.keys.iterator()

    /** A copy, the greatest first. */
    fun descendingSet(): List<T> = map.keys.reversed()

    /** A copy: the shared files only read it. */
    fun tailSet(from: T): List<T> = generateSequence(map.ceilingKey(from)) { map.higherKey(it) }.toList()

    fun subSet(from: T, isFrom: Boolean, to: T, isTo: Boolean): Set<T> = map.subMap(from, isFrom, to, isTo).keys

    fun lower(e: T): T? = map.lowerKey(e)

    fun floor(e: T): T? = map.floorKey(e)

    fun ceiling(e: T): T? = map.ceilingKey(e)

    fun higher(e: T): T? = map.higherKey(e)
}

@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
private class Same(val of: Any) {
    override fun equals(other: Any?): Boolean = other is Same && other.of === of

    override fun hashCode(): Int = of.identityHashCode()
}

/** By identity, not equality. */
class IdentityHashMap<K : Any, V> : AbstractMutableMap<K, V>() {
    private val map = LinkedHashMap<Same, V>()

    override val size: Int get() = map.size

    override fun get(key: K): V? = map[Same(key)]

    override fun containsKey(key: K): Boolean = Same(key) in map

    override fun put(key: K, value: V): V? = map.put(Same(key), value)

    override fun remove(key: K): V? = map.remove(Same(key))

    override val entries: MutableSet<MutableMap.MutableEntry<K, V>> =
        object : AbstractMutableSet<MutableMap.MutableEntry<K, V>>() {
            override val size: Int get() = map.size

            override fun add(element: MutableMap.MutableEntry<K, V>): Boolean = put(element.key, element.value) == null

            override fun iterator(): MutableIterator<MutableMap.MutableEntry<K, V>> {
                val i = map.entries.iterator()
                return object : MutableIterator<MutableMap.MutableEntry<K, V>> {
                    override fun hasNext() = i.hasNext()

                    override fun next(): MutableMap.MutableEntry<K, V> {
                        val e = i.next()
                        return object : MutableMap.MutableEntry<K, V> {
                            @Suppress("UNCHECKED_CAST")
                            override val key: K get() = e.key.of as K
                            override val value: V get() = e.value

                            override fun setValue(newValue: V): V = e.setValue(newValue)
                        }
                    }

                    override fun remove() = i.remove()
                }
            }
        }
}

object Collections {
    /** The keys of [map], as a set that can be added to. */
    fun <T : Any> newSetFromMap(map: MutableMap<T, Boolean>): MutableSet<T> =
        object : AbstractMutableSet<T>() {
            override val size: Int get() = map.size

            override fun add(element: T): Boolean = map.put(element, true) == null

            override fun remove(element: T): Boolean = map.remove(element) != null

            override fun contains(element: T): Boolean = map.containsKey(element)

            override fun iterator(): MutableIterator<T> = map.keys.iterator()
        }
}

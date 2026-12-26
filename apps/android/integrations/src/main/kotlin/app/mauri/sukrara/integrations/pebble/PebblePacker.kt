// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import java.io.ByteArrayOutputStream
import kotlin.math.abs

/** How one value of the payload is written (contracts/watchface/payload README "The packed form"). */
internal sealed interface Node {
    /** It may be null or missing: a byte before it says whether it is there. */
    val absent: Boolean

    data class Time(
        override val absent: Boolean = false,
    ) : Node

    data class Until(
        override val absent: Boolean = false,
    ) : Node

    data class Int(
        override val absent: Boolean = false,
    ) : Node

    data class Milli(
        override val absent: Boolean = false,
    ) : Node

    data class Bool(
        override val absent: Boolean = false,
    ) : Node

    /** One of [of], words or numbers: its place. */
    data class Word(
        val of: kotlin.collections.List<Any>,
        override val absent: Boolean = false,
    ) : Node

    /** [bytes] bytes, written as twice as many hex digits. */
    data class Hex(
        val bytes: kotlin.Int,
        override val absent: Boolean = false,
    ) : Node

    data class Ascii(
        val chars: kotlin.Int,
        override val absent: Boolean = false,
    ) : Node

    /** At most [most] bytes of UTF-8. */
    data class Text(
        val most: kotlin.Int,
        override val absent: Boolean = false,
    ) : Node

    data class List(
        val most: kotlin.Int,
        val fixed: Boolean,
        val of: Node,
        override val absent: Boolean = false,
    ) : Node

    /** An object whose key [next] is another one like it, or null: how many, then each without that key. */
    data class Chain(
        val most: kotlin.Int,
        val next: String,
        val of: Node,
    ) : Node {
        override val absent get() = false
    }

    data class Object(
        val keys: kotlin.collections.List<Pair<String, Node>>,
        override val absent: Boolean = false,
    ) : Node

    /** One of several objects, told apart by the key [by]: which of [of], then its other keys. */
    data class Either(
        val by: String,
        val of: kotlin.collections.List<Pair<String, kotlin.collections.List<Pair<String, Node>>>>,
        override val absent: Boolean = false,
    ) : Node
}

/** A key of the payload, and the profiles that have it. */
internal data class Field(
    val key: String,
    val profiles: Set<String>,
    val node: Node,
)

/**
 * The watch payload as a Pebble's bytes: the maps [app.mauri.sukrara.integrations.garmin.WatchPayload] builds, walked by
 * [PebblePlan]. It holds no rule of its own: nothing that isn't in the plan ever leaves (contracts/watchface/payload/packed-cases.json,
 * PebblePackerTest).
 *
 * The glucose, the limits and the unit are the message's head, and depend on nothing after it: a key that can't be packed goes as if
 * there were none of it ([NOTHING]), and the rest as it is.
 */
internal object PebblePacker {
    /**
     * [payload] packed; [without] hears each key that goes as [NOTHING] because the plan doesn't have it so, [ALL] when the whole is more
     * than a watch takes. A profile that has more here than its own keys ([PebblePlan.also]: a face's `ring`) must have them in
     * the map: a face without them would never vibrate, unsaid.
     */
    fun pack(
        payload: Map<String, Any?>,
        without: (key: String) -> Unit,
    ): ByteArray {
        require(payload["v"] == PebblePlan.PAYLOAD) { "payload version ${payload["v"]}, the plan is ${PebblePlan.PAYLOAD}'s" }
        val profile = payload["p"] as String
        val sent = payload["sent"].int()
        val head = Out(sent).apply { head(payload, profile) }.bytes()
        check(head.size == PebblePlan.HEAD) { "the head is ${head.size} bytes" }
        val fields = PebblePlan.fields.filter { profile in it.profiles }
        val also = PebblePlan.also[profile].orEmpty()

        fun none(f: Field) = Out(sent).apply { put(f.node, nothing(f.key, payload), f.key) }.bytes()
        val parts =
            fields.map { f ->
                runCatching {
                    require(f.key in payload || f.key !in also) { "a Pebble's $profile needs ${f.key}" }
                    Out(sent).apply { put(f.node, payload[f.key], f.key) }.bytes()
                }.getOrElse {
                    without(f.key)
                    none(f)
                }
            }
        val most = if (profile == "face") PebblePlan.FACE_MESSAGE else PebblePlan.MESSAGE
        if (head.size + parts.sumOf { it.size } <= most) return parts.fold(head, ByteArray::plus)
        without(ALL)
        return fields.map(::none).fold(head, ByteArray::plus)
    }

    /**
     * What says nothing of a key that must be there; every other one is null. A sensor that says neither its start nor its end, and the
     * settings as they are by themselves.
     */
    private val NOTHING =
        mapOf(
            "hist" to "",
            "sensor" to mapOf("s" to "active"),
            "ring" to emptyList<Any>(),
            "tx" to listOf("t", "k", "a", "i").associateWith { emptyList<Any>() },
            "ranges" to listOf(null, null),
            "m" to emptyList<Any>(),
            "ro" to listOf(2, 3, 1, 0, 4, 5),
            "ds" to
                mapOf(
                    "hours" to 12,
                    "marks" to listOf("rapid", "long", "carbs", "note").associateWith { listOf("point") },
                    "side" to false,
                    "crown" to false,
                ),
            "rep" to listOf(null, null, null, null),
            "repD" to 14,
        )

    /** The head has said the glucose: without the rest of it, it turns old as one of another version does (README "On the watch"). */
    internal fun nothing(
        key: String,
        payload: Map<String, Any?>,
    ): Any? = if (key == "g") payload["g"]?.map()?.let { mapOf("old" to it["t"].int() + OLD_S) } else NOTHING[key]

    private class Out(
        private val sent: Int,
    ) {
        private val o = ByteArrayOutputStream()

        fun bytes(): ByteArray = o.toByteArray()

        /** The parts that never move, for a watch of any version. */
        fun head(
            p: Map<String, Any?>,
            profile: String,
        ) {
            o.write(PebblePlan.VERSION)
            o.write(PebblePlan.profiles.indexOf(profile))
            fixed(sent, 4)
            o.write(if (p["unit"] == "mmol") 1 else 0)
            for (b in p["bands"].list()) fixed(b.int(), 2)
            val g = p["g"]?.map()
            o.write(if (g == null) 0 else 1)
            fixed(g?.get("t")?.int() ?: 0, 4)
            fixed(g?.get("v")?.int() ?: 0, 2)
        }

        fun put(
            n: Node,
            v: Any?,
            at: String,
        ) {
            if (n is Node.Either) {
                if (v == null) {
                    require(n.absent) { "$at is null" }
                    return o.write(0)
                }
                val m = v.map()
                val i = n.of.indexOfFirst { it.first == m[n.by] }
                require(i >= 0) { "$at: ${m[n.by]}" }
                o.write(i + 1)
                for ((k, q) in n.of[i].second) put(q, m[k], "$at.$k")
                return
            }
            if (n is Node.Chain) {
                // no longer than a watch reads: the next message brings what follows then
                val links = generateSequence(v?.map()) { it[n.next]?.map() }.take(n.most).toList()
                o.write(links.size)
                for (l in links) put(n.of, l, at)
                return
            }
            if (n.absent) o.write(if (v == null) 0 else 1)
            if (v == null) return require(n.absent) { "$at is null" }
            value(n, v, at)
        }

        private fun value(
            n: Node,
            v: Any,
            at: String,
        ) {
            when (n) {
                is Node.Time -> {
                    number(v.int().toLong() - sent, at)
                }

                is Node.Until -> {
                    o.write(if (v.int() == NEVER) 0 else 1)
                    if (v.int() != NEVER) number(v.int().toLong() - sent, at)
                }

                is Node.Int -> {
                    number(v.int().toLong(), at)
                }

                is Node.Milli -> {
                    number(milli(v as Number), at)
                }

                is Node.Bool -> {
                    o.write(if (v as Boolean) 1 else 0)
                }

                is Node.Word -> {
                    val i = n.of.indexOfFirst { it == v || (it is Number && v is Number && it.toInt() == v.toInt()) }
                    require(i >= 0) { "$at: $v" }
                    o.write(i)
                }

                is Node.Hex -> {
                    val b = (v as String).chunked(2) { it.toString().toInt(16) }
                    require(b.size == n.bytes) { "$at: ${b.size} bytes" }
                    b.forEach(o::write)
                }

                is Node.Ascii -> {
                    val b = (v as String).toByteArray(Charsets.US_ASCII)
                    require(b.size == n.chars) { "$at: ${b.size} characters" }
                    o.write(b)
                }

                is Node.Text -> {
                    val whole = v as String
                    val b = (if (at in PebblePlan.cut) cut(whole, n.most) else whole).toByteArray()
                    require(b.size <= n.most) { "$at: ${b.size} bytes" }
                    count(b.size)
                    o.write(b)
                }

                is Node.List -> {
                    val items = v.list()
                    require(if (n.fixed) items.size == n.most else items.size <= n.most) { "$at: ${items.size} items" }
                    if (!n.fixed) o.write(items.size)
                    for (x in items) put(n.of, x, at)
                }

                is Node.Object -> {
                    val m = v.map()
                    for ((k, q) in n.keys) put(q, m[k], "$at.$k")
                }

                is Node.Either, is Node.Chain -> {
                    error(at)
                }
            }
        }

        private fun fixed(
            v: Int,
            bytes: Int,
        ) = repeat(bytes) { o.write(v ushr (8 * it)) }

        /** Lowest bits first, 7 a byte. */
        private fun count(v: Int) {
            var x = v
            while (x ushr 7 != 0) {
                o.write(x and 127 or 128)
                x = x ushr 7
            }
            o.write(x)
        }

        private fun number(
            v: Long,
            at: String,
        ) {
            require(v in Int.MIN_VALUE + 1L..Int.MAX_VALUE) { "$at: $v doesn't fit" }
            count((v.toInt() shl 1) xor (v.toInt() shr 31))
        }
    }

    /** Everything after the head. */
    internal const val ALL = "all but the glucose"

    private const val NEVER = -1

    /** A glucose is struck through from 5 minutes on, where nobody says when. */
    private const val OLD_S = 301

    /** Thousandths, half away from zero. */
    internal fun milli(v: Number): Long {
        val x = v.toDouble()
        require(abs(x) < Int.MAX_VALUE / 1000) { "$x doesn't fit" }
        return (abs(x) * 1000 + 0.5).toLong() * if (x < 0) -1 else 1
    }

    /** [s] in at most [most] bytes, at a whole character. */
    internal fun cut(
        s: String,
        most: Int,
    ): String {
        var n = 0
        var i = 0
        while (i < s.length) {
            val c = s.codePointAt(i)
            n +=
                if (c < 0x80) {
                    1
                } else if (c < 0x800) {
                    2
                } else if (c < 0x10000) {
                    3
                } else {
                    4
                }
            if (n > most) break
            i += Character.charCount(c)
        }
        return s.substring(0, i)
    }

    @Suppress("UNCHECKED_CAST")
    private fun Any?.map() = this as Map<String, Any?>

    private fun Any?.list() = this as List<Any?>

    private fun Any?.int() = (this as Number).toInt()
}

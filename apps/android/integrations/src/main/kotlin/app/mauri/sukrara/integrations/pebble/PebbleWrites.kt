// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import app.mauri.sukrara.integrations.garmin.WatchKey
import app.mauri.sukrara.integrations.garmin.WatchWrites
import app.mauri.sukrara.integrations.localserver.HttpRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream

/** How one part of a watch's request is written ([PebblePlan.requests]). */
internal sealed interface Part {
    data object Uuid : Part

    data object I32 : Part

    data object U8 : Part

    data class Word(
        val of: List<String>,
    ) : Part

    data class Text(
        val most: Int,
    ) : Part

    data class Hex(
        val bytes: Int,
    ) : Part
}

internal data class Request(
    val name: String,
    val parts: List<Pair<String, Part>>,
)

/** What a Pebble asks the phone (contracts/watchface/payload README "The watch's requests"). */
internal sealed interface PebbleAsk {
    /** The payload of [profile]. */
    data class Payload(
        val profile: String,
    ) : PebbleAsk

    /** An entry, an undo or a mute, as the request Garmin's app makes of it: [WatchWrites] answers both. */
    data class Write(
        val id: ByteArray,
        val request: HttpRequest,
    ) : PebbleAsk

    /** A write of another version: nothing of it is read but its [id]; the answer is [PebbleWrites.otherVersion]. */
    data class OtherVersion(
        val id: ByteArray,
        val version: Int,
    ) : PebbleAsk
}

/**
 * The writes of a Pebble, between its bytes and [WatchWrites]: the phone checks, stores and answers them where it does
 * Garmin's, with the same signature over the same text (packed-cases.json, PebbleWritesTest).
 */
internal object PebbleWrites {
    /** The request in [b], or null when it isn't one (cut, damaged, unknown). */
    fun read(b: ByteArray): PebbleAsk? {
        if (b.size < 2) return null
        val i = In(b)
        val version = i.u8()
        val request = PebblePlan.requests[i.u8()] ?: return null
        val write = request.parts.first().second == Part.Uuid
        if (version != PebblePlan.VERSION) {
            return if (write && b.size >= AFTER_ID) PebbleAsk.OtherVersion(b.copyOfRange(2, AFTER_ID), version) else null
        }
        val fields = request.parts.associate { (k, part) -> k to (i.part(part) ?: return null) }
        if (!i.done) return null
        if (!write) return fields["p"]?.let(PebbleAsk::Payload)
        val body = JsonObject((fields + ("v" to "${PebblePlan.PAYLOAD}")).mapValues { JsonPrimitive(it.value) }).toString()
        val path = PATHS.getValue(request.name)
        return PebbleAsk.Write(
            b.copyOfRange(2, AFTER_ID),
            HttpRequest("POST", path, emptyMap(), mapOf("content-type" to "application/json"), body = body),
        )
    }

    /** [WatchWrites]' answer [body] about the write [id], for the watch. */
    fun answer(
        id: ByteArray,
        body: String,
    ): ByteArray {
        val a = Json.parseToJsonElement(body).jsonObject
        val r = a["r"]?.jsonPrimitive?.content ?: "bad"
        val o = start(id, PebblePlan.answers.indexOf(r).also { require(it >= 0) { "answer $r" } })
        when (r) {
            "clock" -> {
                o.i32(a.getValue("now").jsonPrimitive.int)
            }

            "stored", "known" -> {
                o.entry(a["e"] as? JsonObject)
            }

            "pen" -> {
                a.getValue("pen").jsonObject.let {
                    o.i32(it.getValue("t").jsonPrimitive.int)
                    o.i32(PebblePacker.milli(it.getValue("a").jsonPrimitive.double).toInt())
                }
            }
        }
        return o.toByteArray()
    }

    /** `r: v`: this phone speaks [PebblePlan.VERSION], and read nothing else. */
    fun otherVersion(id: ByteArray): ByteArray = start(id, 0).toByteArray()

    private fun start(
        id: ByteArray,
        r: Int,
    ) = ByteArrayOutputStream().apply {
        write(PebblePlan.VERSION)
        write(r)
        write(id)
    }

    private fun ByteArrayOutputStream.i32(v: Int) = repeat(4) { write(v ushr (8 * it)) }

    private fun ByteArrayOutputStream.entry(e: JsonObject?) {
        write(if (e == null) 0 else 1)
        if (e == null) return
        i32(e.getValue("t").jsonPrimitive.int)
        write(PebblePlan.kinds.indexOf(e.getValue("k").jsonPrimitive.content))
        i32(PebblePacker.milli(e.getValue("a").jsonPrimitive.double).toInt())
    }

    private class In(
        private val b: ByteArray,
    ) {
        private var i = 0
        val done get() = i == b.size

        fun u8(): Int = b[i++].toInt() and 255

        private fun take(n: Int): ByteArray? = if (b.size - i < n) null else b.copyOfRange(i, i + n).also { i += n }

        /** The part as the text the JSON request has; null when the message ends before it or it is no word of its list. */
        fun part(p: Part): String? =
            when (p) {
                Part.Uuid -> take(16)?.let { WatchKey.hex(it).replaceFirst(UUID_PARTS, "$1-$2-$3-$4-$5") }
                Part.I32 -> take(4)?.let { x -> (0..3).sumOf { (x[it].toInt() and 255) shl (8 * it) }.toString() }
                Part.U8 -> take(1)?.let { "${it[0].toInt() and 255}" }
                is Part.Word -> take(1)?.let { p.of.getOrNull(it[0].toInt() and 255) }
                is Part.Text -> take(1)?.let { n -> (n[0].toInt() and 255).takeIf { it <= p.most } }?.let(::take)?.toString(Charsets.UTF_8)
                is Part.Hex -> take(p.bytes)?.let(WatchKey::hex)
            }
    }

    /** Where the id ends: the version, what it asks, 16 bytes. */
    private const val AFTER_ID = 18
    private val UUID_PARTS = Regex("^(.{8})(.{4})(.{4})(.{4})(.{12})$")
    private val PATHS = mapOf("entry" to WatchWrites.ENTRIES, "undo" to WatchWrites.UNDO, "mute" to WatchWrites.MUTE)
}

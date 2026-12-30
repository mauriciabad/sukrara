// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.integrations.garmin.WatchKey
import app.mauri.sukrara.integrations.garmin.WatchPayload
import app.mauri.sukrara.integrations.garmin.WatchWrites
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A Pebble's writes (packed-cases.json `writes`) are the requests of entries.json, undos.json and mutes.json, which
 * [WatchWrites] answers for every watch (WatchWritesTest), and its answers their bytes.
 */
class PebbleWritesTest {
    private fun file(name: String) = Json.parseToJsonElement(Contracts.file("watchface/payload/$name.json").readText()).jsonObject

    private val files = mapOf("entry" to file("entries"), "undo" to file("undos"), "mute" to file("mutes"))
    private val paths = mapOf("entry" to WatchWrites.ENTRIES, "undo" to WatchWrites.UNDO, "mute" to WatchWrites.MUTE)

    private fun bytes(hex: String) = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun everyWrite() {
        var read = 0
        for (x in file("packed-cases").getValue("writes").jsonArray.map { it.jsonObject }) {
            if (x.getValue("request") is JsonNull) continue
            val what = x.getValue("what").jsonPrimitive.content
            val case =
                files
                    .getValue(what)
                    .getValue("cases")
                    .jsonArray[x.getValue("i").jsonPrimitive.int]
                    .jsonObject
            val name = case.getValue("name").jsonPrimitive.content
            val body = case.getValue("body").jsonObject.mapValues { it.value.jsonPrimitive.content }
            val request = bytes(x.getValue("request").jsonPrimitive.content)
            val answer = x.getValue("answer").jsonPrimitive.content
            when (val ask = PebbleWrites.read(request)) {
                is PebbleAsk.Write -> {
                    assertEquals(name, body, WatchWrites.fields(ask.request))
                    assertEquals(name, paths[what], ask.request.path)
                    assertEquals(name, answer, WatchKey.hex(PebbleWrites.answer(ask.id, case.getValue("answer").toString())))
                }

                is PebbleAsk.OtherVersion -> {
                    assertTrue(name, body["v"] != "${WatchPayload.VERSION}")
                    assertEquals(name, answer, WatchKey.hex(PebbleWrites.otherVersion(ask.id)))
                }

                else -> {
                    error("$name: $ask")
                }
            }
            // cut anywhere it is nothing, never half a write
            for (n in request.indices) {
                val half = PebbleWrites.read(request.copyOf(n))
                assertTrue("$name cut at $n", half == null || half is PebbleAsk.OtherVersion)
            }
            assertTrue(name, PebbleWrites.read(request + 0).let { it == null || it is PebbleAsk.OtherVersion })
            read++
        }
        assertTrue(read > 40)
    }

    @Test
    fun anAskForThePayload() {
        assertEquals(PebbleAsk.Payload("app"), PebbleWrites.read(byteArrayOf(PebblePlan.VERSION.toByte(), 0, 1)))
        assertNull(PebbleWrites.read(byteArrayOf(PebblePlan.VERSION.toByte(), 0, 9)))
        assertNull(PebbleWrites.read(byteArrayOf(PebblePlan.VERSION.toByte(), 9, 1)))
        assertNull(PebbleWrites.read(byteArrayOf()))
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.integrations.garmin.WatchKey
import app.mauri.sukrara.integrations.garmin.WatchPayload
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The packed form (contracts/watchface/payload README): every payload of cases.json, which the phone builds exactly
 * (WatchPayloadFixtureTest), as the bytes of packed-cases.json, the ones the watch's C reads (apps/pebble/test).
 */
class PebblePackerTest {
    private val cases = Json.parseToJsonElement(Contracts.file("watchface/payload/cases.json").readText()).jsonObject
    private val packed = Json.parseToJsonElement(Contracts.file("watchface/payload/packed-cases.json").readText()).jsonObject

    @Test
    fun everyPayload() {
        val all = packed.getValue("payloads").jsonArray.map { it.jsonObject }
        assertTrue(all.size > 30)
        for (x in all) {
            val case =
                cases
                    .getValue(x.getValue("list").jsonPrimitive.content)
                    .jsonArray[x.getValue("i").jsonPrimitive.int]
                    .jsonObject
            val payload = plain(case.getValue("payload")).map() + (x["also"]?.let { plain(it).map() }.orEmpty())
            assertEquals(
                case.getValue("name").jsonPrimitive.content,
                x.getValue("bytes").jsonPrimitive.content,
                WatchKey.hex(PebblePacker.pack(payload)),
            )
        }
    }

    @Test
    fun whatTheContractDoesNotKnowNeverLeaves() {
        val face =
            plain(
                cases
                    .getValue("cases")
                    .jsonArray[0]
                    .jsonObject
                    .getValue("payload"),
            ).map()
        val none = listOf("t", "k", "a", "i").associateWith { emptyList<Any>() }
        val whole = face + mapOf("ring" to emptyList<Any>(), "tx" to none)
        PebblePacker.pack(whole)
        // a face without `ring` would never vibrate, one without `tx` never mark a treatment, and nobody would know
        for (key in PebblePlan.also.getValue("face")) {
            assertThrows(key, IllegalArgumentException::class.java) { PebblePacker.pack(whole - key) }
        }
        assertThrows(IllegalArgumentException::class.java) { PebblePacker.pack(whole + ("v" to WatchPayload.VERSION + 1)) }
        assertThrows(IllegalArgumentException::class.java) { PebblePacker.pack(whole + ("st" to mapOf("k" to "new"))) }
        assertThrows(IllegalArgumentException::class.java) { PebblePacker.pack(whole + ("hist" to null)) }
        assertThrows(IllegalArgumentException::class.java) { PebblePacker.pack(whole + ("hist" to "#".repeat(649))) }
    }

    @Test
    fun aLongWordIsCutAtAWholeCharacter() {
        assertEquals("Ejercicio", PebblePacker.cut("Ejercicio", 40))
        assertEquals("día", PebblePacker.cut("díañ", 5))
        assertEquals("día", PebblePacker.cut("día\uD83C\uDFC3", 7)) // an emoji is 4 bytes, never half of it
        assertEquals("día\uD83C\uDFC3", PebblePacker.cut("día\uD83C\uDFC3", 8))
    }

    @Test
    fun aFaceHasTheTreatmentsOfItsThreeHours() {
        val now = 1794823776
        val app =
            mapOf(
                "ring" to emptyList<Any>(),
                "tx" to
                    mapOf(
                        "t" to listOf(now - 10801, now - 10800, now - 60),
                        "k" to listOf("long", "carbs", "rapid"),
                        "a" to listOf(14, 30, 4.5),
                        "i" to listOf("0b6c1f5e", "1c7d2a6f", "4f8a2c1e"),
                    ),
            )
        assertEquals(
            mapOf(
                "t" to listOf(now - 10800, now - 60),
                "k" to listOf("carbs", "rapid"),
                "a" to listOf(30, 4.5),
                "i" to emptyList<String>(),
            ),
            PebbleLink.faceToo(app, now.toLong())["tx"],
        )
        assertEquals(
            mapOf("t" to emptyList<Any>(), "k" to emptyList(), "a" to emptyList(), "i" to emptyList()),
            PebbleLink.faceToo(app, now + 86_400L)["tx"],
        )
    }

    @Test
    fun theAppsAreTheRegistrys() {
        val apps =
            Json
                .parseToJsonElement(Contracts.file("watchface/payload/pebble.json").readText())
                .jsonObject
                .getValue("apps")
                .jsonArray
                .map { it.jsonObject }
        assertEquals(apps.map { it.getValue("app").jsonPrimitive.content }, PebbleApp.entries.map { it.key })
        for ((a, app) in apps.zip(PebbleApp.entries)) {
            assertEquals(a.getValue("id").jsonPrimitive.content, app.id)
            assertEquals(a.getValue("test").jsonPrimitive.content, app.test)
            assertEquals(a.getValue("logs").jsonPrimitive.boolean, app.logs)
            assertEquals(
                a
                    .getValue("profile")
                    .takeIf { it !is JsonNull }
                    ?.jsonPrimitive
                    ?.content,
                app.profile?.key,
            )
            assertEquals(app, PebbleApp.of(app.id.uppercase()))
            assertEquals(app, PebbleApp.of(app.test))
        }
        assertEquals(
            2 * PebbleApp.entries.size,
            PebbleApp.entries
                .flatMap { listOf(it.id, it.test) }
                .toSet()
                .size,
        )
        assertNull(PebbleApp.of("00000000-0000-4000-8000-000000000000"))
    }

    @Test
    fun theVersionsAreTheRegistrys() {
        val format =
            Json
                .parseToJsonElement(Contracts.file("apps/formats.json").readText())
                .jsonObject
                .getValue("formats")
                .jsonArray
                .map { it.jsonObject }
                .single { it.getValue("format").jsonPrimitive.content == "watch-packed" }
        assertEquals(PebblePlan.VERSION, format.getValue("version").jsonPrimitive.int)
        assertEquals(
            PebblePlan.HEAD,
            format
                .getValue("frozen")
                .jsonObject
                .getValue("head")
                .jsonPrimitive.int,
        )
        assertEquals(WatchPayload.VERSION, PebblePlan.PAYLOAD)
    }

    /** JSON as the maps WatchPayload builds: whole numbers Int, decimals Float. */
    private fun plain(e: JsonElement): Any? =
        when (e) {
            is JsonNull -> null
            is JsonObject -> e.mapValues { plain(it.value) }
            is JsonArray -> e.map(::plain)
            is JsonPrimitive -> if (e.isString) e.content else e.booleanOrNull ?: e.intOrNull ?: e.float
        }

    @Suppress("UNCHECKED_CAST")
    private fun Any?.map() = this as Map<String, Any?>
}

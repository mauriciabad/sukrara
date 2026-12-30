// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.TreatmentQuiet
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
import java.time.Instant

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
                WatchKey.hex(whole(payload)),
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
        val face7 = face + mapOf("ring" to emptyList<Any>(), "tx" to none)
        whole(face7)
        // a face without `ring` would never vibrate, one without `tx` never mark a treatment, and nobody would know
        for (key in PebblePlan.also.getValue("face")) {
            assertThrows(key, IllegalArgumentException::class.java) { whole(face7 - key) }
        }
        assertThrows(IllegalArgumentException::class.java) { whole(face7 + ("v" to WatchPayload.VERSION + 1)) }
        assertThrows(IllegalArgumentException::class.java) { whole(face7 + ("st" to mapOf("k" to "new"))) }
        assertThrows(IllegalArgumentException::class.java) { whole(face7 + ("hist" to null)) }
        assertThrows(IllegalArgumentException::class.java) { whole(face7 + ("hist" to "#".repeat(649))) }
    }

    /** The watch's glucose never depends on the rest of its message (#423): what can't be packed costs only itself. */
    @Test
    fun aKeyThatCantBePackedCostsOnlyItself() {
        for (list in listOf("cases", "app")) {
            val case = cases.getValue(list).jsonArray[0].jsonObject
            val payload =
                plain(case.getValue("payload")).map() +
                    if (list == "cases") PebbleLink.faceToo(emptyMap(), 0) + ("ring" to emptyList<Any>()) else emptyMap()
            val profile = payload.getValue("p")
            for (f in PebblePlan.fields.filter { profile in it.profiles }) {
                // of the glucose what the head doesn't have
                val broken = if (f.key == "g") payload["g"].map() + ("band" to Any()) else Any()
                val without = mutableListOf<String>()
                val packed = PebblePacker.pack(payload + (f.key to broken)) { without += it }
                assertEquals(listOf(f.key), without)
                // after the head, which has the glucose also when the rest of `g` goes
                assertEquals(f.key, rest(whole(payload + (f.key to PebblePacker.nothing(f.key, payload)))), rest(packed))
                assertEquals("the glucose", head(whole(payload)), head(packed))
            }
            // more than a watch takes: the glucose alone
            val without = mutableListOf<String>()
            val long = List(64) { 1_700_000_000 }
            val much = mapOf("t" to long, "k" to long.map { "carbs" }, "a" to long.map { 500.125 }, "i" to long.map { "4f8a2c1e" })
            val packed =
                PebblePacker.pack(
                    payload + mapOf("hist" to "#".repeat(648), "tx" to much, "w" to "9".repeat(20)),
                ) { without += it }
            if (profile == "face") {
                assertEquals(listOf(PebblePacker.ALL), without)
                assertEquals("the glucose", head(whole(payload)), head(packed))
            }
        }
    }

    /** 75 g on their insulin, then 15 g and 5 g more: five answers follow one another, and the watch reads four. */
    @Test
    fun aLastTreatmentThatChangesTooOftenIsCutNotDropped() {
        val start = 1_794_823_776L
        val taken =
            listOf(0 to 7.5, 600 to 75.0, 1524 to 15.0, 1601 to 5.0).mapIndexed { i, (s, a) ->
                val at = Instant.ofEpochSecond(start + s)
                val kind = if (i == 0) TreatmentKind.RapidInsulin else TreatmentKind.Carbs
                Treatment("$i", kind, a, at, modifiedAt = at, origin = TreatmentOrigin.Phone)
            }
        val quiet = GlucoseState.Initial.copy(alerts = AlertUiState(treatmentQuiet = TreatmentQuiet(rapidS = 3600, carbsS = 900)))
        val last = WatchPayload.last(quiet, taken, start + 1620)
        assertEquals("they follow one another", 5, generateSequence(last) { it["next"]?.map() }.count())
        val face =
            plain(
                cases
                    .getValue("cases")
                    .jsonArray[0]
                    .jsonObject
                    .getValue("payload"),
            ).map() + ("sent" to (start + 1620).toInt())
        val payload = face + PebbleLink.faceToo(emptyMap(), 0) + mapOf("ring" to emptyList<Any>(), "last" to last)

        fun cut(
            m: Map<String, Any?>,
            n: Int,
        ): Map<String, Any?> = m + ("next" to if (n == 1) null else cut(m["next"].map(), n - 1))
        assertEquals(WatchKey.hex(whole(payload + ("last" to cut(last!!, 4)))), WatchKey.hex(whole(payload)))
    }

    private fun head(b: ByteArray) = WatchKey.hex(b.copyOf(PebblePlan.HEAD))

    private fun rest(b: ByteArray) = WatchKey.hex(b.copyOfRange(PebblePlan.HEAD, b.size))

    /** Packed with nothing left out. */
    private fun whole(payload: Map<String, Any?>) = PebblePacker.pack(payload) { throw IllegalArgumentException(it) }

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

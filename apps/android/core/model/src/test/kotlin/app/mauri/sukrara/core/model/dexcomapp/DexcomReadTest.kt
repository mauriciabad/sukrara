// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.dexcomapp

import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** THE reader of a Dexcom app's notification over contracts/sources/dexcom-app/notification.json. */
class DexcomReadTest {
    private val doc = Json.parseToJsonElement(Contracts.file("sources/dexcom-app/notification.json").readText()).jsonObject

    private fun JsonElement?.orNull() = this?.takeIf { it != JsonNull }

    private fun JsonObject.str(key: String) = get(key).orNull()?.jsonPrimitive?.contentOrNull

    private val words: Map<String, DexcomWords> =
        doc.getValue("vocabulary").jsonObject.mapValues { (_, e) ->
            val v = e.jsonObject

            fun set(key: String) =
                v
                    .getValue(key)
                    .jsonArray
                    .map { it.jsonPrimitive.content }
                    .toSet()
            DexcomWords(
                set("high"),
                set("low"),
                set("empty"),
                set("mgdl"),
                set("mmol"),
                v.getValue("reasons").jsonObject.mapValues { r -> DexcomReason.entries.single { it.id == r.value.jsonPrimitive.content } },
            )
        }

    private fun views(e: JsonElement?): Map<String, DexcomView>? =
        e.orNull()?.jsonObject?.mapValues { (_, v) ->
            v.jsonObject.let { DexcomView(it.getValue("shown").jsonPrimitive.boolean, it.str("text"), it.str("drawable")) }
        }

    private fun post(p: JsonObject) =
        DexcomPost(
            postTime = 0,
            collapsed = views(p["collapsed"]),
            expanded = views(p["expanded"]),
            ongoing = p.getValue("ongoing").jsonPrimitive.boolean,
            channel = p.str("channel"),
            titled = p.str("title") != null,
        )

    private val states =
        mapOf(
            "VALUE" to DexcomState.Value,
            "HIGH" to DexcomState.High,
            "LOW" to DexcomState.Low,
            "NO_VALUE" to DexcomState.NoValue,
            "NOT_RECOGNISED" to DexcomState.NotRecognised,
            "IGNORED" to DexcomState.Ignored,
        )

    private fun expected(e: JsonObject) =
        DexcomReading(
            state = states.getValue(e.str("state")!!),
            mgdl = e["mgdl"].orNull()?.jsonPrimitive?.int,
            unit = e.str("unit")?.let { u -> GlucoseUnit.entries.single { it.symbol == u } },
            arrow = e["trend"].orNull()?.jsonPrimitive?.int,
            reason = e.str("reason")?.let { r -> DexcomReason.entries.single { it.id == r } },
            why = e.str("why")?.let { w -> DexcomRefusal.entries.single { it.id == w } },
            note = e.str("note")?.let { n -> DexcomNote.entries.single { it.id == n } },
        )

    private fun layout(p: JsonObject) = DexcomApps.LAYOUTS.single { it.id == p.str("layout") }

    @Test
    fun `every case decides as the contract says`() {
        val cases = doc.getValue("cases").jsonArray.map { it.jsonObject }
        assertTrue(cases.size > 100)
        val failed =
            cases.mapNotNull { c ->
                val p = c.getValue("post").jsonObject
                val want = expected(c.getValue("expect").jsonObject)
                val got = DexcomRead.decide(post(p), layout(p), words.getValue(p.str("layout")!!))
                "${c.str("name")}: want $want got $got".takeIf { got != want }
            }
        assertEquals(failed.joinToString("\n"), 0, failed.size)
    }

    /** The log leaves the phone in a report: a glucose never does. */
    @Test
    fun `no diagnostic line has a number of the post's`() {
        for (c in doc.getValue("cases").jsonArray.map { it.jsonObject }) {
            val p = c.getValue("post").jsonObject
            val snap = post(p)
            val r = DexcomRead.decide(snap, layout(p), words.getValue(p.str("layout")!!))
            val lines = listOfNotNull(DexcomDiagnostic.post("v", snap, layout(p)), DexcomDiagnostic.trouble("v", snap, layout(p), r))
            assertFalse("${c.str("name")}: $lines", lines.any { l -> l.any(Char::isDigit) })
            assertEquals(c.str("name"), r.why != null || r.note != null, lines.size == 2)
        }
    }

    @Test
    fun `the lines say how the post is built and what was refused`() {
        val views =
            mapOf(
                "glucose_value_text" to DexcomView(true, "137 now"),
                "glucose_unit_of_measure_text" to DexcomView(true, "mg/dL"),
                "arrow_icon" to DexcomView(true, drawable = DexcomView.OTHER),
                "arrow_icon_double" to DexcomView(false, drawable = "ic_trend_arrow_rising_rapidly"),
                "warning_info_label_text" to DexcomView(false, ""),
            )
        val p = DexcomPost(0, null, views, channel = "channel_alerts")
        assertEquals(
            "dexcom post: version 2.16.0, ongoing true, channel channel_alerts, title no, small none, " +
                "big {glucose_value_text glucose_unit_of_measure_text arrow_icon=other}",
            DexcomDiagnostic.post("2.16.0", p, DexcomApps.QuickGlance),
        )
        val r = DexcomRead.decide(p, DexcomApps.QuickGlance, words.getValue("quickGlance"))
        assertEquals(
            "dexcom post refused value: version 2.16.0, glucose_value_text=\"# now\", glucose_unit_of_measure_text=\"mg/dL\"",
            DexcomDiagnostic.trouble("2.16.0", p, DexcomApps.QuickGlance, r),
        )
        assertNull(DexcomDiagnostic.trouble("2.16.0", p, DexcomApps.QuickGlance, DexcomReading(DexcomState.Value, 137)))
    }

    private val names =
        DexcomStrings(
            high = listOf("high", "high_too"),
            low = listOf("low"),
            empty = listOf("empty"),
            mgdl = listOf("mg"),
            mmol = listOf("mmol"),
            reasons = mapOf(DexcomReason.SignalLoss to listOf("lost"), DexcomReason.NoReadings to listOf("nothing", "nothing_too")),
            settingName = "name",
            appRunning = "running",
        )

    private val english =
        mapOf(
            "high" to "HIGH",
            "high_too" to "HIGH",
            "low" to "LOW",
            "empty" to "---",
            "mg" to "mg/\u2060dL",
            "mmol" to "mmol/\u2060L",
            "lost" to "Signal  Loss",
            "nothing" to "No readings",
            "nothing_too" to "No readings",
        )

    @Test
    fun `the words of every language, each with one meaning`() {
        val w = DexcomWords.of(names, listOf(english, english + mapOf("high" to "ALTO", "high_too" to "NIVEL ALTO", "low" to "BAJO")))
        assertEquals(setOf("high", "alto", "nivel alto"), w.high)
        assertEquals(setOf("mg/dl"), w.mgdl)
        assertEquals(mapOf("signal loss" to DexcomReason.SignalLoss, "no readings" to DexcomReason.NoReadings), w.reasons)
        assertEquals("the same text under two names of one meaning is no clash", emptySet<String>(), w.clashes)
        assertEquals(emptySet<String>(), w.missing)
    }

    @Test
    fun `a word that means two things, and a text that is gone, are told`() {
        // "high" in one language is "low" in another; a reason that reads like the empty value
        val odd = english + mapOf("high" to "BAS", "low" to "HIGH", "lost" to "---", "high_too" to " \u2060")
        val w = DexcomWords.of(names, listOf(english, odd, odd - "mmol"))
        assertEquals(setOf("high", "---"), w.clashes)
        assertEquals(setOf("high_too", "mmol"), w.missing)
        assertEquals(setOf("high", "high_too", "low", "empty", "mg", "mmol"), DexcomWords.of(names, emptyList()).missing)
    }
}

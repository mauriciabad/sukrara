// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.minimed

import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

/** THE MiniMed notification reader over contracts/sources/minimed/notification.json (docs/51 M2). */
class MiniMedReadTest {
    private val doc = Json.parseToJsonElement(Contracts.file("sources/minimed/notification.json").readText()).jsonObject

    private fun JsonElement?.orNull() = this?.takeIf { it != JsonNull }

    private fun JsonObject.str(key: String) = get(key).orNull()?.jsonPrimitive?.contentOrNull

    private val vocab: MiniMedVocabulary =
        doc.getValue("vocabulary").jsonObject.let { v ->
            MiniMedVocabulary(
                mgdl =
                    v
                        .getValue("mgdl")
                        .jsonArray
                        .map { it.jsonPrimitive.content }
                        .toSet(),
                mmol =
                    v
                        .getValue("mmol")
                        .jsonArray
                        .map { it.jsonPrimitive.content }
                        .toSet(),
                high = v.getValue("high").jsonObject.mapValues { it.value.jsonPrimitive.int },
                low = v.getValue("low").jsonObject.mapValues { it.value.jsonPrimitive.int },
                arrows = v.getValue("arrows").jsonObject.mapValues { it.value.jsonPrimitive.int },
                messages = v.getValue("messages").jsonObject.mapValues { MiniMedMessageKind.of(it.value.jsonPrimitive.content)!! },
            )
        }

    private fun snapshot(s: JsonObject) =
        MiniMedSnapshot(
            ongoing = s.getValue("ongoing").jsonPrimitive.boolean,
            channel = s.str("channel"),
            postTime = Instant.ofEpochSecond(s.getValue("postTime").jsonPrimitive.long),
            title = s.str("title"),
            text = s.str("text"),
            views =
                s["views"]
                    .orNull()
                    ?.jsonObject
                    ?.mapNotNull { (id, v) ->
                        v.orNull()?.jsonObject?.let { o ->
                            id to MiniMedView(o.getValue("shown").jsonPrimitive.boolean, o.str("text"), o.str("drawable"))
                        }
                    }?.toMap(),
        )

    private val states =
        mapOf(
            "VALUE" to MiniMedState.Value,
            "HIGH" to MiniMedState.High,
            "LOW" to MiniMedState.Low,
            "NO_VALUE" to MiniMedState.NoValue,
            "UPDATING" to MiniMedState.Updating,
            "RECONNECTING" to MiniMedState.Reconnecting,
            "MESSAGE" to MiniMedState.Message,
            "NOT_RECOGNISED" to MiniMedState.NotRecognised,
            "IGNORED" to MiniMedState.Ignored,
        )

    private fun expected(e: JsonObject) =
        MiniMedPost(
            state = states.getValue(e.str("state")!!),
            mgdl = e["mgdl"].orNull()?.jsonPrimitive?.int,
            unit =
                when (e.str("unit")) {
                    "mg/dL" -> GlucoseUnit.MGDL
                    "mmol/L" -> GlucoseUnit.MMOL
                    else -> null
                },
            arrows = e["arrows"].orNull()?.jsonPrimitive?.int,
            iob = e["iob"].orNull()?.jsonPrimitive?.double,
            smartGuard = e["smartGuard"].orNull()?.jsonPrimitive?.booleanOrNull,
            message = e.str("message"),
            messageKind = MiniMedMessageKind.of(e.str("messageKind")),
            via =
                when (e.str("via")) {
                    "layout" -> MiniMedVia.Layout
                    "text" -> MiniMedVia.Text
                    else -> null
                },
        )

    @Test
    fun `every case decides as the contract says`() {
        val cases = doc.getValue("cases").jsonArray.map { it.jsonObject }
        val failed =
            cases.mapNotNull { c ->
                val want = expected(c.getValue("expect").jsonObject)
                val got = MiniMedRead.decide(snapshot(c.getValue("snapshot").jsonObject), vocab)
                "${c.str("name")}: want $want got $got".takeIf { got != want }
            }
        assertEquals(failed.joinToString("\n"), 0, failed.size)
    }

    @Test
    fun `the view ids and the status channel are the contract's`() {
        assertEquals(doc.getValue("views").jsonArray.map { it.jsonPrimitive.content }, MiniMedVocabulary.VIEWS)
        assertEquals(doc.str("statusChannel"), MiniMedVocabulary.STATUS_CHANNEL)
        assertEquals(vocab.arrows, MiniMedVocabulary.ARROWS)
    }

    @Test
    fun `the normalisation is the contract's`() {
        assertEquals("over 400 mg/dl", MiniMedVocabulary.norm("  Over 400\nmg/dL "))
        assertEquals("wird erneuert .", MiniMedVocabulary.norm("Wird erneuert …"))
        assertEquals("refreshing.", MiniMedVocabulary.norm("Refreshing..."))
    }
}

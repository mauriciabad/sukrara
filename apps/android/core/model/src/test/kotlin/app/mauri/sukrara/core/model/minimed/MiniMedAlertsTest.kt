// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.minimed

import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** THE MiniMed alert reader over contracts/sources/minimed/alerts.json (#288), and its diagnostic line. */
class MiniMedAlertsTest {
    private val doc = Json.parseToJsonElement(Contracts.file("sources/minimed/alerts.json").readText()).jsonObject

    private fun JsonElement?.orNull() = this?.takeIf { it != JsonNull }

    private fun JsonObject.str(key: String) = get(key).orNull()?.jsonPrimitive?.contentOrNull

    private val vocab by lazy { words(doc.getValue("vocabulary").jsonObject) }

    private fun JsonElement.strings() = jsonObject.mapValues { it.value.jsonPrimitive.content }

    private fun words(v: JsonObject) =
        MiniMedAlertWords(v.getValue("titles").strings(), v.getValue("formats").strings())

    @Test
    fun `the names and the vocabulary are the contract's, and a clash or a stray placeholder is left out`() {
        assertEquals(doc.getValue("names").strings(), MiniMedAlerts.NAMES)
        assertEquals(doc.getValue("views").jsonArray.map { it.jsonPrimitive.content }, MiniMedAlerts.VIEWS)
        assertEquals(MiniMedAlerts.HEADER, doc.str("header"))
        for ((_, kind) in MiniMedAlerts.NAMES) assertTrue(kind, kind == MiniMedAlerts.GLUCOSE || AlarmKind.of(kind) != null)
        val languages =
            doc
                .getValue("words")
                .jsonObject.values
                .map { it.strings() }
        assertEquals(words(doc.getValue("vocabulary").jsonObject), MiniMedAlerts.words(languages))
        val clash = doc.getValue("clash").jsonObject
        assertEquals(words(clash.getValue("vocabulary").jsonObject), MiniMedAlerts.words(listOf(clash.getValue("words").strings())))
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
                        v.orNull()?.jsonObject?.let { o -> id to MiniMedView(o.getValue("shown").jsonPrimitive.boolean, o.str("text")) }
                    }?.toMap(),
        )

    private val states =
        mapOf(
            "ALARM" to MiniMedAlertState.Alarm,
            "GLUCOSE" to MiniMedAlertState.Glucose,
            "NOT_RECOGNISED" to MiniMedAlertState.NotRecognised,
            "NOT_ALERT" to MiniMedAlertState.NotAlert,
        )

    @Test
    fun `every case decides as the contract says`() {
        val cases = doc.getValue("cases").jsonArray.map { it.jsonObject }
        assertTrue(cases.size >= 80)
        val failed =
            cases.mapNotNull { c ->
                val e = c.getValue("expect").jsonObject
                val want = MiniMedAlert(states.getValue(e.str("state")!!), AlarmKind.of(e.str("kind")), e.str("title"))
                val got = MiniMedAlerts.decide(snapshot(c.getValue("snapshot").jsonObject), vocab)
                if (got == want) null else "${c.str("name")}: want $want, got $got"
            }
        assertEquals(failed.joinToString("\n"), 0, failed.size)
    }

    @Test
    fun `the diagnostic line keeps the words and ids, masks every number`() {
        val snap =
            MiniMedSnapshot(
                ongoing = false,
                channel = "PUMP_CHANNEL_2",
                postTime = Instant.ofEpochSecond(0),
                title = "Low SG 65",
                text = "Check \"pump\"\nnow",
                views = null,
                texts = mapOf("notification_header" to "Low SG 3,6", "notification_time" to "10:42"),
            )
        val line = MiniMedDiagnostic.line("alert NotRecognised", 3040000L, snap)
        assertEquals(
            "minimed post not recognised (alert NotRecognised): version 3040000, ongoing false, channel PUMP_CHANNEL_2, " +
                "title \"Low SG #\", text \"Check 'pump' ⏎ now\", texts {notification_header=\"Low SG #,#\", notification_time=\"#:#\"}",
            line,
        )
        // any script's digits: an Arabic MiniMed Mobile's "٦٥" is a value too
        assertEquals("SG # · #,#", MiniMedDiagnostic.mask("SG \u0666\u0665 · \u06f7,\u06f4"))
    }
}

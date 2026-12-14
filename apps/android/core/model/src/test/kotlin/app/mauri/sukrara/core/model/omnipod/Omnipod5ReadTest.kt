// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.omnipod

import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** THE Omnipod 5 reader over contracts/sources/omnipod5/reader.json (#292), and its diagnostic line. */
class Omnipod5ReadTest {
    private val doc = Json.parseToJsonElement(Contracts.file("sources/omnipod5/reader.json").readText()).jsonObject

    private fun JsonElement?.orNull() = this?.takeIf { it != JsonNull }

    private fun JsonObject.str(key: String) = get(key).orNull()?.jsonPrimitive?.contentOrNull

    private fun JsonElement.strings() = jsonObject.mapValues { it.value.jsonPrimitive.content }

    private fun JsonElement.list() = jsonArray.map { it.jsonPrimitive.content }

    private fun words(v: JsonObject) =
        Omnipod5Words(
            status = v.getValue("status").list().toSet(),
            modes = v.getValue("modes").strings(),
            activity = v.getValue("activity").list().toSet(),
            titles = v.getValue("titles").strings(),
            advisories = v.getValue("advisories").jsonObject.mapValues { it.value.list().toSet() },
        )

    private val vocab by lazy { words(doc.getValue("vocabulary").jsonObject) }

    @Test
    fun `the names and the vocabulary are the contract's, and a clash is left out`() {
        assertEquals(doc.str("status"), Omnipod5Read.STATUS)
        assertEquals(doc.str("activity"), Omnipod5Read.ACTIVITY)
        assertEquals(doc.getValue("modes").strings(), Omnipod5Read.MODES)
        assertEquals(doc.getValue("names").strings(), Omnipod5Read.NAMES)
        assertEquals(doc.getValue("advisories").jsonObject.mapValues { it.value.list() }, Omnipod5Read.ADVISORIES)
        for ((_, kind) in Omnipod5Read.NAMES) {
            assertTrue(kind, kind == Omnipod5Read.GLUCOSE || kind == Omnipod5Read.INFO || AlarmKind.of(kind) != null)
        }
        val languages =
            doc
                .getValue("words")
                .jsonObject.values
                .map { it.strings() }
        assertEquals(vocab, Omnipod5Read.words(languages))
        assertTrue(Omnipod5Read.words(languages).complete)
        val clash = doc.getValue("clash").jsonObject
        val clashed = Omnipod5Read.words(listOf(clash.getValue("words").strings()))
        assertEquals(words(clash.getValue("vocabulary").jsonObject), clashed)
        assertFalse(clashed.complete)
        // every name the reader loads, each language has it
        for (w in languages) assertEquals(Omnipod5Read.ALL.toSet(), w.keys)
    }

    private val states =
        mapOf(
            "STATUS" to Omnipod5State.Status,
            "NO_POD" to Omnipod5State.NoPod,
            "ALARM" to Omnipod5State.Alarm,
            "GLUCOSE" to Omnipod5State.Glucose,
            "INFO" to Omnipod5State.Info,
            "NOT_RECOGNISED" to Omnipod5State.NotRecognised,
        )

    private fun post(p: JsonObject) =
        Omnipod5Post(
            ongoing = p.getValue("ongoing").jsonPrimitive.boolean,
            channel = p.str("channel"),
            postTime = p.getValue("postTime").jsonPrimitive.long,
            title = p.str("title"),
            text = p.str("text"),
            bigText = p.str("bigText"),
        )

    @Test
    fun `every case decides as the contract says`() {
        val cases = doc.getValue("cases").jsonArray.map { it.jsonObject }
        assertTrue(cases.size >= 140)
        val failed =
            cases.mapNotNull { c ->
                val e = c.getValue("expect").jsonObject
                val want =
                    Omnipod5Reading(
                        state = states.getValue(e.str("state")!!),
                        mode = e.str("mode"),
                        modeWord = e.str("modeWord"),
                        iob = e["iob"].orNull()?.jsonPrimitive?.doubleOrNull,
                        activity = e["activity"].orNull()?.jsonPrimitive?.booleanOrNull ?: false,
                        kind = AlarmKind.of(e.str("kind")),
                        title = e.str("title"),
                        partly = e.str("partly"),
                    )
                val got = Omnipod5Read.decide(post(c.getValue("post").jsonObject), vocab)
                if (got == want) null else "${c.str("name")}: want $want, got $got"
            }
        assertEquals(failed.joinToString("\n"), 0, failed.size)
    }

    @Test
    fun `the diagnostic line keeps the words and the channel, masks every number`() {
        val p = Omnipod5Post(false, "hazard_42", 0, "Pod Out of Insulin", "0 U \"left\"\nnow", null)
        assertEquals(
            "omnipod5 post not read whole (NotRecognised): version 4.1.0, ongoing false, channel hazard_42, " +
                "title \"Pod Out of Insulin\", text \"# U 'left' ⏎ now\", bigText null",
            Omnipod5Diagnostic.line("NotRecognised", "4.1.0", p),
        )
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.assistants

import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.testing.Contracts
import java.time.LocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** [TreatmentSentence] over contracts/assistants/sentences/cases (the Mac runs the same: TreatmentSentenceTests). */
class TreatmentSentenceTest {
    private fun file(name: String) = Json.parseToJsonElement(Contracts.file("assistants/sentences/$name").readText()).jsonObject

    private fun JsonObject.text(key: String) = get(key)?.jsonPrimitive?.content

    private val kinds = mapOf("rapid" to TreatmentKind.RapidInsulin, "long" to TreatmentKind.LongInsulin, "carbs" to TreatmentKind.Carbs)

    private fun cases(doc: JsonObject) = doc.getValue("sets").jsonArray.flatMap { it.jsonObject.getValue("cases").jsonArray }.map { it.jsonObject }

    private fun read(doc: JsonObject, c: JsonObject): Said {
        fun amounts(key: String) = c["usual"]?.jsonObject?.get(key)?.jsonArray?.map { it.jsonPrimitive.double }.orEmpty()
        val before = (c["before"] ?: doc["before"].takeIf { "corrects" in c })?.jsonArray.orEmpty()
        return TreatmentSentence.read(
            c.text("t")!!,
            c.text("l")!!,
            LocalDateTime.parse(c.text("now") ?: doc.text("now")),
            UsualAmounts(amounts("rapid"), amounts("long"), amounts("carbs")),
            before.map { it.jsonArray }.map { SaidTreatment(kinds.getValue(it[0].jsonPrimitive.content), it[1].jsonPrimitive.double) },
        )
    }

    /** As a case writes it: `rapid 9`, `long 18 -20`, `carbs 45 21:00`. */
    private fun written(s: SaidTreatment, now: LocalDateTime): String {
        val time =
            when (val t = s.time) {
                null -> ""
                is SaidTime.Ago -> " -${t.minutes}"
                is SaidTime.At -> " %02d:%02d".format(t.minute / 60, t.minute % 60) + if (t.day == now.toLocalDate()) "" else " ${t.day}"
            }
        return kinds.entries.first { it.value == s.kind }.key + " " + s.amount + time
    }

    private fun wanted(e: JsonArray) = e.map { it.jsonArray }.map { x -> (listOf(x[0].jsonPrimitive.content, x[1].jsonPrimitive.double) + x.drop(2).map { it.jsonPrimitive.content }).joinToString(" ") }

    private fun got(said: Said, doc: JsonObject, c: JsonObject) = LocalDateTime.parse(c.text("now") ?: doc.text("now")).let { now -> said.treatments.map { written(it, now) } }

    @Test
    fun `every sentence of the sets says what its case says`() {
        val doc = file("cases/sets.json")
        val wrong =
            cases(doc).mapNotNull { c ->
                val said = read(doc, c)
                val e = c.getValue("e")
                val right = if (e is JsonPrimitive || "asks" in c) said.unclear != null else said.unclear == null && got(said, doc, c) == wanted(e.jsonArray) && said.corrects == ("corrects" in c)
                if (right) null else "${c.text("l")} ${c.text("t")}: $said, not $e"
            }
        assertEquals("", wrong.joinToString("\n"))
    }

    @Test
    fun `traps, in full`() {
        val doc = file("cases/traps.json")
        val wrong =
            cases(doc).mapNotNull { c ->
                val said = read(doc, c)
                val odd = c["odd"]?.jsonObject.orEmpty().mapValues { it.value.jsonPrimitive.content }
                val right =
                    got(said, doc, c) == wanted(c.getValue("e").jsonArray) && said.unclear?.why?.id == c.text("why") &&
                        (c.text("words") == null || said.unclear?.words == c.text("words")) && said.corrects == (c["corrects"]?.jsonPrimitive?.boolean ?: false) &&
                        said.treatments.filter { it.odd != null }.associate { t -> kinds.entries.first { it.value == t.kind }.key to t.odd!!.id } == odd
                if (right) null else "${c.text("l")} ${c.text("t")}: $said"
            }
        assertEquals("", wrong.joinToString("\n"))
    }

    /** Nobody tunes on these: a treatment may be asked about, never logged as another; what mustn't be logged never is. */
    @Test
    fun `the exam logs nothing wrong, and reads as many as it did`() {
        val doc = file("cases/exam.json")
        val right = mutableMapOf<String, Int>()
        for (c in cases(doc)) {
            val said = read(doc, c)
            if (said.unclear != null) continue
            val e = c.getValue("e")
            assertTrue("${c.text("t")}: $said, not $e", e is JsonArray && got(said, doc, c) == wanted(e) && said.corrects == ("corrects" in c))
            right.merge(c.text("l")!!, 1, Int::plus)
        }
        val reads = doc.getValue("reads").jsonObject.mapValues { it.value.jsonPrimitive.int }
        assertTrue("$right, not $reads", reads.all { (l, n) -> right.getValue(l) >= n })
    }

    @Test
    fun `every reason has its text, and every text a reason`() {
        val doc = file("texts.json")
        assertEquals(Why.entries.map { it.id }.toSet(), doc.getValue("why").jsonObject.keys)
        assertEquals(OddAmount.entries.map { it.id }.toSet(), doc.getValue("odd").jsonObject.keys)
        for (part in listOf("why", "odd")) {
            doc.getValue(part).jsonObject.forEach { (id, texts) ->
                assertEquals(id, setOf("en", "es"), texts.jsonObject.keys)
            }
        }
    }
}

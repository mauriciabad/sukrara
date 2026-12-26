// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.assistants

import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime

/** [TreatmentSentence] over contracts/assistants/sentences/cases (the Mac runs the same: TreatmentSentenceTests). */
class TreatmentSentenceTest {
    private fun file(name: String) = Json.parseToJsonElement(Contracts.file("assistants/sentences/$name").readText()).jsonObject

    private fun JsonObject.text(key: String) = get(key)?.jsonPrimitive?.content

    private val kinds = mapOf("rapid" to TreatmentKind.RapidInsulin, "long" to TreatmentKind.LongInsulin, "carbs" to TreatmentKind.Carbs)

    private fun cases(doc: JsonObject) =
        doc
            .getValue("sets")
            .jsonArray
            .flatMap { it.jsonObject.getValue("cases").jsonArray }
            .map { it.jsonObject }

    private fun read(doc: JsonObject, c: JsonObject): Said {
        fun amounts(key: String) =
            c["usual"]
                ?.jsonObject
                ?.get(key)
                ?.jsonArray
                ?.map { it.jsonPrimitive.double }
                .orEmpty()
        val before = c["before"]?.jsonArray.orEmpty()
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

    private fun wanted(e: JsonArray) =
        e.map { it.jsonArray }.map { x ->
            val amount = x[1].jsonPrimitive.double
            (listOf(x[0].jsonPrimitive.content, amount) + x.drop(2).map { it.jsonPrimitive.content }).joinToString(" ")
        }

    private fun got(said: Said, doc: JsonObject, c: JsonObject): List<String> {
        val now = LocalDateTime.parse(c.text("now") ?: doc.text("now"))
        return said.treatments.map { written(it, now) }
    }

    /** Clear, and exactly the treatments of the case. */
    private fun isRight(said: Said, doc: JsonObject, c: JsonObject): Boolean {
        val e = c.getValue("e")
        return said.unclear == null && e is JsonArray && got(said, doc, c) == wanted(e) && said.corrects == ("corrects" in c)
    }

    /** All of what came back, in the words of a case. */
    private fun full(said: Said, doc: JsonObject, c: JsonObject): List<Any?> {
        fun name(kind: TreatmentKind) = kinds.entries.first { it.value == kind }.key
        val odd = said.treatments.filter { it.odd != null }.associate { name(it.kind) to it.odd!!.id }
        return listOf(got(said, doc, c), said.unclear?.why?.id, said.corrects, said.removes.map(::name).sorted(), odd)
    }

    private fun wantedInFull(c: JsonObject): List<Any?> {
        val removes = c["removes"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }
        val odd = c["odd"]?.jsonObject.orEmpty().mapValues { it.value.jsonPrimitive.content }
        return listOf(wanted(c.getValue("e").jsonArray), c.text("why"), "corrects" in c, removes, odd)
    }

    @Test
    fun `every sentence of the sets says what its case says`() {
        val doc = file("cases/sets.json")
        val wrong =
            cases(doc).mapNotNull { c ->
                val said = read(doc, c)
                val right = if (c["e"] is JsonPrimitive || "asks" in c) said.unclear != null else isRight(said, doc, c)
                if (right) null else "$c: $said"
            }
        assertEquals("", wrong.joinToString("\n"))
    }

    @Test
    fun `traps, in full`() {
        val doc = file("cases/traps.json")
        val wrong =
            cases(doc).mapNotNull { c ->
                val said = read(doc, c)
                val right = full(said, doc, c) == wantedInFull(c) && ("words" !in c || said.unclear?.words == c.text("words"))
                if (right) null else "$c: $said"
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
            if (said.unclear != null) {
                // what goes into the form was said, also when the sentence isn't clear as a whole
                val filled = said.treatments.map { written(it.copy(time = null), LocalDateTime.MIN) }
                val e = (c["e"] as? JsonArray)?.let { wanted(it.map { x -> JsonArray(x.jsonArray.take(2)) }.let(::JsonArray)) }
                assertTrue("$c: $said", e == null || e.containsAll(filled))
                continue
            }
            assertTrue("$c: $said", isRight(said, doc, c))
            right.merge(c.text("l")!!, 1, Int::plus)
        }
        val reads = doc.getValue("reads").jsonObject.mapValues { it.value.jsonPrimitive.int }
        assertTrue("$right, not $reads", reads.all { (l, n) -> right.getValue(l) >= n })
    }

    /** What the form holds after a sentence: the review's cases say that, not what came back. */
    @Test
    fun `the review's sentences never leave another form than they say`() {
        val doc = file("cases/review.json")
        val right = mutableMapOf<String, Int>()
        val wrong =
            cases(doc).mapNotNull { c ->
                val said = read(doc, c)
                val before = c["before"]?.let { wanted(it.jsonArray) }.orEmpty()
                val now = LocalDateTime.parse(c.text("now") ?: doc.text("now"))
                val gone = (said.removes + said.treatments.map { it.kind }).map { kind -> kinds.entries.first { it.value == kind }.key }
                val after = before.filter { it.substringBefore(' ') !in gone } + got(said, doc, c)
                val want = (c["after"] as? JsonArray)?.let(::wanted)
                val filled = said.treatments.map { written(it.copy(time = null), now) }
                val isRight =
                    if (said.unclear == null) {
                        want != null && after.toSet() == want.toSet()
                    } else {
                        want == null || filled.all { f -> want.any { "$it ".startsWith("$f ") } }
                    }
                if (said.unclear == null && isRight) right.merge(c.text("l")!!, 1, Int::plus)
                if (isRight) null else "$c: $said"
            }
        assertEquals("", wrong.joinToString("\n"))
        val reads = doc.getValue("reads").jsonObject.mapValues { it.value.jsonPrimitive.int }
        assertTrue("$right, not $reads", reads.all { (l, n) -> right.getValue(l) >= n })
    }

    /** Whatever is said, nothing in this code can save, show or send it: it can only return an answer. */
    @Test
    fun `the engine reaches nothing outside itself`() {
        val folder = File(Contracts.file("assistants/README.md"), "../../../apps/android/core/model/src/main/kotlin/$PACKAGE").canonicalFile
        val files = folder.listFiles().orEmpty()
        assertEquals(setOf("SentenceRules.kt", "SentenceWords.kt", "TreatmentSentence.kt"), files.map { it.name }.toSet())
        for (f in files) {
            val text = f.readText()
            val imports = Regex("(?m)^import (.+)$").findAll(text).map { it.groupValues[1] }.toSet()
            assertEquals(f.name, emptySet<String>(), imports - PURE)
            // nor by its full name
            assertEquals(
                f.name,
                null,
                Regex("\\b(?:java|javax|kotlin|kotlinx|android|androidx)\\.(?!text|time|util|math)\\w+").find(text)?.value,
            )
        }
    }

    /** Every case's whole answer, as the Mac's engine gives it: cases/answers.txt, written by either test with ASSISTANTS_WRITE=1. */
    @Test
    fun `every answer is the Mac's`() {
        val lines =
            listOf("sets", "traps", "exam", "review").flatMap { name ->
                val doc = file("cases/$name.json")
                cases(doc).map { c ->
                    val said = read(doc, c)
                    val odd = said.treatments.map { t -> t.odd?.let { " !${it.id}" }.orEmpty() }
                    val treatments = got(said, doc, c).zip(odd) { a, b -> a + b }.joinToString(", ")
                    val removes =
                        kinds
                            .filterValues { it in said.removes }
                            .keys
                            .sorted()
                            .joinToString("") { " -$it" }
                    val why = said.unclear?.let { " ? ${it.why.id}: ${it.words}" }.orEmpty()
                    "${c.text("l")} ${c.text("t")} → $treatments$removes${if (said.corrects) " corrects" else ""}$why"
                }
            }
        val file = Contracts.file("assistants/sentences/cases/answers.txt")
        val text = lines.joinToString("\n", postfix = "\n")
        if (System.getenv("ASSISTANTS_WRITE") != null) file.writeText(text)
        val want = file.readText().lines()
        assertEquals(want.zip(text.lines()).firstOrNull { (a, b) -> a != b }, null)
        assertEquals(want.size, text.lines().size)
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
        // what a text says to say is understood
        doc.getValue("examples").jsonObject.values.forEach { example ->
            example.jsonObject.forEach { (l, t) ->
                assertEquals(null, TreatmentSentence.read(t.jsonPrimitive.content, l, LocalDateTime.of(2026, 6, 15, 17, 0)).unclear)
            }
        }
    }

    private companion object {
        const val PACKAGE = "app/mauri/sukrara/core/model/assistants"
        val PURE =
            setOf(
                "app.mauri.sukrara.core.model.TreatmentKind",
                "java.text.Normalizer",
                "java.time.LocalDate",
                "java.time.LocalDateTime",
                "java.util.Locale",
                "kotlin.math.abs",
                "kotlin.math.floor",
                "kotlin.math.max",
            )
    }
}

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
import kotlinx.serialization.json.intOrNull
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
            UsualAmounts(amounts("rapid"), amounts("long"), amounts("carbs"), takesLong = "pump" !in c),
            before.map { it.jsonArray }.map {
                val time = it.getOrNull(2)?.jsonPrimitive?.let { t -> t.intOrNull?.let { m -> SaidTime.Ago(-m) } ?: SaidTime.Now }
                SaidTreatment(kinds.getValue(it[0].jsonPrimitive.content), it[1].jsonPrimitive.double, time)
            },
        )
    }

    /** As a case writes it: `rapid 9`, `rapid 9 now`, `long 18 -20`, `carbs 45 21:00`. */
    private fun written(s: SaidTreatment, now: LocalDateTime): String {
        val time =
            when (val t = s.time) {
                null -> ""
                SaidTime.Now -> " now"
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

    private fun name(kind: TreatmentKind) = kinds.entries.first { it.value == kind }.key

    private fun Said.isFilled() = unclear == null || unclear.why == Why.Odd

    /** All of what came back, in the words of a case. */
    private fun full(said: Said, doc: JsonObject, c: JsonObject): List<Any?> {
        val odd = said.treatments.filter { it.odd != null }.associate { name(it.kind) to it.odd!!.id }
        val unclear = said.unclear
        return listOf(got(said, doc, c), unclear?.why?.id, unclear?.words.orEmpty(), said.corrects, said.removes.map(::name).sorted(), odd)
    }

    private fun wantedInFull(c: JsonObject): List<Any?> {
        val removes = c["removes"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }
        val odd = c["odd"]?.jsonObject.orEmpty().mapValues { it.value.jsonPrimitive.content }
        val why = c.text("why") ?: Why.Odd.id.takeIf { odd.isNotEmpty() }
        return listOf(wanted(c.getValue("e").jsonArray), why, c.text("words").orEmpty(), "corrects" in c, removes, odd)
    }

    /** What the form held, as [wanted] writes it. */
    private fun before(c: JsonObject) = c["before"]?.let { wanted(it.jsonArray) }.orEmpty()

    /** What the form holds afterwards. */
    private fun after(said: Said, doc: JsonObject, c: JsonObject): Set<String> {
        val gone = (said.removes + said.treatments.map { it.kind }).map(::name)
        return (before(c).filter { it.substringBefore(' ') !in gone } + got(said, doc, c)).toSet()
    }

    @Test
    fun `every command, in full`() {
        val doc = file("cases/commands.json")
        val wrong = cases(doc).map { c -> c to full(read(doc, c), doc, c) }.filter { (c, full) -> full != wantedInFull(c) }
        assertEquals("", wrong.joinToString("\n"))
    }

    /** Every sentence anybody has tried: refused, or the form it should leave. Never another. */
    @Test
    fun `no known sentence is misread`() {
        val doc = file("cases/known.json")
        val reads = mutableMapOf<String, Int>()
        val wrong =
            cases(doc).mapNotNull { c ->
                val said = read(doc, c)
                val after = (c["after"] as? JsonArray)?.let(::wanted)
                val isRight =
                    when {
                        !said.isFilled() -> said.treatments.isEmpty() && said.removes.isEmpty()
                        after == null -> said.unclear?.why == Why.Odd
                        else -> after(said, doc, c) == after.toSet()
                    }
                if (said.isFilled() && after != null) reads.merge(c.text("l")!!, 1, Int::plus)
                if (isRight) null else "$c: $said"
            }
        assertEquals("", wrong.joinToString("\n"))
        assertReads(doc, reads)
    }

    /** Nobody makes commands for these. */
    @Test
    fun `the exam is never misread, and reads as many as it did`() {
        val doc = file("cases/exam.json")
        val reads = mutableMapOf<String, Int>()
        for (c in cases(doc)) {
            val said = read(doc, c)
            if (!said.isFilled()) continue
            val e = c["e"] as? JsonArray
            assertTrue("$c: $said", e != null && got(said, doc, c) == wanted(e) && said.corrects == ("corrects" in c))
            reads.merge(c.text("l")!!, 1, Int::plus)
        }
        assertReads(doc, reads)
    }

    private fun assertReads(doc: JsonObject, reads: Map<String, Int>) {
        val least = doc.getValue("reads").jsonObject.mapValues { it.value.jsonPrimitive.int }
        assertTrue("$reads, not $least", least.all { (l, n) -> reads.getValue(l) >= n })
    }

    /** Every way a time of the clock is said (cases/clock.json), against a clock that is walked back from now minute by minute. */
    @Test
    fun `every time of the clock is the last one that has been`() {
        val doc = file("cases/clock.json")
        val nows = doc.getValue("now").jsonArray.map { it.jsonPrimitive.content }
        val wrong = mutableListOf<String>()
        var i = 0
        for (l in TreatmentSentence.LANGUAGES) {
            val language = doc.getValue(l).jsonObject
            for (group in language.getValue("groups").jsonArray.map { it.jsonObject }) {
                val after = language.getValue("after").jsonObject.map { (words, hours) -> Triple("", words, hours) }
                val before =
                    group["before"]
                        ?.jsonObject
                        .orEmpty()
                        .map { (words, hours) -> Triple(words, "", hours) }
                val parts = after + before
                for ((hour, h) in group.getValue("hours").jsonObject) {
                    for ((way, minutes) in group.getValue("at").jsonObject) {
                        for ((first, last, hours) in listOf(after[0], parts[i % parts.size])) {
                            i++
                            val now = nows[i % nows.size]
                            val text = "${language.text("dose")} $first${way.replace("{h}", hour)}$last"
                            val at = LocalDateTime.parse("2026-06-15T$now")
                            val said = TreatmentSentence.read(text, l, at)
                            val part = hours.jsonArray.map { it.jsonPrimitive.int }
                            val want = lastTime(h.jsonPrimitive.int, minutes.jsonPrimitive.int, part, at)
                            if (said.treatments.map { written(it, at) } != listOfNotNull(want)) wrong += "$l $text, $now: $said, not $want"
                        }
                    }
                }
            }
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    /**
     * The last time before [now] a clock showed [hour] and [minutes] (up to 12: one of 12 hours); null = more than 6 hours ago while it may
     * be another half of the day, else more than 12.
     */
    private fun lastTime(hour: Int, minutes: Int, part: List<Int>, now: LocalDateTime): String? {
        val been =
            (0L..<24 * 60).map(now::minusMinutes).filter { t ->
                val minute = t.hour * 60 + t.minute
                val isIn = listOf(minute, minute + 24 * 60).any { it >= part[0] * 60 && it < part[1] * 60 }
                val wanted = LocalDateTime.of(2026, 1, 1, hour % 24, 0).plusMinutes(minutes.toLong())
                isIn && t.minute == wanted.minute && if (hour > 12) t.hour == wanted.hour else t.hour % 12 == wanted.hour % 12
            }
        val last = been.firstOrNull()?.takeIf { it >= now.minusHours(if (been.size > 1) 6 else 12) } ?: return null
        val day = if (last.toLocalDate() == now.toLocalDate()) "" else " ${last.toLocalDate()}"
        return "rapid 6.0 %02d:%02d".format(last.hour, last.minute) + day
    }

    /** A new word of a clock time has its line in cases/clock.json. */
    @Test
    fun `every word of a time of the clock is tried`() {
        val doc = file("cases/clock.json")
        for (l in TreatmentSentence.LANGUAGES) {
            val places = file("$l.json").getValue("places").jsonObject

            fun words(place: String): List<String> {
                val text = places.text(place).orEmpty()
                val inner = Regex("<([a-z-]+)>").findAll(text).map { it.groupValues[1] } - "number"
                return text.replace(Regex("[<{][^>}]*[>}]|[()\\[\\]|]"), " ").split(' ') + inner.flatMap(::words)
            }
            val tried = SentenceGrammar.words(doc.getValue(l).toString().replace(Regex("[\"{}\\[\\],]"), " ")).toSet()
            assertEquals(l, emptySet<String>(), words("clock").flatMap(SentenceGrammar::words).toSet() - tried)
        }
    }

    /** Whatever is said, nothing in this code can save, show or send it: it can only return an answer. */
    @Test
    fun `the engine reaches nothing outside itself`() {
        val folder = File(Contracts.file("assistants/README.md"), "../../../apps/android/core/model/src/main/kotlin/$PACKAGE").canonicalFile
        val files = folder.listFiles().orEmpty()
        assertEquals(setOf("Said.kt", "SentenceGrammar.kt", "SentenceRules.kt", "TreatmentSentence.kt"), files.map { it.name }.toSet())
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

    /**
     * Every sentence that fills something in, and how many are refused: cases/answers.txt, the same from the Mac's engine, written by either
     * test with ASSISTANTS_WRITE=1.
     */
    @Test
    fun `every answer is the Mac's`() {
        val refused = sortedMapOf<String, Int>()
        val lines =
            listOf("commands", "known").flatMap { name ->
                val doc = file("cases/$name.json")
                cases(doc).mapNotNull { c ->
                    val said = read(doc, c)
                    if (said.isFilled()) {
                        val odd = said.treatments.map { t -> t.odd?.let { " !${it.id}" }.orEmpty() }
                        val treatments = got(said, doc, c).zip(odd) { a, b -> a + b }.joinToString(", ")
                        val removes =
                            said.removes
                                .map(::name)
                                .sorted()
                                .joinToString("") { " -$it" }
                        val form = before(c).joinToString(", ").let { if (it.isEmpty()) it else " [$it]" }
                        "${c.text("l")} ${c.text("t")}$form → $treatments$removes"
                    } else {
                        refused.merge(said.unclear!!.why.id, 1, Int::plus)
                        null
                    }
                }
            } + refused.map { (why, n) -> "refused, $why: $n" }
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

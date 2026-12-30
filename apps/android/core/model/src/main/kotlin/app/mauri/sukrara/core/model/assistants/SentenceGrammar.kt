// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.assistants

import java.text.Normalizer

/**
 * The commands of one language, as contracts/assistants/sentences writes them (README "How it is written"): a sentence is one of them
 * from its first word to its last, or it says nothing. No word is ever passed over.
 */
internal class SentenceGrammar(texts: Map<String, String>) {
    private sealed interface Part {
        class Word(val word: String) : Part

        class Note(val note: String) : Part

        class Place(val name: String) : Part

        class All(val parts: List<Part>) : Part

        class One(val parts: List<Part>) : Part
    }

    /** How far a reading got, and what was said on the way. */
    private data class Way(val at: Int, val notes: List<String> = emptyList())

    /** The notes of each way a sentence can be read; [stuck]: the word no command goes on with. */
    class Readings(val notes: List<List<String>>, val stuck: Int)

    private val places =
        texts.mapValues { (_, text) ->
            oneOf(ArrayDeque(text.replace(Regex("[()\\[\\]|]"), " $0 ").split(' ').filter { it.isNotEmpty() }))
        }

    /** Up to the bracket that closes it: the ways that `|` divides. */
    private fun oneOf(rest: ArrayDeque<String>): Part {
        val ways = mutableListOf(mutableListOf<Part>())
        while (true) {
            val piece = rest.removeFirstOrNull()
            if (piece == null || piece == ")" || piece == "]") return Part.One(ways.map { Part.All(it) })
            when (piece.first()) {
                '|' -> ways += mutableListOf<Part>()
                '(' -> ways.last() += oneOf(rest)
                '[' -> ways.last() += Part.One(listOf(oneOf(rest), Part.All(emptyList())))
                '<' -> ways.last() += Part.Place(piece.drop(1).dropLast(1))
                '{' -> ways.last() += Part.Note(piece.drop(1).dropLast(1))
                else -> ways.last() += words(piece).map { Part.Word(it) }
            }
        }
    }

    /** What all of [words] says. */
    fun read(words: List<String>): Readings {
        var stuck = 0
        val known = HashMap<Pair<String, Int>, Set<Way>>()

        fun ways(part: Part, at: Int): Set<Way> =
            when (part) {
                is Part.Word -> {
                    stuck = maxOf(stuck, at)
                    if (words.getOrNull(at) == part.word) setOf(Way(at + 1)) else emptySet()
                }

                is Part.Note -> {
                    setOf(Way(at, listOf(part.note)))
                }

                is Part.Place -> {
                    if (part.name == "digits") {
                        words
                            .getOrNull(at)
                            ?.takeIf(DIGITS::matches)
                            ?.let { setOf(Way(at + 1, listOf(it))) }
                            .orEmpty()
                    } else {
                        known.getOrPut(part.name to at) { places[part.name]?.let { ways(it, at) }.orEmpty() }
                    }
                }

                is Part.One -> {
                    part.parts.flatMapTo(LinkedHashSet()) { ways(it, at) }
                }

                is Part.All -> {
                    part.parts.fold(setOf(Way(at))) { found, next ->
                        found.flatMapTo(LinkedHashSet()) { way -> ways(next, way.at).map { Way(it.at, way.notes + it.notes) } }
                    }
                }
            }
        val whole = ways(Part.Place("command"), 0).filter { it.at == words.size }
        return Readings(whole.map { it.notes }, stuck)
    }

    companion object {
        private val DIGITS = Regex("(0|[1-9][0-9]{0,2})(\\.[0-9])?")
        private val SPELLING = SentenceRules.spelling.map { (from, to) -> Regex(from) to to }

        /** Without capitals, accents and what recognisers write in two ways; a comma is a word. */
        fun words(text: String): List<String> {
            val letters = Normalizer.normalize(text, Normalizer.Form.NFD).filter { it !in '\u0300'..'\u036f' }
            val small = letters.map { if (it in 'A'..'Z') it + 32 else it }.joinToString("")
            return SPELLING.fold(small) { s, (from, to) -> from.replace(s, to) }.split(' ').filter { it.isNotEmpty() }
        }
    }
}

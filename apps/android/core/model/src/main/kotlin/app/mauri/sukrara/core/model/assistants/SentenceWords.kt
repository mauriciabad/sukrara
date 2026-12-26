// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.assistants

import java.text.Normalizer
import java.util.Locale
import kotlin.math.max

/** One word or phrase: its letter, a number's or a time's value, how it was written. */
internal class SentenceToken(
    val letter: Char,
    val value: Double,
    val text: String,
    /** Which half of the day a clock time says. */
    val part: String = "",
)

/** The group [name] of [m]; null when this pattern has none, or it took no part. */
internal fun Regex.group(m: MatchResult, name: String): MatchGroup? = if ("(?<$name>" in pattern) m.groups[name] else null

/** One language's words and phrases: from a text to its letters. */
internal class SentenceWords(rules: SentenceLanguage) {
    /** word → class. */
    private val classes = rules.words.flatMap { (name, words) -> words.split(' ').map { it to name } }.toMap()
    private val rewrite = rules.rewrite.map { whole(it.from) to it.to }
    private val amounts = rules.amounts.map { whole(it.from) to it.to }
    private val phrases = rules.phrases.map { it to whole(it.pattern) }
    private val one = rules.one.toSet()
    private val numbers = HashMap<String, Int>()

    init {
        val below =
            rules.numbers
                .split(',')
                .map { it.split('=') }
                .map { (word, i) -> word to i.toInt() }
        numbers += below
        for ((hundred, v) in rules.hundreds) {
            numbers[hundred] = v
            for ((word, i) in below) {
                if (i == 0) continue
                numbers["$hundred $word"] = v + i
                numbers["$hundred ${rules.hundredsJoin} $word"] = v + i
            }
        }
    }

    /** Between two spaces: whole words. */
    private fun whole(pattern: String) = Regex("(?<!\\S)(?:$pattern)(?!\\S)")

    private fun String.with(rules: List<Pair<Regex, String>>) = rules.fold(this) { s, (from, to) -> from.replace(s, to) }

    private fun String.words() = split(SPACES).filter { it.isNotEmpty() }

    fun tokens(text: String): List<SentenceToken> {
        val spaced = plain(text).with(MARKS).words().joinToString(" ")
        val written = spaced.with(rewrite).replace("'", "").words()
        val out = named(numbered(written).with(amounts))
        // *un plátano*: no number
        return out.filterIndexed { i, t -> t.letter != '1' || i + 1 == out.size || out[i + 1].letter in "&,TEDPV" }
    }

    /** *cuarenta y cinco* and *45* → `#45`; an article alone, which may be a one → `@`. */
    private fun numbered(words: List<String>): String {
        val out = mutableListOf<String>()
        var i = 0
        while (i < words.size) {
            fun phrase(n: Int) = words.subList(i, i + n).joinToString(" ")
            val length = (minOf(LONGEST, words.size - i) downTo 1).firstOrNull { phrase(it) in numbers } ?: 1
            out +=
                when {
                    length == 1 && words[i] in one -> "@"
                    phrase(length) in numbers -> "#${numbers[phrase(length)]}"
                    NUMBER.matches(words[i]) -> "#${words[i]}"
                    else -> words[i]
                }
            i += length
        }
        return out.joinToString(" ")
    }

    /** Phrases first (the one that starts first, then the longest), then words. */
    private fun named(text: String): List<SentenceToken> {
        val out = mutableListOf<SentenceToken>()
        var from = 0
        while (from < text.length) {
            val best =
                phrases
                    .mapNotNull { (phrase, regex) -> regex.find(text, from)?.let { Triple(phrase, regex, it) } }
                    .minWithOrNull(compareBy({ it.third.range.first }, { -it.third.range.last }))
            words(text.substring(from, best?.third?.range?.first ?: text.length), out)
            val (phrase, regex, m) = best ?: break
            letter(phrase.what)?.let { out += SentenceToken(it, time(phrase.what, regex, m, phrase.add), m.value, part(regex, m)) }
            from = m.range.last + 1
        }
        return out
    }

    private fun words(text: String, out: MutableList<SentenceToken>) {
        for (word in text.split(' ')) {
            when {
                word.isEmpty() -> Unit
                word[0] == '#' -> out += SentenceToken('N', word.drop(1).toDouble(), word.drop(1))
                word == "@" -> out += SentenceToken('1', 0.0, "1")
                word == "," -> if (out.isNotEmpty() && out.last().letter != ',') out += SentenceToken(',', 0.0, word)
                else -> (if (word in classes) letter(classes.getValue(word)) else '?')?.let { out += SentenceToken(it, 0.0, word) }
            }
        }
    }

    /** Null: says nothing (*skip*, *filler*). */
    private fun letter(name: String): Char? = SentenceRules.letters[name]?.single()

    /** Minutes: ago, or of the day; not a number when it is no time (*at 230* is a glucose, *at 12.4* too). */
    private fun time(what: String, regex: Regex, m: MatchResult, add: Int): Double {
        fun number(name: String): Double {
            val s = regex.group(m, name)?.value ?: return 0.0
            if (s == "@") return 1.0
            if (s[0] == '#') return s.drop(1).toDouble()
            return s.split(':', '.').map { it.toDouble() }.let { (h, min) -> if (min < 60) h + min / 60 else Double.NaN }
        }
        val hours = regex.group(m, "hours")?.value.orEmpty()
        val isWhole = !hours.startsWith("#") || '.' !in hours || hours.endsWith(".50")
        val isTime =
            isWhole && !(number("hours") > 24) && number("quarters") <= 3 && max(number("minutes"), number("less")) < 60
        val sum = number("hours") * 60 + number("quarters") * 15 + number("minutes") - number("less") + add
        return if ((what == "clock" && !isTime) || sum.isNaN()) Double.NaN else Math.round(sum).toDouble()
    }

    /** Which half of the day a clock time says: *de la noche*, or written as `09:00`. */
    private fun part(regex: Regex, m: MatchResult): String {
        val hours =
            regex
                .group(m, "hours")
                ?.value
                .orEmpty()
                .trimStart('#')
        return PARTS.firstOrNull { regex.group(m, it) != null } ?: if (hours.startsWith('0')) "24" else ""
    }

    companion object {
        private val ACCENTS = Regex("\\p{Mn}+")
        private val SPACES = Regex("\\s+")
        private val MARKS = SentenceRules.marks.map { Regex(it.from) to it.to }
        private val NUMBER = Regex(SentenceRules.number)
        private val PARTS = listOf("am", "morning", "pm", "night", "noon")

        /** Words of the longest number: *ciento cuarenta y cinco*. */
        private const val LONGEST = 6

        /** Lower case, without accents. */
        fun plain(text: String) = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(ACCENTS, "")
    }
}

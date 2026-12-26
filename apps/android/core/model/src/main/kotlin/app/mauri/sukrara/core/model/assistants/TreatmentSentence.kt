// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.assistants

import app.mauri.sukrara.core.model.TreatmentKind
import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/** What a sentence said ([TreatmentSentence.read]). */
data class Said(
    /** What was understood, in the order it was said, at most one per kind: a form sets these kinds, and leaves the others as they are. */
    val treatments: List<SaidTreatment>,
    /** Null: every word was explained and nothing is odd. Only then may a sentence ever be logged without the person seeing the form. */
    val unclear: Unclear?,
    /** It is about what was there before (*no, eran 9*, *quita la rápida*). A treatment without a time keeps the one the form has. */
    val corrects: Boolean = false,
    /** The kinds the form empties first: *no, 18 de lenta* over 18 of rapid takes the rapid away. */
    val removes: Set<TreatmentKind> = emptySet(),
)

data class SaidTreatment(
    val kind: TreatmentKind,
    /** Units to 0.1 or whole grams, within the treatment form's limits. */
    val amount: Double,
    /** When it happened; null = not said, so now. */
    val time: SaidTime? = null,
    /** Not what this person usually logs: to be looked at. */
    val odd: OddAmount? = null,
)

/** A time as the treatment form holds it. */
sealed interface SaidTime {
    data class Ago(
        val minutes: Int,
    ) : SaidTime

    /** [minute] of the [day], 0–1439. */
    data class At(
        val day: LocalDate,
        val minute: Int,
    ) : SaidTime
}

enum class OddAmount(val id: String) { Far("far"), OtherInsulin("other_insulin") }

/** Why a sentence isn't clear as a whole, and the [words] of it that this is about (empty: all of it). */
data class Unclear(
    val why: Why,
    val words: String = "",
)

/** [id]: its texts in contracts/assistants/sentences/texts.json. */
enum class Why(val id: String) {
    Nothing("nothing"),
    Question("question"),
    Denied("denied"),
    Plan("plan"),
    Correction("correction"),
    Kind("kind"),
    NoAmount("no_amount"),
    FoodWeight("food_weight"),
    Each("each"),
    Twice("twice"),
    SameAmount("same_amount"),
    Limit("limit"),
    Time("time"),
    Unknown("unknown"),
    Odd("odd"),
}

/** The amounts this person logged in the last 30 days, in any order; empty = not known. */
data class UsualAmounts(
    val rapid: List<Double> = emptyList(),
    val long: List<Double> = emptyList(),
    val carbs: List<Double> = emptyList(),
)

/**
 * What a person said (*me he puesto 9 y 16 de lenta*) → treatments, by the rules of contracts/assistants (README). The Mac and the
 * iPhone run the same in Swift. A sentence is written as letters, one a word (*T N & N o L*), and laid out with tiles: a word that no
 * tile covers makes the whole unclear, never a guess.
 */
object TreatmentSentence {
    /** The languages it reads: the one the recogniser listened in, not the app's. */
    val LANGUAGES: Set<String> = setOf("es", "ca", "en")

    private const val MAX_LENGTH = 400
    private val readers = ConcurrentHashMap<String, SentenceReader>()

    /**
     * [language]: one of [LANGUAGES], with a region or not (`es-ES`). [before]: what the form holds or was logged last, which *no, eran 9*
     * corrects; without it there is nothing to correct.
     */
    fun read(
        text: String,
        language: String,
        now: LocalDateTime,
        usual: UsualAmounts = UsualAmounts(),
        before: List<SaidTreatment> = emptyList(),
    ): Said {
        val code = language.lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')
        if (code !in LANGUAGES || text.length > MAX_LENGTH) return Said(emptyList(), Unclear(Why.Unknown))
        return SentenceReading(readers.getOrPut(code) { SentenceReader(code) }, text, now, usual, before).result()
    }
}

/** One word or phrase: its letter, a number's or a time's value, how it was written. */
private class Token(
    val letter: Char,
    val value: Double,
    val text: String,
    val part: String = "",
)

private fun List<Token>.letters() = map { it.letter }.toCharArray().concatToString()

/** The group [name] of [m]; null when this pattern has none, or it took no part. */
private fun Regex.group(m: MatchResult, name: String): MatchGroup? = if ("(?<$name>" in pattern) m.groups[name] else null

private val MARKS = Regex("\\p{Mn}+")

private fun plain(text: String) = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(MARKS, "")

private val MARK_RULES = SentenceRules.marks.map { Regex(it.from) to it.to }
private val NUMBER = Regex(SentenceRules.number)
private val BETWEEN = Regex("[\\s\u0085\u00a0\u1680\u2000-\u200b\u2028\u2029\u202f\u205f\u2060\u3000\ufeff;:!?¡¿]+|[.,](?![0-9])")

/** What is no letter, digit or sign of ours, as the rules' last mark writes it. */
private val STRANGE = Regex("[^ -~]+")
private val LOOSE = Regex("z[=b]")
private val ARTICLE = Regex(SentenceRules.article)
private val EDITS = SentenceRules.edits.map(::Regex)
private val CORRECTION = Regex(SentenceRules.correction)
private val REMOVES = Regex(SentenceRules.removes)
private val RENAMES = Regex(SentenceRules.renames)
private val TILES = SentenceRules.tiles.map { it.kind to Regex(it.pattern) }
private val VETOES = SentenceRules.vetoes.map { it to Regex(it.pattern) }

/** One language's words and phrases, compiled. */
private class SentenceReader(code: String) {
    private val rules =
        when (code) {
            "es" -> SentenceRules.es
            "ca" -> SentenceRules.ca
            else -> SentenceRules.en
        }

    /** word → class; the language's own over the common ones. */
    private val classes =
        (SentenceRules.words.toList() + rules.words.toList()).flatMap { (name, words) -> words.split(' ').map { it to name } }.toMap()
    private val macros: Map<String, String>
    private val rewrite: List<Pair<Regex, String>>
    private val amounts: List<Pair<Regex, String>>
    private val phrases: List<Pair<Phrase, Regex>>
    private val numbers = HashMap<String, Int>()

    init {
        val byClass = classes.entries.groupBy({ it.value }, { it.key }).mapValues { it.value.joinToString("|") }
        val named = listOf("rapid", "long", "insulin", "carbs", "grams", "ration", "unit").mapNotNull(byClass::get).joinToString("|")
        val own =
            mapOf(
                "n" to "(?:#\\d[\\d.]*(?!\\S)|@)",
                "g" to "#\\d[\\d.]*(?!\\S)",
                "h" to "(?:#\\d[\\d.]*(?!\\S)|@|\\d+[:.]\\d\\d)",
                "part" to rules.part,
                "moving" to rules.moving,
                // the number before it is no amount: no unit or kind follows, or one with a number of its own
                "free" to "(?! (?:(?:${byClass["of"]}) )?(?:$named)(?!\\S)(?! #))",
            )
        macros = byClass + own
        rewrite = rules.rewrite.map { whole(it.from) to it.to }
        amounts = rules.amounts.map { whole(it.from) to it.to }
        phrases = (rules.phrases + SentenceRules.phrases).map { it to whole(it.pattern) }
        val small =
            rules.small
                .split(' ')
                .withIndex()
                .associate { it.value to it.index } + rules.also
        val below = small.toMutableMap()
        for ((ten, v) in rules.tens) {
            if (' ' !in ten) below[ten] = v
            for ((word, i) in small) if (i in 1..9) below[join(ten, rules.tensJoin, word)] = v + i
        }
        numbers += below
        for ((hundred, v) in rules.hundreds) {
            numbers[hundred] = v
            for ((word, i) in below) {
                if (i == 0) continue
                numbers[join(hundred, word)] = v + i
                numbers[join(hundred, rules.hundredsJoin, word)] = v + i
            }
        }
        // *9 U*: a unit, though *trenta-u* is 31
        numbers -= classes.keys
    }

    private fun join(vararg words: String) = words.filter { it.isNotEmpty() }.joinToString(" ")

    private fun whole(pattern: String): Regex =
        Regex("(?<!\\S)(?:" + pattern.replace(Regex("\\{([a-z]+)\\}")) { macros[it.groupValues[1]] ?: "(?!)" } + ")(?!\\S)")

    private fun String.with(rules: List<Pair<Regex, String>>) = rules.fold(this) { s, (from, to) -> from.replace(s, to) }

    fun tokens(text: String): List<Token> {
        val spaced =
            plain(text)
                .with(MARK_RULES)
                .split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
                .joinToString(" ")
        val words =
            spaced
                .with(rewrite)
                .replace("'", "")
                .split(' ')
                .filter { it.isNotEmpty() }
        val out = named(numbered(words).with(amounts))
        val s = out.letters()
        return out.filterIndexed { i, _ -> ARTICLE.matchAt(s, i) == null }
    }

    /** *cuarenta y cinco* and *45* → `#45`; an article alone, which may be a one → `@`. */
    private fun numbered(words: List<String>): String {
        val out = mutableListOf<String>()
        var i = 0
        while (i < words.size) {
            val word = words[i]
            val lone = NUMBER.matches(word) || word in rules.one
            val length = (LONGEST downTo 1).firstOrNull { it <= words.size - i && ((it == 1 && lone) || phrase(words, i, it) in numbers) }
            out +=
                when {
                    length == null -> word
                    length > 1 || !lone -> "#${numbers[phrase(words, i, length)]}"
                    word in rules.one -> "@"
                    else -> "#$word"
                }
            i += length ?: 1
        }
        return out.joinToString(" ")
    }

    private fun phrase(words: List<String>, from: Int, length: Int) = words.subList(from, from + length).joinToString(" ")

    /** Phrases first (the one that starts first, then the longest), then words. */
    private fun named(text: String): List<Token> {
        val out = mutableListOf<Token>()
        var from = 0
        while (from < text.length) {
            val best =
                phrases
                    .mapNotNull { (phrase, regex) -> regex.find(text, from)?.let { Triple(phrase, regex, it) } }
                    .minWithOrNull(compareBy({ it.third.range.first }, { -it.third.range.last }))
            words(text.substring(from, best?.third?.range?.first ?: text.length), out)
            val (phrase, regex, m) = best ?: break
            letter(phrase.what)?.let { out += Token(it, time(phrase.what, regex, m, phrase.add), m.value, part(regex, m)) }
            from = m.range.last + 1
        }
        return out
    }

    private fun words(text: String, out: MutableList<Token>) {
        for (word in text.split(' ')) {
            when {
                word.isEmpty() -> Unit
                word[0] == '#' -> out += Token('N', word.drop(1).toDouble(), word.drop(1))
                word == "@" -> out += Token('1', 1.0, "1")
                word == "," -> if (out.isNotEmpty() && out.last().letter != ',') out += Token(',', 0.0, ",")
                else -> (if (word in classes) letter(classes.getValue(word)) else '?')?.let { out += Token(it, 0.0, word) }
            }
        }
    }

    /** Null: says nothing (a filler, what the glucose was). */
    private fun letter(name: String): Char? = SentenceRules.letters[name]?.single()

    private fun time(what: String, regex: Regex, m: MatchResult, add: Int): Double {
        fun number(name: String): Double {
            val s = regex.group(m, name)?.value ?: return 0.0
            if (s == "@") return 1.0
            if (s[0] == '#') return s.drop(1).toDouble()
            return s.split(':', '.').let { (hours, minutes) -> hours.toDouble() + minutes.toDouble() / 60 }
        }
        // *at 230* is a glucose
        if (what == "clock" && (number("hours") > 24 || number("minutes") >= 60)) return Double.NaN
        return Math.round(number("hours") * 60 + number("quarters") * 15 + number("minutes") - number("less") + add).toDouble()
    }

    /** Which half of the day a clock time says: *de la noche*, or written as `09:00`. */
    private fun part(regex: Regex, m: MatchResult): String =
        PARTS.firstOrNull { regex.group(m, it) != null }
            ?: if (regex
                    .group(m, "hours")
                    ?.value
                    .orEmpty()
                    .trimStart('#')
                    .startsWith('0')
            ) {
                "24"
            } else {
                ""
            }

    private companion object {
        val PARTS = listOf("am", "morning", "pm", "night", "noon", "bed", "bedtime")

        /** Words of the longest number: *ciento cuarenta y cinco*. */
        const val LONGEST = 6
    }
}

/** An amount at token [at] and what a tile calls it: a kind, *insulin* (units, no kind), *bare* (only a number) or *before*. */
private data class Entry(
    val at: Int,
    val name: String,
    val tenfold: Boolean,
)

/** The best ways to lay the rest of a sentence: what all of them have, what any has, and the words that some leave over. */
private class Way(
    val cost: Int,
    val sure: Set<Entry>,
    val maybe: Set<Entry>,
    val gaps: Set<Int>,
)

private class SentenceReading(
    reader: SentenceReader,
    private val said: String,
    private val now: LocalDateTime,
    private val usual: UsualAmounts,
    before: List<SaidTreatment>,
) {
    /** What the form still holds. */
    private var form = before
    private var tokens = reader.tokens(said)
    private val letters get() = tokens.letters()
    private var unclear: Unclear? = null

    /** The sentence corrects the form's amounts, or began by taking one away: what an amount without a kind then is. */
    private var corrects = false
    private var afterRemoving = false

    private fun unclear(why: Why, words: String = "") {
        if (unclear == null) unclear = Unclear(why, words)
    }

    fun result(): Said {
        val nothingBefore = form.isEmpty()
        // *otras 5*, *añade 3*: on top of what is there; *la otra insulina* stays, a kind nobody named
        val more = tokens.any { it.letter == 'm' }
        if ("mI" !in letters) tokens = tokens.filter { it.letter != 'm' }
        EDITS.forEach(::edit)
        val removed = removed() ?: return cantTell()
        form = form.filter { it.kind !in removed }
        if (removed.isNotEmpty() && tokens.isEmpty()) return Said(emptyList(), null, true, removed)
        afterRemoving = removed.isNotEmpty()
        if (!nothingBefore) RENAMES.matchEntire(letters)?.let { return renamed(it) }
        val amounts = CORRECTION.matches(letters)
        // *no* or *eran*, not only *perdón*, which may just as well begin something forgotten
        val denied = letters.any { it in "z!cb" }
        // without a comma nobody knows whether *no era lenta* is *no, it was* or *it wasn't*
        val loose = LOOSE.containsMatchIn(letters)
        if (amounts) tokens = tokens.filter { it.letter !in "zs!c=btV" }
        corrects = amounts && !nothingBefore
        var treatments = treatments(letters, amounts)
        if (more && treatments.any(::isHeld)) {
            unclear(Why.Twice)
            treatments = treatments.filterNot(::isHeld)
        }
        val about = amounts || removed.isNotEmpty()
        if (about && nothingBefore) unclear(Why.Correction)
        if (!about && isTheOthers(treatments)) unclear(Why.SameAmount)
        if (!about || nothingBefore) return Said(treatments, unclearOr(treatments), about)
        // a correction is taken whole or not at all
        val replaced = if (amounts) replaced(treatments, denied) else emptySet()
        if (replaced == null || unclear != null || (loose && replaced.isNotEmpty())) return cantTell()
        // *it's not 9* over 9
        val same = treatments.all { t -> t.time == null && form.any { it.kind == t.kind && it.amount == t.amount } }
        if (replaced.isEmpty() && removed.isEmpty() && same) return cantTell()
        return Said(treatments, unclearOr(treatments), true, removed + replaced - treatments.map { it.kind }.toSet())
    }

    private fun isHeld(t: SaidTreatment) = form.any { it.kind == t.kind }

    private fun cantTell() = Said(emptyList(), unclear ?: Unclear(Why.Correction), true)

    private fun unclearOr(treatments: List<SaidTreatment>) = unclear ?: Unclear(Why.Odd).takeIf { treatments.any { it.odd != null } }

    private fun treatments(s: String, corrects: Boolean): List<SaidTreatment> {
        if (s.none { it in "N1qzZpYda" }) {
            val strange = '?' in s
            val about = if (strange) "?" else "RLICGQ"
            unclear(
                if (strange) {
                    Why.Unknown
                } else if (s.any { it in about }) {
                    Why.NoAmount
                } else {
                    Why.Nothing
                },
                own { it in about },
            )
        }
        var leaves = ""
        for ((veto, regex) in VETOES) {
            val m = regex.find(s) ?: continue
            unclear(Why.entries.first { it.id == veto.why }, own(m.range))
            if (leaves.isEmpty()) leaves = veto.leaves
        }
        val way = lay(s, corrects)
        val doubtful = way.sure.filter { it.name in UNNAMED && !this.corrects && mayBeAnother(it.at, s, way.gaps) }.sortedBy { it.at }
        if (doubtful.isNotEmpty()) unclear(Why.Kind, doubtful.joinToString(" ") { own(it.at..it.at) })
        if (way.gaps.isNotEmpty() || way.sure != way.maybe) {
            val left = (way.gaps + (way.maybe - way.sure).map { it.at }).sorted()
            val c = left.map { s[it] }
            val why =
                if ('N' in c || '1' in c) {
                    Why.Kind
                } else if (c.any { it in "RLICGQ" }) {
                    Why.NoAmount
                } else {
                    Why.Unknown
                }
            unclear(why, left.joinToString(" ") { own(it..it) })
        }
        val entries = (way.sure - doubtful.toSet()).sortedBy { it.at }
        val times = times(s, entries)
        if (leaves == "all") return emptyList()
        val found = entries.mapNotNull { treatment(it, s, times[it]) }.filter { leaves != "carbs" || it.kind != TreatmentKind.Carbs }
        val out = found.filter { t -> found.count { it.kind == t.kind } == 1 }
        if (out.size < found.size) unclear(Why.Twice)
        if (out.isEmpty()) unclear(Why.Nothing)
        return out
    }

    /** Units without a kind are rapid, but not beside a word that says something else, with a kind left over, or before bed. */
    private fun mayBeAnother(at: Int, s: String, gaps: Set<Int>): Boolean {
        if (afterRemoving || tokens.any { it.letter == 'W' && it.part.startsWith("bed") }) return true
        val next = (at + 1..s.lastIndex).firstOrNull { s[it] !in "UoI," }
        val last = (at - 1 downTo 0).firstOrNull { s[it] !in "oI,=" }
        return gaps.any { s[it] in "RL" || (s[it] in "?XY" && (it == next || it == last)) }
    }

    /** *Quita la rápida*, *borra los 9*, *quita todo*, at the start: the kinds it takes from the form; null = can't tell. */
    private fun removed(): Set<TreatmentKind>? {
        val m = REMOVES.matchAt(letters, 0) ?: return emptySet()
        val kind = REMOVES.group(m, "kind")?.value
        val amount = REMOVES.group(m, "amount")?.let { tokens[it.range.first].value }
        val all = REMOVES.group(m, "all") != null
        val gone = form.filter { (kind == null || isKind(it.kind, kind)) && (amount == null || it.amount == amount) }
        if (gone.isEmpty() || (gone.size > 1 && !all)) return null
        tokens = tokens.drop(m.value.length)
        return gone.map { it.kind }.toSet()
    }

    private fun isKind(kind: TreatmentKind, letter: String) =
        when (kind) {
            TreatmentKind.RapidInsulin -> letter in "RI"
            TreatmentKind.LongInsulin -> letter in "LI"
            else -> letter == "C"
        }

    /** *No, de lenta*: the same amount, of the other kind. */
    private fun renamed(m: MatchResult): Said {
        val kind = KINDS.first { isKind(it, RENAMES.group(m, "kind")!!.value) }
        val from = RENAMES.group(m, "from")?.value
        val others = form.filter { it.kind != kind && (from == null || isKind(it.kind, from)) }
        val was = (if (kind == TreatmentKind.Carbs) others else others.filter { isInsulin(it.kind) }.ifEmpty { others }).singleOrNull()
        if (was == null || form.any { it.kind == kind }) return cantTell()
        val said = treatment(kind, was.amount, most(kind))?.takeIf { it.amount == was.amount } ?: return cantTell()
        return Said(listOf(said), unclearOr(listOf(said)), true, setOf(was.kind))
    }

    /** The kinds of the form that [said] takes the place of, when it doesn't name them; null = can't tell, so nothing changes. */
    private fun replaced(said: List<SaidTreatment>, denied: Boolean): Set<TreatmentKind>? {
        val (again, kept) = form.partition { f -> said.any { it.kind == f.kind } }
        if (kept.isEmpty()) return emptySet()
        // what was put right is what another one holds: both can't be true
        val moved = said.filter { s -> again.any { it.kind == s.kind && it.amount != s.amount } && kept.any { it.amount == s.amount } }
        if (moved.isNotEmpty()) return null
        return said.filter { s -> again.none { it.kind == s.kind } }.fold(emptySet<TreatmentKind>()) { out, new ->
            val same = kept.filter { it.amount == new.amount && it.kind !in out }
            when {
                same.size == 1 -> out + same.single().kind
                same.isEmpty() && again.any { it.amount == new.amount } -> out
                denied && form.size == 1 && said.size == 1 && isInsulin(new.kind) && isInsulin(kept[0].kind) -> setOf(kept[0].kind)
                else -> return null
            }
        }
    }

    private fun isInsulin(kind: TreatmentKind) = kind != TreatmentKind.Carbs

    /** The form holds this very amount of the other insulin, and the sentence doesn't say that it corrects it. */
    private fun isTheOthers(said: List<SaidTreatment>): Boolean {
        val kept = form.filter { f -> isInsulin(f.kind) && said.none { it.kind == f.kind } }
        return said.any { isInsulin(it.kind) && it.amount in kept.map(SaidTreatment::amount) }
    }

    /** *10, no, perdón, 12*: the second amount takes the first one's place. */
    private fun edit(regex: Regex) {
        while (true) {
            val m = regex.find(letters) ?: return
            val drop = regex.group(m, "drop")!!.range
            val out = tokens.toMutableList()
            regex.group(m, "from")?.let { out[regex.group(m, "to")!!.range.first] = tokens[it.range.first] }
            tokens = out.filterIndexed { i, _ -> i !in drop }
        }
    }

    /** From the end to the start: at each word every tile that fits, or the word left over, which costs. */
    private fun lay(s: String, corrects: Boolean): Way {
        val ways = arrayOfNulls<Way>(s.length + 1)
        ways[s.length] = Way(0, emptySet(), emptySet(), emptySet())
        for (i in s.indices.reversed()) {
            val options = mutableListOf<Way>()

            fun add(next: Int, entry: Entry? = null, gap: Boolean = false) {
                val w = ways[next]!!
                val e = setOfNotNull(entry)
                options += Way(w.cost + if (gap) 1 else 0, w.sure + e, w.maybe + e, if (gap) w.gaps + i else w.gaps)
            }
            add(i + 1, gap = true)
            if (corrects && s[i] == 'N' && s.count { it == 'N' } == 1) add(i + 1, Entry(i, "before", false))
            for ((kind, regex) in TILES) {
                val m = regex.matchAt(s, i) ?: continue
                add(i + m.value.length, if (kind.isEmpty()) null else Entry(s.indexOf('N', i), kind, 'Q' in m.value))
            }
            val best = options.filter { it.cost == options.minOf(Way::cost) }
            val sure = best.map { it.sure }.reduce(Set<Entry>::intersect)
            ways[i] = Way(best[0].cost, sure, best.flatMap { it.maybe }.toSet(), best.flatMap { it.gaps }.toSet())
        }
        return ways[0]!!
    }

    /** *Hace 20 minutos* at the start is about what follows, at the end about what was just said; in the middle an *and* decides. */
    private fun times(s: String, entries: List<Entry>): Map<Entry, Token> {
        val out = mutableMapOf<Entry, Token>()
        val at = s.indices.filter { s[it] in "AK" }

        fun verb(from: Int, to: Int) = s.substring(from, to).any { it in "TEDP" }
        for (p in at) {
            val later = at.firstOrNull { it > p } ?: s.length
            val past = entries.filter { it.at < p }
            val next = entries.filter { it.at in p + 1 until later }
            val mine =
                when {
                    past.isEmpty() -> {
                        next
                    }

                    next.isEmpty() -> {
                        val same = past.takeLastWhile { it !in out && !verb(it.at, past.last().at) }
                        if (same.size < past.size && past[past.size - same.size - 1] !in out) unclear(Why.Time, own(p..p))
                        same.ifEmpty { past.takeLast(1) }
                    }

                    s[p + 1] in "&," && verb(p, next[0].at) -> {
                        past.takeLast(1)
                    }

                    s[p - 1] == '&' || verb(past.last().at, p) -> {
                        next
                    }

                    else -> {
                        emptyList<Entry>().also { unclear(Why.Time, own(p..p)) }
                    }
                }
            for (e in mine) if (out.put(e, tokens[p]) != null) unclear(Why.Time, own(p..p))
        }
        return out
    }

    private fun treatment(e: Entry, s: String, time: Token?): SaidTreatment? {
        val value = tokens[e.at].value * if (e.tenfold) 10 else 1
        val kind =
            when (e.name) {
                "rapid" -> {
                    TreatmentKind.RapidInsulin
                }

                "long" -> {
                    TreatmentKind.LongInsulin
                }

                "carbs" -> {
                    TreatmentKind.Carbs
                }

                "before" -> {
                    form.singleOrNull()?.kind ?: return null.also { unclear(Why.Correction, own(e.at..e.at)) }
                }

                else -> {
                    if (corrects) {
                        insulinOfForm() ?: return null.also {
                            unclear(
                                Why.Correction,
                                own(e.at..e.at),
                            )
                        }
                    } else {
                        TreatmentKind.RapidInsulin
                    }
                }
            }
        val said = treatment(kind, value, if (e.name == "bare") SentenceRules.oddBareInsulin else most(kind, bareGrams(e.at, s)))
        if (said == null) unclear(Why.Limit, own(e.at..e.at))
        if (said != null && e.name in UNNAMED && !corrects && isUsual(usual.long, said.amount) && !isUsual(usual.rapid, said.amount)) {
            return null.also { unclear(Why.Kind, own(e.at..e.at)) }
        }
        return said?.copy(time = time?.let(::time))
    }

    /** *No, eran 20 unidades*: of the insulin the form has. */
    private fun insulinOfForm() = form.map { it.kind }.filter(::isInsulin).singleOrNull()

    /** *45 gramos*, without a word of what. */
    private fun bareGrams(at: Int, s: String) = s.getOrNull(at + 1) == 'G' && s.getOrNull(at + 2) !in setOf('C', 'o')

    /** What nobody is likely to take at once. */
    private fun most(kind: TreatmentKind, bareGrams: Boolean = false) =
        when (kind) {
            TreatmentKind.RapidInsulin -> SentenceRules.oddRapid
            TreatmentKind.LongInsulin -> SentenceRules.oddLong
            else -> if (bareGrams) SentenceRules.oddBareGrams else SentenceRules.oddCarbs
        }

    /** As the form rounds and limits it; null = not possible. */
    private fun treatment(kind: TreatmentKind, value: Double, most: Double): SaidTreatment? {
        val carbs = kind == TreatmentKind.Carbs
        val amount = if (carbs) floor(value + 0.5) else floor(value * 10 + 0.5) / 10
        if (amount <= 0 || value > if (carbs) SentenceRules.carbs else SentenceRules.insulin) return null
        val much = amount > most && !isUsual(usualOf(kind), amount)
        return SaidTreatment(kind, amount, odd = odd(kind, amount) ?: OddAmount.Far.takeIf { much })
    }

    private fun isUsual(known: List<Double>, amount: Double) =
        known.size >= SentenceRules.oddUsualNeeds && known.any { abs(it - amount) <= it * SentenceRules.oddUsualSame }

    private fun usualOf(kind: TreatmentKind) =
        when (kind) {
            TreatmentKind.LongInsulin -> usual.long
            TreatmentKind.Carbs -> usual.carbs
            else -> usual.rapid
        }

    private fun odd(kind: TreatmentKind, amount: Double): OddAmount? {
        val known = usualOf(kind)
        val far =
            if (kind == TreatmentKind.LongInsulin) {
                known.all { abs(it - amount) > max(SentenceRules.oddUsualLongMore, it * SentenceRules.oddUsualLongShare) }
            } else {
                val more = if (kind == TreatmentKind.Carbs) SentenceRules.oddUsualCarbsMore else SentenceRules.oddUsualRapidMore
                known.none { amount <= max(it * SentenceRules.oddUsualTimes, it + more) }
            }
        if (!far) return null
        val other =
            if (kind == TreatmentKind.LongInsulin) {
                usual.rapid
            } else if (isInsulin(kind)) {
                usual.long
            } else {
                emptyList()
            }
        return if (isUsual(other, amount)) OddAmount.OtherInsulin else OddAmount.Far.takeIf { known.size >= SentenceRules.oddUsualNeeds }
    }

    private fun time(t: Token): SaidTime? {
        if (t.letter == 'A') {
            if (t.value > SentenceRules.minutesAgo) return null.also { unclear(Why.Time, own(t.text)) }
            return t.value
                .toInt()
                .takeIf { it > 0 }
                ?.let(SaidTime::Ago)
        }
        if (t.value.isNaN()) return null.also { unclear(Why.Time, own(t.text)) }
        val value = t.value.toInt()
        val half = Math.floorMod(value, HALF_DAY)
        // both halves of the day unless it says which one; the latest that has been
        val minutes =
            when (t.part) {
                "am" -> listOf(half)
                "morning" -> listOf(if (value < HALF_DAY) half else half + HALF_DAY)
                "pm" -> listOf(half + HALF_DAY)
                "night" -> listOf(if (half < HALF_DAY / 2) half else half + HALF_DAY)
                "noon" -> listOf(if (half < HALF_DAY / 2) half + HALF_DAY else half)
                "24" -> listOf(Math.floorMod(value, 2 * HALF_DAY))
                else -> if (value >= HALF_DAY + 60) listOf(value % (2 * HALF_DAY)) else listOf(half, half + HALF_DAY)
            }
        val present = now.hour * 60 + now.minute
        val minute = minutes.minBy { Math.floorMod(present - it, 2 * HALF_DAY) }
        val ago = Math.floorMod(present - minute, 2 * HALF_DAY)
        val most = if (minutes.size > 1) SentenceRules.clockHours else SentenceRules.clockHoursNamed
        if (ago > most * 60) return null.also { unclear(Why.Time, own(t.text)) }
        return SaidTime.At(now.minusMinutes(ago.toLong()).toLocalDate(), minute)
    }

    private fun own(which: (Char) -> Boolean) = tokens.filter { which(it.letter) }.joinToString(" ") { own(it.text) }

    private fun own(range: IntRange) = range.mapNotNull(tokens::getOrNull).joinToString(" ") { own(it.text) }

    /** A token's words as the person wrote them, accents too. */
    private fun own(text: String): String {
        val written = said.split(BETWEEN).associateBy { plain(it).replace(',', '.').replace(STRANGE, "_") }
        val words = text.split(' ').filter { it != "@" && it != "," }.map { it.removePrefix("#") }
        return words.joinToString(" ") { written[it] ?: it.replace('-', ' ') }
    }

    private companion object {
        const val HALF_DAY = 720
        val UNNAMED = setOf("insulin", "bare")
        val KINDS = listOf(TreatmentKind.RapidInsulin, TreatmentKind.LongInsulin, TreatmentKind.Carbs)
    }
}

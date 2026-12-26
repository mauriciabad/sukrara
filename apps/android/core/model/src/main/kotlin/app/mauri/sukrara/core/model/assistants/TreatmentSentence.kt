// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.assistants

import app.mauri.sukrara.core.model.TreatmentKind
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/** What a sentence said ([TreatmentSentence.read]). */
data class Said(
    /** What was understood, in the order it was said, at most one per kind: a form sets these kinds, and leaves the others as they are. */
    val treatments: List<SaidTreatment>,
    /** Null: the whole sentence has a shape the rules list, and nothing is odd. It still fills in a form that the person sees and saves. */
    val unclear: Unclear? = null,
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
 * iPhone run the same in Swift. A sentence is written as letters, one a word (*TN&NoL*); each amount is paired with its kind (*Tn&j*);
 * only a row that has one of the listed shapes is clear.
 */
object TreatmentSentence {
    /** The languages it reads: the one the recogniser listened in, not the app's. */
    val LANGUAGES: Set<String> = setOf("es", "ca", "en")

    private const val MAX_LENGTH = 400
    private val es by lazy { SentenceWords(SentenceRules.es) }
    private val ca by lazy { SentenceWords(SentenceRules.ca) }
    private val en by lazy { SentenceWords(SentenceRules.en) }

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
        val words =
            if (code == "es") {
                es
            } else if (code == "ca") {
                ca
            } else {
                en
            }
        return SentenceReading(words.tokens(text), text, now, usual).result(before)
    }
}

/** A letter of the row: a word of the sentence, or an amount with what it is of. */
private data class Thing(
    val letter: Char,
    /** The token of its number, else of its word. */
    val at: Int,
    val kind: TreatmentKind? = null,
) {
    /** `j` insulin, `h` carbs, `u` units of no kind, `n` a number alone. */
    val isAmount get() = letter in "jhun"
}

/** The cheapest ways to pair the amounts and the kinds of the rest of a sentence: what all of them have, what any has. */
private data class Way(
    val cost: Int = 0,
    val sure: Set<Thing> = emptySet(),
    val maybe: Set<Thing> = emptySet(),
    val row: List<Thing> = emptyList(),
)

private object Shapes {
    val pairs = SentenceRules.pairs.map { it to Regex(it.pattern) }
    val told = Regex("(?:${SentenceRules.told})$")
    val fixes = SentenceRules.fixes.map { Regex("(?:$it)$") }
    val vetoes = SentenceRules.vetoes.map { it to Regex(it.pattern) }
}

private fun List<Thing>.text() = map { it.letter }.toCharArray().concatToString()

private infix fun String.has(letters: String) = any { it in letters }

private fun kind(id: String) =
    when (id) {
        "rapid" -> TreatmentKind.RapidInsulin
        "long" -> TreatmentKind.LongInsulin
        "carbs" -> TreatmentKind.Carbs
        else -> null
    }

private class SentenceReading(
    private val tokens: List<SentenceToken>,
    private val said: String,
    private val now: LocalDateTime,
    private val usual: UsualAmounts,
) {
    private val letters = tokens.map { it.letter }.toCharArray().concatToString()
    private var unclear: Unclear? = null

    fun result(form: List<SaidTreatment>): Said {
        // *6 unidades, lantus, 18*: a comma is no proof of what belongs together
        val way = pair(breath = 0)
        val row = if (way.sure == way.maybe) withoutCommas(way.row) else emptyList()
        val isShort = row.isNotEmpty() && row.count { it.isAmount } <= MOST_AMOUNTS
        val out =
            (if (isShort) fixed(row, form) ?: told(row, form) ?: fixedInside(row, form) else null) ?: return guessed(pair(breath = 1), form)
        if (out.treatments.any { it.odd != null }) unclear(Why.Odd)
        return out.copy(unclear = unclear)
    }

    private fun unclear(why: Why, words: Iterable<Int> = emptyList()) {
        if (unclear == null) unclear = Unclear(why, own(words))
    }

    // Pairing

    /**
     * From the end to the start: at each word every pair that fits, or the word itself. An amount or a kind that stays alone costs, so
     * *18 lenta 4 rápida* has one cheapest way; *6 unidades lantus 18 unidades* has two, and asks.
     */
    private fun pair(breath: Int): Way {
        val ways = MutableList(tokens.size + 1) { Way() }
        for (i in tokens.indices.reversed()) {
            var best: Way? = null
            for ((p, regex) in Shapes.pairs) {
                val words = regex.matchAt(letters, i)?.range ?: continue
                val number = words.firstOrNull { letters[it] == 'N' }
                val thing = Thing(p.letter.single(), number ?: words.last, kind(p.kind))
                // *la lenta me la he puesto a las 8, 18*: what else stands in it goes first
                val inside = words.filter { it != thing.at && letters[it] in "AKWxTPmr" }.map { Thing(letters[it], it) }
                val rest = ways[words.last + 1]
                val own = if (number == null) emptySet() else setOf(thing)
                val cost = rest.cost + if (p.cost == 1) breath else p.cost
                val before = best
                if (before == null || cost < before.cost) {
                    best = Way(cost, rest.sure + own, rest.maybe + own, inside + thing + rest.row)
                } else if (cost == before.cost) {
                    best = before.copy(sure = before.sure intersect (rest.sure + own), maybe = before.maybe + rest.maybe + own)
                }
            }
            ways[i] = best ?: ways[i + 1].let { it.copy(row = listOf(Thing(letters[i], i)) + it.row) }
        }
        return ways[0]
    }

    /** A comma between two amounts is an *and*, one behind a *no* makes it *no, …*; any other is a breath. */
    private fun withoutCommas(row: List<Thing>): List<Thing> =
        row.mapIndexedNotNull { i, t ->
            val last = row.getOrNull(i - 1)
            when {
                t.letter != ',' || last?.letter == 'z' -> t
                row.getOrNull(i + 1)?.isAmount == true && (last?.isAmount == true || last?.letter == 'm') -> Thing('&', t.at)
                else -> null
            }
        }

    // Told

    /** The whole row tells treatments; null = it doesn't. */
    private fun told(row: List<Thing>, form: List<SaidTreatment>): Said? {
        val text = row.text()
        if (Shapes.told.matchAt(text, 0) == null) return null
        val times = times(row)
        val things = row.filter { it.isAmount }
        // without a kind it is rapid only when all the rest is sure; before bed it is more likely the long-acting
        val nameless = things.filter { it.kind == null }
        var out = emptyList<SaidTreatment>()
        for (rapid in if (nameless.isEmpty() || text has "B") listOf(null) else listOf(TreatmentKind.RapidInsulin, null)) {
            out = once(things.mapNotNull { t -> (t.kind ?: rapid)?.let { treatment(t, it, times[t], form) } })
            if (out.size == things.size) break
            if (nameless.isNotEmpty()) unclear(Why.Kind, nameless.map { it.at })
        }
        // *y 5 de rápida*, *otras 5*, *2 de corrección*: on top of what is there
        val adds = text has "mr" || row.firstOrNull { it.letter !in "V=" }?.letter == '&'
        val there = form.map { it.kind }
        if (adds && out.any { it.kind in there }) {
            unclear(Why.Twice)
            out = out.filter { it.kind !in there }
        }
        // the form holds this very amount of the other insulin
        val insulin = out.filter { it.kind != TreatmentKind.Carbs }.singleOrNull()
        if (insulin != null && form.any { it.kind != TreatmentKind.Carbs && it.kind != insulin.kind && it.amount == insulin.amount }) {
            unclear(Why.SameAmount)
        }
        return Said(out)
    }

    /** Of two amounts of one kind neither. */
    private fun once(said: List<SaidTreatment>): List<SaidTreatment> {
        val out = said.filter { t -> said.count { it.kind == t.kind } == 1 }
        if (out.size < said.size) unclear(Why.Twice)
        return out
    }

    /**
     * One time for a verb and all its amounts, or one for each. A verb without one has that of the verb before when it stood in front:
     * *a las 2 he comido 45 y me he puesto 6*.
     */
    private fun times(row: List<Thing>): Map<Thing, SentenceToken> {
        val out = mutableMapOf<Thing, SentenceToken>()
        val starts = mutableListOf(0)
        for (verb in row.indices.filter { row[it].letter in "TPED" }) {
            val from = row.subList(0, verb).indexOfLast { it.letter !in "xAKWB" } + 1
            // *6 a las 2 he comido 45*: which of them at two?
            val time = row.subList(from, verb).firstOrNull { it.letter in "AK" }
            if (from > 0 && row[from - 1].isAmount && time != null) unclear(Why.Time, listOf(time.at))
            starts += from
        }
        var inFront: SentenceToken? = null
        var isOpen = false
        for ((from, to) in starts.zip(starts.drop(1) + row.size)) {
            val all = row.subList(from, to).filter { it.isAmount || it.letter in "AK" }
            val things = all.filter { it.isAmount }
            val times = all.filter { !it.isAmount }.map { tokens[it.at] }
            if (things.isEmpty() || times.isEmpty()) {
                inFront = times.lastOrNull() ?: inFront
                inFront?.let { for (t in things) out[t] = it }
                isOpen = isOpen || (things.isNotEmpty() && inFront == null)
            } else if (times.size == 1 && !(all.first().isAmount && all.last().isAmount)) {
                for (t in things) out[t] = times[0]
                inFront = times[0].takeIf { !all.first().isAmount }
                // *me he puesto 6 y he comido 45 gramos hace una hora*: the six as well?
                if (all.first().isAmount && isOpen && times[0].value != 0.0) unclear(Why.Time, listOf(all.last().at))
            } else if (times.size == things.size && all.chunked(2).all { (a, b) -> a.isAmount != b.isAmount }) {
                out += things.zip(times)
            } else {
                unclear(Why.Time, all.filter { !it.isAmount }.map { it.at })
            }
        }
        return out
    }

    // Fixes

    /**
     * The whole row corrects the form, or takes something out of it; null = it doesn't. When nobody can tell what it corrects, nothing
     * changes.
     */
    private fun fixed(row: List<Thing>, form: List<SaidTreatment>): Said? {
        val text = row.text()
        for (regex in Shapes.fixes) {
            val m = regex.matchAt(text, 0) ?: continue

            fun things(group: String) = regex.group(m, group)?.let { row.slice(it.range) }.orEmpty()
            val new = things("new").filter { it.letter != '&' }
            val lead = text.take(regex.group(m, "new")?.range?.first ?: 0)
            if (form.isEmpty() && new.isNotEmpty() && !(lead has "zs!cb")) continue
            val out =
                if (new.isEmpty()) {
                    removed(things("gone").firstOrNull(), text has "a", things("rest"), form)
                } else {
                    changed(things("old").firstOrNull(), new, lead, form)
                }
            // the same amount stays in another place of the form: was that the one meant?
            val stay =
                form
                    .filter { f ->
                        out != null && f.kind !in out.removes && out.treatments.none { it.kind == f.kind }
                    }.map { it.amount }
            if (out != null && out.treatments.none { it.amount in stay }) return out
            unclear(Why.Correction)
            // nothing there to correct
            val named = if (form.isEmpty()) new.filter { it.isAmount && it.kind != null } else emptyList()
            return Said(named.mapNotNull { treatment(it, it.kind!!, null, form) }, corrects = true)
        }
        return null
    }

    /** The one amount of the form that [t] names, by its kind, its unit or its amount. */
    private fun entry(t: Thing, form: List<SaidTreatment>): SaidTreatment? =
        form.singleOrNull {
            (t.kind == null || t.kind == it.kind) && !(t.letter in "uI" && it.kind == TreatmentKind.Carbs) &&
                (!t.isAmount || it.amount == amount(t))
        }

    /** [new] takes the place of [old]; if that isn't said, of what is there of its kind, or the only thing it can be. */
    private fun changed(old: Thing?, new: List<Thing>, lead: String, form: List<SaidTreatment>): Said? {
        val insulin = form.filter { it.kind != TreatmentKind.Carbs }
        // *no, 4 de rápida y 18 de lenta*: both are said, nothing is inferred
        val isBoth = insulin.isNotEmpty() && new.map { it.kind }.containsAll(listOf(TreatmentKind.RapidInsulin, TreatmentKind.LongInsulin))
        val out = mutableListOf<SaidTreatment>()
        val removes = mutableSetOf<TreatmentKind>()
        for (t in new) {
            var was = if (old != null) entry(old, form) else form.firstOrNull { it.kind == t.kind }
            if (was == null && old == null && !isBoth) {
                // *I actually took 6*, *correction, 20 units*: another one? *No era lenta*: is it or isn't it?
                if (new.size > 1 || lead has if (t.kind == null) "rTP" else "TP") return null
                if (t.kind != null && ("zb" in lead || "z=" in lead)) return null
                // of another kind: the same amount, or a *no* and only the other insulin there
                val same = form.filter { t.isAmount && it.amount == amount(t) }
                val isOnly = !t.isAmount || (form.size == 1 && t.kind != TreatmentKind.Carbs && lead has "z!cbr")
                was =
                    when {
                        t.letter == 'n' -> form
                        t.letter == 'u' || (same.isEmpty() && isOnly) -> insulin
                        else -> same
                    }.singleOrNull()
            }
            val kind = t.kind ?: was?.kind
            if (kind == null || (was == null && !isBoth) || (t.letter == 'u' && kind == TreatmentKind.Carbs)) return null
            val said = (if (t.isAmount) treatment(t, kind, null, form) else treatment(kind, was!!.amount, most(kind))) ?: return null
            if (was != null && was.kind != kind) {
                // *cambia 18 por 20 de lenta*: one thing at a time; insulin is never carbs of another amount
                val isInsulin = kind != TreatmentKind.Carbs && was.kind != TreatmentKind.Carbs
                val isOne = said.amount == was.amount || (old == null && isInsulin)
                if (!isOne || form.any { it.kind == kind }) return null
                removes += was.kind
            }
            out += said
        }
        val isSame = out.all { t -> form.any { it.kind == t.kind && it.amount == t.amount } }
        return if (isSame || out.distinctBy { it.kind }.size < new.size) null else Said(out, corrects = true, removes = removes)
    }

    /** *Quita la rápida*, *borra los 9*, *quita todo*, and what comes instead: *y pon 18 de lenta*. */
    private fun removed(gone: Thing?, all: Boolean, rest: List<Thing>, form: List<SaidTreatment>): Said? {
        val one = if (gone != null) entry(gone, form) else form.singleOrNull()
        val kinds = (if (all) form else listOfNotNull(one)).map { it.kind }.toSet()
        if (kinds.isEmpty()) return null
        if (rest.isEmpty()) return Said(emptyList(), corrects = true, removes = kinds)
        if (rest.any { it.isAmount && it.kind == null }) return null
        val next = told(rest, form.filter { it.kind !in kinds }) ?: return null
        return Said(next.treatments, corrects = true, removes = kinds - next.treatments.map { it.kind }.toSet())
    }

    /** *10, no, perdón, 12*: the second amount takes the first one's place. */
    private fun fixedInside(row: List<Thing>, form: List<SaidTreatment>): Said? {
        val no = row.indexOfFirst { it.letter in "zs!" }
        if (no < 0 || row.take(no).count { it.isAmount } != 1) return null
        if (row[no].letter == 'z' && (no + 1 == row.size || row[no + 1].letter !in ",s!")) return null
        val first = told(row.take(no), form)?.treatments?.singleOrNull() ?: return null
        val second = fixed(row.drop(no), listOf(first))
        if (second == null || unclear != null || second.removes.isNotEmpty()) return null
        return Said(second.treatments.map { it.copy(time = first.time) })
    }

    // Not clear

    /** What was understood all the same: the amounts that name their kind. The rest is asked about. */
    private fun guessed(way: Way, form: List<SaidTreatment>): Said {
        unclear = null
        var leaves = ""
        for ((veto, regex) in Shapes.vetoes) {
            val m = regex.find(letters) ?: continue
            unclear(Why.entries.first { it.id == veto.why }, m.range)
            leaves = leaves.ifEmpty { veto.leaves }
        }
        val named = way.sure.filter { it.kind != null }.sortedBy { it.at }
        val open =
            way.maybe
                .filter { it.letter !in "kl" }
                .map { it.at }
                .toSet() - named.map { it.at }.toSet()
        if (open.isNotEmpty()) unclear(Why.Kind, open.sorted())
        val alone = way.row.filter { it.letter in "RLCIGQU" }
        if (letters has "?") unclear(Why.Unknown, letters.indices.filter { letters[it] == '?' })
        if (alone.isNotEmpty()) unclear(Why.NoAmount, alone.map { it.at })
        // *ayer a las 3*: not today's three
        val times = if (letters has "Y") emptyMap() else times(way.row)
        // a number without its kind and an insulin without its number: whose is whose?
        val isCrossed = open.isNotEmpty() && alone.text() has "RLI"
        val out =
            once(
                named
                    .filter { leaves != "all" && if (it.kind == TreatmentKind.Carbs) leaves != "carbs" else !isCrossed }
                    .mapNotNull { treatment(it, it.kind!!, times[it], form) },
            )
        if (letters has "X") unclear(Why.Unknown, letters.indices.filter { letters[it] == 'X' })
        unclear(if (out.isEmpty()) Why.Nothing else Why.Unknown, letters.indices)
        return Said(out, unclear)
    }

    // Amounts

    private fun amount(t: Thing): Double {
        val isRation = t.letter == 'h' && 'Q' in letters.drop(max(0, t.at - 2)).take(4)
        return tokens[t.at].value * if (isRation) 10 else 1
    }

    private fun treatment(t: Thing, kind: TreatmentKind, time: SentenceToken?, form: List<SaidTreatment>): SaidTreatment? {
        val said = treatment(kind, amount(t), if (t.kind == null) SentenceRules.oddBareInsulin else most(kind))
        if (said == null) {
            unclear(Why.Limit, listOf(t.at))
            return null
        }
        // not a rapid dose of theirs, their usual long one, or the one that is there: which insulin?
        val mayBeLong =
            said.odd != null || usually(usual.long, said.amount, least = 1.0) > usually(usual.rapid, said.amount, least = 1.0) ||
                form.any { it.kind == TreatmentKind.LongInsulin && it.amount == said.amount }
        if (t.kind == null && kind == TreatmentKind.RapidInsulin && mayBeLong && form.none { it.kind == kind }) {
            unclear(Why.Kind, listOf(t.at))
            return null
        }
        return said.copy(time = time?.let(::time))
    }

    /** What nobody is likely to take at once. */
    private fun most(kind: TreatmentKind) =
        when (kind) {
            TreatmentKind.RapidInsulin -> SentenceRules.oddRapid
            TreatmentKind.LongInsulin -> SentenceRules.oddLong
            else -> SentenceRules.oddCarbs
        }

    /** As the form rounds and limits it; null = not possible. */
    private fun treatment(kind: TreatmentKind, value: Double, most: Double): SaidTreatment? {
        val isCarbs = kind == TreatmentKind.Carbs
        val amount = if (isCarbs) floor(value + 0.5) else floor(value * 10 + 0.5) / 10
        if (amount <= 0 || value > if (isCarbs) SentenceRules.carbs else SentenceRules.insulin) return null
        val much = amount > most && usually(usualOf(kind), amount) == 0
        return SaidTreatment(kind, amount, odd = odd(kind, amount) ?: OddAmount.Far.takeIf { much })
    }

    private fun usualOf(kind: TreatmentKind) =
        when (kind) {
            TreatmentKind.LongInsulin -> usual.long
            TreatmentKind.Carbs -> usual.carbs
            else -> usual.rapid
        }

    /** How many of the amounts they logged are about this one; under three nobody knows. */
    private fun usually(known: List<Double>, amount: Double, least: Double = 0.0) =
        if (known.size < SentenceRules.oddUsualNeeds) 0 else known.count { abs(it - amount) <= max(least, it * SentenceRules.oddUsualSame) }

    private fun odd(kind: TreatmentKind, amount: Double): OddAmount? {
        val known = usualOf(kind)
        val more = if (kind == TreatmentKind.Carbs) SentenceRules.oddUsualCarbsMore else SentenceRules.oddUsualRapidMore
        val isTheirs =
            known.any {
                if (kind == TreatmentKind.LongInsulin) {
                    abs(it - amount) <= max(SentenceRules.oddUsualLongMore, it * SentenceRules.oddUsualLongShare)
                } else {
                    amount <= max(it * SentenceRules.oddUsualTimes, it + more)
                }
            }
        val others =
            when (kind) {
                TreatmentKind.LongInsulin -> usual.rapid
                TreatmentKind.RapidInsulin -> usual.long
                else -> emptyList()
            }
        return when {
            isTheirs -> null
            usually(others, amount) > 0 -> OddAmount.OtherInsulin
            else -> OddAmount.Far.takeIf { known.size >= SentenceRules.oddUsualNeeds }
        }
    }

    // Times

    private fun time(t: SentenceToken): SaidTime? {
        if (t.value.isNaN() || (t.letter == 'A' && t.value > SentenceRules.minutesAgo)) {
            unclear(Why.Time)
            return null
        }
        val value = t.value.toInt()
        if (t.letter == 'A') return if (value > 0) SaidTime.Ago(value) else null
        // both halves of the day unless it says which one; the latest that has been
        val hour = value.mod(HALF_DAY)
        val minutes =
            when (t.part) {
                "am" -> {
                    listOf(hour)
                }

                "morning" -> {
                    listOf(if (value < HALF_DAY) hour else hour + HALF_DAY)
                }

                "pm" -> {
                    listOf(hour + HALF_DAY)
                }

                "night" -> {
                    if (hour < 5 * 60) {
                        listOf(hour)
                    } else if (hour < 7 * 60) {
                        emptyList()
                    } else {
                        listOf(hour + HALF_DAY)
                    }
                }

                "noon" -> {
                    listOf(if (hour < HALF_DAY / 2) hour + HALF_DAY else hour)
                }

                "24" -> {
                    listOf(value)
                }

                else -> {
                    if (value >= HALF_DAY + 60) listOf(value % (2 * HALF_DAY)) else listOf(hour, hour + HALF_DAY)
                }
            }
        val present = now.hour * 60 + now.minute
        val ago = minutes.minOfOrNull { (present - it).mod(2 * HALF_DAY) } ?: (2 * HALF_DAY)
        if (ago > 60 * if (minutes.size > 1) SentenceRules.clockHours else SentenceRules.clockHoursNamed) {
            unclear(Why.Time)
            return null
        }
        val today = now.toLocalDate()
        return SaidTime.At(if (ago > present) today.minusDays(1) else today, (present - ago).mod(2 * HALF_DAY))
    }

    /** Words as the person wrote them, accents too. */
    private fun own(words: Iterable<Int>): String {
        val written =
            said.split(Regex("\\s+")).associate { w ->
                val word = w.trim { !it.isLetterOrDigit() }
                SentenceWords.plain(word).replace(',', '.') to word
            }
        return words
            .flatMap { tokens[it].text.split(' ') }
            .filter { it != "@" && it != "," }
            .map { it.trimStart('#') }
            .joinToString(" ") { written[it] ?: it.replace('-', ' ').replace('_', '.') }
    }

    private companion object {
        /** Amounts in a clear sentence: three, and those a correction puts right. */
        const val MOST_AMOUNTS = 6
        const val HALF_DAY = 720
    }
}

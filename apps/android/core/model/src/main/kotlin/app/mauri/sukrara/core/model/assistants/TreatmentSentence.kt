// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.assistants

import app.mauri.sukrara.core.model.TreatmentKind
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/**
 * What a person said (*18 de lenta y 4 de rápida*) → treatments, by the commands of contracts/assistants (README). The Mac and the
 * iPhone run the same in Swift.
 */
object TreatmentSentence {
    /** The languages it reads: the one the recogniser listened in, not the app's. */
    val LANGUAGES: Set<String> = setOf("es", "ca", "en")

    private const val MAX_LENGTH = 400
    private val spaces = Regex(SentenceRules.SPACES)
    private val es by lazy { SentenceGrammar(SentenceRules.es) }
    private val ca by lazy { SentenceGrammar(SentenceRules.ca) }
    private val en by lazy { SentenceGrammar(SentenceRules.en) }

    /**
     * [language]: one of [LANGUAGES], with a region or not (`es-ES`). [before]: what the form holds, which *no, 9 unidades* corrects.
     */
    fun read(
        text: String,
        language: String,
        now: LocalDateTime,
        usual: UsualAmounts = UsualAmounts(),
        before: List<SaidTreatment> = emptyList(),
    ): Said {
        val code = language.lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')
        if (code !in LANGUAGES || text.length > MAX_LENGTH) return Said(unclear = Unclear(Why.Unknown))
        val pieces = spaces.replace(text, " ").split(' ').filter { it.isNotEmpty() }
        // each word with the piece it was written in; commas only between words
        val words = mutableListOf<Pair<String, Int>>()
        pieces.forEachIndexed { i, piece ->
            for (word in SentenceGrammar.words(piece)) if (word != "," || (words.lastOrNull()?.first ?: ",") != ",") words += word to i
        }
        if (words.lastOrNull()?.first == ",") words.removeAt(words.lastIndex)
        if (words.isEmpty()) return Said(unclear = Unclear(Why.Nothing))

        val grammar =
            if (code == "es") {
                es
            } else if (code == "ca") {
                ca
            } else {
                en
            }
        val readings = grammar.read(words.map { it.first })
        // *la lenta treinta y dos unidades* isn't 30 and two units. Any other second way to read it may be what was meant, so it asks:
        // *lantus twenty five minutes ago* has no amount
        val commands = readings.notes.map { Command(it) }
        val all =
            commands
                .filter { it.isWhole }
                .ifEmpty { commands }
                .map { SentenceReader(now, usual, before).said(it) }
                .distinct()
        val why = all.mapNotNull { it.unclear?.why }.filter { it != Why.Odd }.minOrNull()
        if (why != null) return Said(unclear = Unclear(why))
        if (all.size == 1) return all[0]
        val from = if (all.isEmpty()) words.getOrNull(readings.stuck)?.second ?: 0 else 0
        return Said(unclear = Unclear(Why.Unknown, pieces.drop(from).joinToString(" ")))
    }
}

/** What the notes of a command add up to ({ } in contracts/assistants/sentences/common.json). */
private class Command(notes: List<String>) {
    /** [what]: a kind; `units` or `bare` when only the amount was said. [meal]: *he cenado*, it was at that time of the day. */
    class Dose(val what: String, val amount: Double?, val odd: OddAmount?, val meal: Hours?)

    /** Hours of the day, from one up to the other; past 24 = the next day's. */
    class Hours(val from: Int, val to: Int)

    /** [hour]: of a clock time (-1: it has none); null = minutes ago. [within]: *de la tarde*. */
    class Time(val minutes: Double, val hour: Double?, val within: Hours?)

    val doses = mutableListOf<Dose>()

    /** None, one for all, or one for each dose. */
    val times = mutableListOf<Time>()

    /** *Acabo de*: now, unless a time is said. */
    var isNow = false
        private set
    var corrects = false
        private set

    /** *Cambia la lenta a 6* is about the long-acting, *no, 6 de lenta* about whatever was heard. */
    var changes = false
        private set

    /** A kind, `insulin`, `it` or `all`. */
    var removes: String? = null
        private set

    /** *He comido 45 gramos y me he puesto 5 de rápida*: one time isn't for both. */
    var hasTwoVerbs = false
        private set

    /**
     * Each amount has a kind of its own, else a number was cut in two; *9 unidades* are rapid when nothing but carbs is beside them. And
     * one time isn't for two verbs.
     */
    val isWhole: Boolean
        get() {
            val kinds = doses.map { it.what }.toSet()
            return kinds.size == doses.size &&
                !(hasTwoVerbs && times.size == 1 && times[0].minutes > 0) &&
                (doses.size < 2 || ("bare" !in kinds && ("units" !in kinds || kinds == setOf("units", "carbs"))))
        }

    init {
        var sum: Double? = null
        var what = ""
        var odd: OddAmount? = null
        var hour: Double? = null
        var within: Hours? = null
        for (note in notes) {
            val hours = note.split("to").mapNotNull { it.toIntOrNull() }
            val number = note.toDoubleOrNull()
            when {
                hours.size == 2 -> {
                    within = Hours(hours[0], hours[1])
                }

                number != null -> {
                    sum = (sum ?: 0.0) + number
                }

                note == "x10" || note == "x60" -> {
                    hour = sum
                    sum = (sum ?: 0.0) * note.drop(1).toDouble()
                }

                note == "dose" -> {
                    // *it was 3* may have been *it was at 3*
                    doses += Dose(what, sum, odd.takeIf { it != OddAmount.Kind || what == "bare" }, within)
                    sum = null
                    what = ""
                    odd = null
                    within = null
                }

                note == "meal" -> {
                    val last = doses.removeAt(doses.lastIndex)
                    doses += Dose(last.what, last.amount, last.odd, within ?: last.meal)
                    within = null
                }

                note == "ago" || note == "clock" -> {
                    times += Time(sum ?: 0.0, if (note == "ago") null else hour ?: -1.0, within)
                    sum = null
                    within = null
                }

                note == "remove" -> {
                    removes = what
                    what = ""
                }

                note == "fix" || note == "change" -> {
                    corrects = true
                    changes = note == "change"
                }

                note == "now" -> {
                    isNow = true
                }

                note == "verb" -> {
                    hasTwoVerbs = hasTwoVerbs || doses.isNotEmpty()
                }

                else -> {
                    val mark = OddAmount.entries.firstOrNull { it.id == note }
                    if (mark == null) what = note else odd = mark
                }
            }
        }
    }
}

private class SentenceReader(
    private val now: LocalDateTime,
    private val usual: UsualAmounts,
    private val before: List<SaidTreatment>,
) {
    fun said(command: Command): Said {
        fun not(why: Why) = Said(unclear = Unclear(why))
        val corrects = command.corrects
        var form = before
        val removes = mutableSetOf<TreatmentKind>()
        command.removes?.let { what ->
            val gone =
                form.map { it.kind }.filter { what in setOf(NAMES[it], "it", "all") || (what == "insulin" && it != TreatmentKind.Carbs) }
            if (gone.isEmpty() || (gone.size > 1 && what != "all")) return not(Why.Correction)
            removes += gone
            form = form.filter { it.kind !in gone }
        }
        if (corrects && form.isEmpty()) return not(Why.Correction)

        val count = command.doses.size
        val insulin = form.filter { it.kind != TreatmentKind.Carbs }
        var out = emptyList<SaidTreatment>()
        // *no, de lenta* corrects what was heard; anywhere else a kind alone lacks its amount
        val isKindOnly = corrects && count == 1 && command.doses[0].amount == null
        if (!isKindOnly && command.isWhole && command.doses.any { it.amount == null }) return not(Why.NoAmount)
        for (dose in command.doses) {
            // *no, 9 unidades* is of the insulin that is there
            val old = (if (dose.what == "bare") form else insulin).singleOrNull().takeIf { corrects }
            val named = NAMES.entries.firstOrNull { it.value == dose.what }?.key
            val rapid = TreatmentKind.RapidInsulin.takeIf { dose.what == "units" && !corrects && command.isWhole }
            val kind = named ?: old?.kind ?: rapid ?: return not(if (corrects) Why.Correction else Why.Kind)
            val amount = (dose.amount ?: old?.amount)?.takeIf { it > 0 } ?: return not(if (corrects) Why.Correction else Why.NoAmount)
            val few = OddAmount.Few.takeIf { kind == TreatmentKind.Carbs && dose.what == "bare" }
            var said = treatment(kind, amount, if (isKindOnly) OddAmount.Amount else dose.odd ?: few) ?: return not(Why.Limit)
            if (named == null && kind != TreatmentKind.Carbs) said = sure(said, form, corrects) ?: return not(Why.Kind)
            if (rapid != null && count > 1 && said.odd == null) said = said.copy(odd = OddAmount.Kind)

            val isThere = form.any { it.kind == kind }
            if (out.any { it.kind == kind } || (isThere && !corrects)) return not(Why.Twice)
            if (corrects && !isThere) {
                // the kind was heard wrong: it is the amount of the other one. Else all that is there is said again
                if (count == 1 && kind != TreatmentKind.Carbs && !command.changes && old != null && old.amount == said.amount) {
                    removes += old.kind
                    said = said.copy(time = old.time)
                } else if (!form.all { f -> command.doses.any { it.what == NAMES[f.kind] } }) {
                    return not(Why.Correction)
                }
            }
            out = out + said
        }
        // *no 9 de rápida* over that very amount denies it; the same amount elsewhere may be the one that is meant
        val kinds = out.map { it.kind }.toSet()
        val isSame =
            form.any { f -> f.kind !in removes && out.any { it.amount == f.amount && (it.kind == f.kind || f.kind !in kinds) } }
        if (isSame) return not(if (corrects) Why.Correction else Why.SameAmount)

        val justNow = listOf(SaidTime.Now)
        val meals = command.doses.map { it.meal }
        val isEach = command.times.size == count
        var times =
            command.times.mapIndexed { i, time ->
                pick(time, (if (isEach) listOf(meals[i]) else meals).filterNotNull()) ?: return not(Why.Time)
            }
        val isTimed = isEach || times.isEmpty() || times == justNow || (times.size == 1 && !command.hasTwoVerbs)
        if (!isTimed || (times.isEmpty() && !meals.all { it == null || isWithin(it, minuteNow) })) return not(Why.Time)
        // *acabo de comer 45 gramos y 6 de rápida hace media hora*: now, or half an hour ago?
        if (command.isNow && count > 1 && times.size == 1 && times != justNow) return not(Why.Time)
        if (isHalfOpen(command, times)) return not(Why.Time)
        if (times.isEmpty() && command.isNow) times = justNow
        if (corrects && count == 0) {
            // *no, hace una hora* over two that each have their own time: which?
            if (form.any { (it.time ?: SaidTime.Now) != (form[0].time ?: SaidTime.Now) }) return not(Why.Correction)
            out = form.map { SaidTreatment(it.kind, it.amount) }
        }
        if (times.isNotEmpty()) {
            out = out.mapIndexed { i, t -> t.copy(time = times[if (times.size > 1) i else 0]) }
        }
        val odd = Unclear(Why.Odd).takeIf { out.any { it.odd != null } }
        return Said(out, odd, corrects || command.removes != null, removes)
    }

    // Amounts

    /** As the form rounds and limits it; null = too much. */
    private fun treatment(kind: TreatmentKind, value: Double, odd: OddAmount?): SaidTreatment? {
        val isCarbs = kind == TreatmentKind.Carbs
        val amount = if (isCarbs) floor(value + 0.5) else floor(value * 10 + 0.5) / 10
        if (value > if (isCarbs) SentenceRules.carbs else SentenceRules.insulin) return null
        val isEnough = odd == OddAmount.Few && amount >= SentenceRules.oddFew
        return SaidTreatment(kind, amount, odd = odd(kind, amount) ?: odd.takeIf { !isEnough })
    }

    private fun known(kind: TreatmentKind) =
        when (kind) {
            TreatmentKind.LongInsulin -> usual.long
            TreatmentKind.Carbs -> usual.carbs
            else -> usual.rapid
        }

    /** Unlike what they usually take, or a lot while that isn't known. */
    private fun odd(kind: TreatmentKind, amount: Double): OddAmount? {
        val most =
            when (kind) {
                // while only the other insulin is known, that one says how much is a lot
                TreatmentKind.LongInsulin -> minOf(SentenceRules.oddLong, (usual.rapid.maxOrNull() ?: 99.0) * SentenceRules.oddLongTimes)

                TreatmentKind.Carbs -> SentenceRules.oddCarbs

                else -> minOf(SentenceRules.oddRapid, usual.long.maxOrNull() ?: SentenceRules.oddRapid)
            }
        val isTheirs =
            known(kind).any {
                val more =
                    when {
                        kind == TreatmentKind.Carbs -> SentenceRules.oddUsualCarbsMore
                        it < SentenceRules.oddUsualSmall -> SentenceRules.oddUsualSmallMore
                        else -> SentenceRules.oddUsualMore
                    }
                if (kind == TreatmentKind.LongInsulin) {
                    isNear(it, amount, more)
                } else {
                    amount <= max(it * SentenceRules.oddUsualTimes, it + more)
                }
            }
        return when {
            isTheirs -> null
            isOthers(kind, amount) -> OddAmount.OtherInsulin
            else -> OddAmount.Far.takeIf { isKnown(kind) || amount > most }
        }
    }

    /** The long-acting is about the same every day, so one is enough. */
    private fun isKnown(kind: TreatmentKind) =
        known(kind).size >= if (kind == TreatmentKind.LongInsulin) SentenceRules.oddUsualNeedsLong else SentenceRules.oddUsualNeeds

    /** About what they take of the other insulin. */
    private fun isOthers(kind: TreatmentKind, amount: Double) =
        when (kind) {
            TreatmentKind.RapidInsulin -> usual.long.any { isNear(it, amount) }
            TreatmentKind.LongInsulin -> usual.rapid.any { abs(it - amount) <= max(1.0, it * SentenceRules.oddUsualSame) }
            else -> false
        }

    /** About this dose of the long-acting. */
    private fun isNear(long: Double, amount: Double, more: Double = SentenceRules.oddUsualMore) =
        abs(long - amount) <= max(more, long * SentenceRules.oddUsualLongShare)

    /**
     * An amount without its kind may be what was heard of *9 unidades de Toujeo*, so it has to fit: null = it doesn't. While nobody knows
     * what this person takes of both, it is to be looked at.
     */
    private fun sure(t: SaidTreatment, form: List<SaidTreatment>, corrects: Boolean): SaidTreatment? {
        val isKnown = isKnown(t.kind)
        // a correction is near what it corrects, anything else isn't near the long-acting that is there
        val kind = if (corrects) t.kind else TreatmentKind.LongInsulin
        val isNearForm = form.any { it.kind == kind && isNear(it.amount, t.amount) }
        val isBothKnown = isKnown && (corrects || !usual.takesLong || usual.long.isNotEmpty())
        return when {
            isOthers(t.kind, t.amount) || (t.odd == OddAmount.Far && (isKnown || !corrects || !isNearForm)) -> null
            !corrects && isNearForm -> null
            !isBothKnown && t.odd == null -> t.copy(odd = OddAmount.Kind)
            else -> t
        }
    }

    // Times

    private val minuteNow = now.hour * 60 + now.minute

    private fun isWithin(hours: Command.Hours, minute: Int) = (minute - hours.from * 60).mod(DAY) < (hours.to - hours.from) * 60

    /**
     * *He cenado a las 9 y 18 de lenta a las 8*, said at 8:30 am: two hours of the clock far apart, and one may be of the other half of the
     * day.
     */
    private fun isHalfOpen(command: Command, times: List<SaidTime>): Boolean {
        val agos = times.filterIsInstance<SaidTime.At>().map { (minuteNow - it.minute).mod(DAY) }
        val isOpen =
            command.times.zip(command.doses).any { (time, dose) ->
                time.within == null && dose.meal == null && (time.hour ?: 0.0) in 1.0..12.0
            }
        return isOpen && (agos.maxOrNull() ?: 0) - (agos.minOrNull() ?: 0) > 60 * SentenceRules.clockHours
    }

    /** The last time a clock showed it, in the part of the day that was said or that is the meal's; null = too long ago to be sure. */
    private fun pick(time: Command.Time, meals: List<Command.Hours>): SaidTime? {
        if (time.minutes < 0 || time.minutes > DAY) return null
        val minutes = floor(time.minutes + 0.5).toInt()
        val hour =
            time.hour
                ?: return (if (minutes == 0) SaidTime.Now else SaidTime.Ago(minutes)).takeIf { time.minutes <= SentenceRules.minutesAgo }
        if (minutes !in 0..<DAY || hour < 0 || hour != floor(hour)) return null
        // both halves of the day, unless it says which one
        val isOne = hour == 0.0 || hour > 12
        val within = time.within?.let(::listOf) ?: if (isOne) emptyList() else meals
        val ways =
            (if (isOne) listOf(minutes) else listOf(minutes % HALF_DAY, minutes % HALF_DAY + HALF_DAY))
                .filter { minute -> within.all { isWithin(it, minute) } }
        val most = if (ways.size > 1) SentenceRules.clockHours else SentenceRules.clockHoursNamed
        val ago = ways.minOfOrNull { (minuteNow - it).mod(DAY) }?.takeIf { it <= 60 * most } ?: return null
        val today = now.toLocalDate()
        return SaidTime.At(if (ago > minuteNow) today.minusDays(1) else today, (minuteNow - ago).mod(DAY))
    }

    private companion object {
        const val DAY = 1440
        const val HALF_DAY = 720
        val NAMES = mapOf(TreatmentKind.RapidInsulin to "rapid", TreatmentKind.LongInsulin to "long", TreatmentKind.Carbs to "carbs")
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.assistants

import app.mauri.sukrara.core.model.TreatmentKind
import java.time.LocalDate

/** What a sentence said ([TreatmentSentence.read]). */
data class Said(
    /** What was said, in that order, at most one per kind: a form sets these kinds, and leaves the others as they are. */
    val treatments: List<SaidTreatment> = emptyList(),
    /**
     * Null: the whole sentence is one of the commands. [Why.Odd]: it is, and an amount deserves a second look. Anything else: it isn't,
     * and nothing is to be filled in. A form is what it goes into, never what is stored.
     */
    val unclear: Unclear? = null,
    /** It is about what was there before (*no, 9 unidades*, *quita la rápida*). A treatment without a time keeps the one the form has. */
    val corrects: Boolean = false,
    /** The kinds the form empties first: *no, 18 de lenta* over 18 of rapid takes the rapid away. */
    val removes: Set<TreatmentKind> = emptySet(),
)

data class SaidTreatment(
    val kind: TreatmentKind,
    /** Units to 0.1 or whole grams, within the treatment form's limits. */
    val amount: Double,
    /**
     * When it happened. [SaidTime.Now]: that was said (*ahora*, *acabo de*), whatever time the form has. Null: nothing was, so the form's
     * time, or now.
     */
    val time: SaidTime? = null,
    /** To be looked at, and why. */
    val odd: OddAmount? = null,
)

/** A time as the treatment form holds it. */
sealed interface SaidTime {
    data object Now : SaidTime

    /** [minutes] before saving, 1 or more. */
    data class Ago(
        val minutes: Int,
    ) : SaidTime

    /** [minute] of the [day], 0–1439. */
    data class At(
        val day: LocalDate,
        val minute: Int,
    ) : SaidTime
}

/** [id]: its text in contracts/assistants/sentences/texts.json. */
enum class OddAmount(val id: String) {
    /** Not what this person usually logs, or what they take of the other insulin. */
    Far("far"),
    OtherInsulin("other_insulin"),

    /**
     * *9 unidades*, beside carbs or while it isn't known what they usually take of both insulins: the kind may be a word that wasn't
     * heard. Or *it was 3*, which may have been a time.
     */
    Kind("kind"),

    /** *No, de lenta*: the amount is the one that was there. */
    Amount("amount"),

    /** *4:30*, which is how recognisers write *cuatro y media*. */
    Half("half"),

    /** *4 hidratos*, or *no, 4*: grams, or raciones? */
    Few("few"),
}

/** Why nothing was filled in, and the [words] nobody understood (only with [Why.Unknown]). */
data class Unclear(
    val why: Why,
    val words: String = "",
)

/**
 * [id]: its texts in contracts/assistants/sentences/texts.json. Of a sentence that can be read in several ways, one of which won't do,
 * the first of these is said.
 */
enum class Why(val id: String) {
    Twice("twice"),
    Correction("correction"),
    Limit("limit"),
    Time("time"),
    SameAmount("same_amount"),
    NoAmount("no_amount"),
    Kind("kind"),
    Nothing("nothing"),
    Unknown("unknown"),
    Odd("odd"),
}

/** The amounts this person logged in the last 30 days, in any order; empty = not known. */
data class UsualAmounts(
    val rapid: List<Double> = emptyList(),
    val long: List<Double> = emptyList(),
    val carbs: List<Double> = emptyList(),
    /** False: on a pump, so an amount without its kind can't be the long-acting's. */
    val takesLong: Boolean = true,
)

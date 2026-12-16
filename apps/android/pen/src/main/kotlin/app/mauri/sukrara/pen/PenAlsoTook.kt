// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import android.content.res.Resources
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Stable
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.feature.treatments.EntryWords
import app.mauri.sukrara.feature.treatments.NewEntry
import app.mauri.sukrara.feature.treatments.TreatmentForm
import app.mauri.sukrara.graph.TreatmentMarks
import java.time.Instant

/**
 * The moment's *Also took*: Add treatment's amounts typed right on the pen read (the other two kinds, [PenMoment.fields]),
 * with the dialog's rules ([TreatmentForm]: the same filter, limits and rounding). Held by the activity, so every exit
 * (Back, Home, the screen going off, a new tap) can save what was typed.
 */
@Stable
class PenAlsoTook(
    texts: Map<TreatmentKind, String> = emptyMap(),
) {
    private val states = KINDS.associateWith { TextFieldState(texts[it].orEmpty()) }

    fun state(kind: TreatmentKind): TextFieldState = states.getValue(kind)

    fun text(kind: TreatmentKind): String = state(kind).text.toString()

    /** Anything typed in [kinds] (the countdown stops; Back saves it). */
    fun typed(kinds: List<TreatmentKind>): Boolean = kinds.any { text(it).isNotBlank() }

    /** *Save*'s entries, as the dialog's Save makes them; null = an amount is invalid (Save is disabled). */
    fun entries(kinds: List<TreatmentKind>): List<NewEntry>? {
        fun of(k: TreatmentKind) = if (k in kinds) text(k) else ""
        return TreatmentForm.entries(of(TreatmentKind.RapidInsulin), of(TreatmentKind.LongInsulin), of(TreatmentKind.Carbs), "")
    }

    /** What leaving saves: every field that holds a valid amount (one refused by the limits is left out). */
    fun valid(kinds: List<TreatmentKind>): List<NewEntry> =
        kinds.mapNotNull { k ->
            (TreatmentForm.parse(text(k), grams = k == TreatmentKind.Carbs) as? TreatmentForm.Amount.Valid)?.let { NewEntry(k, it.value) }
        }

    fun clear() = states.values.forEach { it.clearText() }

    /** For the activity's saved state (a rotation keeps what was typed). */
    fun texts(): Map<TreatmentKind, String> = KINDS.associateWith { text(it) }.filterValues { it.isNotEmpty() }

    companion object {
        val KINDS = listOf(TreatmentKind.RapidInsulin, TreatmentKind.LongInsulin, TreatmentKind.Carbs)

        /** The kind's wire name (the marks and the shared field speak it). */
        fun wire(k: TreatmentKind): String =
            when (k) {
                TreatmentKind.RapidInsulin -> "rapid"
                TreatmentKind.LongInsulin -> "long"
                TreatmentKind.Carbs -> "carbs"
                TreatmentKind.Note -> "note"
                TreatmentKind.SiteChange -> "site"
            }

        /**
         * What *Save* names: one entry in words (*45g carbs*), several by their amounts (*2u and 45g*): the button
         * stays one line.
         */
        fun words(
            res: Resources,
            entries: List<NewEntry>,
            and: (List<String>) -> String,
        ): String =
            if (entries.size == 1) {
                // never a set change: no set to name
                EntryWords.one(res, entries[0], emptyList())
            } else {
                and(
                    entries.mapNotNull {
                        TreatmentMarks.amount(
                            Treatment("", it.kind, it.amount, Instant.EPOCH, modifiedAt = Instant.EPOCH, origin = TreatmentOrigin.Phone),
                            res.configuration.locales[0],
                        )
                    },
                )
            }
    }
}

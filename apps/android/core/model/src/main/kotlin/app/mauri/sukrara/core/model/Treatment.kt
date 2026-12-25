// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import java.lang.Character
import java.time.Instant

/**
 * One insulin / carbs / note / *Set changed* entry as the app works with it. The wire and storage encodings (field names, `v`) are
 * defined by the treatments contract and live with their codecs (`:core:protocol`, `:core:data`); the merge every
 * store applies is [supersedes].
 */
data class Treatment(
    val id: String,
    val kind: TreatmentKind,
    /** Units of insulin or grams of carbs; 0 for a note. */
    val amount: Double,
    /** When it happened. */
    val at: Instant,
    val note: String = "",
    /** Last edit (the merge version). */
    val modifiedAt: Instant,
    val deleted: Boolean = false,
    /** Which device wrote it. */
    val origin: TreatmentOrigin,
    /** A *Set changed* entry's type and length (contract `st`, `sd`); null on every other kind. */
    val site: SiteSet? = null,
)

/**
 * *Set changed* (`k` = `site`): the set type's id (contracts/pump/sets.json, null = not said) and its length in whole
 * days when it went in (null = the type's).
 */
data class SiteSet(
    val type: String? = null,
    val days: Int? = null,
)

/** A treatment's note as every device keeps it (contracts/treatments/SPEC.md `n`): a longer one is refused by the others. */
object TreatmentNote {
    const val BYTES = 100

    /** [text] cut to at most [maxBytes] UTF-8 bytes without splitting a character. */
    fun cut(
        text: String,
        maxBytes: Int = BYTES,
    ): String {
        var bytes = 0
        var end = 0
        while (end < text.length) {
            val cp = Character.codePointAt(text, end)
            bytes +=
                Character
                    .toChars(cp)
                    .concatToString()
                    .encodeToByteArray()
                    .size
            if (bytes > maxBytes) break
            end += Character.charCount(cp)
        }
        return text.substring(0, end)
    }
}

/** [SiteChange] = *Set changed* (an infusion set, pod or patch went in; amount 0). */
enum class TreatmentKind { RapidInsulin, LongInsulin, Carbs, Note, SiteChange }

/**
 * Who created the entry: the wearer's phone, the Mac (legacy link) or a follower allowed to add entries (writer).
 * [wire] = the contract's `o`.
 */
enum class TreatmentOrigin(val wire: String) { Phone("phone"), Mac("mac"), Follower("follower") }

/**
 * The treatments contract's merge (contracts/treatments/SPEC.md §1, `merge.json`): the greater `(u, o)` wins, i.e.
 * the later [Treatment.modifiedAt] and, on equal times, the greater `o` wire string (`phone` > `mac` > `follower`), so
 * every device keeps the same version whatever order two versions arrive in. Equal `(u, o)` is not newer.
 */
fun Treatment.supersedes(other: Treatment): Boolean = compareValuesBy(this, other, { it.modifiedAt }, { it.origin.wire }) > 0

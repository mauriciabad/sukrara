// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import android.os.Bundle
import app.mauri.sukrara.core.model.PenNearEntry
import app.mauri.sukrara.core.model.TreatmentKind
import java.time.Instant

/** A [dose] of [kind] in the log near one that is typed: a pen's entry, or a bolus the [pump] gave. */
data class LoggedAlready(
    val kind: TreatmentKind,
    val dose: PenNearEntry,
    val pump: Boolean = false,
)

/**
 * *Already logged by your pen?* (or *Already given by your pump?*) while it is open: what *Log anyway* would save ([entries] at
 * [at], null = now) and every dose it may double ([near]). Kept in the activity's saved state, so a rotation (or Android
 * recreating the dialog) shows the same question again instead of dropping it.
 */
data class PenDuplicate(
    val entries: List<NewEntry>,
    val near: List<LoggedAlready>,
    val at: Instant?,
    /** Some of [near] was logged while the question was open: *Log anyway* asked again. */
    val again: Boolean = false,
) {
    /** Every dose of [now] is in this question, with no less insulin (a second injection can join one the pen logged). */
    fun names(now: List<LoggedAlready>): Boolean =
        now.all { n -> near.any { it.kind == n.kind && it.dose.id == n.dose.id && it.dose.units >= n.dose.units } }

    fun save(out: Bundle) {
        out.putStringArray(KINDS, entries.map { it.kind.name }.toTypedArray())
        out.putDoubleArray(AMOUNTS, entries.map { it.amount }.toDoubleArray())
        out.putStringArray(NOTES, entries.map { it.note }.toTypedArray())
        out.putLongArray(OWN_AT, entries.map { it.at?.toEpochMilli() ?: NONE }.toLongArray())
        out.putStringArray(NEAR_KINDS, near.map { it.kind.name }.toTypedArray())
        out.putStringArray(NEAR_IDS, near.map { it.dose.id }.toTypedArray())
        out.putDoubleArray(NEAR_UNITS, near.map { it.dose.units }.toDoubleArray())
        out.putLongArray(NEAR_T, near.map { it.dose.t }.toLongArray())
        out.putBooleanArray(NEAR_PUMP, near.map { it.pump }.toBooleanArray())
        at?.let { out.putLong(AT, it.toEpochMilli()) }
        out.putBoolean(AGAIN, again)
    }

    companion object {
        private const val KINDS = "pen_dup_kinds"
        private const val AMOUNTS = "pen_dup_amounts"
        private const val NOTES = "pen_dup_notes"
        private const val OWN_AT = "pen_dup_own_at"
        private const val NONE = Long.MIN_VALUE
        private const val NEAR_KINDS = "pen_dup_near_kinds"
        private const val NEAR_IDS = "pen_dup_near_ids"
        private const val NEAR_UNITS = "pen_dup_near_units"
        private const val NEAR_T = "pen_dup_near_t"
        private const val NEAR_PUMP = "pen_dup_near_pump"
        private const val AT = "pen_dup_at"
        private const val AGAIN = "pen_dup_again"

        /** The question [save] kept, or null when none was open. */
        fun restore(state: Bundle?): PenDuplicate? {
            val s = state ?: return null
            val kinds = s.getStringArray(KINDS) ?: return null
            val amounts = s.getDoubleArray(AMOUNTS) ?: return null
            val notes = s.getStringArray(NOTES) ?: return null
            val own = s.getLongArray(OWN_AT) ?: return null
            val nearKinds = s.getStringArray(NEAR_KINDS) ?: return null
            val ids = s.getStringArray(NEAR_IDS) ?: return null
            val units = s.getDoubleArray(NEAR_UNITS) ?: return null
            val times = s.getLongArray(NEAR_T) ?: return null
            val pumps = s.getBooleanArray(NEAR_PUMP) ?: return null
            if (listOf(amounts.size, notes.size, own.size).any { it != kinds.size }) return null
            if (listOf(ids.size, units.size, times.size, pumps.size).any { it != nearKinds.size }) return null
            val entries =
                kinds.indices.map { i ->
                    val its = own[i].takeIf { it != NONE }?.let(Instant::ofEpochMilli)
                    NewEntry(TreatmentKind.valueOf(kinds[i]), amounts[i], notes[i], at = its)
                }
            val near =
                nearKinds.indices.map { i ->
                    LoggedAlready(TreatmentKind.valueOf(nearKinds[i]), PenNearEntry(ids[i], units[i], times[i]), pumps[i])
                }
            val at = if (s.containsKey(AT)) Instant.ofEpochMilli(s.getLong(AT)) else null
            return PenDuplicate(entries, near, at, s.getBoolean(AGAIN))
        }
    }
}

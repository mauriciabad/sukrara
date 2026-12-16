// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import app.mauri.sukrara.designsystem.form.Moment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** The form's time and its quiet line. */
class WhenAndQuietTest {
    private val now = Instant.parse("2026-06-15T12:30:20Z")
    private val zone = ZoneOffset.UTC
    private val rules = QuietRules(afterInsulinMin = 60, afterCarbsMin = 15)

    @Test fun minutesAgoCountFromTheSaving() {
        val form = TreatmentFormState(moment = Moment.Ago(15))
        assertEquals(now - Duration.ofMinutes(15), form.at(now, zone))
        // saved a minute later: still 15 minutes before the save
        val later = now + Duration.ofMinutes(1)
        assertEquals(later - Duration.ofMinutes(15), form.at(later, zone))
        form.moment = Moment.Now
        assertEquals(later, form.at(later, zone))
    }

    /** Opened and saved, or its wheel turned away and back: an entry's time is the same to the second. */
    @Test fun anEntrysOwnTime() {
        val at = Instant.parse("2026-06-10T12:05:37Z")
        val form = TreatmentFormState(carbs = "30", moment = Moment.of(at, zone))
        assertEquals(at, form.at(now, zone))
        assertFalse(form.touched)
        val own = form.moment as Moment.At
        form.moment = own.at(own.minute + 1)
        assertEquals(Instant.parse("2026-06-10T12:06:00Z"), form.at(now, zone))
        assertTrue(form.touched)
        form.moment = own.at(own.minute + 1).at(own.minute)
        assertEquals(at, form.at(now, zone))
        assertFalse(form.touched)
    }

    /** Another device's clock a little ahead: the entry can be corrected at once, a time picked ahead can't be saved. */
    @Test fun anEntryAheadOfThisClock() {
        val at = now + Duration.ofSeconds(30)
        val form = TreatmentFormState(carbs = "30", moment = Moment.of(at, zone))
        assertEquals(at, form.at(now, zone))
        assertTrue(form.canSave(now, zone))
        form.moment = Moment.At(LocalDate.of(2026, 6, 15), 12 * 60 + 40)
        assertTrue(form.later(now, zone))
        assertFalse(form.canSave(now, zone))
        assertNull(TreatmentDraft.of(form, now, zone))
        // the clock gets there
        assertTrue(form.canSave(now + Duration.ofMinutes(10), zone))
    }

    @Test fun theSavedFormKeepsItsTime() {
        val at = Instant.parse("2026-06-10T12:05:37Z")
        for (moment in listOf(Moment.Now, Moment.Ago(20), Moment.of(at, zone), Moment.At(LocalDate.of(2026, 6, 3), 1214))) {
            val form = TreatmentFormState(carbs = "30", moment = moment)
            val back = TreatmentFormState.restored(form.saved())
            assertEquals(moment, back.moment)
            assertFalse(back.touched)
        }
        // turned away from its own minute, kept, and turned back
        val form = TreatmentFormState(carbs = "30", moment = Moment.of(at, zone))
        form.moment = Moment.At(LocalDate.of(2026, 6, 10), 700)
        val back = TreatmentFormState.restored(form.saved())
        assertTrue(back.touched)
        back.moment = Moment.At(LocalDate.of(2026, 6, 10), 12 * 60 + 5)
        assertEquals(at, back.at(now, zone))
    }

    @Test fun quietLine() {
        assertEquals(QuietNote(60, null), QuietNote.of(rules, rapid = true, carbs = false, at = now, now = now))
        assertEquals(QuietNote(null, 15), QuietNote.of(rules, rapid = false, carbs = true, at = now, now = now))
        assertEquals(QuietNote(60, 15), QuietNote.of(rules, rapid = true, carbs = true, at = now, now = now))
        // entered 16 minutes ago: what is left
        val earlier = now - Duration.ofMinutes(16)
        assertEquals(QuietNote(44, null), QuietNote.of(rules, rapid = true, carbs = true, at = earlier, now = now))
        // nothing quiets: no line
        assertNull(QuietNote.of(rules, rapid = false, carbs = false, at = now, now = now))
        assertNull(QuietNote.of(QuietRules.NONE, rapid = true, carbs = true, at = now, now = now))
        assertNull(QuietNote.of(rules, rapid = true, carbs = false, at = now - Duration.ofHours(2), now = now))
    }
}

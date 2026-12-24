// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.nightscout.site

import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.integrations.nightscout.NsDocs
import app.mauri.sukrara.integrations.nightscout.site.NightscoutWorld.Companion.FIRST
import app.mauri.sukrara.integrations.nightscout.site.NightscoutWorld.Companion.NEXT
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Duration

/**
 * *Same person* (#356) while the phone's clock is wrong, or about a dose with a later time: the first answer of the new address
 * can't speak for every dose of the day. None is lost when the clock is put right, or when its time comes, and what was
 * corrected and deleted stays so.
 */
class SamePersonClockTest {
    @get:Rule
    val sentLog = SentLog()

    /** Behind and ahead: some of the day's doses are outside the first answer, all of them, and the log itself. */
    private val wrong = listOf(-30L, -12, -1, 3, 12, 30, 40 * 24).map(Duration::ofHours)

    /** [NightscoutWorld.move] with the clock [by] ahead when the address answers, also at the read after; then put right. */
    private suspend fun NightscoutWorld.moveWithTheClock(
        by: Duration,
        to: String = NEXT,
        from: String = FIRST,
        meanwhile: () -> Unit = {},
    ) {
        measure(site(to))
        ahead = by
        move(to, from)
        meanwhile()
        later()
        ahead = Duration.ZERO
    }

    /** The day's doses, some hours between them, and a new site that has none. */
    @Test
    fun noDoseIsLostWhenTheClockIsPutRight() {
        for (by in wrong) {
            world(new = FakeSite()) {
                repeat(7) { n ->
                    clock.advance(Duration.ofHours(3))
                    dose(n + 1.0)
                }
                clock.advance(Duration.ofSeconds(60))
                old.add(50.0, now)
                later()
                val all = (1..7).map { it.toDouble() }
                moveWithTheClock(by) { assertEquals("the clock $by ahead", all + 50.0, amounts()) }
                assertEquals("the clock $by ahead", all + 50.0, amounts())
                repeat(2) {
                    later()
                    assertEquals("on the phone, the clock was $by ahead", all + 50.0, amounts())
                    assertEquals("on the site, the clock was $by ahead", all, new.units())
                }
            }
        }
    }

    /**
     * What is settled only later goes by the same rule: the new site is a copy from before a dose was corrected and another deleted
     * here, and on it a dose was corrected and one between two others deleted.
     */
    @Test
    fun whatWasCorrectedAndDeletedStaysSo() {
        for (by in wrong) {
            world(new = FakeSite()) {
                dose(1.0)
                val correctedHere = dose(8.0)
                val deletedHere = dose(7.0)
                val correctedThere = dose(6.0)
                val deletedThere = dose(5.0)
                dose(9.0)
                later()
                new.copy(old)
                change(correctedHere) { it.copy(amount = 2.5) }
                delete(deletedHere)
                later()
                new.correct(correctedThere.id, "insulin" to 0.5)
                new.delete(deletedThere.id)
                moveWithTheClock(by)
                repeat(2) {
                    later()
                    assertBoth(new, 0.5, 1.0, 2.5, 9.0, why = "the clock was $by ahead")
                }
            }
        }
    }

    /** Another person's site by mistake, who deletes the doses; the clock is wrong on the way back. */
    @Test
    fun anAnswerTakenBackLosesNothing() {
        for (by in wrong) {
            world(new = FakeSite()) {
                dose(1.0)
                dose(8.0)
                later()
                measure(new)
                move()
                dose(3.0)
                later()
                new.treatments = emptyList()
                later()
                assertEquals(emptyList<Double>(), amounts())
                moveWithTheClock(by, to = FIRST, from = NEXT)
                repeat(2) {
                    later()
                    assertBoth(old, 1.0, 3.0, 8.0, why = "the clock was $by ahead")
                }
            }
        }
    }

    /** Another app sends its dose to both sites, each with its own id: once here, whatever the clock says. */
    @Test
    fun anotherAppsDoseOnBothSitesCountsOnce() {
        for (by in wrong) {
            world(new = FakeSite()) {
                dose(1.0)
                clock.advance(Duration.ofSeconds(60))
                old.add(2.0, now)
                new.add(2.0, now)
                later()
                moveWithTheClock(by)
                repeat(2) {
                    later()
                    assertBoth(new, 1.0, 2.0, why = "the clock was $by ahead")
                }
            }
        }
    }

    /** AM for PM, on the site or here: a new site gets the dose when its time comes, and it stays here meanwhile and then. */
    @Test
    fun aDoseWithALaterTimeGoesToTheNewSiteInTime() =
        world(new = FakeSite()) {
            dose(1.0)
            val there = dose(8.0)
            val here = dose(5.0)
            dose(3.0)
            later()
            val time = now + Duration.ofHours(4)
            old.correct(there.id, "created_at" to NsDocs.isoUtc(time))
            later()
            change(here) { it.copy(at = time) }
            measure(new)
            move()
            assertEquals(listOf(1.0, 3.0, 5.0, 8.0), amounts())
            later(Duration.ofHours(4).seconds)
            repeat(2) {
                assertBoth(new, 1.0, 3.0, 5.0, 8.0)
                assertEquals(listOf(NsDocs.isoUtc(time)), new.times(there.id))
                later()
            }
        }

    /** The same, and then given another day's time on the site, which has a new address: that time stays. */
    @Test
    fun aLaterTimePutRightOnTheSiteStays() {
        for (by in wrong + Duration.ZERO) {
            world {
                dose(1.0)
                val dose = dose(8.0)
                later()
                old.correct(dose.id, "created_at" to NsDocs.isoUtc(now + Duration.ofHours(4)))
                later()
                val right = now - Duration.ofDays(2)
                old.correct(dose.id, "created_at" to NsDocs.isoUtc(right))
                moveWithTheClock(by)
                repeat(2) {
                    later(Duration.ofHours(3).seconds)
                    assertEquals("the clock was $by ahead", right, here(dose.id)?.at)
                    assertEquals(listOf(NsDocs.isoUtc(right)), old.times(dose.id))
                }
            }
        }
    }

    /** Carbs another app enters for in half an hour: a new site lacks them, and they stay here when their time comes. */
    @Test
    fun anotherAppsEntryOfLaterStays() =
        world(new = FakeSite()) {
            dose(1.0)
            old.add(2.0, at = now + Duration.ofMinutes(30), arrived = now)
            later()
            measure(new)
            move()
            repeat(3) {
                assertEquals(listOf(1.0, 2.0), amounts())
                later(1200)
            }
        }

    /** While an old dose is still to be settled, the others are read as on any day: the last one, deleted on the site, goes. */
    @Test
    fun whatIsSettledIsReadAsOnAnyDay() =
        world(new = FakeSite()) {
            dose(1.0)
            clock.advance(Duration.ofDays(2))
            val last = dose(3.0)
            later()
            measure(new)
            move()
            later()
            assertEquals(1, state.unsettled.size)
            new.delete(last.id)
            repeat(2) {
                later()
                assertEquals(listOf(1.0), amounts())
                assertEquals(emptyList<Double>(), new.units())
            }
        }

    /** What was never settled is forgotten with the entry itself, a month later. */
    @Test
    fun whatIsLeftIsForgottenInTheEnd() =
        world(new = FakeSite()) {
            dose(1.0)
            clock.advance(Duration.ofDays(2))
            dose(3.0)
            later()
            measure(new)
            move()
            assertEquals(1, state.unsettled.size)
            clock.advance(Duration.ofDays(32))
            dose(4.0)
            later()
            assertEquals(emptySet<String>(), state.unsettled)
            assertEquals(listOf(1.0, 3.0, 4.0), amounts())
        }
}

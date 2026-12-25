// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.nightscout.site

import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.integrations.nightscout.NsDocs
import app.mauri.sukrara.integrations.nightscout.site.NightscoutWorld.Companion.FIRST
import app.mauri.sukrara.integrations.nightscout.site.NightscoutWorld.Companion.NEXT
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/**
 * *Same person* (#356) while the phone's clock is wrong, or was before, or about a dose with a later time: the first answer of
 * the new address can't speak for every dose of the day. None is lost when the clock is put right, or when its time comes, and
 * what was corrected and deleted stays so.
 */
class SamePersonClockTest {
    @get:Rule
    val sentLog = SentLog()

    /** Behind and ahead: some of the day's doses are outside the first answer, all of them, and the log itself. */
    private val wrong = listOf(-30L, -12, -1, 3, 12, 30, 960).map(Duration::ofHours)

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

    /** One read of the address that is read now, with the clock [by] ahead; then put right. */
    private fun NightscoutWorld.readWithTheClock(by: Duration) {
        ahead = by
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

    /**
     * The clock is wrong at one read of the first address, and right again before the move: what was corrected and deleted here
     * goes to a copy from before that, and what was deleted on the copy goes here.
     */
    @Test
    fun aWrongClockBeforeTheMoveForgetsNothing() {
        for (by in wrong) {
            world(new = FakeSite()) {
                dose(1.0)
                val corrected = dose(8.0)
                val deletedHere = dose(6.0)
                val deletedThere = dose(5.0)
                dose(3.0)
                later()
                new.copy(old)
                change(corrected) { it.copy(amount = 2.5) }
                delete(deletedHere)
                later()
                new.delete(deletedThere.id)
                readWithTheClock(by)
                move()
                repeat(2) {
                    assertBoth(new, 1.0, 2.5, 3.0, why = "the clock was $by ahead")
                    later()
                }
            }
        }
    }

    /** The same before a new site: what was deleted here goes there as little as it comes back. */
    @Test
    fun aWrongClockBeforeTheMoveBringsNothingBack() {
        for (by in wrong) {
            world(new = FakeSite()) {
                dose(1.0)
                val deleted = dose(8.0)
                dose(3.0)
                later()
                delete(deleted)
                later()
                readWithTheClock(by)
                measure(new)
                move()
                repeat(2) {
                    assertBoth(new, 1.0, 3.0, why = "the clock was $by ahead")
                    later()
                }
            }
        }
    }

    /** Deleted here the day before the move. After it the clock is behind at one read, which has the dose in its day again. */
    @Test
    fun aClockBehindAfterTheMoveBringsNothingBack() =
        world(new = FakeSite()) {
            val deleted = dose(8.0)
            later()
            delete(deleted)
            clock.advance(Duration.ofHours(26))
            later()
            measure(new)
            move()
            later()
            readWithTheClock(Duration.ofHours(-3))
            repeat(2) {
                later()
                assertBoth(new)
            }
        }

    /** A deletion taken back is none: the dose goes to a copy from while it was deleted, whatever the clock said meanwhile. */
    @Test
    fun aDeletionTakenBackIsNone() {
        for (by in wrong) {
            world(new = FakeSite()) {
                dose(1.0)
                val dose = dose(8.0)
                later()
                delete(dose)
                later()
                new.copy(old)
                readWithTheClock(by)
                change(dose) { it.copy(deleted = false) }
                later()
                readWithTheClock(by)
                move()
                repeat(2) {
                    assertBoth(new, 1.0, 8.0, why = "the clock was $by ahead")
                    later()
                }
            }
        }
    }

    /**
     * This phone's dose and another app's are deleted on the first site while the second is read. On the way back the clock is
     * wrong; once it is right they go here too, and don't come back there.
     */
    @Test
    fun aDeletionBeforeTheWayBackStays() {
        for (by in wrong) {
            world(new = FakeSite()) {
                dose(1.0)
                clock.advance(Duration.ofSeconds(60))
                val loop = old.add(2.0, now)
                val deleted = dose(5.0)
                dose(3.0)
                later()
                measure(new)
                move()
                later()
                assertEquals(listOf(1.0, 2.0, 3.0, 5.0), amounts())
                old.delete(loop)
                old.delete(deleted.id)
                moveWithTheClock(by, to = FIRST, from = NEXT)
                repeat(2) {
                    later()
                    assertBoth(old, 1.0, 3.0, why = "the clock was $by ahead")
                }
            }
        }
    }

    /** Deleted on the first site, which this phone read. The second never answers with a right clock: back at the first it stays so. */
    @Test
    fun whatTheFirstSiteDeletedStaysThere() {
        for (by in wrong.filter { it > Duration.ofDays(1) }) {
            world(new = FakeSite()) {
                val deleted = dose(8.0)
                later()
                old.delete(deleted.id)
                later()
                moveWithTheClock(by)
                moveWithTheClock(by, to = FIRST, from = NEXT)
                repeat(2) {
                    later()
                    assertBoth(old, why = "the clock was $by ahead")
                }
            }
        }
    }

    /** Another person's site deletes the doses, and the clock is wrong at a read of it half a day later. Back, they are back. */
    @Test
    fun aWrongClockRemembersWhichSiteDeletedADose() {
        for (by in wrong + Duration.ofHours(13)) {
            world(new = FakeSite()) {
                dose(1.0)
                later()
                measure(new)
                move()
                dose(5.0)
                later()
                new.treatments = emptyList()
                later()
                assertEquals(emptyList<Double>(), amounts())
                clock.advance(Duration.ofHours(12))
                readWithTheClock(by)
                measure(old)
                move(to = FIRST, from = NEXT)
                repeat(2) {
                    assertBoth(old, 1.0, 5.0, why = "the clock was $by ahead")
                    later()
                }
            }
        }
    }

    /** A dose logged here while the clock is weeks ahead: the others stay whose they are, and what was deleted stays so. */
    @Test
    fun aDoseLoggedWeeksAheadChangesNoOther() =
        world(new = FakeSite()) {
            dose(1.0)
            clock.advance(Duration.ofSeconds(60))
            old.add(2.0, now)
            val deleted = dose(8.0)
            later()
            new.copy(old)
            delete(deleted)
            later()
            ahead = Duration.ofDays(40)
            dose(3.0)
            later()
            ahead = Duration.ZERO
            repeat(2) {
                later()
                assertBoth(old, 1.0, 2.0, 3.0)
            }
            move()
            repeat(2) {
                assertEquals(listOf(1.0, 2.0, 3.0), amounts())
                // the last one is of forty days later, and goes there then
                assertEquals(listOf(1.0, 2.0), new.units())
                later()
            }
        }

    /** The same, and no longer among the last entries: the log itself says that another app's dose came from the site. */
    @Test
    fun whatCameFromASiteIsNeverSentAsThisPhones() =
        world(new = FakeSite()) {
            clock.advance(Duration.ofSeconds(60))
            old.add(2.0, now)
            later()
            manyMore()
            ahead = Duration.ofDays(40)
            dose(3.0)
            assertEquals(emptySet<String>(), state.ledger.pulled)
            ahead = Duration.ZERO
            repeat(2) {
                later()
                assertEquals(listOf(2.0, 3.0), old.units())
                assertEquals(1, amounts().count { it == 2.0 })
            }
        }

    /** Another app's dose arrives while the clock is weeks behind, and many entries after it: sent to both sites, it counts once. */
    @Test
    fun aDoseThatArrivedWithTheClockBehindCountsOnce() =
        world(new = FakeSite()) {
            ahead = Duration.ofDays(-40)
            val at = real
            old.add(2.0, at)
            new.add(2.0, at)
            later()
            assertEquals(listOf(2.0), amounts())
            ahead = Duration.ZERO
            manyMore()
            dose(3.0)
            later()
            measure(new)
            move()
            repeat(2) {
                assertEquals(1, amounts().count { it == 2.0 })
                assertEquals(listOf(2.0, 3.0), new.units())
                later()
            }
        }

    /**
     * What was corrected and deleted here is remembered with the entry, also when many others came after it: a day later, with the
     * clock behind, the next address is a copy from before.
     */
    @Test
    fun whatWasDoneHereIsRememberedWithTheEntry() =
        world(new = FakeSite()) {
            val corrected = dose(8.0)
            val deleted = dose(6.0)
            later()
            new.copy(old)
            change(corrected) { it.copy(amount = 2.5) }
            delete(deleted)
            later()
            manyMore()
            clock.advance(Duration.ofHours(25))
            later()
            ahead = Duration.ofHours(-3)
            move()
            repeat(2) {
                assertEquals(listOf(2.5), new.units(corrected.id))
                assertEquals(2.5, here(corrected.id)?.amount)
                assertEquals(emptyList<Double>(), new.units(deleted.id))
                assertEquals(null, here(deleted.id))
                later()
            }
        }

    /** Longer ago than anything is remembered of it, and the clock is further behind: a copy that has the dose doesn't bring it back. */
    @Test
    fun aDeletionThatNobodyRemembersStays() {
        val at = Instant.parse("2026-11-18T12:00:00Z")
        val dose = Treatment("dose", TreatmentKind.RapidInsulin, 8.0, at, modifiedAt = at, origin = TreatmentOrigin.Phone)
        val there = JsonObject(NsDocs.treatment(dose, "Sukrara-a1b2c3", ZoneOffset.UTC) + ("_id" to JsonPrimitive("1")))
        val day = at - Duration.ofHours(1)..at + Duration.ofHours(1)
        val deleted = listOf(dose.copy(deleted = true))

        fun back(state: NsSourceState) =
            state
                .knowing(deleted)
                .plan(listOf(there), deleted, day)
                .upsert
                .map { it.id }
        val state = NsSourceState(site = NEXT, device = "Sukrara-a1b2c3", deletions = emptyMap())
        assertEquals(emptyList<String>(), back(state))
        val byASite = mapOf("dose" to Deletion(FIRST, at.toEpochMilli()))
        assertEquals("known to be a site's", listOf("dose"), back(state.copy(deletions = byASite)))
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

    /** What is remembered of an entry goes in the end: once it is a month old, and no longer among the last ones. */
    @Test
    fun whatIsLeftIsForgottenInTheEnd() =
        world(new = FakeSite()) {
            val first = dose(1.0)
            val deleted = dose(2.0)
            later()
            delete(deleted)
            clock.advance(Duration.ofDays(2))
            old.add(9.0, now)
            dose(3.0)
            later()
            measure(new)
            move()
            assertEquals(1, state.kept.size)
            val both = setOf(first.id, deleted.id)
            assertEquals(both, state.unsettled)
            clock.advance(Duration.ofDays(32))
            dose(4.0)
            later()
            assertEquals(both, state.unsettled)
            manyMore()
            dose(5.0)
            later()
            assertEquals(emptySet<String>(), state.unsettled)
            assertEquals(emptySet<String>(), state.kept)
            assertEquals(emptySet<String>(), both intersect state.ledger.pushed.keys)
            assertEquals(emptySet<String>(), both intersect state.deletions.orEmpty().keys)
            assertEquals(emptySet<String>(), both intersect state.past.keys)
            assertEquals(emptySet<String>(), both intersect state.documents.values.flatMapTo(HashSet()) { it.keys })
            assertEquals(1.0, here(first.id)?.amount)
        }
}

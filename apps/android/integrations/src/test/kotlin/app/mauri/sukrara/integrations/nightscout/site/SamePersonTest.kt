// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.nightscout.site

import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.integrations.nightscout.NsDocs
import app.mauri.sukrara.integrations.nightscout.site.FakeSite.Companion.text
import app.mauri.sukrara.integrations.nightscout.site.NightscoutWorld.Companion.FIRST
import app.mauri.sukrara.integrations.nightscout.site.NightscoutWorld.Companion.NEXT
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant

/**
 * *Same person* after the Nightscout site's address changed (#356), whatever answers there: the same site, a copy, a new site or
 * by mistake another person's. No dose that was given is lost, here or there, and what someone corrected or deleted on the
 * site stays so. The Mac's `SamePersonTests`, by the same names; how Android can end the app is [SamePersonEndsTest]'s.
 */
class SamePersonTest {
    @get:Rule
    val sentLog = SentLog()

    private val hour: Duration = Duration.ofHours(1)
    private val week: Duration = Duration.ofDays(7)

    private fun FakeSite.moveTo(
        id: String,
        at: Instant,
    ) = correct(id, "created_at" to NsDocs.isoUtc(at))

    // MARK: the same site at another address

    @Test
    fun aCorrectionOnTheSiteStays() =
        world {
            val amount = dose(8.0)
            val anHour = dose(5.0)
            val day = dose(3.0)
            val same = dose(1.0)
            later()
            val (hourAgo, weekAgo) = now - hour to now - week
            old.correct(amount.id, "insulin" to 4)
            old.moveTo(anHour.id, hourAgo)
            old.moveTo(day.id, weekAgo)
            move()
            repeat(2) {
                assertEquals(listOf(4.0), old.units(amount.id))
                assertEquals(listOf(1.0), old.units(same.id))
                assertEquals(listOf(NsDocs.isoUtc(hourAgo)), old.times(anHour.id))
                assertEquals(listOf(NsDocs.isoUtc(weekAgo)), old.times(day.id))
                assertEquals(4.0, here(amount.id)?.amount)
                assertEquals(1.0, here(same.id)?.amount)
                assertEquals(hourAgo, here(anHour.id)?.at)
                assertEquals(weekAgo, here(day.id)?.at)
                later()
            }
        }

    /** Nothing happened meanwhile: nothing is sent again. */
    @Test
    fun theSameSiteGetsNothingAgain() =
        world {
            dose(1.0)
            change(dose(8.0)) { it.copy(amount = 2.5) }
            later()
            val before = old.changes
            move()
            later()
            assertBoth(old, 1.0, 2.5)
            assertEquals(before, old.changes)
        }

    /** This phone's and another app's, between two of this phone's that are there. */
    @Test
    fun aDeletionOnTheSiteStaysAndReachesThisPhone() =
        world {
            dose(1.0)
            clock.advance(Duration.ofSeconds(60))
            val loop = old.add(2.0, now)
            val dose = dose(8.0)
            dose(3.0)
            later()
            assertBoth(old, 1.0, 2.0, 3.0, 8.0)
            old.delete(dose.id)
            old.delete(loop)
            move()
            repeat(2) {
                assertBoth(old, 1.0, 3.0)
                later()
            }
        }

    /** The last dose is missing: deleted there, or logged after the site was copied. That can't be told, so it stays. */
    @Test
    fun theLastDoseIsSentAgain() =
        world {
            dose(1.0)
            val last = dose(8.0)
            later()
            old.delete(last.id)
            move()
            assertBoth(old, 1.0, 8.0)
        }

    /** Read before the address changed: nothing is in doubt, also for the last dose. */
    @Test
    fun aDeletionThisPhoneHadReadStays() =
        world {
            dose(1.0)
            val last = dose(8.0)
            later()
            old.delete(last.id)
            later()
            move()
            repeat(2) {
                assertBoth(old, 1.0)
                later()
            }
        }

    /** An app that keeps what it deletes, marked: the site itself says so. */
    @Test
    fun aDeletionTheSiteSaysCounts() =
        world {
            dose(1.0)
            val dose = dose(8.0)
            clock.advance(Duration.ofSeconds(60))
            val loop = old.add(2.0, now)
            later()
            old.correct(dose.id, "isValid" to false)
            old.correct(loop, "isValid" to false)
            move()
            assertEquals(3, old.treatments.size)
            assertEquals(listOf(1.0), amounts())
        }

    /**
     * The earlier address no longer answered: what this phone changed since reaches the site through the next one. An entry changed
     * on both sides: this phone's change goes up, as with an address that never changed.
     */
    @Test
    fun whatThisPhoneChangedMeanwhileGoesUp() =
        world {
            val deleted = dose(8.0)
            val both = dose(5.0)
            later()
            silent += FIRST
            clock.advance(Duration.ofSeconds(60))
            delete(deleted)
            change(both) { it.copy(amount = 6.0) }
            val new = dose(3.0)
            old.correct(both.id, "insulin" to 4)
            move()
            repeat(2) {
                assertEquals(listOf(6.0), old.units(both.id))
                assertEquals(listOf(3.0), old.units(new.id))
                assertBoth(old, 3.0, 6.0)
                later()
            }
        }

    /**
     * Deleted on this phone, and the site has it on another day: the day's read doesn't show it, and it is deleted there all the
     * same. [sent]: the earlier address had been told, and the next one is a copy from before that.
     */
    private fun aDeletionHereReachesWhatTheReadDoesNotShow(sent: Boolean) =
        world(new = if (sent) FakeSite() else null) {
            val dose = dose(8.0)
            later()
            if (sent) new.copy(old) else silent += FIRST
            clock.advance(Duration.ofSeconds(60))
            delete(dose)
            new.moveTo(dose.id, now - week)
            move()
            assertBoth(new)
        }

    @Test
    fun aDeletionHereReachesWhatTheReadDoesNotShow_sent() = aDeletionHereReachesWhatTheReadDoesNotShow(sent = true)

    @Test
    fun aDeletionHereReachesWhatTheReadDoesNotShow_waiting() = aDeletionHereReachesWhatTheReadDoesNotShow(sent = false)

    /** The next address doesn't answer yet, and Sukrara is closed and opened meanwhile: nothing is decided until it does. */
    @Test
    fun nothingIsDecidedUntilTheSiteAnswers() =
        world {
            val corrected = dose(8.0)
            val deleted = dose(5.0)
            dose(1.0)
            later()
            old.correct(corrected.id, "insulin" to 4)
            old.delete(deleted.id)
            silent += NEXT
            move()
            assertEquals(listOf(1.0, 5.0, 8.0), amounts())
            reopened()
            assertEquals(listOf(1.0, 5.0, 8.0), amounts())
            assertEquals(listOf(4.0), old.units(corrected.id))
            silent -= NEXT
            later()
            assertEquals(listOf(4.0), old.units(corrected.id))
            assertBoth(old, 1.0, 4.0)
        }

    private fun aPhoneThatSleptUndoesNothing(time: Duration) =
        world {
            val corrected = dose(8.0)
            val deleted = dose(5.0)
            dose(1.0)
            later()
            old.correct(corrected.id, "insulin" to 4)
            old.delete(deleted.id)
            clock.advance(time)
            measure(old)
            move()
            later()
            assertEquals(listOf(1.0, 4.0), old.units())
            assertEquals(listOf(4.0), old.units(corrected.id))
            // also when it is of today again there
            old.moveTo(corrected.id, now.minusSeconds(600))
            later()
            assertEquals(listOf(4.0), old.units(corrected.id))
            assertEquals(4.0, here(corrected.id)?.amount)
        }

    @Test
    fun aPhoneThatSleptUndoesNothing_hours() = aPhoneThatSleptUndoesNothing(Duration.ofHours(10))

    /** After three days nothing is compared any more. */
    @Test
    fun aPhoneThatSleptUndoesNothing_days() = aPhoneThatSleptUndoesNothing(Duration.ofDays(3))

    @Test
    fun thereAndBackEachCorrectionStays() =
        world {
            val dose = dose(8.0)
            later()
            val addresses = listOf(FIRST, NEXT)
            for (n in 1..4) {
                old.correct(dose.id, "insulin" to n)
                move(to = addresses[n % 2], from = addresses[(n + 1) % 2])
                assertBoth(old, n.toDouble())
            }
        }

    // MARK: a new site, or a copy

    /**
     * A new site with nothing of the earlier one: what was logged here goes up, sent before or not; what came from the earlier one
     * stays here, once, also when its app sends it to the new one under another id.
     */
    @Test
    fun aNewSiteGetsWhatThisPhoneLogged() =
        world(new = FakeSite()) {
            val at = now.minusSeconds(60)
            old.add(2.0, at)
            val sent = dose(8.0)
            val set = log(treatment(0.0, kind = TreatmentKind.SiteChange))
            later()
            silent += FIRST
            val unsent = dose(3.0)
            measure(new)
            move()
            repeat(2) {
                assertEquals(listOf(8.0), new.units(sent.id))
                assertEquals(listOf(3.0), new.units(unsent.id))
                assertEquals(1, new.times(set.id).size)
                assertEquals(3, new.treatments.size)
                assertEquals(listOf(0.0, 2.0, 3.0, 8.0), amounts())
                later()
            }
            new.add(2.0, at)
            later()
            assertEquals(listOf(0.0, 2.0, 3.0, 8.0), amounts())
        }

    /** The next address's token can only read: what it lacks stays here, and goes there once it may write. */
    @Test
    fun aTokenThatCanOnlyReadLosesNothing() =
        world(new = FakeSite()) {
            dose(1.0)
            clock.advance(Duration.ofSeconds(60))
            old.add(2.0, now)
            dose(8.0)
            later()
            measure(new)
            new.readOnly = true
            move()
            repeat(2) {
                assertEquals(listOf(1.0, 2.0, 8.0), amounts())
                assertEquals(emptyList<Double>(), new.units())
                assertEquals(true, state.readOnly)
                later()
            }
            writesAgain(new)
            repeat(2) {
                assertEquals(listOf(1.0, 2.0, 8.0), amounts())
                assertEquals(listOf(1.0, 8.0), new.units())
                later()
            }
        }

    /**
     * A tool brought the readings to the new site, each still the same document, and not the treatments, or not yet: every dose
     * stays here and goes up. The same on the way back.
     */
    @Test
    fun aCopyOfOnlyTheReadingsHasEveryDoseToGet() =
        world(new = FakeSite()) {
            dose(1.0)
            clock.advance(Duration.ofSeconds(60))
            old.add(2.0, now)
            dose(8.0)
            dose(3.0)
            later()
            new.entries = old.entries
            move()
            repeat(2) {
                assertEquals(listOf(1.0, 3.0, 8.0), new.units())
                assertEquals(listOf(1.0, 2.0, 3.0, 8.0), amounts())
                later()
            }
            // the tool gets to the treatments
            new.treatments += old.treatments
            later()
            assertEquals(listOf(1.0, 2.0, 3.0, 8.0), amounts())
            val there = dose(7.0)
            dose(6.0)
            later()
            old.entries = new.entries
            move(to = FIRST, from = NEXT)
            repeat(2) {
                assertEquals(listOf(7.0), old.units(there.id))
                assertBoth(old, 1.0, 2.0, 3.0, 6.0, 7.0, 8.0)
                later()
            }
        }

    /**
     * The new site was copied from the earlier one some time before this phone moved: what this phone did since is done there too.
     * What someone did on the copy is right, and a deletion on the earlier one isn't carried to it.
     */
    @Test
    fun aSiteCopiedEarlierGetsWhatItMissed() =
        world(new = FakeSite()) {
            dose(1.0)
            val changedHere = dose(8.0)
            val deletedHere = dose(7.0)
            val corrected = dose(6.0)
            val deleted = dose(5.0)
            val correctedOnTheCopy = dose(4.0)
            val deletedOnTheCopy = dose(2.0)
            val anotherDay = dose(10.0)
            val changedThenDeleted = dose(11.0)
            dose(9.0)
            later()
            new.copy(old)
            later()
            old.correct(corrected.id, "insulin" to 1.5)
            old.delete(deleted.id)
            val weekAgo = now - week
            old.moveTo(anotherDay.id, weekAgo)
            change(changedHere) { it.copy(amount = 2.5) }
            delete(deletedHere)
            change(changedThenDeleted) { it.copy(amount = 11.5) }
            old.delete(changedThenDeleted.id)
            val after = dose(3.0)
            later()
            new.correct(correctedOnTheCopy.id, "insulin" to 0.5)
            new.delete(deletedOnTheCopy.id)
            move()
            repeat(2) {
                assertEquals(listOf(2.5), new.units(changedHere.id))
                assertEquals(emptyList<Double>(), new.units(deletedHere.id))
                assertEquals(listOf(1.5), new.units(corrected.id))
                assertEquals(listOf(5.0), new.units(deleted.id))
                assertEquals(listOf(0.5), new.units(correctedOnTheCopy.id))
                assertEquals(emptyList<Double>(), new.units(deletedOnTheCopy.id))
                assertEquals(listOf(NsDocs.isoUtc(weekAgo)), new.times(anotherDay.id))
                assertEquals(listOf(11.5), new.units(changedThenDeleted.id))
                assertEquals(listOf(3.0), new.units(after.id))
                assertBoth(new, 0.5, 1.0, 1.5, 2.5, 3.0, 5.0, 9.0, 10.0, 11.5)
                later()
            }
        }

    /**
     * A tool keeps the new site up to date with what has a later date than the last it has: a correction and a dose logged with an
     * earlier time never get there. From 15.0.7 a site gives this phone's documents ids of its own; before, it keeps them.
     */
    private fun aLiveCopyGetsWhatItCanNotSee(keepsIds: Boolean) =
        world(new = FakeSite()) {
            fun bring() {
                new.entries = old.entries
                val known = new.treatments.mapNotNull { it.text("identifier") }.toSet()
                val newest =
                    new.treatments
                        .mapNotNull { it.text("created_at") }
                        .maxOrNull()
                        .orEmpty()
                new.treatments +=
                    old.treatments
                        .filter { it.text("created_at")!! > newest && it.text("identifier") !in known }
                        .map { if (keepsIds) it else JsonObject(it + ("_id" to FakeSite.json(new.objectId()))) }
            }
            val first = dose(1.0)
            val corrected = dose(8.0)
            bring()
            clock.advance(Duration.ofSeconds(60))
            change(corrected) { it.copy(amount = 2.5) }
            val late = log(treatment(3.0, at = now - hour))
            val last = dose(4.0)
            later()
            bring()
            assertEquals(3, new.treatments.size)
            assertEquals(listOf(8.0), new.units(corrected.id))
            move()
            repeat(2) {
                assertEquals(listOf(1.0), new.units(first.id))
                assertEquals(listOf(4.0), new.units(last.id))
                assertEquals(listOf(2.5), new.units(corrected.id))
                assertEquals(listOf(3.0), new.units(late.id))
                assertBoth(new, 1.0, 2.5, 3.0, 4.0)
                later()
            }
        }

    @Test
    fun aLiveCopyGetsWhatItCanNotSee_sameIds() = aLiveCopyGetsWhatItCanNotSee(keepsIds = true)

    @Test
    fun aLiveCopyGetsWhatItCanNotSee_idsOfItsOwn() = aLiveCopyGetsWhatItCanNotSee(keepsIds = false)

    /** Only the newest were copied, or the copy is still under way. */
    @Test
    fun aCopyOfOnlyTheNewestGetsTheOthers() =
        world(new = FakeSite()) {
            val first = dose(8.0)
            dose(1.0)
            dose(3.0)
            later()
            new.treatments = old.treatments.filter { it.text("identifier") != first.id }
            move()
            assertBoth(new, 1.0, 3.0, 8.0)
        }

    /** Both sites get another app's doses from the same place, each with the same id on both: neither is a copy of the other. */
    @Test
    fun anotherAppsDosesOnBothSitesProveNothing() =
        world(new = FakeSite()) {
            old.add(1.0, now)
            val dose = dose(8.0)
            clock.advance(Duration.ofSeconds(60))
            old.add(2.0, now)
            new.treatments = old.treatments.filter { it.text("identifier") == null }
            later()
            move()
            assertEquals(listOf(8.0), new.units(dose.id))
            assertBoth(new, 1.0, 2.0, 8.0)
        }

    /** A server whose ids don't say when they were made. */
    @Test
    fun idsOfAnotherKindProveNothing() =
        world(new = FakeSite()) {
            dose(1.0)
            val dose = dose(8.0)
            dose(3.0)
            old.treatments = old.treatments.map { JsonObject(it + ("_id" to FakeSite.json(it.text("_id") + "-0000"))) }
            later()
            new.treatments = old.treatments.filter { it.text("identifier") != dose.id }
            move()
            assertBoth(new, 1.0, 3.0, 8.0)
        }

    /**
     * A dose that reached the site [seconds] after its time, missing between two that are there: a copy that goes by date may have
     * passed it by when that is long.
     */
    private fun missingBetweenTwo(
        seconds: Long,
        vararg left: Double,
    ) = world {
        dose(1.0)
        clock.advance(Duration.ofSeconds(seconds + 60))
        val dose = log(treatment(8.0, at = now.minusSeconds(seconds)))
        dose(3.0)
        later()
        old.delete(dose.id)
        move()
        assertBoth(old, *left)
    }

    @Test
    fun aDoseSentWithinTwoMinutesCountsAsDeleted() = missingBetweenTwo(120, 1.0, 3.0)

    @Test
    fun aDoseSentLaterCanHaveBeenPassedBy() = missingBetweenTwo(121, 1.0, 3.0, 8.0)

    // MARK: an answer taken back

    /**
     * *Same person* about another person's site, who deletes what they never gave, then again about the first: this phone's doses
     * are back, on the first as they are there, the one logged meanwhile too. What someone did on the first stays.
     */
    @Test
    fun anAnswerTakenBackLosesNothing() =
        world(new = FakeSite()) {
            val first = dose(1.0)
            clock.advance(Duration.ofSeconds(60))
            val loop = old.add(2.0, now)
            val corrected = dose(8.0)
            val deleted = dose(5.0)
            val untouched = dose(6.0)
            val last = dose(3.0)
            later()
            measure(new)
            move()
            assertEquals(5, new.treatments.size)
            val meanwhile = dose(7.0)
            later()
            new.treatments = emptyList()
            old.correct(corrected.id, "insulin" to 4)
            old.delete(deleted.id)
            old.delete(loop)
            later()
            assertEquals(listOf(2.0), amounts())
            val after = dose(9.0)
            move(to = FIRST, from = NEXT)
            repeat(2) {
                val there = listOf(first, last, corrected, untouched, meanwhile, after).flatMap { old.units(it.id) }
                assertEquals(listOf(1.0, 3.0, 4.0, 6.0, 7.0, 9.0), there)
                assertEquals(emptyList<Double>(), old.units(deleted.id))
                assertBoth(old, 1.0, 3.0, 4.0, 6.0, 7.0, 9.0)
                later()
            }
        }

    /**
     * The same, and Sukrara was updated in between: the version before didn't remember who deleted the doses. None is deleted on the
     * first site for that, and they are back here.
     */
    @Test
    fun anAnswerTakenBackAfterTheUpdateLosesNothing() =
        world(new = FakeSite()) {
            dose(1.0)
            dose(8.0)
            dose(3.0)
            later()
            measure(new)
            move()
            dose(7.0)
            later()
            new.treatments = emptyList()
            later()
            assertEquals(emptyList<Double>(), amounts())
            updated()
            assertEquals(emptyList<Double>(), amounts())
            move(to = FIRST, from = NEXT)
            repeat(2) {
                assertBoth(old, 1.0, 3.0, 7.0, 8.0)
                later()
            }
        }

    /** Deleted here before the update, and the site knew: it stays deleted at the site's new address. */
    @Test
    fun whatWasDeletedBeforeTheUpdateStaysDeleted() =
        world {
            dose(1.0)
            val dose = dose(8.0)
            dose(3.0)
            later()
            delete(dose)
            assertBoth(old, 1.0, 3.0)
            updated()
            move()
            repeat(2) {
                assertBoth(old, 1.0, 3.0)
                later()
            }
        }

    /** Deleted here before the update, and the site didn't know yet: only the person's own deletions wait, so it is sent. */
    @Test
    fun aDeletionThatWaitedForTheUpdateIsSent() =
        world {
            dose(1.0)
            val dose = dose(8.0)
            later()
            silent += FIRST
            clock.advance(Duration.ofSeconds(60))
            delete(dose)
            updated()
            assertEquals(listOf(8.0), old.units(dose.id))
            move()
            repeat(2) {
                assertBoth(old, 1.0)
                later()
            }
        }

    /**
     * A dose typed by mistake while the site was silent, and deleted before it was ever sent: a new site never gets it, and it
     * isn't back here.
     */
    @Test
    fun aMistakeDeletedBeforeItWasSentStaysDeleted() =
        world(new = FakeSite()) {
            dose(1.0)
            later()
            silent += FIRST
            val mistake = dose(40.0)
            clock.advance(Duration.ofSeconds(30))
            delete(mistake)
            dose(4.0)
            later()
            move()
            repeat(2) {
                assertBoth(new, 1.0, 4.0)
                later()
            }
        }

    /** The same, but the site had got it and its answer was lost: it is deleted there, on an ordinary day too. */
    @Test
    fun aMistakeWhoseSendingWasNeverAnsweredIsDeletedThere() =
        world {
            dose(1.0)
            later()
            old.losesAnswers = true
            val mistake = dose(40.0)
            assertEquals(listOf(40.0), old.units(mistake.id))
            silent += FIRST
            clock.advance(Duration.ofSeconds(30))
            delete(mistake)
            old.losesAnswers = false
            silent -= FIRST
            repeat(2) {
                later()
                assertBoth(old, 1.0)
            }
        }

    /**
     * The phone's app sent its doses to the next address already, and the first one's were brought there. On the way back that looks
     * like a gap in the first, which never had them: they stay here.
     */
    @Test
    fun whatOnlyTheNextAddressHadStaysOnTheWayBack() =
        world(new = FakeSite()) {
            dose(1.0)
            clock.advance(Duration.ofSeconds(60))
            new.add(2.0, now)
            dose(3.0)
            later()
            new.treatments += old.treatments
            measure(new)
            move()
            assertEquals(listOf(1.0, 2.0, 3.0), amounts())
            move(to = FIRST, from = NEXT)
            repeat(2) {
                assertEquals(listOf(1.0, 2.0, 3.0), amounts())
                assertEquals(listOf(1.0, 3.0), old.units())
                later()
            }
        }

    /**
     * The first site was put back to an earlier copy while the phone read the other. Back at it, another app's dose that it lacks
     * stays here, and also at a later return, when this phone's dose from after it is there again.
     */
    @Test
    fun whatASitePutBackLacksStaysAtEachReturn() =
        world(new = FakeSite()) {
            dose(1.0)
            val backup = FakeSite().also { it.copy(old) }
            clock.advance(Duration.ofSeconds(60))
            old.add(2.0, now)
            dose(3.0)
            later()
            measure(new)
            move()
            old.copy(backup)
            repeat(3) {
                move(to = FIRST, from = NEXT)
                later()
                assertEquals(listOf(1.0, 2.0, 3.0), amounts())
                assertEquals(listOf(1.0, 3.0), old.units())
                move()
                later()
            }
        }

    /** Another app sends its dose to both sites, each with its own id: it counts once there and here, also on the way back. */
    @Test
    fun anotherAppsDoseOnBothSitesCountsOnce() =
        world(new = FakeSite()) {
            dose(1.0)
            clock.advance(Duration.ofSeconds(60))
            val at = now
            old.add(2.0, at)
            later()
            measure(new)
            move()
            new.add(2.0, at)
            later()
            assertEquals(listOf(1.0, 2.0), amounts())
            move(to = FIRST, from = NEXT)
            repeat(3) {
                assertBoth(old, 1.0, 2.0)
                later()
            }
        }

    /**
     * The next address is the site that this phone's *Nightscout upload* fills: it has another app's dose under this phone's id of it,
     * and that dose stays here once, there and back. [sameName]: the upload was set up before the source, which has its name then.
     */
    private fun whatTheUploadSentOnCountsOnce(sameName: Boolean) =
        world(new = FakeSite(), uploadName = UPLOAD.takeIf { sameName }) {
            dose(1.0)
            clock.advance(Duration.ofSeconds(60))
            old.add(2.0, now)
            dose(3.0)
            later()
            assertEquals(sameName, state.device == UPLOAD)
            upload(new, UPLOAD)
            measure(new)
            move()
            repeat(2) {
                assertBoth(new, 1.0, 2.0, 3.0)
                later()
            }
            move(to = FIRST, from = NEXT)
            repeat(2) {
                assertBoth(old, 1.0, 2.0, 3.0)
                later()
            }
        }

    @Test
    fun whatTheUploadSentOnCountsOnce_sameName() = whatTheUploadSentOnCountsOnce(sameName = true)

    @Test
    fun whatTheUploadSentOnCountsOnce_anotherName() = whatTheUploadSentOnCountsOnce(sameName = false)

    /** Under another name, what someone corrected on the upload's site before the move counts, and not both versions. */
    @Test
    fun aCorrectionOfWhatTheUploadSentOnStays() =
        world(new = FakeSite()) {
            val loop = NsTreatmentSync.pulledId(old.add(2.0, now), "insulin")
            later()
            upload(new, UPLOAD)
            new.correct(loop, "insulin" to 1.5)
            measure(new)
            move()
            repeat(2) {
                assertBoth(new, 1.5)
                later()
            }
        }

    /** Another app's dose from before the day, which the upload's site shows because someone gave it today's time there: it stays. */
    @Test
    fun anOlderDoseTheUploadSentOnStays() =
        world(new = FakeSite(), uploadName = UPLOAD) {
            val loop = NsTreatmentSync.pulledId(old.add(2.0, now), "insulin")
            later()
            upload(new, UPLOAD)
            clock.advance(Duration.ofHours(30))
            new.moveTo(loop, now - hour)
            measure(new)
            move()
            repeat(2) {
                assertEquals(listOf(2.0), amounts())
                later()
            }
        }

    /**
     * Deleted on the other site, then corrected and deleted by the person here (a window was still open with it): that deletion is
     * theirs, and goes everywhere.
     */
    @Test
    fun whatThePersonDeletesHereIsDeletedOnBoth() =
        world(new = FakeSite()) {
            val dose = dose(8.0)
            later()
            measure(new)
            move()
            new.delete(dose.id)
            later()
            assertEquals(emptyList<Double>(), amounts())
            clock.advance(Duration.ofSeconds(60))
            change(dose) { it.copy(amount = 2.0, deleted = false) }
            assertEquals(listOf(2.0), amounts())
            clock.advance(Duration.ofSeconds(60))
            delete(dose)
            move(to = FIRST, from = NEXT)
            assertEquals(emptyList<Double>(), new.units())
            assertBoth(old)
        }

    /** A deletion of the person's that the site has confirmed goes to an older copy of it too. */
    @Test
    fun aDeletionThatIsDoneGoesToAnOlderCopy() =
        world(new = FakeSite()) {
            dose(1.0)
            val dose = dose(8.0)
            dose(3.0)
            later()
            new.copy(old)
            delete(dose)
            later()
            assertBoth(old, 1.0, 3.0)
            move()
            repeat(2) {
                assertBoth(new, 1.0, 3.0)
                later()
            }
        }

    /** Corrected on the site after the update, and changed here: a copy from before the update gets both, not the other way round. */
    @Test
    fun whatChangedSinceTheUpdateGoesToAnOlderCopy() =
        world(new = FakeSite()) {
            val corrected = dose(8.0)
            val both = dose(5.0)
            val here = dose(3.0)
            later()
            new.copy(old)
            updated()
            old.correct(corrected.id, "insulin" to 4)
            old.correct(both.id, "insulin" to 5.5)
            later()
            change(both) { it.copy(amount = 6.0) }
            change(here) { it.copy(amount = 3.5) }
            later()
            assertBoth(old, 3.5, 4.0, 6.0)
            move()
            repeat(2) {
                assertBoth(new, 3.5, 4.0, 6.0)
                later()
            }
        }

    /** Corrected on the site, changed here, and the next address is a copy from in between. */
    @Test
    fun aCopyWithACorrectionThatWasReplacedGetsTheNewerOne() =
        world(new = FakeSite()) {
            val dose = dose(8.0)
            later()
            old.correct(dose.id, "insulin" to 4)
            later()
            new.copy(old)
            change(dose) { it.copy(amount = 6.0) }
            move()
            repeat(2) {
                assertBoth(new, 6.0)
                later()
            }
        }

    /**
     * The site deleted a dose before the update, and the person deletes it here in the moment that is stored: theirs counts, and
     * goes to a copy that still has it.
     */
    @Test
    fun aDeletionHereAsTheSitesIsStoredIsThePersons() =
        world(new = FakeSite()) {
            dose(1.0)
            val dose = dose(8.0)
            dose(3.0)
            later()
            new.copy(old)
            old.delete(dose.id)
            onSave = {
                clock.advance(Duration.ofMillis(5))
                log(changed(dose) { it.copy(deleted = true) }, sync = false)
            }
            updated()
            assertBoth(old, 1.0, 3.0)
            move()
            repeat(2) {
                assertBoth(new, 1.0, 3.0)
                later()
            }
        }

    /** A set change deleted on another person's site is back at the person's own, and nothing of it is lost. */
    @Test
    fun aSetChangeDeletedOnAnotherSiteIsBack() =
        world(new = FakeSite()) {
            val set = log(treatment(0.0, kind = TreatmentKind.SiteChange).copy(site = SiteSet("mio", 3)))
            later()
            measure(new)
            move()
            new.treatments = emptyList()
            later()
            assertEquals(null, here(set.id))
            move(to = FIRST, from = NEXT)
            repeat(2) {
                val back = here(set.id)
                assertEquals(set.site, back?.site)
                assertEquals(set.at to TreatmentKind.SiteChange, back?.at to back?.kind)
                assertEquals(1, old.treatments.size)
                later()
            }
        }

    private companion object {
        /** The *Nightscout upload*'s name on its site. */
        const val UPLOAD = "Sukrara-0f1e2d"
    }
}

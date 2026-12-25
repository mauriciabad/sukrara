// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.nightscout.site

import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.integrations.nightscout.NsDocs
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Duration

/**
 * Treatments both ways: only what is deleted on the site is deleted on this phone (#356). A day's read doesn't show everything
 * that is still there. The Mac's `NightscoutUnseenTests`, by the same names.
 */
class NightscoutUnseenTest {
    @get:Rule
    val sentLog = SentLog()

    private val week: Duration = Duration.ofDays(7)

    @Test
    fun aDoseGivenAnotherDaysTimeOnTheSiteIsStillHere() =
        world {
            val dose = dose(8.0)
            later()
            // further back than the four days a question without a date gets
            val before = now - week
            old.correct(dose.id, "created_at" to NsDocs.isoUtc(before))
            repeat(2) {
                later()
                assertEquals(before, here(dose.id)?.at)
                assertEquals(listOf(8.0), old.units(dose.id))
            }
        }

    @Test
    fun aDosePutOnTheWrongDayOnTheSiteComesBackWhenItIsPutRight() =
        world {
            val dose = dose(8.0)
            later()
            old.correct(dose.id, "created_at" to NsDocs.isoUtc(now - week))
            later()
            val right = now.minusSeconds(600)
            old.correct(dose.id, "created_at" to NsDocs.isoUtc(right))
            later()
            assertEquals(right, here(dose.id)?.at)
            assertEquals(listOf(8.0), old.units(dose.id))
        }

    /** The question by identifier gets a proxy's page, not the site's answer: that says nothing about the dose. */
    @Test
    fun aPageThatIsNoAnswerDeletesNothing() =
        world {
            val dose = dose(8.0)
            later()
            old.delete(dose.id)
            old.errorPage = true
            later()
            assertEquals(8.0, here(dose.id)?.amount)
            old.errorPage = false
            later()
            assertEquals(null, here(dose.id))
        }

    /** Read again exactly a day later, and a fraction of a second: still on the site, so still here. */
    @Test
    fun anotherAppsDoseStaysOnTheSecondItIsADayOld() {
        for (at in listOf(0L, 400L, 999L)) {
            for (more in listOf(0L, 1L, 400L)) {
                world {
                    clock.advance(Duration.ofMillis(at))
                    val given = now
                    old.add(2.0, given)
                    later()
                    clock.advance(Duration.between(now, given + Duration.ofDays(1)) + Duration.ofMillis(more))
                    later(0)
                    assertEquals("given at $at ms, read $more ms later", listOf(2.0), amounts())
                }
            }
        }
    }

    /** Deleted on the site, and so here; then someone puts it back there. */
    @Test
    fun aDosePutBackOnTheSiteIsBackHere() =
        world {
            val dose = dose(8.0)
            later()
            val documents = old.treatments
            old.delete(dose.id)
            later()
            assertEquals(null, here(dose.id))
            old.treatments = documents
            repeat(2) {
                later()
                assertEquals(8.0, here(dose.id)?.amount)
                assertEquals(listOf(8.0), old.units(dose.id))
            }
        }

    /** #402: the doses of the person before never go to the next one's site. */
    @Test
    fun treatmentsWaitBothWaysUntilTheLogIsTheirsAlone() =
        world {
            settled = false
            val before = dose(8.0)
            old.add(3.0, now)
            repeat(2) { later() }
            assertEquals("none of the one before's there", listOf(3.0), old.units())
            assertEquals("none of the site's among them", listOf(8.0), amounts())

            log.deleteAll()
            settled = true
            later()
            assertEquals(emptyList<Double>(), old.units(before.id))
            assertEquals(listOf(3.0), amounts())
            val mine = dose(2.0)
            assertEquals(listOf(2.0), old.units(mine.id))
        }

    @Test
    fun aSetChangeStays() =
        world {
            val change = log(treatment(0.0, kind = TreatmentKind.SiteChange).copy(site = SiteSet("mio", 3)))
            repeat(2) {
                later()
                assertEquals(change, here(change.id))
            }
            old.delete(change.id)
            later()
            assertEquals(null, here(change.id))
        }

    /** A loop's documents fill the answer: what it left out isn't deleted, and a move isn't settled by it. */
    @Test
    fun anAnswerCutOffChangesNothing() =
        world {
            old.add(3.0, now.minusSeconds(72_000))
            val dose = dose(8.0)
            later()
            assertBoth(old, 3.0, 8.0)
            val documents = old.treatments
            old.delete(dose.id)
            old.treatments +=
                (0 until 2000).map { n ->
                    JsonObject(
                        mapOf(
                            "_id" to old.objectId(),
                            "eventType" to "Temp Basal",
                            "rate" to 0.5,
                            "created_at" to NsDocs.isoUtc(now.minusSeconds(7200).plusSeconds(n * 3L)),
                        ).mapValues { FakeSite.json(it.value) },
                    )
                }
            move()
            later()
            assertEquals(listOf(3.0, 8.0), amounts())
            assertEquals(true, state.moved)
            old.treatments = documents
            later()
            assertBoth(old, 3.0, 8.0)
            assertEquals(false, state.moved)
        }

    /** Only what the site should have is asked for: a dose that wasn't sent yet, once, as it goes up. */
    @Test
    fun aNewDoseIsAskedForOnce() =
        world {
            dose(8.0)
            assertEquals(1, old.asked)
        }

    /** One with a later time, deleted on the site: it goes when its time comes, and isn't asked for at each read until then. */
    @Test
    fun aDoseOfLaterIsNotAskedForEachTime() =
        world {
            val dose = dose(8.0)
            later()
            old.correct(dose.id, "created_at" to NsDocs.isoUtc(now + Duration.ofHours(4)))
            later()
            old.delete(dose.id)
            val asked = old.asked
            repeat(3) { later() }
            assertEquals(asked, old.asked)
            assertEquals(8.0, here(dose.id)?.amount)
            later(Duration.ofHours(4).seconds)
            assertEquals(null, here(dose.id))
        }

    /** The site is taken away while the phone asks it about a dose: nothing it said is stored. */
    @Test
    fun aSiteTakenAwayWhileItAnswersChangesNothing() =
        world {
            val dose = dose(8.0)
            later()
            old.delete(dose.id)
            old.add(2.0, now)
            old.onAsked = { runBlocking { disconnect() } }
            later()
            assertEquals(listOf(8.0), amounts())
        }

    /** The history is deleted while the phone asks, and the same site is read again: its dose is its own, there once. */
    @Test
    fun aHistoryDeletedWhileTheSiteAnswersStartsAnew() =
        world {
            val dose = dose(8.0)
            later()
            old.delete(dose.id)
            old.add(2.0, now)
            old.onAsked = { runBlocking { leavePerson(NightscoutWorld.FIRST) } }
            repeat(3) { later() }
            assertBoth(old, 2.0)
        }

    /** The history is deleted while a dose is on its way to the site: nothing is remembered of it, nor of the site. */
    @Test
    fun aHistoryDeletedWhileADoseIsSentIsForgotten() =
        world {
            old.onChange = { runBlocking { leavePerson("") } }
            dose(8.0)
            assertEquals(listOf(8.0), old.units())
            assertEquals(NsSourceState(device = state.device), state)
        }

    /** A dose changed here while the phone reads the site: the person's version stays, and goes up. */
    @Test
    fun aDoseChangedWhileTheSiteAnswersKeepsThePersonsVersion() =
        world {
            val dose = dose(8.0)
            later()
            old.correct(dose.id, "insulin" to 4)
            old.onRead = { runBlocking { log(changed(dose) { it.copy(amount = 6.0) }, sync = false) } }
            later()
            assertBoth(old, 6.0)
        }

    /** The same, and the site deleted it, in the moment before that is stored here. */
    @Test
    fun aDoseChangedAsItsDeletionIsStoredKeepsThePersonsVersion() =
        world {
            val dose = dose(8.0)
            later()
            old.delete(dose.id)
            onSave = {
                clock.advance(Duration.ofMillis(5))
                log(changed(dose) { it.copy(amount = 6.0, deleted = false) }, sync = false)
            }
            later()
            later()
            assertBoth(old, 6.0)
        }

    /** What else is stored with a dose (who logged it, the pen's keys) stays when the site corrects it, or has it back. */
    @Test
    fun aCorrectedDoseKeepsWhatIsStoredWithIt() =
        world {
            val dose = treatment(8.0)
            log.upsertIfNewer(TreatmentRecord(dose, creator = "follower", penJson = """{"pen":"a"}"""))
            later()
            val documents = old.treatments
            old.correct(dose.id, "insulin" to 4)
            later()
            old.delete(dose.id)
            later()
            assertEquals(null, here(dose.id))
            old.treatments = documents
            later()
            val stored = log.get(dose.id)!!
            assertEquals(8.0, here(dose.id)?.amount)
            assertEquals("follower" to """{"pen":"a"}""", stored.creator to stored.penJson)
        }

    /** The clock was set back since the dose was logged: what the site says of it is stored all the same. */
    @Test
    fun aDoseFromAheadOfTheClockIsCorrectedAndDeletedToo() =
        world {
            val corrected = dose(8.0)
            val deleted = dose(5.0)
            val loop = old.add(2.0, now)
            later()
            clock.advance(Duration.ofHours(-1))
            for (d in listOf(corrected, deleted)) old.correct(d.id, "created_at" to NsDocs.isoUtc(now.minusSeconds(600)))
            old.correct(corrected.id, "insulin" to 4)
            old.correct(loop, "insulin" to 2.5, "created_at" to NsDocs.isoUtc(now.minusSeconds(600)))
            later()
            assertBoth(old, 2.5, 4.0, 5.0)
            old.delete(deleted.id)
            old.delete(loop)
            later()
            assertBoth(old, 4.0)
        }
}

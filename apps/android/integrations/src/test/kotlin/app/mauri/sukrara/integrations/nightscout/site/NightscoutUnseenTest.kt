// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.nightscout.site

import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.TreatmentKind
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
}

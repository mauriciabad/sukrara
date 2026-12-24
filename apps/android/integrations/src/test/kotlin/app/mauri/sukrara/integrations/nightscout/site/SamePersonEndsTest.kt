// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.nightscout.site

import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.integrations.nightscout.site.FakeSite.Companion.text
import app.mauri.sukrara.integrations.nightscout.site.NightscoutWorld.Companion.FIRST
import app.mauri.sukrara.integrations.nightscout.site.NightscoutWorld.Companion.NEXT
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration

/**
 * The log and what the source remembers of the site are two stores, and Android can end the app between any two things it stores
 * or sends (#356): wherever that is, no dose is lost or there twice. Each test ends the app after nothing, one thing, two…
 * of one round with the site, until the round ends by itself.
 */
class SamePersonEndsTest {
    @get:Rule
    val sentLog = SentLog()

    /** [before], then a round that is cut short after every possible number of things, the app opened again, and [then]. */
    private fun atEachEnd(
        anotherSite: Boolean,
        before: suspend NightscoutWorld.() -> Unit,
        then: suspend NightscoutWorld.(String) -> Unit,
    ) {
        var after = 0
        do {
            var ended = false
            world(if (anotherSite) FakeSite() else null) {
                before()
                end.left = after
                later()
                ended = this.ended
                if (ended) reopened() else end.left = null
                then("the app ended after $after")
            }
            after++
        } while (ended)
        assertTrue("the round changed nothing", after > 1)
    }

    /** The next address is typed, and doesn't answer until the round that is cut short. */
    private suspend fun NightscoutWorld.moveSoon(
        to: String = NEXT,
        from: String = FIRST,
    ) {
        silent += to
        move(to, from)
        silent -= to
    }

    /** A new site that has none of the doses, one of them deleted by the site before. */
    @Test
    fun theFirstAnswerOfANewSite() =
        atEachEnd(
            anotherSite = true,
            before = {
                dose(1.0)
                val deleted = dose(8.0)
                dose(3.0)
                later()
                old.delete(deleted.id)
                later()
                assertBoth(old, 1.0, 3.0)
                moveSoon()
            },
        ) { why ->
            repeat(2) {
                assertBoth(new, 1.0, 3.0, 8.0, why = why)
                later()
            }
        }

    /** The clock was a day ahead at the first answer, which settled nothing; the read after it was put right does. */
    @Test
    fun theFirstAnswerWithTheRightClock() =
        atEachEnd(
            anotherSite = true,
            before = {
                dose(1.0)
                val deleted = dose(8.0)
                clock.advance(Duration.ofSeconds(60))
                old.add(2.0, now)
                val deletedHere = dose(5.0)
                dose(3.0)
                later()
                // one dose got there another way, as a document of its own
                new.treatments =
                    old.treatments
                        .filter { it.text("identifier") == deletedHere.id }
                        .map { JsonObject(it + ("_id" to FakeSite.json(new.objectId()))) }
                old.delete(deleted.id)
                later()
                delete(deletedHere)
                measure(new)
                ahead = Duration.ofHours(30)
                move()
                assertEquals(5, state.unsettled.size)
                ahead = Duration.ZERO
            },
        ) { why ->
            repeat(2) {
                assertEquals("on the phone $why", listOf(1.0, 2.0, 3.0, 8.0), amounts())
                assertEquals("on the site $why", listOf(1.0, 3.0, 8.0), new.units())
                later()
            }
        }

    /** What was corrected and deleted at the same site stays so, and what the person did here meanwhile goes there. */
    @Test
    fun theFirstAnswerOfTheSameSite() =
        atEachEnd(
            anotherSite = false,
            before = {
                dose(1.0)
                val corrected = dose(8.0)
                val deleted = dose(5.0)
                val changedHere = dose(6.0)
                val deletedHere = dose(7.0)
                dose(3.0)
                later()
                silent += FIRST
                change(changedHere) { it.copy(amount = 6.5) }
                delete(deletedHere)
                dose(9.0)
                old.correct(corrected.id, "insulin" to 4)
                old.delete(deleted.id)
                moveSoon()
            },
        ) { why ->
            repeat(2) {
                assertBoth(old, 1.0, 3.0, 4.0, 6.5, 9.0, why = why)
                later()
            }
        }

    /** An ordinary read finds a dose deleted on the site. Then an address that has it: it is back, and wasn't deleted there. */
    @Test
    fun aDeletionOnOneSiteIsNeverCarriedToTheNext() =
        atEachEnd(
            anotherSite = true,
            before = {
                dose(1.0)
                val dose = dose(8.0)
                dose(3.0)
                later()
                new.copy(old)
                old.delete(dose.id)
            },
        ) { why ->
            move()
            repeat(2) {
                assertBoth(new, 1.0, 3.0, 8.0, why = why)
                later()
            }
        }

    /**
     * The same doses deleted before Sukrara remembered by whom, on another person's site, and the person's own shows them: they are
     * back, and never taken for the person's deletions.
     */
    @Test
    fun aDeletionNobodyKnowsOfIsNeverSentOn() =
        atEachEnd(
            anotherSite = true,
            before = {
                dose(1.0)
                dose(8.0)
                dose(3.0)
                later()
                measure(new)
                move()
                new.treatments = emptyList()
                later()
                assertEquals(emptyList<Double>(), amounts())
                updated()
                moveSoon(to = FIRST, from = NEXT)
            },
        ) { why ->
            repeat(2) {
                assertBoth(old, 1.0, 3.0, 8.0, why = why)
                later()
            }
        }

    /** The first read after the update, still at the other person's site; then back. */
    @Test
    fun theFirstReadAfterTheUpdate() =
        atEachEnd(
            anotherSite = true,
            before = {
                dose(1.0)
                dose(8.0)
                later()
                measure(new)
                move()
                new.treatments = emptyList()
                later()
                silent += NEXT
                updated()
                silent -= NEXT
            },
        ) { why ->
            move(to = FIRST, from = NEXT)
            repeat(2) {
                assertBoth(old, 1.0, 8.0, why = why)
                later()
            }
        }

    /** What the person changes and deletes here on an ordinary day. */
    @Test
    fun whatThePersonDidHereIsDoneThere() {
        lateinit var changed: Treatment
        atEachEnd(
            anotherSite = false,
            before = {
                changed = dose(8.0)
                val deleted = dose(5.0)
                later()
                silent += FIRST
                change(changed) { it.copy(amount = 6.0) }
                delete(deleted)
                dose(3.0)
                silent -= FIRST
            },
        ) { why ->
            repeat(2) {
                later()
                assertBoth(old, 3.0, 6.0, why = why)
            }
        }
    }

    /** Another app's dose arrives: it is that app's, and never goes to the site as this phone's own. */
    @Test
    fun anotherAppsDoseIsNeverSentAsThisPhones() =
        atEachEnd(
            anotherSite = false,
            before = {
                dose(1.0)
                clock.advance(Duration.ofSeconds(60))
                old.add(2.0, now)
                old.add(3.0, now)
            },
        ) { why ->
            repeat(2) {
                later()
                assertBoth(old, 1.0, 2.0, 3.0, why = why)
            }
        }

    /** The app of a dose kept from the address before sends it to the next one too, under another id: it counts once. */
    @Test
    fun aKeptDoseThatArrivesAgainCountsOnce() =
        atEachEnd(
            anotherSite = true,
            before = {
                dose(1.0)
                val at = now.minusSeconds(30)
                old.add(2.0, at)
                later()
                measure(new)
                move()
                assertEquals(listOf(1.0, 2.0), amounts())
                new.add(2.0, at)
            },
        ) { why ->
            repeat(2) {
                later()
                assertBoth(new, 1.0, 2.0, why = why)
            }
        }
}

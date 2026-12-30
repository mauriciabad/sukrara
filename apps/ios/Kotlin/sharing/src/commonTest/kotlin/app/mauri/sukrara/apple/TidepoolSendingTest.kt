// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.apple.MadeUpIPhone.Companion.id
import app.mauri.sukrara.core.model.TreatmentKind
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The iPhone's sending to Tidepool over Android's uploader: what the account has in the end, and what it never gets. */
class TidepoolSendingTest {
    private val place = MadeUpTidepool()
    private val phone = MadeUpIPhone()
    private var now: TidepoolNow? = null
    private var sending = make()

    private fun make() = TidepoolSending(place, phone.files, phone.secrets, phone, MadeUpTidepool.BASE, "1.0", { println(it) }, { now = it }, phone)

    @Test
    fun aReadingEveryFiveMinutesOnceAlsoOverRestarts() =
        run {
            on()
            repeat(3) {
                phone.reads(OWN, 25)
                look()
                restart()
            }
            val slots = phone.readings.getValue(OWN).keys.map { it / 300 }.toSet()
            assertEquals(slots.size, place.of("cbg").size)
            assertEquals(place.sent.size, place.sent.toSet().size)
            assertEquals(1, place.records.size)
            assertEquals(UploadState.Sent, now?.state)
            assertEquals("alex@example.org", now?.email)
        }

    @Test
    fun thePasswordGoesOutOnceAndIsntKept() =
        run {
            own()
            assertEquals(UploadAnswer.WrongPassword, asked { sending.signIn("alex@example.org", "wrong", it) })
            assertFalse(now!!.isSignedIn)
            on()
            restart()
            phone.reads(OWN, 10)
            look()
            assertEquals(listOf("wrong", "secret"), place.passwords)
            assertFalse((phone.chain.values + phone.disk.values).any { "secret" in it })
            // who it is stands in the Keychain only
            assertFalse(phone.disk.values.any { "example.org" in it })
        }

    /** Whoever hears *done* sees it too: no page asks again to sign in. */
    @Test
    fun theStateIsThereBeforeTheAnswer() =
        run {
            own()
            repeat(20) {
                val seen = mutableListOf<Boolean?>()
                asked { a -> sending.signIn("alex@example.org", "secret") { seen += now?.isSignedIn; a(it) } }
                asked { a -> sending.turn(true) { seen += now?.isOn; a(it) } }
                asked { a -> sending.turn(false) { seen += now?.isOn; a(it) } }
                asked { a -> sending.signOut { seen += now?.isSignedIn; a(it) } }
                assertEquals(listOf<Boolean?>(true, true, false, false), seen)
            }
        }

    @Test
    fun entriesAndNotesFollowTheirChanges() =
        run {
            on()
            phone.logs(OWN, id(1), TreatmentKind.RapidInsulin, 4.5)
            phone.logs(OWN, id(2), TreatmentKind.Carbs, 30.0)
            phone.logs(OWN, id(3), TreatmentKind.Note, 0.0, "a long walk")
            look()
            assertEquals(1, place.of("insulin").size)
            assertEquals(1, place.of("food").size)
            assertEquals(listOf("a long walk"), place.notes.values.toList())
            restart()
            phone.time += 60
            phone.logs(OWN, id(1), TreatmentKind.RapidInsulin, 4.5, deleted = true)
            phone.logs(OWN, id(3), TreatmentKind.Note, 0.0, "a long walk", deleted = true)
            look()
            assertEquals(0, place.of("insulin").size)
            assertTrue(place.notes.isEmpty())
        }

    /** A follower's own choice, in a record of its own: never mixed with one's own glucose. */
    @Test
    fun aFollowedPersonOnlyOnceItIsChosen() =
        run {
            on()
            val had = place.data.size
            sending.history(THEIRS, false, "sukrara", "relay")
            phone.reads(THEIRS, 30)
            look()
            assertEquals(UploadState.Off, now?.state)
            assertEquals(had, place.data.size)
            choose(followed = true)
            look()
            assertEquals(2, place.records.size)
            assertEquals(phone.readings.getValue(THEIRS).keys.map { it / 300 }.toSet().size, place.data.size - had)
        }

    /** It was turned on for one person, into that one's account: the next one who is followed never goes there, until it is chosen for them. */
    @Test
    fun theChoiceIsForThePersonItWasMadeFor() =
        run {
            on()
            sending.history(THEIRS, false, "sukrara", "relay")
            phone.reads(THEIRS, 30)
            choose(followed = true)
            look()
            val had = place.data.size
            sending.history("bert", false, "sukrara", "relay")
            phone.reads("bert", 30)
            phone.logs("bert", id(1), TreatmentKind.Carbs, 10.0)
            look()
            assertEquals(listOf(false, UploadState.Off, had), listOf(now?.followed, now?.state, place.data.size))
            // another choice made meanwhile, and a restart, leave it as it is
            choose(followed = false, fromSource = true)
            sending = make()
            sending.history("bert", false, "sukrara", "relay")
            look()
            assertEquals(had, place.data.size)

            // back with the first one it goes on
            sending.history(THEIRS, false, "sukrara", "relay")
            look()
            assertEquals(true, now?.followed)
            sending.history("bert", false, "sukrara", "relay")
            choose(followed = true)
            look()
            assertTrue(place.data.size > had)
        }

    /** What a site or a pump's service gave may be there already. */
    @Test
    fun fromAnotherServiceOnlyWhenChosen() =
        run {
            on()
            val had = place.data.size
            sending.history("ns", true, "nightscout", "nightscout")
            phone.reads("ns", 30)
            phone.logs("ns", id(1), TreatmentKind.Carbs, 10.0, via = "nightscout")
            look()
            assertEquals(had, place.data.size)
            choose(fromSource = true)
            look()
            assertTrue(place.data.size > had && place.of("food").size == 1)
        }

    /** Another source of the same person has another history here; on Android it is one, and what waits in it isn't forgotten. */
    @Test
    fun whatWaitedOfTheSourceBeforeGoesUpToo() =
        run {
            on()
            place.isThere = false
            phone.reads(OWN, 60)
            phone.logs(OWN, id(1), TreatmentKind.Carbs, 30.0)
            look()
            val own = phone.before(OWN)
            sending.history("ns", true, "nightscout", "nightscout", listOf(own))
            phone.reads("ns", 30)
            phone.logs("ns", id(2), TreatmentKind.Carbs, 10.0, via = "nightscout")
            place.isThere = true
            // a try that failed waits a while for the next
            phone.time += 7200
            look()
            assertEquals(phone.readings.getValue(OWN).keys.map { it / 300 }.toSet().size, place.of("cbg").size)
            assertEquals(1, place.of("food").size)
            // the site's own way there is still asked for, now that something else is read
            sending.history("llu", true, "libreLinkUp", "librelinkup", listOf(own, phone.before("ns", "nightscout", "nightscout", "https://ns.example.org")))
            phone.time += 1800
            look()
            assertEquals(1, place.of("food").size)
            choose(fromSource = true)
            phone.time += 1800
            look()
            assertEquals(2, place.of("food").size)
            assertEquals((phone.readings.getValue(OWN).keys + phone.readings.getValue("ns").keys).map { it / 300 }.toSet().size, place.of("cbg").size)
            assertEquals(1, place.records.size)
        }

    /** One's own never lands among a followed person's, whatever is said with their history. */
    @Test
    fun nothingOfOnesOwnGoesWithTheirs() =
        run {
            on()
            place.isThere = false
            phone.reads(OWN, 30)
            look()
            place.isThere = true
            sending.history(THEIRS, false, "sukrara", "relay", listOf(phone.before(OWN)))
            choose(followed = true)
            phone.reads(THEIRS, 30)
            val had = place.data.size
            phone.time += 7200
            look()
            assertEquals(phone.readings.getValue(THEIRS).keys.map { it / 300 }.toSet().size, place.data.size - had)
        }

    @Test
    fun aPensEntryWaitsUntilItsReadIsOver() =
        run {
            on()
            phone.held += id(1)
            phone.logs(OWN, id(1), TreatmentKind.RapidInsulin, 4.5)
            look()
            assertEquals(0, place.of("insulin").size)
            phone.held.clear()
            look()
            assertEquals(1, place.of("insulin").size)
        }

    @Test
    fun aSessionThatTidepoolEndsIsAskedForAgain() =
        run {
            on()
            place.ends()
            phone.reads(OWN, 130)
            look()
            assertEquals(UploadState.SignInAgain, now?.state)
            assertFalse(now!!.isSignedIn)
            assertEquals("alex@example.org", now?.email)
            assertTrue(now!!.behind > 0)
            place.isOpen = true
            assertEquals(UploadAnswer.Done, signIn())
            look()
            assertEquals(phone.readings.getValue(OWN).keys.map { it / 300 }.toSet().size, place.of("cbg").size)
        }

    @Test
    fun offlineItWaitsAndMissesNothing() =
        run {
            on()
            place.isThere = false
            repeat(3) {
                phone.reads(OWN, 60)
                look()
            }
            assertEquals(UploadTrouble.Busy, now?.trouble)
            assertTrue(now!!.behind > 0)
            restart()
            place.isThere = true
            phone.reads(OWN, 70)
            look()
            assertEquals(phone.readings.getValue(OWN).keys.map { it / 300 }.toSet().size, place.of("cbg").size)
            assertEquals(1, place.records.size)
        }

    @Test
    fun signedOutNothingGoes() =
        run {
            on()
            asked { sending.signOut(it) }
            assertFalse("tidepool" in phone.chain)
            val had = place.asked
            phone.reads(OWN, 20)
            look()
            assertEquals(had, place.asked)
            assertEquals(UploadState.SignIn, now?.state)
        }

    private fun own() = sending.history(OWN, true, "sensor", "libre3")

    private suspend fun signIn() = asked { sending.signIn("alex@example.org", "secret", it) }

    private suspend fun choose(followed: Boolean = false, fromSource: Boolean = false) =
        asked { sending.choose(TidepoolChoice(true, true, followed, fromSource, true, true), it) }

    private suspend fun on() {
        own()
        phone.reads(OWN, 30)
        assertEquals(UploadAnswer.Done, signIn())
        asked { sending.turn(true, it) }
        look()
        assertTrue(place.data.isNotEmpty())
    }

    private suspend fun look() = over { sending.look(phone.time, it) }

    private suspend fun restart() {
        look()
        sending = make()
        own()
        look()
    }

    private fun run(what: suspend () -> Unit) = runBlocking { withTimeout(60_000) { what() } }

    private companion object {
        const val OWN = "own"
        const val THEIRS = "theirs"
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.apple.MadeUpIPhone.Companion.id
import app.mauri.sukrara.apple.MadeUpNightscout.Companion.BASE
import app.mauri.sukrara.apple.MadeUpNightscout.Companion.TOKEN
import app.mauri.sukrara.core.model.TreatmentKind
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The iPhone's sending to a Nightscout site over Android's uploader: what the site has in the end, and what it is never asked. */
class NightscoutSendingTest {
    private val site = MadeUpNightscout()
    private val phone = MadeUpIPhone()
    private var now: NightscoutNow? = null
    private var sending = make()

    private fun make() = NightscoutSending(site, phone.files, phone.secrets, phone, { println(it) }, { now = it }, phone)

    @Test
    fun nothingLeavesUntilASiteIsConnected() =
        run {
            own()
            phone.reads(OWN, 30)
            look()
            assertEquals(0, site.asked)
            assertEquals(UploadState.Off, now?.state)
            assertEquals(UploadAnswer.WrongPassword, connect("nobody-0123456789abcdef"))
            assertFalse("nightscout" in phone.chain, "a refused token isn't kept")
            assertEquals("", now?.site)
            assertEquals(0, site.sent.size)
        }

    @Test
    fun everyMinuteGoesUpOnceAlsoOverRestarts() =
        run {
            own()
            // the days before, too
            phone.reads(OWN, 300)
            assertEquals(UploadAnswer.Done, connect())
            look()
            repeat(3) {
                phone.reads(OWN, 20)
                look()
                restart()
            }
            assertEquals(phone.readings.getValue(OWN).keys.map { it / 60 }, site.minutes())
            assertEquals(site.sent.size, site.sent.toSet().size)
            assertEquals(UploadState.Sent, now?.state)
            // the arrow is the one the card shows
            assertEquals("FortyFiveUp", site.entries.values.last()["direction"]?.jsonPrimitive?.content)
            assertTrue(site.entries.values.all { it.toString().contains("Sukrara-") })
        }

    @Test
    fun whatTheSiteMissedWhileItWasAwayFollows() =
        run {
            on()
            site.isThere = false
            repeat(4) {
                phone.reads(OWN, 60)
                look()
            }
            assertEquals(UploadState.Failing, now?.state)
            assertTrue(now!!.behind > 0, "home says it after hours")
            restart()
            site.isThere = true
            phone.reads(OWN, 20)
            look()
            assertEquals(phone.readings.getValue(OWN).size, site.entries.size)
            assertEquals(0, now?.behind)
        }

    @Test
    fun entriesFollowTheirChanges() =
        run {
            on()
            phone.logs(OWN, id(1), TreatmentKind.RapidInsulin, 4.5)
            phone.logs(OWN, id(2), TreatmentKind.Carbs, 30.0, "pasta")
            phone.logs(OWN, id(3), TreatmentKind.LongInsulin, 18.0)
            look()
            assertEquals(setOf(id(1), id(2), id(3)), site.treatments.keys)
            assertEquals("4.5", site.treatments.getValue(id(1))["insulin"]?.jsonPrimitive?.content)
            // counted as a bolus it would lie about the active insulin
            assertFalse("insulin" in site.treatments.getValue(id(3)))
            phone.time += 60
            phone.logs(OWN, id(2), TreatmentKind.Carbs, 40.0, "pasta")
            phone.logs(OWN, id(1), TreatmentKind.RapidInsulin, 4.5, deleted = true)
            look()
            assertEquals(setOf(id(2), id(3)), site.treatments.keys)
            assertEquals("40.0", site.treatments.getValue(id(2))["carbs"]?.jsonPrimitive?.content)
        }

    /** #402: the site is asked first, and what is open by then may be another person's. */
    @Test
    fun nobodyElsesGlucoseGoesUp() =
        run {
            on()
            val had = site.entries.size
            phone.reads(OWN, 10)
            phone.reads(THEIRS, 10)
            phone.asked = { sending.history(THEIRS, false, "sukrara", "relay", null) }
            look()
            look()
            phone.asked = {}
            assertEquals(UploadState.Off, now?.state)
            restart(false)
            sending.history(THEIRS, false, "libreLinkUp", "librelinkup", null)
            phone.reads(THEIRS, 10)
            look()
            assertTrue(site.entries.size <= had + 10 && site.minutes().all { it * 60 in phone.readings.getValue(OWN).keys || it in phone.readings.getValue(OWN).keys.map { t -> t / 60 } })
            // one's own again
            own()
            look()
            assertEquals(phone.readings.getValue(OWN).size, site.entries.size)
        }

    @Test
    fun theSiteTheGlucoseComesFromGetsNothingBack() =
        run {
            on()
            val had = site.sent.size
            sending.history("ns", true, "nightscout", "nightscout", "$BASE/")
            phone.reads("ns", 10)
            phone.logs("ns", id(1), TreatmentKind.Carbs, 10.0)
            look()
            assertEquals(UploadState.SameAsSource, now?.state)
            assertEquals(had, site.sent.size)
            assertTrue(site.treatments.isEmpty())
        }

    @Test
    fun aTokenThatIsTakenAwayIsAskedForAgain() =
        run {
            on()
            site.takes = false
            phone.reads(OWN, 130)
            look()
            assertEquals(UploadState.SignInAgain, now?.state)
            assertTrue(now!!.behind > 0)
            val asked = site.asked
            phone.reads(OWN, 1)
            look()
            assertEquals(asked, site.asked, "a refused token isn't tried again")
            site.takes = true
            assertEquals(UploadAnswer.Done, connect())
            look()
            assertEquals(phone.readings.getValue(OWN).size, site.entries.size)
        }

    @Test
    fun besideAnotherAppItWaitsForAWord() =
        run {
            own()
            phone.reads(OWN, 30)
            site.others[phone.time * 1000 - 60_000] = "xDrip-DexbridgeWixel"
            assertEquals(UploadAnswer.Done, connect())
            look()
            assertEquals(UploadState.OtherDevice, now?.state)
            assertEquals("xDrip-DexbridgeWixel", now?.other)
            assertEquals(0, site.sent.size)
            asked { sending.goOnBeside(it) }
            look()
            assertTrue(site.sent.size > 20)
        }

    @Test
    fun removedItForgetsTheToken() =
        run {
            on()
            sending.sensor("0PHV0Y5AN", phone.time - 3600, phone.time + 86_400)
            look()
            assertTrue(site.treatments.values.any { it.toString().contains("Sensor Start") })
            assertEquals(UploadAnswer.Done, asked { sending.remove(it) })
            assertFalse("nightscout" in phone.chain)
            assertEquals(UploadState.Off, now?.state)
            assertEquals("", now?.site)
            assertFalse(phone.disk.values.any { TOKEN in it }, "never in a file")
        }

    @Test
    fun onlyWhatIsChosenGoes() =
        run {
            on()
            asked { sending.choose(glucose = false, treatments = false, sensor = false, battery = true, it) }
            val had = site.sent.size
            phone.reads(OWN, 40)
            phone.logs(OWN, id(1), TreatmentKind.Carbs, 10.0)
            over { sending.look(phone.time, 64, false, it) }
            assertEquals(had, site.sent.size)
            assertTrue(site.treatments.isEmpty())
            assertTrue(site.battery.single().toString().contains("\"battery\":64"))
        }

    @Test
    fun anAddressThatIsntOne() =
        run {
            own()
            for (bad in listOf("", "not an address", "http://ns.example.org", "https://user:pass@ns.example.org")) {
                assertEquals(UploadAnswer.NotThere, asked { sending.connect(bad, TOKEN, true, it) }, bad)
            }
            assertEquals(0, site.asked)
        }

    private fun own() = sending.history(OWN, true, "sensor", "libre3", null)

    private suspend fun connect(token: String = TOKEN) = asked { sending.connect("$BASE/", token, true, it) }

    private suspend fun on() {
        own()
        phone.reads(OWN, 30)
        assertEquals(UploadAnswer.Done, connect())
        look()
        assertTrue(site.sent.isNotEmpty())
    }

    private suspend fun look() = over { sending.look(phone.time, -1, false, it) }

    /** iOS ended the app and starts it again. */
    private suspend fun restart(isOwn: Boolean = true) {
        look()
        sending = make()
        if (isOwn) own()
        look()
    }

    private fun run(what: suspend () -> Unit) = runBlocking { withTimeout(60_000) { what() } }

    private companion object {
        const val OWN = "own"
        const val THEIRS = "theirs"
    }
}

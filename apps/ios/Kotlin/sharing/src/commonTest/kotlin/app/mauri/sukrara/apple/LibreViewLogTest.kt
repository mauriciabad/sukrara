// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.apple.MadeUpLibreView.Companion.LIBRE3
import app.mauri.sukrara.apple.MadeUpLibreView.Companion.LIBRELINK
import app.mauri.sukrara.apple.MadeUpPhone.Companion.ACCOUNT
import app.mauri.sukrara.core.model.TreatmentKind
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Insulin, carbs and notes on their way to LibreView, also beside the Libre app: what a doctor would see, and what the Libre app never notices. */
class LibreViewLogTest {
    private val site = MadeUpLibreView()
    private val phone = MadeUpPhone(site)

    @Test
    fun theLogFollowsItsChangesAndNothingGoesTwice() =
        run {
            on()
            phone.logs(1, TreatmentKind.RapidInsulin, 4.5)
            phone.logs(2, TreatmentKind.Carbs, 30.0, "pasta")
            phone.logs(3, TreatmentKind.LongInsulin, 18.0)
            assertEquals(3, site.log(LIBRE3).count { it != "pasta" }, "${site.log}")
            assertTrue("RapidActing 4.5" in site.log(LIBRE3) && "pasta" in site.log(LIBRE3))
            val sent = site.logged.size
            phone.restart()
            phone.minutes(20)
            assertEquals(sent, site.logged.size, "a restart sends nothing again")
            phone.logs(1, TreatmentKind.RapidInsulin, 5.0)
            phone.logs(2, TreatmentKind.Carbs, 30.0, "pasta", deleted = true)
            assertEquals(setOf("RapidActing 5.0", "LongActing 18.0"), site.log(LIBRE3).toSet())
            assertEquals(0, site.lost)
            assertEquals(site.logged.size, site.logged.toSet().size)
        }

    @Test
    fun onlyWhatIsLoggedHereFromTheSwitchOn() =
        run {
            phone.sensor(ONE, age = 3000)
            phone.signIn()
            phone.logs(1, TreatmentKind.RapidInsulin, 1.0)
            phone.time += 60
            phone.turn(true)
            // a site and a pump have theirs in their own place already
            phone.logs(2, TreatmentKind.RapidInsulin, 2.0, via = "nightscout")
            phone.logs(3, TreatmentKind.RapidInsulin, 3.0, via = "carelink")
            phone.logs(4, TreatmentKind.RapidInsulin, 4.0)
            assertEquals(listOf("RapidActing 4.0"), site.log(LIBRE3))
        }

    @Test
    fun whatWasLoggedWithoutInternetFollows() =
        run {
            on()
            site.isThere = false
            phone.logs(1, TreatmentKind.RapidInsulin, 4.5)
            phone.restart()
            site.isThere = true
            phone.minutes(20)
            assertEquals(listOf("RapidActing 4.5"), site.log(LIBRE3))
        }

    @Test
    fun aPensDoseWaitsUntilItsReadIsOver() =
        run {
            on()
            phone.own.held += MadeUpIPhone.id(1)
            phone.logs(1, TreatmentKind.RapidInsulin, 4.5)
            phone.minutes(10)
            assertEquals(0, site.log.size)
            phone.own.held.clear()
            phone.minutes(10)
            assertEquals(listOf("RapidActing 4.5"), site.log(LIBRE3))
        }

    @Test
    fun refusedTreatmentsHoldUpNoGlucose() =
        run {
            on()
            site.refusesTreatments = true
            phone.logs(1, TreatmentKind.RapidInsulin, 4.5)
            phone.minutes(60)
            assertTrue(site.rows.size > 5, "${site.rows.size}")
            assertEquals(true, phone.now?.refusesTreatments)
            assertEquals(UploadState.Sent, phone.now?.state)
            site.refusesTreatments = false
            // a change is what sends again
            phone.logs(2, TreatmentKind.Carbs, 20.0)
            assertEquals(2, site.log(LIBRE3).size)
            assertEquals(false, phone.now?.refusesTreatments)
        }

    @Test
    fun eachPartIsChosenByItself() =
        run {
            on()
            phone.logs(1, TreatmentKind.RapidInsulin, 4.5)
            phone.choose(glucose = false, treatments = true)
            val rows = site.rows.size
            phone.minutes(30)
            phone.logs(2, TreatmentKind.RapidInsulin, 2.0)
            assertEquals(rows, site.rows.size)
            assertEquals(2, site.log(LIBRE3).size)
            phone.choose(glucose = true, treatments = false)
            phone.minutes(30)
            phone.logs(3, TreatmentKind.RapidInsulin, 3.0)
            // what LibreView has already is still put right
            phone.logs(1, TreatmentKind.RapidInsulin, 4.5, deleted = true)
            assertEquals(listOf("RapidActing 2.0"), site.log(LIBRE3))
            assertTrue(site.rows.size > rows)
        }

    @Test
    fun besideTheLibreAppOnlyTheLogGoesAsTheOtherApp() =
        run {
            theLibreApp()
            phone.logs(1, TreatmentKind.RapidInsulin, 4.5, history = ACCOUNT)
            phone.libreApp(60)
            assertEquals(listOf("RapidActing 4.5"), site.log(LIBRELINK))
            assertEquals("FreeStyle LibreLink", phone.now?.beside)
            assertEquals(UploadState.Sent, phone.now?.state)
            theLibreAppGoesOn()
        }

    @Test
    fun besideLibreLinkItGoesAsTheLibre3App() =
        run {
            theLibreApp(type = 40066, app = LIBRELINK)
            phone.logs(1, TreatmentKind.Carbs, 20.0, history = ACCOUNT)
            phone.libreApp(30, type = 40066)
            assertEquals(1, site.log(LIBRE3).size)
            assertEquals(0, site.starts)
            theLibreAppGoesOn(LIBRELINK)
        }

    @Test
    fun aLibreAppThatIsNotKnownIsLeftAlone() =
        run {
            site.active = THEIRS
            site.token = "theirs"
            for (type in listOf(0, 40069)) {
                phone.libreApp(2, type)
                assertEquals(UploadAnswer.NoAnswer, phone.signIn())
                // nobody is signed in, so there is nothing to take over with
                assertEquals(UploadAnswer.WrongPassword, phone.takeOver())
            }
            assertEquals(0, site.askedForTokens)
            phone.libreApp(1)
            assertEquals(UploadAnswer.Done, phone.signIn())
            phone.turn(true)
            // another phone has the sensor now, with an app that nobody has tried
            phone.libreApp(1, 40069)
            phone.awaitState(UploadState.LibreAppUnknown)
            assertEquals(UploadState.LibreAppUnknown, phone.now?.state)
            phone.logs(1, TreatmentKind.RapidInsulin, 4.5, history = ACCOUNT)
            assertEquals(0, site.log.size)
            theLibreAppGoesOn()
        }

    @Test
    fun beforeItIsKnownWhoseNobodySignsIn() =
        run {
            site.active = THEIRS
            assertEquals(UploadAnswer.NoAnswer, phone.signIn())
            assertEquals(UploadAnswer.NoAnswer, phone.takeOver())
            assertEquals(0, site.asked)
        }

    @Test
    fun itStopsWhenTheLibreAppStops() =
        run {
            theLibreApp()
            phone.libreApp(12, uploads = false)
            assertEquals(UploadState.LibreAppStopped, phone.now?.state)
            phone.logs(1, TreatmentKind.RapidInsulin, 4.5, history = ACCOUNT)
            assertEquals(0, site.log.size)
            // not after a restart either
            phone.restart(again = false)
            phone.libreApp(5, uploads = false)
            assertEquals(UploadState.LibreAppStopped, phone.now?.state)
            assertEquals(0, site.log.size)
            phone.libreApp(5)
            phone.sendAgain()
            phone.libreApp(5)
            assertEquals(listOf("RapidActing 4.5"), site.log(LIBRELINK))
        }

    @Test
    fun takingTheSensorFromTheLibreAppAsksAndLeavesTheLogWhereItIs() =
        run {
            theLibreApp()
            phone.logs(1, TreatmentKind.RapidInsulin, 4.5, history = ACCOUNT)
            phone.sensor(ONE, age = 3000)
            phone.minutes(30)
            assertEquals(UploadState.OtherDevice, phone.now?.state)
            assertEquals(THEIRS, site.active)
            assertEquals(0, site.rows.size)
            assertEquals(UploadAnswer.Done, phone.takeOver())
            phone.minutes(30)
            assertTrue(site.rows.isNotEmpty() && site.times().all { it > phone.since - UNTOLD - 300 })
            assertEquals(listOf("RapidActing 4.5"), site.log(LIBRELINK))
            assertEquals(1, site.logged.size)
            phone.logs(2, TreatmentKind.RapidInsulin, 2.0)
            assertEquals(listOf("RapidActing 2.0"), site.log(LIBRE3))
        }

    @Test
    fun anotherPersonsLogGoesNowhere() =
        run {
            on()
            site.isThere = false
            phone.logs(1, TreatmentKind.RapidInsulin, 4.5)
            phone.sending.noSensor(another = true)
            site.isThere = true
            phone.logs(2, TreatmentKind.RapidInsulin, 9.0, history = ACCOUNT)
            phone.logs(3, TreatmentKind.RapidInsulin, 8.0)
            assertEquals(0, site.log.size)
        }

    /** The same person's glucose from somewhere else: what was logged and still waits stays here, and so does what comes. */
    @Test
    fun withAnotherSourceTheLogStaysHere() =
        run {
            on()
            site.isThere = false
            phone.logs(1, TreatmentKind.RapidInsulin, 4.5)
            phone.sending.noSensor(another = false)
            site.isThere = true
            phone.logs(2, TreatmentKind.RapidInsulin, 8.0)
            assertEquals(0, site.log.size)
        }

    /** The Libre app has the sensor and uploads it; its person has the treatments sent beside it. */
    private suspend fun theLibreApp(type: Int = 40068, app: String = LIBRE3) {
        site.apps.getValue(app).active = THEIRS
        site.apps.getValue(app).token = "theirs"
        phone.libreApp(3, type)
        assertEquals(UploadAnswer.Done, phone.signIn())
        phone.turn(true)
    }

    /** Its session is the one it had, and no glucose came from here. */
    private fun theLibreAppGoesOn(app: String = LIBRE3) {
        assertEquals(THEIRS, site.apps.getValue(app).active)
        assertEquals("theirs", site.apps.getValue(app).token)
        assertEquals(0, site.rows.size)
        assertFalse(site.log.keys.any { it.first == app })
    }

    private suspend fun on() {
        phone.sensor(ONE, age = 3000)
        assertEquals(UploadAnswer.Done, phone.signIn())
        phone.turn(true)
    }

    private fun run(what: suspend () -> Unit) = runBlocking { withTimeout(120_000) { what() } }

    private companion object {
        const val ONE = "0PHV0Y5AN"
        const val THEIRS = "the Libre app"
        const val UNTOLD = 16 * 60
    }
}

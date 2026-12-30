// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The iPhone's sending over Android's uploader, against [MadeUpLibreView]: what a doctor would see. */
class LibreViewSendingTest {
    private val site = MadeUpLibreView()
    private val phone = MadeUpPhone(site)

    @Test
    fun nothingLeavesUntilItIsTurnedOn() =
        run {
            phone.sensor(ONE, age = 3000)
            phone.minutes(30)
            assertEquals(0, site.asked)
            assertEquals(UploadState.Off, phone.now?.state)
            assertEquals(UploadAnswer.Done, phone.signIn())
            phone.minutes(30)
            assertEquals(0, site.rows.size)
        }

    @Test
    fun itGoesUpFromTheSwitchOnAndEarlierOnlyWhenAsked() =
        run {
            phone.sensor(ONE, age = 3000)
            phone.minutes(120)
            // read with the upload off, so it is only in the sensor after a restart
            phone.restart()
            phone.signIn()
            phone.turn(true)
            val on = phone.time
            phone.minutes(60)
            assertTrue(site.rows.isNotEmpty() && site.times().all { it >= on })
            assertEquals(phone.since, phone.now?.earlier)
            phone.sendEarlier()
            // what isn't held the sensor is asked for, from the scan on
            phone.minutes(1)
            phone.answer(assertNotNull(phone.lacks))
            phone.minutes(10)
            assertTrue(site.times().min() in phone.since - UNTOLD..phone.since)
            assertWhole()
            assertEquals(0, phone.now?.earlier)
        }

    @Test
    fun daysOfflineWithRestartsLeaveNoHole() =
        run {
            on()
            site.isThere = false
            repeat(3) {
                phone.minutes(16 * 60)
                phone.restart()
            }
            phone.minutes(1)
            assertEquals(UploadTrouble.Offline, phone.now?.trouble)
            assertEquals(UploadState.Behind, phone.now?.state)
            site.isThere = true
            phone.minutes(20)
            assertEquals(UploadState.Sent, phone.now?.state)
            assertTrue(site.rows.size > 570, "${site.rows.size}")
            assertWhole()
            assertEquals(1, site.starts)
        }

    @Test
    fun aSensorsLastValuesGoUpAfterTheNextOne() =
        run {
            on()
            phone.minutes(60)
            site.isThere = false
            phone.minutes(300)
            phone.sensor(TWO, age = 60)
            phone.minutes(120)
            phone.restart()
            phone.minutes(60)
            site.isThere = true
            phone.minutes(30)
            val rows = site.rows.keys.groupBy { it.second shr 19 }.values.map { it.size }
            assertEquals(2, rows.size)
            assertTrue(rows.max() > 65 && rows.min() > 25, "$rows")
            assertWhole()
        }

    @Test
    fun whatAnotherPhoneMeasuredNeverGoesUp() =
        run {
            phone.sensor(ONE, age = 5000)
            phone.signIn()
            phone.turn(true)
            // the sensor sends its last day at the first connection
            phone.answer(5000 - 1440)
            phone.minutes(60)
            phone.sendEarlier()
            phone.minutes(10)
            assertTrue(site.rows.isNotEmpty() && site.times().all { it > phone.since - UNTOLD })
        }

    @Test
    fun scanningItsOwnSensorAgainLosesNothing() =
        run {
            on()
            phone.minutes(60)
            // out of reach for five hours, then scanned to mend it
            phone.passes(300)
            phone.scansAgain()
            phone.minutes(1)
            phone.answer(assertNotNull(phone.lacks))
            phone.minutes(30)
            assertTrue(site.rows.size > 70, "${site.rows.size}")
            assertWhole()
        }

    @Test
    fun whatAndroidReadAndSentBetweenIsNotSentAgain() =
        run {
            on()
            phone.minutes(60)
            val left = phone.time
            // Android has the sensor for five hours and uploads as its own device
            phone.passes(300)
            val back = phone.time
            site.active = "Android"
            site.token = "theirs"
            phone.scansAgain()
            phone.answer(3360 - 1440)
            phone.minutes(20)
            assertEquals(UploadState.OtherDevice, phone.now?.state)
            assertEquals(UploadAnswer.Done, phone.takeOver())
            phone.lacks = null
            phone.minutes(30)
            assertNull(phone.lacks)
            assertTrue(site.times().none { it > left - UNTOLD && it <= back - UNTOLD }, "sent again")
            assertTrue(site.times().any { it > back - UNTOLD && it <= back - UNTOLD + 300 }, "a hole after the scan")
            assertEquals(phone.firstScan, phone.now?.earlier)
        }

    @Test
    fun theSameValueFromTwoPhonesIsOneRow() =
        run {
            val began = phone.time
            on()
            phone.minutes(120)
            val before = site.rows.size
            // a second iPhone of the same account, or this one after Sukrara was deleted, has all of it again
            val other = MadeUpPhone(site, began)
            other.sensor(ONE, age = 3000)
            assertEquals(UploadAnswer.Done, other.signIn())
            other.turn(true)
            other.minutes(120)
            assertTrue(before > 15 && site.sent.size >= 2 * before, "$before ${site.sent.size}")
            assertEquals(before, site.rows.size)
        }

    @Test
    fun anotherDeviceIsOnlyTakenOverWhenAsked() =
        run {
            site.active = "the Libre app"
            phone.sensor(ONE, age = 3000)
            assertEquals(UploadAnswer.OtherDevice, phone.signIn())
            phone.turn(true)
            phone.minutes(60)
            assertEquals(UploadState.OtherDevice, phone.now?.state)
            assertEquals("the Libre app", site.active)
            assertEquals(0, site.rows.size)
            assertEquals(UploadAnswer.Done, phone.takeOver())
            phone.minutes(30)
            assertTrue(site.rows.isNotEmpty())
            assertWhole()
            // the other one took it back: this one stops and says so, it never fights
            site.active = "the Libre app"
            site.token = "theirs"
            phone.minutes(60)
            assertEquals(UploadState.OtherDevice, phone.now?.state)
            assertEquals("the Libre app", site.active)
        }

    @Test
    fun aRefusedPasswordIsNotKept() =
        run {
            phone.sensor(ONE, age = 3000)
            assertEquals(UploadAnswer.WrongPassword, phone.signIn("mistyped"))
            assertEquals("", phone.now?.email)
            assertFalse(phone.secrets.values.any { "mistyped" in it })
            on()
            site.password = "changed"
            site.token = "another"
            phone.minutes(20)
            assertEquals(UploadState.SignInAgain, phone.now?.state)
            assertEquals("somebody@example.com", phone.now?.email)
            assertFalse(phone.secrets.values.any { "\"secret\"" in it })
        }

    @Test
    fun anotherPersonsGlucoseTakesNothingAlong() =
        run {
            on()
            site.isThere = false
            phone.minutes(120)
            phone.sending.noSensor(another = true)
            phone.restart(again = false)
            site.isThere = true
            phone.look()
            assertEquals(0, site.rows.size)
            // back to the own sensor: what it told until then stays where it is, but for the newest value
            phone.sensor(ONE, age = 3120)
            phone.minutes(30)
            assertTrue(site.rows.isNotEmpty() && site.times().all { it > phone.since - UNTOLD - 300 })
        }

    @Test
    fun whatTheSensorHasNotIsAskedForOnce() =
        run {
            on()
            phone.minutes(60)
            phone.skips = true
            phone.minutes(30)
            phone.skips = false
            phone.minutes(60)
            phone.sending.resent(assertNotNull(phone.lacks))
            phone.look()
            phone.lacks = null
            phone.minutes(30)
            assertNull(phone.lacks)
            // not after the next start either
            phone.restart()
            phone.minutes(30)
            assertNull(phone.lacks)
        }

    @Test
    fun aDiskThatRefusesSendsNothingTwice() =
        run {
            on()
            phone.refuses = true
            phone.minutes(60)
            assertTrue(site.rows.isNotEmpty())
            assertWhole()
            assertEquals(site.sent.distinct().size, site.sent.size)
        }

    /** Every 5-minute value of each sensor is there, from its first row to its last. */
    private fun assertWhole() =
        site.rows.keys.groupBy { it.second shr 19 }.values.forEach { rows ->
            val minutes = rows.map { it.second and 0x7FFFF }.sorted()
            assertEquals((minutes.first()..minutes.last() step 5).toList(), minutes)
        }

    private suspend fun on() {
        phone.sensor(ONE, age = 3000)
        assertEquals(UploadAnswer.Done, phone.signIn())
        phone.turn(true)
    }

    private fun run(what: suspend () -> Unit) = runBlocking { withTimeout(120_000) { what() } }

    private companion object {
        const val ONE = "0PHV0Y5AN"
        const val TWO = "0PHV0Y5AC"

        /** A sensor tells a 5-minute value 16 minutes after measuring it: at a scan the last ones are nobody's yet. */
        const val UNTOLD = 16 * 60
    }
}

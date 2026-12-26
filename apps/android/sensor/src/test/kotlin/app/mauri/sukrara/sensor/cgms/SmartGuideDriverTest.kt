// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.cgms

import app.mauri.sukrara.core.model.GlucoseRange
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.sensor.SensorProfile
import app.mauri.sukrara.sensor.ble.FailReason
import app.mauri.sukrara.sensor.ble.LinkStatus
import app.mauri.sukrara.sensor.ble.NoValueReason
import app.mauri.sukrara.sensor.brand.Advert
import app.mauri.sukrara.sensor.brand.BrandEvents
import app.mauri.sukrara.sensor.brand.BrandLink
import app.mauri.sukrara.sensor.brand.Trace
import app.mauri.sukrara.sensor.brand.epochSec
import app.mauri.sukrara.sensor.brand.hex
import app.mauri.sukrara.sensor.brand.unhex
import app.mauri.sukrara.sensor.pairing.Pairing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Accu-Chek SmartGuide over the standard CGM Service, against real SmartGuide frames quoted in Juggluco
 * (`accu/java.cpp`, GPL-3). Untested on a real sensor.
 */
class SmartGuideDriverTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val trace = Trace.of("smartguide")
    private var nowMs = 1_800_000_000_000L
    private val nowS get() = nowMs / 1000

    /** The phone's monotonic clock: it goes on with [pass], never with [setClock]. */
    private var elapsedMs = 5_000_000L

    private fun pass(minutes: Int) {
        nowMs += minutes * 60_000L
        elapsedMs += minutes * 60_000L
    }

    private fun setClock(byS: Long) {
        nowMs += byS * 1000
    }

    private val chars = setOf(CgmService.MEASUREMENT, CgmService.STATUS, CgmService.RACP, CgmService.SOCP)

    private fun driver(
        events: BrandEvents,
        pairing: Pairing = Pairing.scanned(SensorProfile.SmartGuide, "", 1L),
    ) = SmartGuideDriver(pairing, events, clockMs = { nowMs }, elapsedMs = { elapsedMs }, log = { SentLog.line(it) })

    /** Bonded, subscribed, and the session start known from a status read: 4762 minutes ago. */
    private fun running(events: BrandEvents, link: BrandLink = BrandLink()): SmartGuideDriver =
        driver(events).also {
            it.onConnected(link, chars, 0)
            it.onStatusRead(trace["status"])
        }

    /** A measurement record with the E2E-CRC: size, [flags], glucose SFLOAT, offset, [rest]. */
    private fun record(flags: Int, glucose: Int, offset: Int, rest: String = ""): ByteArray {
        val body = unhex("%02x%04x%04x".format(flags, Integer.reverseBytes(glucose) ushr 16, Integer.reverseBytes(offset) ushr 16) + rest)
        val size = body.size + 1 + 2
        return CgmService.withCrc(byteArrayOf(size.toByte()) + body)
    }

    @Test
    fun sfloat() {
        assertEquals(123f, CgmService.sfloat(0x007B)!!, 1e-6f)
        assertEquals(12.3f, CgmService.sfloat(0xF07B)!!, 1e-4f)
        assertNull(CgmService.sfloat(0x07FF)) // NaN
        assertNull(CgmService.sfloat(0x0802)) // -INFINITY (below the sensor's range)
    }

    /** The annunciation octets follow the flags 0x80 / 0x40 / 0x20 (status, cal/temp, warning). */
    @Test
    fun realFramesDecode() {
        val error = CgmService.Measurement.parse(trace["error-1"])!!
        assertNull(error.mgdl)
        assertEquals(true, error.crcOk)
        assertTrue(error.annunciation.sensorMalfunction) // status 0x08
        val low = CgmService.Measurement.parse(trace["low-1"])!!
        assertNull(low.mgdl)
        assertTrue(low.annunciation.belowRange) // warning 0x40
        assertEquals(false, low.annunciation.sessionStopped)
        val status = CgmService.Status.parse(trace["status"])!!
        assertEquals(4762, status.offsetMinutes)
    }

    @Test
    fun bondThenTheConnectionSequence() {
        val events = BrandEvents()
        val link = BrandLink(isBonded = false)
        val d = driver(events)
        d.onConnected(link, chars, 0)
        assertEquals(listOf("bond"), link.ops)
        assertEquals(LinkStatus.EnterPin, events.last())
        d.onBondChanged(true)
        assertEquals(listOf("bond", "sub 2AA7", "sub 2A52 ind", "sub 2AAC ind", "write 2AAC 02952c", "read 2AA9"), link.ops)
        d.onStatusRead(trace["status"])
        assertEquals(listOf(nowS - 4762 * 60L), events.starts)
        assertEquals("write 2A52 ${CgmService.reportRecordsFrom(4762 - 24 * 60).hex()}", link.ops.last())
    }

    /**
     * Every SmartGuide advertises "AC-…": the first one a new pairing meets that refuses the PIN may be a stranger's
     * (skipped, one more scan); the next one, or one after the pairing reached its sensor, needs the person.
     */
    @Test
    fun aRefusedPinNeedsThePerson() {
        val first = BrandEvents()
        val firstLink = BrandLink(isBonded = false)
        driver(first).apply {
            onConnected(firstLink, chars, 0)
            onBondChanged(false)
        }
        assertEquals(1, firstLink.closed)
        assertEquals(1, first.strangers)
        assertEquals(LinkStatus.EnterPin, first.last())
        assertEquals(FailReason.BondFailed, driver(first).strangerFailure)

        val scanned = Pairing.scanned(SensorProfile.SmartGuide, "", 1L)
        for (pairing in listOf(scanned.copy(strangers = listOf("AA:01")), scanned.copy(startEpoch = nowS - 3600))) {
            val events = BrandEvents()
            val d = driver(events, pairing)
            d.onConnected(BrandLink(isBonded = false), chars, 0)
            d.onBondChanged(false)
            assertEquals(LinkStatus.Failed(FailReason.BondFailed), events.last())
        }
    }

    @Test
    fun liveAndStoredMeasurements() {
        val events = BrandEvents()
        val d = running(events)
        // 123 mg/dL now (offset 4762), trend +12 mg/dL/min ×0.1; and a stored one an hour earlier, in one notification
        val live = record(0x01, 0x007B, 4762, "78f0")
        val stored = record(0x00, 0x0064, 4702)
        d.onNotification(CgmService.MEASUREMENT, live + stored)
        assertEquals(listOf(123), events.readings.map { it.mgdl })
        assertEquals(nowS, events.readings.single().epochSec)
        assertEquals(12.0, events.readings.single().sensorRate!!, 1e-6)
        assertEquals(listOf(nowS - 3_600), events.history.map { it.epochSec })
    }

    /** #357: the phone's clock set back or forward while connected: the next value counts, timed now; a stored one keeps its age. */
    @Test
    fun theClockSetBackOrForwardTheNextValueIsLive() {
        for (by in listOf(-3600L, 3600L, -90L, 90L)) {
            val events = BrandEvents()
            val d = running(events)
            d.onNotification(CgmService.MEASUREMENT, record(0x00, 0x0064, 4762))
            pass(5)
            setClock(by)
            d.onNotification(CgmService.MEASUREMENT, record(0x00, 0x003E, 4767))
            assertEquals("clock $by s", listOf(100, 62), events.readings.map { it.mgdl })
            assertEquals("clock $by s", nowS, events.readings.last().epochSec)
            d.onNotification(CgmService.MEASUREMENT, record(0x00, 0x0064, 4707))
            assertEquals("clock $by s", listOf(nowS - 3600), events.history.map { it.epochSec })
        }
    }

    /**
     * #357: the clock changed while the app was closed: the status read at the connection puts the start right, and a value
     * that comes before it isn't timed from the old one (the stored values asked for next bring it again).
     */
    @Test
    fun theClockChangedWhileTheAppWasClosed() {
        for (by in listOf(-3600L, 3600L)) {
            val saved = nowS - 4762 * 60L - by
            val events = BrandEvents()
            val link = BrandLink()
            val d = driver(events, Pairing.scanned(SensorProfile.SmartGuide, "", 1L).copy(startEpoch = saved))
            d.onConnected(link, chars, 0)
            d.onNotification(CgmService.MEASUREMENT, record(0x00, 0x003E, 4762))
            assertTrue("clock $by s", events.readings.isEmpty() && events.history.isEmpty())
            assertEquals("asked again: one stopped flag never silences the connection", "read 2AA9", link.ops.last())
            d.onStatusRead(trace["status"])
            assertEquals("write 2A52 ${CgmService.reportRecordsFrom(4762 - 24 * 60).hex()}", link.ops.last())
            d.onNotification(CgmService.MEASUREMENT, record(0x00, 0x003E, 4762))
            assertEquals("clock $by s", nowS, events.readings.single().epochSec)
            assertEquals("clock $by s", listOf(saved + by), events.starts)
        }
    }

    /** Whole minutes: the status read again at any second of its minute never moves the start, so a value keeps its time. */
    @Test
    fun aStatusReadAgainMovesNothing() {
        val events = BrandEvents()
        val d = running(events)
        for (s in listOf(20L, 20L, 19L)) {
            nowMs += s * 1000
            elapsedMs += s * 1000
            d.onStatusRead(trace["status"])
        }
        assertEquals(1, events.starts.size)
    }

    @Test
    fun outOfRangeIsAFlaggedReadingOnlyWhenValueAndWarningAgree() {
        val events = BrandEvents()
        val d = running(events)
        // the recorded LO's annunciation (low-1: malfunction bit, cal/temp 0x02, "below range"), −INFINITY, now
        assertTrue(CgmService.Measurement.parse(trace["low-1"])!!.lo)
        d.onNotification(CgmService.MEASUREMENT, record(0xE0, CgmService.SFLOAT_MINUS_INFINITY, 4762, "080240"))
        val lo = events.readings.single()
        assertTrue(lo.isLo)
        assertEquals(GlucoseRange.LO, lo.mgdl)
        d.onNotification(CgmService.MEASUREMENT, trace["error-1"]) // NaN: an error, never a LO
        assertEquals(LinkStatus.NoValue(NoValueReason.SensorError), events.last())
        // +INFINITY + "above range" now: HI, live
        d.onNotification(CgmService.MEASUREMENT, record(0x20, CgmService.SFLOAT_PLUS_INFINITY, 4762, "80"))
        assertTrue(events.readings.last().isHi)
        assertEquals(GlucoseRange.HI, events.readings.last().mgdl)
        val flagged = events.readings.size + events.history.size
        // contradictions: −INF without the warning, +INF with the "below" warning → no value
        d.onNotification(CgmService.MEASUREMENT, record(0x20, CgmService.SFLOAT_MINUS_INFINITY, 4763, "00"))
        assertEquals(LinkStatus.NoValue(NoValueReason.Missing), events.last())
        d.onNotification(CgmService.MEASUREMENT, record(0x20, CgmService.SFLOAT_PLUS_INFINITY, 4764, "40"))
        assertEquals(LinkStatus.NoValue(NoValueReason.Missing), events.last())
        assertEquals(flagged, events.readings.size + events.history.size)
    }

    @Test
    fun aRecordWithoutTheCrcIsDropped() {
        val events = BrandEvents()
        val d = running(events)
        d.onNotification(CgmService.MEASUREMENT, unhex("06007b009a12"))
        val bad = record(0x00, 0x007B, 4762).also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        d.onNotification(CgmService.MEASUREMENT, bad)
        assertTrue(events.readings.isEmpty())
    }

    /** "Session stopped" on one frame only asks the status again; a confirmed one is "no session", never the end. */
    @Test
    fun aStoppedSessionIsConfirmedAndIsNotTheEnd() {
        val events = BrandEvents()
        val link = BrandLink()
        val d = running(events, link)
        d.onNotification(CgmService.MEASUREMENT, record(0x80, 0x007B, 4762, "01"))
        assertEquals("read 2AA9", link.ops.last())
        assertTrue(events.readings.isEmpty())
        d.onStatusRead(CgmService.withCrc(unhex("9a12010000")))
        assertEquals(LinkStatus.NoSession, events.last())
        assertTrue(events.ended.isEmpty())
        assertEquals(0, link.closed)
    }

    @Test
    fun controlPointBytes() {
        assertEquals("02952c", CgmService.getCommunicationInterval().hex())
        assertEquals("0103012c01", CgmService.reportRecordsFrom(300).hex())
    }

    @Test
    fun matchesAnAccuChekWithTheCgmService() {
        val d = driver(BrandEvents())
        assertTrue(d.matches(Advert("AA", "AC-12345678", listOf(CgmService.SERVICE))))
        assertTrue(!d.matches(Advert("AA", "AiDEX X-22222A2WC8", listOf(CgmService.SERVICE)))) // same service, not Roche
        assertTrue(!d.matches(Advert("AA", "AC-12345678")))
    }
}

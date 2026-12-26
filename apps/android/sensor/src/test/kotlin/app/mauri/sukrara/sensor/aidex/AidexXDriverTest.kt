// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.aidex

import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.sensor.SensorProfile
import app.mauri.sukrara.sensor.ble.FailReason
import app.mauri.sukrara.sensor.ble.LinkStatus
import app.mauri.sukrara.sensor.ble.NoValueReason
import app.mauri.sukrara.sensor.brand.Advert
import app.mauri.sukrara.sensor.brand.BrandEvents
import app.mauri.sukrara.sensor.brand.BrandLink
import app.mauri.sukrara.sensor.brand.Crc
import app.mauri.sukrara.sensor.brand.Trace
import app.mauri.sukrara.sensor.brand.epochSec
import app.mauri.sukrara.sensor.brand.hex
import app.mauri.sukrara.sensor.brand.u32le
import app.mauri.sukrara.sensor.pairing.Pairing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Aidex X against Juggluco's recorded trace (`aidexx/decrypt.cpp`, GPL-3): every key, command and reply the driver makes
 * must match the recorded bytes, and the decrypted replies the recorded plaintexts. Untested on a real sensor.
 */
class AidexXDriverTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val trace = Trace.of("aidex-x")
    private val serial = String(trace["serial"], Charsets.US_ASCII)
    private val iv = AidexX.iv(serial)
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

    private val chars = setOf(AidexX.KEY_UNBONDED, AidexX.DATA, AidexX.KEY_BONDED)

    private fun driver(
        events: BrandEvents,
        s: String = serial,
        start: Long = 0,
    ) = AidexXDriver(Pairing.scanned(SensorProfile.AidexX, s, 1L).copy(startEpoch = start), events, clockMs = {
        nowMs
    }, elapsedMs = { elapsedMs }, log = { SentLog.line(it) })

    @Test
    fun keysComeFromTheSerialAlone() {
        assertEquals("72b718f89470e73422d8c6ad2c228db8", iv.hex())
        assertEquals(trace["ask-key"].hex(), AidexX.askKey(serial).hex())
        assertEquals("afc443924ea220e6b8e98eb505f0f77e", AidexX.iv("22222A532X").hex())
    }

    @Test
    fun sessionKeyAndItsCrc() {
        assertEquals("1c152cd42daa9e503300fe6baf908046", AidexX.sessionKey(trace["notified-key"], iv, trace["session-read"])!!.hex())
        val broken = trace["session-read"].copyOf().also { it[0] = (it[0] + 1).toByte() }
        assertNull(AidexX.sessionKey(trace["notified-key"], iv, broken))
    }

    @Test
    fun recordedCommandsAndReplies() {
        val session = AidexX.sessionKey(trace["notified-key"], iv, trace["session-read"])!!
        assertEquals(trace["cmd-start-time"].hex(), AidexX.command(session, iv, AidexX.OP_START_TIME).hex())
        assertEquals(trace["cmd-glucose"].hex(), AidexX.command(session, iv, AidexX.OP_GLUCOSE).hex())
        val info = AidexX.reply(session, iv, trace["rx-device-info"])!!
        assertEquals("GX-01S", String(info, 10, 6, Charsets.US_ASCII))
        val g = AidexX.Glucose.parseReply(AidexX.reply(session, iv, trace["rx-glucose"])!!)!!
        assertEquals(21600, g.minutesSinceStart)
        assertEquals(92, g.mgdl)
    }

    @Test
    fun glucoseReplyIsWhatTheVendorAppLogged() {
        val plain = trace["plain-glucose"].let { it.copyOf(it.size - 2) }
        val g = AidexX.Glucose.parseReply(plain)!!
        assertEquals(19348, g.minutesSinceStart)
        assertEquals(119, g.mgdl)
        assertEquals(-0.5f, g.trend, 1e-6f)
        assertTrue(g.valid)
        assertFalse(g.warmingUp)
    }

    /** The whole recorded session through the driver: ask-key, key, read, start time, glucose, then the minute poll. */
    @Test
    fun recordedSessionThroughTheDriver() {
        val events = BrandEvents()
        val link = BrandLink(isBonded = false)
        val d = driver(events)
        d.onConnected(link, chars, 0)
        assertEquals(listOf("sub F001", "sub F002", "write F001 ${trace["ask-key"].hex()}"), link.ops)
        d.onNotification(AidexX.KEY_UNBONDED, trace["notified-key"])
        assertEquals("read F002", link.ops.last())
        d.onRead(AidexX.DATA, trace["session-read"])
        assertEquals("write F002 ${trace["cmd-start-time"].hex()}", link.ops.last())
        d.onNotification(AidexX.DATA, trace["rx-start-time"])
        assertEquals(listOf("write F002 ${trace["cmd-glucose"].hex()}", "schedule ${AidexXDriver.POLL_MS}"), link.ops.takeLast(2))
        d.onNotification(AidexX.DATA, trace["rx-glucose"])
        assertEquals(listOf(92), events.readings.map { it.mgdl })
        assertEquals(nowS, events.readings.single().epochSec)
        assertEquals(listOf(nowS - 21600 * 60L), events.starts)
        assertEquals("schedule ${AidexXDriver.POLL_MS}", link.ops.last())
        link.pending!!.run()
        assertEquals(listOf("write F002 ${trace["cmd-glucose"].hex()}", "schedule ${AidexXDriver.POLL_MS}"), link.ops.takeLast(2))
    }

    /**
     * The record's status byte: 0 and 1 come with good values in the recorded frames, anything else gives no value.
     * The sensor's "ended" frame (type 3 on the key characteristic) stops it for good only when two arrive intact.
     */
    @Test
    fun unseenStatusGivesNoValueAndTheEndTakesTwoIntactFrames() {
        val events = BrandEvents()
        val link = BrandLink(isBonded = true)
        val d = driver(events)
        d.onConnected(link, chars, 0)
        d.onNotification(AidexX.KEY_BONDED, trace["notified-key"])
        d.onRead(AidexX.DATA, trace["session-read"])
        val g = AidexX.Glucose.parse(trace["advertisement"], 11)!!
        assertEquals(1, g.status)
        d.onGlucose(g.copy(status = 2))
        assertEquals(LinkStatus.NoValue(NoValueReason.SensorError), events.last())
        assertTrue(events.readings.isEmpty())

        val session = AidexX.sessionKey(trace["notified-key"], iv, trace["session-read"])!!
        val endedFrame = AidexX.command(session, iv, AidexX.CURRENT_ENDED, ByteArray(14))
        d.onNotification(AidexX.KEY_BONDED, endedFrame)
        assertTrue(events.ended.isEmpty())
        d.onNotification(AidexX.KEY_BONDED, endedFrame.copyOf().also { it[3] = (it[3] + 1).toByte() }) // CRC fails
        assertTrue(events.ended.isEmpty())
        d.onNotification(AidexX.KEY_BONDED, endedFrame)
        assertEquals(1, events.ended.size)
        assertEquals(LinkStatus.SensorEnded, events.last())
    }

    /** Juggluco's range: the 10-bit field all ones (1023) or above 800 is no value, never a HI. */
    @Test
    fun implausibleValueIsNoValueAndOutOfRangeIsFlagged() {
        val start = nowS - 21600 * 60L
        val events = BrandEvents()
        val d = driver(events, start = start)
        val g = AidexX.Glucose.parse(trace["advertisement"], 11)!!
        d.onGlucose(g.copy(mgdl = 1023))
        assertEquals(LinkStatus.NoValue(NoValueReason.Missing), events.last())
        d.onGlucose(g.copy(minutesSinceStart = g.minutesSinceStart + 1, mgdl = 30))
        assertTrue(events.readings.single().isLo)
    }

    /**
     * The start is kept once known: the same record repeated 5 minutes later keeps its time (history, never the
     * current value).
     */
    @Test
    fun aRepeatedRecordIsNeverLiveAgain() {
        val start = nowS - 21600 * 60L
        val events = BrandEvents()
        val d = driver(events, start = start)
        val g = AidexX.Glucose.parse(trace["advertisement"], 11)!!
        d.onGlucose(g)
        assertEquals(1, events.readings.size)
        pass(5)
        val restarted = BrandEvents()
        driver(restarted, start = start).onGlucose(g) // a new driver after a restart: the same minute
        assertTrue(restarted.readings.isEmpty())
        assertTrue("known already, or its time can't be told", restarted.history.isEmpty())
        assertTrue(restarted.starts.isEmpty())
    }

    /** A record of the sensor's minute 21600 + [minute]. */
    private fun record(minute: Int, mgdl: Int = 92) =
        AidexX.Glucose.parse(trace["advertisement"], 11)!!.copy(minutesSinceStart = 21600 + minute, mgdl = mgdl)

    /** #357: the phone's clock set back or forward while the sensor is read: the next minute's value counts, timed now. */
    @Test
    fun theClockSetBackOrForwardTheNextValueIsLive() {
        for (by in listOf(-3600L, 3600L, -90L, 90L, -86_400L)) {
            val events = BrandEvents()
            val d = driver(events)
            d.onGlucose(record(0))
            pass(1)
            setClock(by)
            for (m in 1..5) {
                d.onGlucose(record(m, 60 + m))
                assertEquals("clock $by s, $m min after", nowS, events.readings.last().epochSec)
                assertEquals(60 + m, events.readings.last().mgdl)
                pass(1)
            }
            assertTrue("clock $by s", events.history.isEmpty())
            assertEquals("the start moves once, with the clock", listOf(by), events.starts.zipWithNext { a, b -> b - a })
        }
    }

    /**
     * #357: changed while the app was closed or the phone off: the first record could be an old one sent again (an old low), so
     * it isn't used; the next minute's wasn't there when last asked, so it counts.
     */
    @Test
    fun theClockChangedWhileTheAppWasClosedTheSecondValueIsLive() {
        for (by in listOf(-3600L, 3600L, -86_400L)) {
            for (first in listOf(10, 30)) {
                val saved = nowS - 21600 * 60L
                pass(30)
                setClock(by)
                elapsedMs = 1_000 // the phone started again
                val events = BrandEvents()
                val d = driver(events, start = saved)
                repeat(2) {
                    d.onGlucose(record(first, 50))
                    pass(1)
                }
                assertTrue("clock $by s", events.readings.isEmpty() && events.history.isEmpty())
                d.onGlucose(record(32, 62))
                assertEquals("clock $by s", listOf(62), events.readings.map { it.mgdl })
                assertEquals("clock $by s", nowS, events.readings.single().epochSec)
                assertEquals("clock $by s", listOf(saved + by), events.starts)
            }
        }
    }

    /** The phone starts with a wrong clock, and the network puts it right after the sensor's saved start was read: the same. */
    @Test
    fun aClockPutRightAfterThePhoneStarted() {
        val saved = nowS - 21600 * 60L
        pass(30)
        setClock(-86_400)
        val events = BrandEvents()
        val d = driver(events, start = saved)
        setClock(86_400)
        d.onGlucose(record(10, 50))
        assertTrue("an old low sent again", events.readings.isEmpty() && events.history.isEmpty())
        pass(1)
        d.onGlucose(record(31, 62))
        assertEquals(listOf(62), events.readings.map { it.mgdl })
        assertEquals(nowS, events.readings.single().epochSec)
    }

    /** The network's corrections of seconds move nothing, and a record sent again after a change is still an old one. */
    @Test
    fun aSmallCorrectionMovesNothingAndARepeatedRecordStaysOld() {
        val events = BrandEvents()
        val d = driver(events)
        d.onGlucose(record(0))
        for (m in 1..10) {
            pass(1)
            setClock(if (m % 2 == 0) 8 else -8)
            d.onGlucose(record(m))
        }
        assertEquals(1, events.starts.size)
        assertEquals(11, events.readings.size)
        pass(6)
        setClock(3600)
        val again = BrandEvents()
        val restarted = driver(again, start = events.starts.single())
        repeat(5) {
            restarted.onGlucose(record(10))
            pass(1)
        }
        assertTrue(again.readings.isEmpty() && again.history.isEmpty())
    }

    /** The first record ever was an old one: the start is put right by the next value, which was dropped as the future's. */
    @Test
    fun aStartFromAnOldRecordIsPutRight() {
        val events = BrandEvents()
        val d = driver(events)
        pass(5)
        d.onGlucose(record(0))
        pass(1)
        d.onGlucose(record(6, 62))
        assertEquals(62, events.readings.last().mgdl)
        assertEquals(nowS, events.readings.last().epochSec)
    }

    @Test
    fun advertisementIsUsedOnlyOnceTheStartIsKnown() {
        val a = AidexX.Advertisement.parse(trace["advertisement"])!!
        assertTrue(a.crcOk)
        assertEquals(92, a.latest.mgdl)
        assertEquals("AiDEX X-22222A2WC8", a.name)
        val tampered = trace["advertisement"].copyOf().also { it[15] = (it[15] + 1).toByte() }
        assertFalse(AidexX.Advertisement.parse(tampered)!!.crcOk)

        val unknown = BrandEvents()
        driver(unknown).onAdvertisement(Advert("AA", "AiDEX X-22222A2WC8"), trace["advertisement"])
        assertTrue(unknown.readings.isEmpty() && unknown.history.isEmpty())

        val events = BrandEvents()
        val d = driver(events, start = nowS - 21600 * 60L)
        d.onAdvertisement(Advert("AA", "AiDEX X-22222A2WC8"), tampered) // bad CRC: ignored
        d.onAdvertisement(Advert("AA", "AiDEX X-22222A2WC8"), trace["advertisement"])
        d.onAdvertisement(Advert("AA", "AiDEX X-22222A2WC8"), trace["advertisement"]) // same minute: once
        assertEquals(listOf(92), events.readings.map { it.mgdl })
        // someone else's sensor nearby: not ours
        val other = BrandEvents()
        driver(other, "22222A532X", start = nowS).onAdvertisement(Advert("AA", "AiDEX X-22222A2WC8"), trace["advertisement"])
        assertTrue(other.readings.isEmpty())
    }

    /** Between two polls an advertisement with a status never seen with a value adds nothing and leaves the link as it is. */
    @Test
    fun anAdvertisementWithAnUnseenStatusLeavesTheLinkAlone() {
        val odd = trace["advertisement"].copyOf().also { it[13] = 7 } // the record's status byte
        val seed = (0..3).sumOf { odd.u32le(11 + it * 4) } % 0x7FA777L
        val crc = Crc.crc32Seeded(odd, 11, 0x10, seed)
        for (i in 0..3) odd[27 + i] = (crc shr (8 * i)).toByte()
        assertTrue(AidexX.Advertisement.parse(odd)!!.crcOk)

        val events = BrandEvents()
        val d = driver(events, start = nowS - 21600 * 60L)
        d.onAdvertisement(Advert("AA", "AiDEX X-22222A2WC8"), odd)
        assertTrue(events.statuses.isEmpty())
        assertTrue(events.readings.isEmpty())
        // the polled record with the same status still says the sensor gives no value
        d.onGlucose(AidexX.Glucose.parse(odd, 11)!!)
        assertEquals(LinkStatus.NoValue(NoValueReason.SensorError), events.last())
    }

    @Test
    fun wrongSerialIsAFailure() {
        val events = BrandEvents()
        val link = BrandLink(isBonded = false)
        val d = driver(events, "22222A532X")
        d.onConnected(link, chars, 0)
        d.onNotification(AidexX.KEY_UNBONDED, trace["notified-key"])
        d.onRead(AidexX.DATA, trace["session-read"]) // encrypted for the other sensor's IV
        assertEquals(LinkStatus.Failed(FailReason.WrongId), events.last())
        assertEquals(1, link.closed)
    }

    @Test
    fun matchesItsOwnName() {
        val d = driver(BrandEvents())
        assertTrue(d.matches(Advert("AA", "AiDEX X-22222A2WC8")))
        assertFalse(d.matches(Advert("AA", "AiDEX X-22222A532X")))
        assertEquals("AiDEX X-22222A2WC8", d.scan.single().name)
    }
}

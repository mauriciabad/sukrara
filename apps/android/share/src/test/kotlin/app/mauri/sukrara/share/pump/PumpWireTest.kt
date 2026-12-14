// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.pump

import app.mauri.sukrara.core.model.pump.AutoDose
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.DeliveryInterval
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpAutomation
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpDeliveryNow
import app.mauri.sukrara.core.model.pump.PumpFeed
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpRate
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.event.PumpCodec
import app.mauri.sukrara.protocol.event.PumpPayload
import app.mauri.sukrara.protocol.event.ReadingsCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/**
 * The wearer's pump through the wire to a follower (PROTOCOL-v2 "Pump"): a follower who joined today, with only the
 * event and the last day's chunks, draws the same card as the wearer with her week behind her. Synthetic data.
 */
class PumpWireTest {
    private val now = 1_792_087_000L
    private val params = PumpParams(zone = ZoneOffset.UTC)
    private val src =
        PumpSourceInfo(
            "minimed",
            "minimed_780g",
            PumpAlgorithm.Pump,
            PumpCaps(false, false, true, false, true, true),
            PumpRank.Online,
            300,
            90,
        )

    /** Eight days of a 780G: an auto basal pulse of 0.07 u every 5 min, active insulin rising and falling, a mode, a set. */
    private val wearer: PumpState by lazy {
        val from = PumpRate.slotOf(now - 8 * Wire.DAY)
        val slots = (from..now step 300).toList()
        val u =
            PumpUpdate(
                status =
                    PumpStatus(
                        now - 60,
                        "minimed_780g",
                        PumpAlgorithm.Pump,
                        PumpAutomation(Automation.Automatic, "SmartGuard", now - Wire.DAY, now - 60),
                        PumpDeliveryNow(DeliveryKind.Automated, t = now - 60),
                        PumpIob(2.4, IobCounts.Bolus, now - 60),
                    ),
                iob = slots.map { IobPoint(it, 1.0 + 3.0 * ((it / 300) % 48) / 48.0) },
                doses = slots.map { AutoDose(it, 0.07, false) },
                intervals = listOf(DeliveryInterval(DeliveryKind.Automated, now - 2 * Wire.DAY)),
                modes = listOf(PumpMode("m1", ModeKind.Less, "Temp Target", 150.0, start = now - 1800, expectedEnd = now + 5400)),
                parts = listOf(PumpPart(PartKind.Site, start = now - 2 * Wire.DAY, by = PartBy.Pump)),
                maxBasal = 2.5,
            )
        PumpState.of(now, listOf(PumpFeed(src).apply(u, now)))
    }

    /** The follower's hub after the event and the chunks of the last 25 h, through their JSON. */
    private fun follower(): PumpState {
        val payload = PumpCodec.decode(PumpCodec.encode(PumpWire.payload(wearer, now, params)!!))
        val info = PumpWire.info(payload)!!
        var feed = PumpFeed(info)
        PumpWire.hours(wearer, Wire.hourOf(now) - 25 * Wire.HOUR).forEach { (h, rows) ->
            val chunk = ReadingsCodec.decodeChunk(ReadingsCodec.encodeChunk(h, emptyList(), rows))
            feed = feed.apply(PumpWire.update(h, chunk.pump!!), now)
        }
        feed = feed.apply(PumpWire.update(payload)!!, now)
        return PumpState.of(now, listOf(feed))
    }

    @Test fun aFollowerWhoJoinedTodayDrawsTheWearersCard() {
        val w = wearer.now(now, params)!!
        val f = follower().now(now, params)!!
        assertNotNull(w.usual)
        assertEquals(w.usual!!, f.usual!!, 1e-4)
        assertEquals(w.full!!, f.full!!, 1e-4)
        assertEquals(w.peak, f.peak, 1e-4)
        assertEquals(w.rate.flow, f.rate.flow)
        assertEquals(w.rate.uh!!, f.rate.uh!!, 1e-4)
        assertEquals(w.link, f.link)
        assertEquals(w.iob, f.iob)
        assertEquals(w.overrides, f.overrides)
        assertEquals(w.modes, f.modes)
        assertEquals(wearer.parts, follower().parts)
    }

    @Test fun theFollowersSourceIsTheWearersCadenceRankedSukrara() {
        val info = PumpWire.info(PumpWire.payload(wearer, now, params)!!)!!
        assertEquals(PumpWire.SOURCE_ID, info.id)
        assertEquals(PumpRank.Sukrara, info.rank)
        assertEquals(src.caps, info.caps)
        assertEquals(300L, info.everyS)
        assertEquals(90L, info.delayS)
        assertEquals("minimed_780g", info.model)
    }

    @Test fun theEventCarriesOnlyWhatTheCardNeedsNow() {
        val p = PumpWire.payload(wearer, now, params)!!
        assertTrue(p.rows.dose.all { it.t >= now - 60 - PumpWire.RECENT_S })
        assertEquals(listOf("m1"), p.rows.mode.map { it.id })
        assertEquals(listOf("site"), p.rows.part.map { it.k })
        assertTrue(p.rows.iob.isEmpty())
        assertEquals(2.5, p.max!!, 0.0)
    }

    /**
     * A temporary target set ahead on Nightscout (careportal, 30 min from now) is a mode starting in the future: in the
     * current hour's chunk a follower would refuse the whole chunk, readings too (PROTOCOL-v2 "Acceptance rules"), so the
     * row waits for its time.
     */
    @Test fun aModeSetAheadWaitsForItsTimeSoTheHoursChunkIsNeverRefused() {
        val ahead = PumpMode("m2", ModeKind.Less, "Eating soon", 80.0, start = now + 1800, expectedEnd = now + 3600)
        val st = PumpState.of(now, listOf(PumpFeed(src).apply(PumpUpdate(modes = listOf(ahead)), now)))
        val from = Wire.hourOf(now) - 25 * Wire.HOUR
        // without the bound the row rides in this hour's chunk, timed past a follower's 5-min tolerance
        assertTrue(PumpWire.hours(st, from).values.any { r -> r.mode.any { it.id == "m2" } })
        val hours = PumpWire.hours(st, from, until = now + 60)
        assertTrue(hours.values.none { r -> r.mode.any { it.id == "m2" } })
        assertTrue(hours.values.flatMap { it.times() }.all { it <= now + 300 })
        // once its time comes, it goes out with its hour
        val later = now + 1800
        assertTrue(PumpWire.hours(st, from, until = later + 60)[Wire.hourOf(later)]!!.mode.any { it.id == "m2" })
    }

    @Test fun noSourceIsNoPumpAndASilentSourceSaysNothing() {
        assertTrue(PumpWire.payload(PumpState.None, now, params)!!.none)
        assertNull(PumpWire.payload(PumpState(source = src), now, params))
        assertNull(PumpWire.info(PumpPayload()))
    }

    @Test fun idsThisAppDoesntKnowReadAsUnknownOrAreDropped() {
        val p = PumpWire.payload(wearer, now, params)!!
        val odd =
            p.copy(
                status = p.status!!.copy(algo = "quantum", auto = p.status!!.auto!!.copy(st = "dreaming")),
                rows = p.rows.copy(mode = p.rows.mode.map { it.copy(k = "party") }),
            )
        val u = PumpWire.update(odd)!!
        assertEquals(PumpAlgorithm.Unknown, u.status!!.algorithm)
        assertEquals(Automation.Unknown, u.status!!.automation!!.state)
        assertTrue(u.modes.isEmpty())
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.follower

import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.protocol.event.PumpPayload
import app.mauri.sukrara.protocol.event.PumpRows
import app.mauri.sukrara.protocol.event.PumpSrc
import app.mauri.sukrara.protocol.event.WireDose
import app.mauri.sukrara.protocol.event.WireIob
import app.mauri.sukrara.protocol.event.WirePumpStatus
import app.mauri.sukrara.share.pump.PumpWire
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The wearer's pump as this phone's `sukrara` pump source (PROTOCOL-v2 "Pump"). Synthetic data. */
@OptIn(ExperimentalCoroutinesApi::class)
class FollowerPumpTest {
    private val t = 1_792_086_000L
    private val h = t - t % 3600

    private fun pump(every: Long = 300) =
        PumpPayload(
            src = PumpSrc("minimed", "online", every, 90, caps = listOf("iob")),
            status = WirePumpStatus(model = "minimed_780g", algo = "pump", t = t, iob = WireIob(1.2, "bolus", t)),
            usual = 0.8,
            peak = 4.0,
        )

    /** A hub that records what each attached source sends, until the source is replaced or detached. */
    private class Hub {
        val attached = mutableListOf<PumpSource>()
        val got = mutableListOf<PumpUpdate>()
        var live = 0

        val attach =
            PumpAttach { s ->
                attached += s
                live++
                try {
                    s.updates.collect { got += it }
                    awaitCancellation()
                } finally {
                    live--
                }
            }
    }

    @Test fun chunkRowsWaitForTheFirstEventThenFollowIt() =
        runTest(UnconfinedTestDispatcher()) {
            val hub = Hub()
            val p = FollowerPump(hub.attach)
            p.start(backgroundScope, null)
            p.onChunk(h, PumpRows(dose = listOf(WireDose(h + 60, 0.05, false))))
            assertTrue(hub.attached.isEmpty())
            p.onPump(pump())
            val src = hub.attached.single()
            assertEquals(PumpWire.SOURCE_ID, src.info.id)
            assertEquals(PumpRank.Sukrara, src.info.rank)
            // the event first, then what waited (each chunk covers its hour)
            assertNotNull(hub.got[0].status)
            assertEquals(0.8, hub.got[0].status!!.usual!!, 0.0)
            assertEquals(h, hub.got[1].covers!!.from)
            p.onChunk(h + 3600, PumpRows())
            assertEquals(3, hub.got.size)
        }

    @Test fun anotherSourceInfoAttachesAgainAndNoPumpDetaches() =
        runTest(UnconfinedTestDispatcher()) {
            val hub = Hub()
            val p = FollowerPump(hub.attach)
            p.start(backgroundScope, pump())
            assertEquals(1, hub.attached.size)
            p.onPump(pump().copy(usual = 0.9))
            assertEquals(1, hub.attached.size)
            p.onPump(pump(every = 900))
            assertEquals(2, hub.attached.size)
            assertEquals(
                900L,
                hub.attached
                    .last()
                    .info.everyS,
            )
            p.onPump(PumpPayload())
            assertEquals(1, hub.live)
            p.stop()
        }

    @Test fun startingAgainBringsTheNewestEventBack() =
        runTest(UnconfinedTestDispatcher()) {
            val hub = Hub()
            val p = FollowerPump(hub.attach)
            val job = launch { p.start(this, pump()) }
            assertEquals(1, hub.attached.size)
            p.stop()
            job.cancel()
            p.start(backgroundScope, pump())
            assertEquals(2, hub.attached.size)
        }

    /** #315: a hub that fails on the followed pump once has it again by itself. */
    @Test fun aFailedAttachStartsAgain() =
        runTest {
            var tries = 0
            val p =
                FollowerPump {
                    tries++
                    if (tries == 1) error("hub")
                    awaitCancellation()
                }
            p.start(backgroundScope, pump())
            runCurrent()
            assertEquals(1, tries)
            advanceTimeBy(5_000)
            assertEquals(2, tries)
        }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.hub

import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpAutomation
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpLink
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.TestDispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class PumpHubTest {
    private val clock = FakeClock()
    private val caps = PumpCaps(false, true, true, false, false, true)

    private class FakePump(
        override val info: PumpSourceInfo,
    ) : PumpSource {
        val emitted = MutableSharedFlow<PumpUpdate>()
        override val updates = emitted
    }

    private fun pump(
        id: String,
        rank: PumpRank,
    ) = FakePump(PumpSourceInfo(id, "minimed_780g", PumpAlgorithm.Pump, caps, rank, everyS = 300, delayS = 60))

    private fun now() = clock.now().epochSecond

    private fun status(iob: Double) =
        PumpUpdate(
            PumpStatus(
                now(),
                automation = PumpAutomation(Automation.Automatic, t = now()),
                iob = PumpIob(iob, IobCounts.Bolus, now()),
            ),
        )

    private fun TestScope.hub(): PumpHubImpl {
        val dispatchers = TestDispatchers(StandardTestDispatcher(testScheduler))
        return PumpHubImpl(CoroutineScope(backgroundScope.coroutineContext + dispatchers.dispatcher), dispatchers, clock)
            .also { it.start() }
    }

    @Test
    fun oneSourceIsReadAndGoesWhenDetached() =
        runTest {
            val hub = hub()
            assertEquals(PumpState.None, hub.state.value)
            val mm = pump("minimed", PumpRank.PhoneApp)
            val job = backgroundScope.launch { hub.attach(mm) }
            runCurrent()
            // attached, nothing heard yet: the source is known, no status
            assertEquals(
                "minimed",
                hub.state.value.source
                    ?.id,
            )
            assertNull(hub.state.value.now(now()))
            mm.emitted.emit(status(1.4))
            runCurrent()
            assertEquals(
                1.4,
                hub.state.value.status
                    ?.iob
                    ?.units!!,
                1e-9,
            )
            assertEquals(PumpLink.Fresh, hub.state.value.link(now()))
            job.cancel()
            runCurrent()
            assertEquals(PumpState.None, hub.state.value)
        }

    @Test
    fun theHigherRankWinsAndAnOldOneHandsOverOnTheMinuteTick() =
        runTest {
            val hub = hub()
            val mm = pump("minimed", PumpRank.PhoneApp)
            val ns = pump("nightscout", PumpRank.Online)
            backgroundScope.launch { hub.attach(mm) }
            backgroundScope.launch { hub.attach(ns) }
            runCurrent()
            mm.emitted.emit(status(1.0))
            ns.emitted.emit(status(2.0))
            runCurrent()
            assertEquals(
                "minimed",
                hub.state.value.source
                    ?.id,
            )
            assertEquals(listOf("minimed", "nightscout"), hub.state.value.attached)
            // MiniMed Mobile goes quiet; Nightscout keeps uploading: within a minute of MiniMed turning old, Nightscout
            clock.advance(Duration.ofMinutes(5))
            ns.emitted.emit(status(2.5))
            runCurrent()
            assertEquals(
                "minimed",
                hub.state.value.source
                    ?.id,
            )
            clock.advance(Duration.ofMinutes(2))
            advanceTimeBy(PumpHubImpl.TICK_MS + 1)
            runCurrent()
            assertEquals(
                "nightscout",
                hub.state.value.source
                    ?.id,
            )
            assertEquals(
                2.5,
                hub.state.value.status
                    ?.iob
                    ?.units!!,
                1e-9,
            )
            // MiniMed back: it wins again at once
            mm.emitted.emit(status(1.1))
            runCurrent()
            assertEquals(
                "minimed",
                hub.state.value.source
                    ?.id,
            )
        }

    @Test
    fun attachingTheSameIdAgainReplacesTheFirst() =
        runTest {
            val hub = hub()
            val a = pump("synthetic", PumpRank.Pump)
            val b = pump("synthetic", PumpRank.Pump)
            val first = backgroundScope.launch { hub.attach(a) }
            runCurrent()
            a.emitted.emit(status(3.0))
            runCurrent()
            backgroundScope.launch { hub.attach(b) }
            runCurrent()
            assertEquals(true, first.isCancelled)
            // the new one starts empty, then reads its own
            assertNull(hub.state.value.status)
            b.emitted.emit(status(0.5))
            runCurrent()
            assertEquals(
                0.5,
                hub.state.value.status
                    ?.iob
                    ?.units!!,
                1e-9,
            )
            assertEquals(listOf("synthetic"), hub.state.value.attached)
        }

    @Test
    fun theSourcesCapabilitiesApply() =
        runTest {
            val hub = hub()
            // sendsMinus false: a negative active insulin shows 0
            val mm = pump("minimed", PumpRank.PhoneApp)
            backgroundScope.launch { hub.attach(mm) }
            runCurrent()
            mm.emitted.emit(status(-0.3))
            runCurrent()
            assertEquals(
                0.0,
                hub.state.value.status
                    ?.iob
                    ?.units!!,
                1e-9,
            )
        }
}

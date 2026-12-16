// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share

import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.GlucoseHub
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.pump.AutoDose
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpAutomation
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpDeliveryNow
import app.mauri.sukrara.core.model.pump.PumpFeed
import app.mauri.sukrara.core.model.pump.PumpFlow
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpRate
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.follow.FollowStatus
import app.mauri.sukrara.share.OwnerFixtures.NOW
import app.mauri.sukrara.share.OwnerFixtures.crypto
import app.mauri.sukrara.share.follower.FollowState
import app.mauri.sukrara.share.follower.FollowerEngine
import app.mauri.sukrara.share.follower.FollowerStore
import app.mauri.sukrara.share.follower.InviteLookup
import app.mauri.sukrara.share.follower.PumpAttach
import app.mauri.sukrara.share.owner.OwnerEngine
import app.mauri.sukrara.share.owner.OwnerIdentityStore
import app.mauri.sukrara.share.owner.OwnerShareState
import app.mauri.sukrara.share.owner.SeenWraps
import app.mauri.sukrara.share.owner.usecase.CreateIdentity
import app.mauri.sukrara.share.owner.usecase.PublishPump
import app.mauri.sukrara.share.pump.PumpWire
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

/**
 * docs/54 P1 end to end over one in-memory relay (never a real one): the wearer's engine publishes what its pump hub
 * reads, a follower's engine joins, is let in and hands the wearer's pump to its own hub, whose card is the wearer's;
 * a pause on the wearer reaches it within the debounce. Synthetic data.
 */
class PumpLiveTest {
    private val ctx = OwnerFixtures.context()
    private val clock = FakeClock(Instant.ofEpochSecond(NOW))
    private val bus = RelayBus()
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

    private fun wearerPump(paused: Boolean): PumpState {
        val slots = (PumpRate.slotOf(NOW - 2 * Wire.DAY)..NOW step 300).toList()
        val u =
            PumpUpdate(
                status =
                    PumpStatus(
                        NOW - 30,
                        "minimed_780g",
                        PumpAlgorithm.Pump,
                        PumpAutomation(Automation.Automatic, "SmartGuard", t = NOW - 30),
                        PumpDeliveryNow(if (paused) DeliveryKind.Suspended else DeliveryKind.Automated, t = NOW - 30),
                        PumpIob(2.4, IobCounts.Bolus, NOW - 30),
                    ),
                iob = slots.map { IobPoint(it, 2.0) },
                doses = slots.filter { !paused || it < NOW - 600 }.map { AutoDose(it, 0.06, false) },
                modes = if (paused) listOf(PumpMode("p", ModeKind.Pause, start = NOW - 600)) else emptyList(),
            )
        return PumpState.of(NOW, listOf(PumpFeed(src).apply(u, NOW)))
    }

    private object NoHub : GlucoseHub {
        override val state = MutableStateFlow(GlucoseState.Initial)

        override suspend fun ingest(readings: List<Reading>, from: SourceId) = Unit

        override fun setSource(status: SourceStatus) = Unit

        override fun setSensor(sensor: SensorState) = Unit

        override fun setAlerts(alerts: AlertUiState) = Unit

        override fun setLink(link: LinkState?) = Unit
    }

    /** The follower's pump hub: one feed per attached source, as `PumpHubImpl` merges them. */
    private class FollowerHub {
        var feed: PumpFeed? = null
        val attach =
            PumpAttach { s: PumpSource ->
                feed = PumpFeed(s.info)
                s.updates.collect { feed = feed!!.apply(it, NOW) }
            }

        fun state() = feed?.let { PumpState.of(NOW, listOf(it)) } ?: PumpState.None
    }

    @Test fun theFollowerDrawsTheWearersPumpCard() =
        runTest {
            val pump = MutableStateFlow(wearerPump(paused = false))
            val ownerStore = OwnerIdentityStore(InMemorySecureStore())
            ownerStore.save(
                CreateIdentity(ctx)(Profile("Ana", null), NOW).state.copy(rosterPublishedAt = NOW, backupPublishedAt = NOW),
            )
            val w =
                OwnerEngine(
                    ctx,
                    ownerStore,
                    bus.link(),
                    NoHub,
                    SeenWraps.None,
                    InMemoryTreatmentsRepository(),
                    clock,
                    StandardTestDispatcher(testScheduler),
                    pump = pump,
                    pumpParams = MutableStateFlow(params),
                ).also { it.start(backgroundScope) }
            runCurrent()
            val hub = FollowerHub()
            val f =
                FollowerEngine(
                    crypto,
                    FollowerStore(InMemorySecureStore(), crypto),
                    { _, _ -> bus.link() },
                    InMemoryReadingsRepository(),
                    InMemoryTreatmentsRepository(),
                    clock,
                    StandardTestDispatcher(testScheduler),
                    pumpHub = hub.attach,
                )
            follow(w, f)
            advanceTimeBy(DEBOUNCE_MS)
            runCurrent()

            val want = pump.value.now(NOW, params)!!
            val got = hub.state().now(NOW, params)!!
            assertEquals(PumpWire.SOURCE_ID, hub.feed!!.info.id)
            assertEquals(want.iob, got.iob)
            assertEquals(want.usual!!, got.usual!!, 1e-4)
            assertEquals(want.peak, got.peak, 1e-4)
            assertEquals(want.rate.uh!!, got.rate.uh!!, 1e-4)
            assertEquals(PumpFlow.Flowing, got.rate.flow)

            pump.value = wearerPump(paused = true)
            advanceTimeBy(DEBOUNCE_MS)
            runCurrent()
            assertEquals(
                PumpFlow.Paused,
                hub
                    .state()
                    .now(NOW, params)!!
                    .rate.flow,
            )
            w.stop()
        }

    /**
     * The wearer's phone was updated: the pump it shared isn't known to be theirs any more. It says "no pump" at its start,
     * though this run never knew one; a phone with no pump source at all says nothing.
     */
    @Test fun aWithheldPumpIsSaidGoneAtTheStart() =
        runTest {
            val state = CreateIdentity(ctx)(Profile("Ana", null), NOW).state
            for (withheld in listOf(false, true)) {
                val said = PublishPump(ctx).onPump(state, PumpWire.payload(PumpState.None, NOW, params), NOW, withheld)
                assertEquals(if (withheld) 1 else 0, said.size)
            }
        }

    private companion object {
        /** Past the engine's 3-s debounce. */
        const val DEBOUNCE_MS = 4_000L
    }

    private fun TestScope.follow(
        w: OwnerEngine,
        f: FollowerEngine,
    ) {
        var link: String? = null
        backgroundScope.launch { link = w.createInvite("Bea") }
        runCurrent()
        var found: InviteLookup? = null
        backgroundScope.launch { found = f.lookUp(link!!) }
        runCurrent()
        backgroundScope.launch { f.join((found as InviteLookup.Found).invite, Profile("Bea", null)) }
        runCurrent()
        backgroundScope.launch { f.readings.collect {} }
        runCurrent()
        val request = (w.state.value as OwnerShareState.Sharing).pending.single()
        backgroundScope.launch { w.approve(request.follower, null) }
        runCurrent()
        assertEquals(FollowStatus.Active, ((f.state.value) as FollowState.Following).status)
    }
}

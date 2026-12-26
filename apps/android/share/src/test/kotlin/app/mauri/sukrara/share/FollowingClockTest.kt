// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share

import app.mauri.sukrara.alerts.AlertEffect
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertMachine
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertRole
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.HeardClock
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.share.OwnerFixtures.NOW
import app.mauri.sukrara.share.OwnerFixtures.crypto
import app.mauri.sukrara.share.follower.FollowerEngine
import app.mauri.sukrara.share.follower.FollowerStore
import app.mauri.sukrara.share.follower.InviteLookup
import app.mauri.sukrara.share.owner.OwnerEngine
import app.mauri.sukrara.share.owner.OwnerIdentityStore
import app.mauri.sukrara.share.owner.OwnerShareState
import app.mauri.sukrara.share.owner.SeenWraps
import app.mauri.sukrara.share.owner.usecase.CreateIdentity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant

/**
 * The follower's phone has its clock set back (#396), the whole way: the wearer's engine sends over a relay in memory, the follower's
 * takes it in, and the alert rules decide, as the apps run them. The wearer's phone goes by the right time. (The hub's part is
 * `GlucoseHubTest`'s, the Mac's and the iPhone's same hour `FollowingClockTests`.)
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FollowingClockTest {
    private val ctx = OwnerFixtures.context()

    /** Each minute of the same hour: the newest reading, how old the follower's phone takes it to be, what rings. */
    private fun hour(back: Long): List<String> {
        val minutes = mutableListOf<String>()
        runTest {
            val right = FakeClock(Instant.ofEpochSecond(NOW))
            val device = FakeClock(Instant.ofEpochSecond(NOW))
            var ms = 0L
            val time = HeardClock(device) { ms }
            val hub = FakeHub()
            val got = mutableListOf<Reading>()
            follow(right, time, hub, got)
            val machine = AlertMachine(AlertRole.FOLLOWER_OWN, AlertSettings())

            fun now() = time.now().epochSecond

            fun rang(input: AlertInput) =
                machine.handle(input, now()).filterIsInstance<AlertEffect.Fire>().map {
                    it.firing.kind.name +
                        if (it.silent) " silent" else ""
                }
            rang(AlertInput.Source(now()))
            for (m in 1L..60) {
                val passed = Duration.ofMinutes(1)
                right.advance(passed)
                device.advance(passed)
                ms += passed.toMillis()
                advanceTimeBy(passed.toMillis())
                if (m == 6L) device.advance(Duration.ofMinutes(-back))
                val rings = mutableListOf<String>()
                if (m <= 11) {
                    val new = Reading(right.now(), if (m == 11L) 62 else 120, 0.0, SourceId.Libre3)
                    hub.state.value = hub.state.value.let { it.copy(latest = new, recent = it.recent + new) }
                    runCurrent()
                    got.lastOrNull()?.takeIf { it.t == new.t }?.let {
                        rings += rang(AlertInput.Reading(AlertReading(it.t.epochSecond, it.mgdl, it.sensorRate)))
                    }
                }
                rings += rang(AlertInput.Tick)
                val newest = got.maxByOrNull { it.t }
                minutes += "$m: ${newest?.mgdl} ${newest?.let { Duration.between(it.t, time.now()).toMinutes() }} min $rings"
            }
            if (back > 5) assertEquals(Duration.ofMinutes(back), time.behind)
        }
        return minutes
    }

    private suspend fun TestScope.follow(
        right: FakeClock,
        time: HeardClock,
        hub: FakeHub,
        got: MutableList<Reading>,
    ) {
        val bus = RelayBus()
        val store = OwnerIdentityStore(InMemorySecureStore())
        store.save(CreateIdentity(ctx)(Profile("Ana", null), NOW).state.copy(rosterPublishedAt = NOW, backupPublishedAt = NOW))
        val dispatcher = StandardTestDispatcher(testScheduler)
        val wearer =
            OwnerEngine(ctx, store, bus.link(), hub, SeenWraps.None, InMemoryTreatmentsRepository(), right, dispatcher)
                .also { it.start(backgroundScope) }
        runCurrent()
        val follower =
            FollowerEngine(
                crypto,
                FollowerStore(InMemorySecureStore(), crypto),
                { _, _ -> bus.link() },
                InMemoryReadingsRepository(),
                InMemoryTreatmentsRepository(),
                time,
                dispatcher,
            )
        var link: String? = null
        backgroundScope.launch { link = wearer.createInvite("Phone") }
        runCurrent()
        var found: InviteLookup? = null
        backgroundScope.launch { found = follower.lookUp(link!!) }
        runCurrent()
        backgroundScope.launch { follower.join((found as InviteLookup.Found).invite, Profile("Phone", null)) }
        runCurrent()
        backgroundScope.launch { follower.readings.collect { got += it } }
        runCurrent()
        val request = (wearer.state.value as OwnerShareState.Sharing).pending.single()
        backgroundScope.launch { wearer.approve(request.follower, null) }
        runCurrent()
    }

    @Test fun `the same hour whatever the follower's clock says`() {
        val right = hour(back = 0)
        assertEquals("the low at once: $right", 10, right.indexOfFirst { "LOW" in it })
        assertEquals("no data comes: $right", true, right.any { "NO_DATA" in it })
        for (back in listOf(4L, 30, 90)) assertEquals("$back min back", right.joinToString("\n"), hour(back).joinToString("\n"))
    }
}

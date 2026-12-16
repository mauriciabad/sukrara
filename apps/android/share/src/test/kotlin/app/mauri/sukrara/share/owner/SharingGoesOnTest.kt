// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.owner

import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.protocol.event.EventFactory
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.event.Rumor
import app.mauri.sukrara.share.FakeHub
import app.mauri.sukrara.share.FakeRelayTransport
import app.mauri.sukrara.share.OwnerFixtures
import app.mauri.sukrara.share.ble.FakeNearbyServer
import app.mauri.sukrara.share.transport.RelayTransport
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant

/** #315: the wearer's followers depend on sharing: a part of it that fails never leaves it half running or deaf. */
@OptIn(ExperimentalCoroutinesApi::class)
class SharingGoesOnTest {
    private val relay = FakeRelayTransport()

    private fun TestScope.engine(
        transport: RelayTransport = relay,
        seen: SeenWraps = SeenWraps.None,
    ) = OwnerEngine(
        OwnerFixtures.context(),
        OwnerIdentityStore(InMemorySecureStore()),
        transport,
        FakeHub(),
        seen,
        InMemoryTreatmentsRepository(),
        FakeClock(Instant.ofEpochSecond(OwnerFixtures.NOW)),
        StandardTestDispatcher(testScheduler),
        nearby = FakeNearbyServer(),
    )

    /** The jobs of a start that failed half-way used to count as running: every later start returned at once. */
    @Test fun aStartThatFailsHalfWayIsDoneAgainWhole() =
        runTest {
            var fails = false
            val flaky =
                object : RelayTransport by relay {
                    override fun start() = if (fails) error("no network stack") else relay.start()
                }
            val e = engine(flaky)
            e.createIdentity(backgroundScope, Profile("Ana", null))
            runCurrent()
            e.stop()
            relay.subscriptions.clear()
            fails = true
            assertTrue(runCatching { e.start(backgroundScope) }.isFailure)
            fails = false
            relay.subscriptions.clear()
            e.start(backgroundScope)
            runCurrent()
            assertEquals("its inbox and its own events are asked for again", 2, relay.subscriptions.size)
            e.stop()
        }

    /** An event that can't be handled (the phone can't store it) costs that one only: the next request arrives at once. */
    @Test fun anEventThatFailsNeverStopsTheNext() =
        runTest {
            val asked = mutableListOf<String>()
            val seen =
                object : SeenWraps {
                    override suspend fun seen(id: String): Boolean {
                        asked += id
                        if (asked.size == 1) throw IOException("disk full")
                        return false
                    }

                    override suspend fun mark(
                        id: String,
                        at: Long,
                    ) = Unit
                }
            val e = engine(seen = seen)
            e.createIdentity(backgroundScope, Profile("Ana", null))
            runCurrent()
            val me = e.identityKey()!!
            val someone = OwnerFixtures.crypto.generate()
            repeat(2) { i ->
                val wrap =
                    EventFactory(OwnerFixtures.crypto).gift(
                        someone,
                        me.public,
                        Rumor.Leave,
                        OwnerFixtures.NOW + i,
                        OwnerFixtures.NOW + 1_000,
                    )
                relay.deliver("inbox", wrap)
            }
            runCurrent()
            assertEquals(2, asked.size)
            e.stop()
        }
}

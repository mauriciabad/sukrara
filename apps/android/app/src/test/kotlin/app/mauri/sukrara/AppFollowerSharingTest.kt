// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.protocol.KeyPair
import app.mauri.sukrara.protocol.NostrCrypto
import app.mauri.sukrara.protocol.PublicKeyHex
import app.mauri.sukrara.protocol.SecretKey
import app.mauri.sukrara.protocol.ble.BleMessages
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.follow.FollowStatus
import app.mauri.sukrara.protocol.invite.Invite
import app.mauri.sukrara.share.follower.AskedBeside
import app.mauri.sukrara.share.follower.FollowState
import app.mauri.sukrara.share.follower.FollowerEngine
import app.mauri.sukrara.share.follower.FollowerStore
import app.mauri.sukrara.share.follower.JoinResult
import app.mauri.sukrara.share.follower.NearbyOffer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/** #392: whom this phone asks to follow says nothing of the history here: asking never deletes it, whoever's it is. */
class AppFollowerSharingTest {
    private val clock = FakeClock()
    private val readings = InMemoryReadingsRepository()
    private val events = mutableListOf<String>()
    private val ana = PublicKeyHex("ab".repeat(32))
    private val invite = Invite(ana, "t".repeat(22), Long.MAX_VALUE, emptyList(), Profile("Ana", null))
    private val offer = NearbyOffer("phone", BleMessages.Pairing(ana, emptyList(), "t".repeat(22), Long.MAX_VALUE, null, "c".repeat(64)))

    /** A join makes a key and sends nothing before something connects: no other crypto is asked for. */
    private val crypto =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(NostrCrypto::class.java)) { _, method, _ ->
            check(method.name == "generate") { method.name }
            KeyPair(SecretKey.ofHex("01".repeat(32))!!, PublicKeyHex("cd".repeat(32)))
        } as NostrCrypto

    private fun TestScope.sharing() =
        AppFollowerSharing(
            FollowerEngine(
                crypto,
                FollowerStore(InMemorySecureStore(), crypto),
                { _, _ -> error("nothing connects before the service or the request's own listening does") },
                readings,
                InMemoryTreatmentsRepository(),
                clock,
                StandardTestDispatcher(testScheduler),
            ),
            resetMonitoring = { events += "reset:$it" },
            startMonitoring = { events += "start" },
        )

    private suspend fun history() {
        readings.deleteAll()
        readings.upsert(listOf(Reading(clock.now().minusSeconds(60), 111, null, SourceId.LibreLinkUp)))
    }

    private suspend fun assertKept(at: String) = assertEquals(at, 111, readings.latest().first()?.mgdl)

    @Test fun `a join, its codes that differ and its cancel delete nothing`() =
        runTest {
            for (beside in listOf(null, AskedBeside("theirs", "person-1", same = false))) {
                history()
                val sharing = sharing()
                assertEquals(JoinResult.Joined, sharing.join(invite, null, beside))
                assertKept("joined, beside=$beside")
                assertEquals(FollowStatus.New, (sharing.state.value as FollowState.Following).status)
                if (beside != null) assertTrue(sharing.cancelRequest())
                assertKept("cancelled, beside=$beside")

                val nearby = sharing()
                assertEquals(JoinResult.Joined, nearby.joinNearby(offer, null, beside))
                assertKept("joined nearby, beside=$beside")
                assertTrue(nearby.confirmNearby(same = false))
                assertEquals(FollowState.NotFollowing, nearby.state.value)
                assertKept("codes differ, beside=$beside")
            }
        }
}

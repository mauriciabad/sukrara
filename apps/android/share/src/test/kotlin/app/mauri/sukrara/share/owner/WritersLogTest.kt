// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.owner

import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.protocol.SecretKey
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.testing.ContractFiles
import app.mauri.sukrara.share.FakeHub
import app.mauri.sukrara.share.FakeRelayTransport
import app.mauri.sukrara.share.OwnerFixtures
import app.mauri.sukrara.share.OwnerFixtures.crypto
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.time.Instant

/**
 * [OwnerEngine.added]: the wearer's device says that all the writers logged is here only when it is in the log, so that an answer about the
 * treatments leaves none out unsaid. The events are those of contracts/protocol/sync/other-version.json.
 */
class WritersLogTest {
    private val fx = ContractFiles.json("protocol/sync/other-version.json")
    private val now = text("now").toLong()

    private fun text(name: String) = fx.getValue(name).jsonPrimitive.content

    private fun event(name: String) =
        SignedEvent.parse(
            fx
                .getValue("events")
                .jsonObject
                .getValue(name)
                .toString(),
        )!!

    private fun key(name: String) =
        crypto.keyPair(
            SecretKey.ofHex(
                fx
                    .getValue("keys")
                    .jsonObject
                    .getValue(name)
                    .jsonObject
                    .getValue("sec")
                    .jsonPrimitive.content,
            )!!,
        )!!

    private val relay = FakeRelayTransport()
    private val told = mutableListOf<String>()

    private suspend fun TestScope.starts(log: TreatmentsRepository, at: Long = now) {
        val w = key("W").public.hex
        val store = OwnerIdentityStore(InMemorySecureStore())
        store.save(
            OwnerState(
                identityHex = key("I").secret.revealHex(),
                deviceHex = key("D").secret.revealHex(),
                sid = text("sid"),
                epochs = listOf(EpochKey(1, key("G1").secret.revealHex())),
                followers = listOf(FollowerRecord(w, "Ana", now - 1000)),
                writers = setOf(w),
                rosterPublishedAt = at,
                backupPublishedAt = at,
            ),
        )
        val clock = FakeClock(Instant.ofEpochSecond(at))
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engine = OwnerEngine(OwnerFixtures.context(), store, relay, FakeHub(), SeenWraps.None, log, clock, dispatcher)
        backgroundScope.launch { engine.added.collect { told += it } }
        engine.start(backgroundScope)
        runCurrent()
    }

    /** A relay gives [events] and comes to its end; how often the engine said until then that all is here. */
    private suspend fun TestScope.given(vararg events: String): Int {
        events.forEach { relay.deliver("writers", event(it)) }
        relay.ended("writers")
        runCurrent()
        return told.size
    }

    @Test fun allIsHereOnceItIsInTheLog() =
        runTest {
            val log = InMemoryTreatmentsRepository()
            starts(log)
            assertEquals(1, given("writer-readable"))
            assertEquals(30.0, log.get("e0000000-0000-4000-8000-00000000000e")!!.treatment.amount, 0.0)
            assertEquals("again, and it is there already", 2, given("writer-readable"))
            assertEquals("none", 3, given())
        }

    @Test fun oneOfAnotherVersionIsMissing() =
        runTest {
            starts(InMemoryTreatmentsRepository())
            assertEquals(0, given("writer-older", "writer-readable"))
            assertEquals("each end speaks for what came before it", 1, given("writer-readable"))
        }

    @Test fun oneThatNoQuestionReachesBackToIsNotMissed() =
        runTest {
            starts(InMemoryTreatmentsRepository(), at = now + 4 * 86_400)
            assertEquals(1, given("writer-older"))
        }

    @Test fun oneThatTheLogDidNotTakeIsMissing() =
        runTest {
            val none = InMemoryTreatmentsRepository()
            starts(
                object : TreatmentsRepository by none {
                    override suspend fun upsertIfNewer(record: TreatmentRecord) = false
                },
            )
            assertEquals(0, given("writer-readable"))
        }

    @Test fun oneThatFailedIsMissing() =
        runTest {
            val none = InMemoryTreatmentsRepository()
            starts(
                object : TreatmentsRepository by none {
                    override suspend fun upsertIfNewer(record: TreatmentRecord): Boolean = throw IOException("full")
                },
            )
            assertEquals(0, given("writer-readable"))
        }
}

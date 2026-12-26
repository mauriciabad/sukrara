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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant

/**
 * [OwnerEngine.untilAdded]: the wearer's device says that all the writers logged is here only when it is in the log, so that an answer about the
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

    private suspend fun TestScope.starts(log: TreatmentsRepository, relay: FakeRelayTransport, at: Long = now): OwnerEngine {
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
        engine.start(backgroundScope)
        runCurrent()
        return engine
    }

    /** Asked for all of it, the relay gives [events] and comes to its end: whether the engine says that all is here. */
    private suspend fun TestScope.isAllHere(engine: OwnerEngine, relay: FakeRelayTransport, vararg events: String): Boolean {
        val all = backgroundScope.launch { engine.untilAdded() }
        runCurrent()
        assertFalse("before the end", all.isCompleted)
        events.forEach { relay.deliver("writers", event(it)) }
        relay.ended("writers")
        runCurrent()
        return all.isCompleted.also { all.cancel() }
    }

    @Test fun allIsHereOnceItIsInTheLog() =
        runTest {
            val log = InMemoryTreatmentsRepository()
            val relay = FakeRelayTransport()
            val engine = starts(log, relay)
            assertTrue(isAllHere(engine, relay, "writer-readable"))
            assertEquals(30.0, log.get("e0000000-0000-4000-8000-00000000000e")!!.treatment.amount, 0.0)
            assertTrue("again, and it is there already", isAllHere(engine, relay, "writer-readable"))
            assertTrue("none", isAllHere(engine, relay))
            assertEquals("asked each time", 3, relay.checks)
        }

    /** One relay may have lost the newest: another one has to come to its end too. */
    @Test fun oneOfSeveralRelaysIsNotEnough() =
        runTest {
            val relay = FakeRelayTransport(hosts = listOf("a.relay", "b.relay", "c.relay"))
            val engine = starts(InMemoryTreatmentsRepository(), relay)
            val all = backgroundScope.launch { engine.untilAdded() }
            runCurrent()
            relay.ended("writers", "a.relay")
            relay.ended("writers", "a.relay")
            relay.ended("inbox", "b.relay")
            runCurrent()
            assertFalse(all.isCompleted)
            relay.deliver("writers", event("writer-readable"), "b.relay")
            relay.ended("writers", "b.relay")
            runCurrent()
            assertTrue(all.isCompleted)
        }

    @Test fun oneOfAnotherVersionIsMissing() =
        runTest {
            val relay = FakeRelayTransport()
            val engine = starts(InMemoryTreatmentsRepository(), relay)
            assertFalse(isAllHere(engine, relay, "writer-older", "writer-readable"))
            assertTrue("each end speaks for what came before it", isAllHere(engine, relay, "writer-readable"))
        }

    @Test fun oneThatNoQuestionReachesBackToIsNotMissed() =
        runTest {
            val relay = FakeRelayTransport()
            assertTrue(isAllHere(starts(InMemoryTreatmentsRepository(), relay, at = now + 4 * 86_400), relay, "writer-older"))
        }

    @Test fun oneThatTheLogDidNotTakeIsMissing() =
        runTest {
            val none = InMemoryTreatmentsRepository()
            val relay = FakeRelayTransport()
            val full =
                object : TreatmentsRepository by none {
                    override suspend fun upsertIfNewer(record: TreatmentRecord) = false
                }
            assertFalse(isAllHere(starts(full, relay), relay, "writer-readable"))
        }

    @Test fun oneThatFailedIsMissing() =
        runTest {
            val none = InMemoryTreatmentsRepository()
            val relay = FakeRelayTransport()
            val fails =
                object : TreatmentsRepository by none {
                    override suspend fun upsertIfNewer(record: TreatmentRecord): Boolean = throw IOException("full")
                }
            assertFalse(isAllHere(starts(fails, relay), relay, "writer-readable"))
        }
}

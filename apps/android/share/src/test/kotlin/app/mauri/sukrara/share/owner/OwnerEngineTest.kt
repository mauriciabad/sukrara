// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.owner

import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.GlucoseHub
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.protocol.KeyPair
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.event.AlertPayload
import app.mauri.sukrara.protocol.event.Avatar
import app.mauri.sukrara.protocol.event.LivePayload
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.event.ReadingsCodec
import app.mauri.sukrara.protocol.event.Rumor
import app.mauri.sukrara.protocol.event.SensorLife
import app.mauri.sukrara.protocol.invite.InviteLink
import app.mauri.sukrara.share.FakeNetworkWatch
import app.mauri.sukrara.share.FakeRelayTransport
import app.mauri.sukrara.share.OwnerFixtures
import app.mauri.sukrara.share.OwnerFixtures.NOW
import app.mauri.sukrara.share.OwnerFixtures.crypto
import app.mauri.sukrara.share.owner.usecase.CreateIdentity
import app.mauri.sukrara.share.owner.usecase.RemoveFollower
import app.mauri.sukrara.share.owner.usecase.RestoreIdentity
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class OwnerEngineTest {
    private val ctx = OwnerFixtures.context()
    private val relay = FakeRelayTransport()
    private val store = OwnerIdentityStore(InMemorySecureStore())

    private val network = FakeNetworkWatch()

    private fun TestScope.engine() =
        OwnerEngine(
            ctx,
            store,
            relay,
            NoHub,
            SeenWraps.None,
            InMemoryTreatmentsRepository(),
            FakeClock(Instant.ofEpochSecond(NOW)),
            StandardTestDispatcher(testScheduler),
            network = network,
        )

    /**
     * #78: the network watch (relays reconnect at once when the network comes back) runs exactly while sharing does:
     * opened by the start, closed by the stop, so no callback is left registered for a sharing that ended.
     */
    @Test fun theNetworkWatchRunsOnlyWhileSharingRuns() =
        runTest {
            store.save(CreateIdentity(ctx)(null, NOW).state)
            val e = engine()
            assertEquals("nothing before the start", 0, network.opened)
            e.start(backgroundScope)
            runCurrent()
            assertEquals(1, network.open)
            network.networkBack()
            assertEquals(1, relay.reconnects)

            e.stop()
            runCurrent()
            assertEquals(0, network.open)
            assertEquals(1, network.closed)
            network.networkBack()
            assertEquals("a stopped sharing hears nothing", 1, relay.reconnects)

            e.start(backgroundScope)
            runCurrent()
            assertEquals("a new start opens one again", 1, network.open)
            e.stop()
        }

    /**
     * #265: a roster and backup published in another sharing version go out again at the next start (followers and a
     * restore read only the current one), however fresh they are; then not again until they are due.
     */
    @Test fun anotherVersionsRosterAndBackupGoOutAgainAtStart() =
        runTest {
            val s = CreateIdentity(ctx)(null, NOW).state
            store.save(
                s.copy(controlV = Wire.V - 1, rosterPublishedAt = NOW - 60, backupPublishedAt = NOW - 60, pendingControl = emptyList()),
            )
            val e = engine()
            e.start(backgroundScope)
            runCurrent()
            assertTrue(relay.published.any { it.tag("d") == Wire.rosterD(s.sid) })
            assertTrue(relay.published.any { it.tag("d") == Wire.backupD(s.identity(crypto).public) })
            assertEquals(Wire.V, (store.load() as OwnerIdentityStore.Load.Loaded).state.controlV)
            e.stop()
        }

    /** A phone with no identity shares nothing: it watches no network either. */
    @Test fun noIdentityOpensNoNetworkWatch() =
        runTest {
            val e = engine()
            e.start(backgroundScope)
            runCurrent()
            assertEquals(OwnerShareState.NoIdentity, e.state.value)
            assertEquals(0, network.opened)
        }

    @Test fun aRotationInterruptedByACrashIsResentOnStartUntilARelayAccepts() =
        runTest {
            val follower = crypto.generate()
            val base =
                CreateIdentity(ctx)(null, NOW).state.let {
                    it.copy(
                        followers = listOf(FollowerRecord(follower.public.hex, "Mac", NOW)),
                        rosterPublishedAt = NOW,
                        backupPublishedAt = NOW,
                    )
                }
            val follower2 = FollowerRecord(crypto.generate().public.hex, "Old", NOW)
            // saved before publishing, then the process died: nothing reached a relay
            // controlV: a state this version saved (another one would publish roster and backup again at start)
            val rotated =
                RemoveFollower(
                    ctx,
                )(base.copy(followers = base.followers + follower2), follower2.key, NOW)!!.state.copy(controlV = Wire.V)
            store.save(rotated)

            val e = engine()
            e.start(backgroundScope)
            runCurrent()
            val delivery =
                relay.published
                    .mapNotNull { OwnerFixtures.open(follower, it) }
                    .filterIsInstance<Rumor.KeyDelivery>()
                    .single()
            assertEquals(rotated.current.n, delivery.epoch)

            rotated.pendingControl.forEach { relay.ok(it.eventId) }
            runCurrent()
            assertTrue((store.load() as OwnerIdentityStore.Load.Loaded).state.pendingControl.isEmpty())
            e.stop()
        }

    /** #55: the wearer's sensor reaches the relays as a reading-less live event when it changes, with no reading. */
    @Test fun aSensorChangeIsPublishedWithoutAReading() =
        runTest {
            val s = CreateIdentity(ctx)(null, NOW).state.copy(rosterPublishedAt = NOW, backupPublishedAt = NOW)
            store.save(s)
            val sensor = MutableStateFlow<SensorLife?>(null)
            val e =
                OwnerEngine(
                    ctx,
                    store,
                    relay,
                    NoHub,
                    SeenWraps.None,
                    InMemoryTreatmentsRepository(),
                    FakeClock(Instant.ofEpochSecond(NOW)),
                    StandardTestDispatcher(testScheduler),
                    sensor = sensor,
                )
            e.start(backgroundScope)
            runCurrent()

            fun sensorEvents() =
                relay.published
                    .filter { it.kind == Wire.KIND_LIVE }
                    .map { ReadingsCodec.decodeLive(crypto.decrypt(s.readKey(crypto).secret, s.device(crypto).public, it.content)!!) }
            assertTrue("nothing known yet: nothing sent", sensorEvents().isEmpty())
            val fresh = SensorLife(NOW - 60, NOW + 15 * Wire.DAY, NOW + 3540)
            sensor.value = fresh
            runCurrent()
            assertEquals(listOf(LivePayload(null, fresh)), sensorEvents())
            e.stop()
        }

    @Test fun restoreNeverReplacesAWorkingIdentitySilently() =
        runTest {
            val e = engine()
            assertTrue(e.createIdentity(backgroundScope, null))
            runCurrent()
            val code = crypto.nsec(crypto.generate().secret)
            assertEquals(RestoreIdentity.Result.AlreadySharing, e.restore(backgroundScope, code, null))
            e.stop()
        }

    /** Backup › Replace this identity › Start fresh: a new identity over the working one, only when asked. */
    @Test fun startFreshReplacesAWorkingIdentityOnlyWhenConfirmed() =
        runTest {
            val e = engine()
            assertTrue(e.createIdentity(backgroundScope, Profile("Ana", null)))
            runCurrent()
            val before = (store.load() as OwnerIdentityStore.Load.Loaded).state
            assertFalse(e.createIdentity(backgroundScope, Profile("Ana", null)))
            assertEquals(before, (store.load() as OwnerIdentityStore.Load.Loaded).state)

            assertTrue(e.createIdentity(backgroundScope, Profile("Ana", null), replaceExisting = true))
            runCurrent()
            val after = (store.load() as OwnerIdentityStore.Load.Loaded).state
            assertFalse(before.identity(crypto).public == after.identity(crypto).public)
            assertTrue(e.running)
            val shown = e.state.value as OwnerShareState.Sharing
            assertEquals("Ana", shown.profile?.name)
            assertTrue(shown.followers.isEmpty())
            // the new identity's own backup goes out; the old one publishes nothing more
            assertTrue(relay.published.any { it.pubkey == after.identity(crypto).public.hex })
            e.stop()
        }

    /** Backup › Replace this identity › Restore: another identity over the working one; its own code changes nothing. */
    @Test fun restoreReplacesAWorkingIdentityWhenConfirmedButNeverWithItself() =
        runTest {
            val e = engine()
            assertTrue(e.createIdentity(backgroundScope, Profile("Ana", null)))
            runCurrent()
            val mine = (store.load() as OwnerIdentityStore.Load.Loaded).state
            val own = crypto.nsec(mine.identity(crypto).secret)
            assertEquals(RestoreIdentity.Result.SameIdentity, e.restore(backgroundScope, own, null, replaceExisting = true))
            assertEquals(mine, (store.load() as OwnerIdentityStore.Load.Loaded).state)

            val other = CreateIdentity(ctx)(Profile("Ana", null), NOW - 50)
            relay.stored += other.publish.filter { it.kind == Wire.KIND_DATA }
            val code = crypto.nsec(other.state.identity(crypto).secret)
            val restored = e.restore(backgroundScope, code, null, replaceExisting = true)
            assertTrue(restored is RestoreIdentity.Result.Restored)
            runCurrent()
            val now = (store.load() as OwnerIdentityStore.Load.Loaded).state
            assertEquals(other.state.identity(crypto).public, now.identity(crypto).public)
            assertTrue(e.running)
            e.stop()
        }

    @Test fun anUnreadableIdentityIsABlockingStateAndCreateIsRefused() =
        runTest {
            val secure = InMemorySecureStore().also { it.write(OwnerIdentityStore.NAME, "garbage".encodeToByteArray()) }
            val e =
                OwnerEngine(
                    ctx,
                    OwnerIdentityStore(secure),
                    relay,
                    NoHub,
                    SeenWraps.None,
                    InMemoryTreatmentsRepository(),
                    FakeClock(),
                    StandardTestDispatcher(testScheduler),
                )
            e.start(backgroundScope)
            runCurrent()
            assertEquals(OwnerShareState.IdentityUnreadable(transient = false), e.state.value)
            assertEquals(false, e.createIdentity(backgroundScope, null))
            // the person begins anew: only over what can't be read
            assertEquals(true, e.giveUp())
            assertEquals(OwnerShareState.NoIdentity, e.state.value)
            assertEquals(false, e.giveUp())
            assertEquals(true, e.createIdentity(backgroundScope, null))
            assertEquals(false, e.giveUp())
            e.stop()
        }

    @Test fun theTreatmentLogFollowsEveryNewEpochAndWritersGetASubscription() =
        runTest {
            val repo = InMemoryTreatmentsRepository()
            repo.upsertIfNewer(
                TreatmentRecord(
                    Treatment(
                        "a0000000-0000-4000-8000-00000000000a",
                        TreatmentKind.Carbs,
                        20.0,
                        Instant.ofEpochSecond(NOW - 600),
                        modifiedAt = Instant.ofEpochSecond(NOW - 600),
                        origin = TreatmentOrigin.Phone,
                    ),
                ),
            )
            val ana = crypto.generate().public.hex
            val bob = crypto.generate().public.hex
            val followers = listOf(FollowerRecord(ana, "Ana", NOW), FollowerRecord(bob, "Bob", NOW))
            store.save(CreateIdentity(ctx)(null, NOW).state.copy(followers = followers))
            val e =
                OwnerEngine(
                    ctx,
                    store,
                    relay,
                    NoHub,
                    SeenWraps.None,
                    repo,
                    FakeClock(Instant.ofEpochSecond(NOW)),
                    StandardTestDispatcher(testScheduler),
                )
            e.start(backgroundScope)
            runCurrent()

            fun treatmentGks() =
                relay.published
                    .filter { it.tag("c") != null && it.kind == app.mauri.sukrara.protocol.Wire.KIND_DATA }
                    .map { it.tag("gk") }
            assertEquals(1, treatmentGks().size)

            e.setWriter(ana, allowed = true)
            assertEquals(
                listOf(ana),
                relay.subscriptions
                    .getValue("writers")
                    .single()
                    .authors,
            )
            e.remove(bob)
            runCurrent()
            // republished under the new epoch's key
            assertEquals(2, treatmentGks().distinct().size)
            e.remove(ana)
            assertTrue("writers" !in relay.subscriptions)
            e.stop()
        }

    @Test fun profileWritersAndBackupReachTheState() =
        runTest {
            val e = engine()
            assertTrue(e.createIdentity(backgroundScope, Profile("Alex", null)))
            runCurrent()
            val before = e.state.value as OwnerShareState.Sharing
            assertEquals("Alex", before.profile?.name)
            assertFalse(before.backedUp)

            val avatar = Avatar.v1(1, "rings", 0, 3)
            assertTrue(e.setProfile(Profile("Núria", avatar)))
            assertEquals(Profile("Núria", avatar), (e.state.value as OwnerShareState.Sharing).profile)

            // a refused save records nothing
            assertFalse(e.saveToPasswordManager { _, _ -> false })
            assertFalse((e.state.value as OwnerShareState.Sharing).backedUp)
            // a code made but not kept isn't a backup either
            assertTrue(e.exportRecovery("correct horse battery")!!.startsWith("ncryptsec1"))
            assertFalse((e.state.value as OwnerShareState.Sharing).backedUp)
            var saved: Pair<String, String>? = null
            assertTrue(e.saveToPasswordManager { id, secret -> true.also { saved = id to secret } })
            assertTrue(saved!!.first.startsWith("Sukrara · npub1"))
            assertTrue(saved!!.second.startsWith("nsec1"))
            assertTrue((e.state.value as OwnerShareState.Sharing).backedUp)
            assertEquals(NOW, (store.load() as OwnerIdentityStore.Load.Loaded).state.passwordManagerSavedAt)
            e.stop()
        }

    @Test fun aLeakedInviteIsAllowedOnlyWithTheCodeFromTheFollowersPhone() =
        runTest {
            val e = engine()
            assertTrue(e.createIdentity(backgroundScope, null))
            runCurrent()
            val link = InviteLink.parse(e.createInvite("Mom")!!)!!
            val s = (store.load() as OwnerIdentityStore.Load.Loaded).state
            val mom = crypto.generate()
            relay.deliver("inbox", OwnerFixtures.request(mom, s, link.token, "Mom"))
            runCurrent()
            relay.deliver("inbox", OwnerFixtures.request(crypto.generate(), s, link.token, "Mom"))
            runCurrent()
            val request = e.pendingRequest(mom.public.hex)!!
            assertEquals(1, request.others)
            assertEquals(ApproveResult.NeedsCode, e.approve(mom.public.hex))
            assertEquals(ApproveResult.NeedsCode, e.approve(mom.public.hex, typedCode = "0000".takeIf { it != request.code } ?: "1111"))
            assertEquals(ApproveResult.Allowed, e.approve(mom.public.hex, typedCode = request.code))
            assertEquals(ApproveResult.Gone, e.approve(mom.public.hex, typedCode = request.code))
            e.stop()
        }

    /** [name] opens a new invite and is allowed. */
    private suspend fun OwnerEngine.allow(test: TestScope, name: String): KeyPair {
        val key = crypto.generate()
        val link = InviteLink.parse(createInvite(name)!!)!!
        val s = (store.load() as OwnerIdentityStore.Load.Loaded).state
        relay.deliver("inbox", OwnerFixtures.request(key, s, link.token, name))
        test.runCurrent()
        assertEquals(ApproveResult.Allowed, approve(key.public.hex))
        return key
    }

    /**
     * Allowed with no internet, and it was the wrong person: the key that waited for a relay is never theirs, nor the one before it,
     * which a new key had already taken the place of here. That it ended reaches them, and the others keep what waits for them.
     */
    @Test fun whoIsRemovedBeforeARelayCameNeverGetsTheKey() =
        runTest {
            val e = engine()
            assertTrue(e.createIdentity(backgroundScope, null))
            runCurrent()

            fun waitsFor(key: KeyPair) = relay.waiting.mapNotNull { OwnerFixtures.open(key, it) }
            val mom = e.allow(this, "Mom")
            val gone = e.allow(this, "Gone")
            val wrong = e.allow(this, "Wrong")
            // a new key for whoever stays: another one waits for each
            e.remove(gone.public.hex)
            runCurrent()
            assertEquals(2, waitsFor(wrong).count { it is Rumor.KeyDelivery })
            e.remove(wrong.public.hex)
            runCurrent()
            assertEquals(listOf<Rumor>(Rumor.Revoked), waitsFor(wrong))
            assertEquals(listOf<Rumor>(Rumor.Revoked), waitsFor(gone))
            assertEquals(3, waitsFor(mom).count { it is Rumor.KeyDelivery })
            e.stop()
        }

    /** The last one is removed: what waited of the glucose under a key they have is sent to nobody. While others follow, it is. */
    @Test fun withTheLastFollowerWhatWaitedOfTheGlucoseGoes() =
        runTest {
            val e = engine()
            assertTrue(e.createIdentity(backgroundScope, null))
            runCurrent()

            fun alerts() = relay.waiting.count { it.kind == Wire.KIND_ALERT }
            val mom = e.allow(this, "Mom")
            val dad = e.allow(this, "Dad")
            e.publishAlert(
                AlertPayload("a1", "low", fire = true, at = NOW, t = NOW - 30, sgv = 65, rate = -1.0, threshold = 70.0, n = 1, tr = 0),
            )
            e.remove(mom.public.hex)
            runCurrent()
            assertEquals(1, alerts())
            e.remove(dad.public.hex)
            runCurrent()
            assertEquals(0, alerts())
            assertEquals(listOf<Rumor>(Rumor.Revoked), relay.waiting.mapNotNull { OwnerFixtures.open(dad, it) })
            e.stop()
        }

    /** PROTOCOL-v2 "Replace the identity", 4: without internet, and replaced: of the old identity only that it ended goes out later. */
    @Test fun aReplacedIdentitySendsNothingMoreButThatItEnded() =
        runTest {
            val e = engine()
            assertTrue(e.createIdentity(backgroundScope, null))
            runCurrent()
            val gone = e.allow(this, "Gone")
            val wrong = e.allow(this, "Wrong")
            e.remove(gone.public.hex)
            runCurrent()
            e.publishAlert(
                AlertPayload("a1", "low", fire = true, at = NOW, t = NOW - 30, sgv = 65, rate = -1.0, threshold = 70.0, n = 1, tr = 0),
            )
            val old =
                relay.waiting
                    .filter { it.kind != Wire.KIND_WRAP }
                    .map { it.pubkey }
                    .toSet()
            assertTrue(old.isNotEmpty())
            val replaced = async { e.createIdentity(backgroundScope, null, replaceExisting = true) }
            advanceTimeBy(15_001)
            assertTrue(replaced.await())
            runCurrent()

            // the same notice twice: the new identity takes it along
            fun waitsFor(key: KeyPair) = relay.waiting.distinctBy { it.id }.mapNotNull { OwnerFixtures.open(key, it) }
            assertEquals(listOf<Rumor>(Rumor.Revoked), waitsFor(wrong))
            assertEquals(listOf<Rumor>(Rumor.Revoked), waitsFor(gone))
            assertTrue(relay.waiting.none { it.pubkey in old })
            // the new one's own goes out
            assertTrue(relay.waiting.any { it.kind != Wire.KIND_WRAP })
            e.stop()
        }

    /** docs/40: *Let them add treatments* on the invite reaches the request and, unless changed at Allow, the roster. */
    @Test fun theInvitesCanAddTreatmentsChoiceStartsTheRequestAndAllowMayChangeIt() =
        runTest {
            val e = engine()
            assertTrue(e.createIdentity(backgroundScope, null))
            runCurrent()

            suspend fun s() = (store.load() as OwnerIdentityStore.Load.Loaded).state
            val dad = crypto.generate()
            val dadLink = InviteLink.parse(e.createInvite("Dad", writer = true)!!)!!
            relay.deliver("inbox", OwnerFixtures.request(dad, s(), dadLink.token, "Dad"))
            runCurrent()
            assertTrue(e.pendingRequest(dad.public.hex)!!.writer)
            // as the invite was made: a writer from the first roster
            assertEquals(ApproveResult.Allowed, e.approve(dad.public.hex))
            assertTrue(dad.public.hex in (e.state.value as OwnerShareState.Sharing).writers)

            val mom = crypto.generate()
            val momLink = InviteLink.parse(e.createInvite("Mom", writer = true)!!)!!
            relay.deliver("inbox", OwnerFixtures.request(mom, s(), momLink.token, "Mom"))
            runCurrent()
            // switched off in the approve dialog: only sees
            assertEquals(ApproveResult.Allowed, e.approve(mom.public.hex, writer = false))
            assertFalse(mom.public.hex in (e.state.value as OwnerShareState.Sharing).writers)

            val kid = crypto.generate()
            val kidLink = InviteLink.parse(e.createInvite("Kid")!!)!!
            relay.deliver("inbox", OwnerFixtures.request(kid, s(), kidLink.token, "Kid"))
            runCurrent()
            assertFalse(e.pendingRequest(kid.public.hex)!!.writer)
            // the default invite, switched on at Allow
            assertEquals(ApproveResult.Allowed, e.approve(kid.public.hex, writer = true))
            assertTrue(kid.public.hex in (e.state.value as OwnerShareState.Sharing).writers)
            e.stop()
        }

    private object NoHub : GlucoseHub {
        override val state = MutableStateFlow(GlucoseState.Initial)

        override suspend fun ingest(readings: List<Reading>, from: SourceId) = Unit

        override fun setSource(status: SourceStatus) = Unit

        override fun setSensor(sensor: SensorState) = Unit

        override fun setAlerts(alerts: AlertUiState) = Unit

        override fun setLink(link: LinkState?) = Unit
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.follower

import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.SecretUnreadableException
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.TreatmentDelivery
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.core.testing.SleepingPhone
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.ble.BleMessages
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.event.Rumor
import app.mauri.sukrara.protocol.event.RumorCodec
import app.mauri.sukrara.protocol.event.SensorLife
import app.mauri.sukrara.protocol.event.SettingsCodec
import app.mauri.sukrara.protocol.event.SettingsPayload
import app.mauri.sukrara.protocol.event.StatusPayload
import app.mauri.sukrara.protocol.event.TreatmentCodec
import app.mauri.sukrara.protocol.event.TreatmentPayload
import app.mauri.sukrara.protocol.follow.FollowStatus
import app.mauri.sukrara.protocol.follow.LeaveOutbox
import app.mauri.sukrara.protocol.invite.Invite
import app.mauri.sukrara.protocol.invite.NearbyPairing
import app.mauri.sukrara.share.FakeNetworkWatch
import app.mauri.sukrara.share.FakeRelayTransport
import app.mauri.sukrara.share.OwnerFixtures
import app.mauri.sukrara.share.OwnerFixtures.NOW
import app.mauri.sukrara.share.OwnerFixtures.crypto
import app.mauri.sukrara.share.owner.OwnerState
import app.mauri.sukrara.share.owner.usecase.ApproveRequest
import app.mauri.sukrara.share.owner.usecase.CreateIdentity
import app.mauri.sukrara.share.owner.usecase.CreateInvite
import app.mauri.sukrara.share.owner.usecase.DenyRequest
import app.mauri.sukrara.share.owner.usecase.HandleInbox
import app.mauri.sukrara.share.owner.usecase.InboxSignal
import app.mauri.sukrara.share.owner.usecase.OpenNearbyPairing
import app.mauri.sukrara.share.owner.usecase.PublishReadings
import app.mauri.sukrara.share.owner.usecase.PublishStatus
import app.mauri.sukrara.share.owner.usecase.RemoveFollower
import app.mauri.sukrara.share.owner.usecase.SetWriter
import app.mauri.sukrara.share.owner.usecase.SyncTreatments
import app.mauri.sukrara.share.owner.usecase.TreatmentWire
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The follower engine against a fake relay, with the wearer's real use-cases on the other side. Synthetic keys and values. */
class FollowerEngineTest {
    private val ctx = OwnerFixtures.context()
    private val clock = FakeClock(Instant.ofEpochSecond(NOW))
    private val secure = InMemorySecureStore()
    private val readings = InMemoryReadingsRepository()

    /** The phone has no room left: the log refuses what comes in. */
    private var full = false
    private val stored = InMemoryTreatmentsRepository()
    private val treatments =
        object : TreatmentsRepository by stored {
            override suspend fun upsertIfNewer(record: TreatmentRecord): Boolean {
                if (full) throw java.io.IOException("disk full")
                return stored.upsertIfNewer(record)
            }
        }
    private val lookup = FakeRelayTransport()
    private val relay = FakeRelayTransport()
    private var links = mutableListOf<LinkState?>()
    private val notices = mutableListOf<FollowerNotice>()

    private val wearer0 = CreateIdentity(ctx)(Profile("Ana", null), NOW).state
    private val created = CreateInvite(ctx)(wearer0, "Phone", NOW)
    private val inviteWrap = created.step.publish.first { it.kind == Wire.KIND_WRAP }

    private var cacheWritesFail = false
    private val settingsCache =
        object : StateStore<WearerSettingsCache> {
            private val inner = InMemoryStateStore(WearerSettingsCache())
            override val data = inner.data

            override suspend fun update(transform: (WearerSettingsCache) -> WearerSettingsCache) {
                if (cacheWritesFail) throw java.io.IOException("disk full")
                inner.update(transform)
            }
        }

    private fun TestScope.engine(
        timeoutMs: Long = 25_000,
        secureStore: SecureStore = secure,
        leaves: LeaveSender? = null,
        wakes: Wakes = Wakes.none { clock.now().toEpochMilli() },
    ) = FollowerEngine(
        crypto,
        FollowerStore(secureStore, crypto),
        { _, _ -> if (lookupFirst) lookup.also { lookupFirst = false } else relay },
        readings,
        treatments,
        clock,
        StandardTestDispatcher(testScheduler),
        setLink = { links += it },
        onNotice = { n, _ -> notices += n },
        joinTimeoutMs = timeoutMs,
        settingsCache = settingsCache,
        network = network,
        leaves = leaves,
        wakes = wakes,
    )

    private val network = FakeNetworkWatch()

    /** The relays a `leave` goes to after *Stop following* (its own connection), and the outbox it is kept in. */
    private val leaveRelay = FakeRelayTransport()
    private val outbox = InMemoryStateStore(LeaveOutbox())
    private val leaveNetwork = FakeNetworkWatch()
    private var retries = 0

    private fun TestScope.leaveSender() =
        LeaveSender(outbox, { _, _ -> leaveRelay }, crypto, clock, backgroundScope, leaveNetwork) { retries++ }

    private var lookupFirst = true

    /** A writer entry's id (the wire wants a UUID). */
    private val entryId = "6f1c2b9a-0d3e-4c5f-8a7b-0123456789ab"

    private val received = mutableListOf<List<Reading>>()

    private fun TestScope.attach(e: FollowerEngine) {
        backgroundScope.launch { e.readings.collect { received += it } }
        runCurrent()
    }

    /** Looks up the invite (its wrap is on the relays) and returns what the person is shown. */
    private fun TestScope.lookedUp(e: FollowerEngine): Invite {
        lookup.stored += inviteWrap
        var found: InviteLookup? = null
        backgroundScope.launch { found = e.lookUp(created.link.link) }
        runCurrent()
        return (found as InviteLookup.Found).invite
    }

    /** Looks up, taps Follow, connects, and returns the request the follower sent. */
    private fun TestScope.joined(e: FollowerEngine): SignedEvent {
        val invite = lookedUp(e)
        var result: JoinResult? = null
        backgroundScope.launch { result = e.join(invite, Profile("Bea", null)) }
        runCurrent()
        assertEquals(JoinResult.Joined, result)
        attach(e)
        return relay.published.single { it.kind == Wire.KIND_WRAP }
    }

    /** The wearer receives [request] and approves it: what it publishes. */
    private fun approve(request: SignedEvent): Pair<OwnerState, List<SignedEvent>> {
        val handled = HandleInbox(ctx)(created.step.state, request, NOW)
        val follower =
            handled.step.state.pending
                .single()
                .follower
        val step = ApproveRequest(ctx)(handled.step.state, follower, NOW)!!
        return step.state to step.publish
    }

    private suspend fun deliverAll(events: List<SignedEvent>) {
        events.forEach { ev ->
            val sub =
                when {
                    ev.kind == Wire.KIND_WRAP -> FollowerEngine.INBOX
                    ev.kind == Wire.KIND_LIVE || ev.kind == Wire.KIND_ALERT -> FollowerEngine.LIVE
                    else -> FollowerEngine.ROSTER
                }
            relay.deliver(sub, ev)
        }
    }

    /**
     * #78: the network watch (relays reconnect at once when the network comes back) runs exactly while the monitoring
     * service hosts the engine as its source: opened on connect, closed when it detaches.
     */
    @Test fun theNetworkWatchRunsOnlyWhileAttached() =
        runTest {
            val e = engine()
            val invite = lookedUp(e)
            var result: JoinResult? = null
            backgroundScope.launch { result = e.join(invite, Profile("Bea", null)) }
            runCurrent()
            assertEquals(JoinResult.Joined, result)
            assertEquals("not attached: no watch", 0, network.opened)

            val attached = backgroundScope.launch { e.readings.collect { } }
            runCurrent()
            assertEquals(1, network.open)
            network.networkBack()
            assertEquals(1, relay.reconnects)

            attached.cancel()
            runCurrent()
            assertEquals(0, network.open)
            assertEquals(1, network.closed)
            network.networkBack()
            assertEquals("detached: nothing to reconnect", 1, relay.reconnects)
        }

    @Test fun joinOpensTheInviteAndTheRequestGoesOutOnConnect() =
        runTest {
            val e = engine()
            val request = joined(e)
            assertFalse(lookup.started)
            val opened = crypto.unwrap(wearer0.identity(crypto).secret, request)!!
            val rumor = RumorCodec.decode(opened.kind, opened.content) as Rumor.Request
            assertEquals(created.link.token, rumor.token)
            assertEquals("Bea", rumor.profile?.name)
            val s = e.state.value as FollowState.Following
            assertEquals(FollowStatus.Requested, s.status)
            assertEquals("Ana", s.wearer?.name)
            assertEquals("Ana", links.last()?.wearerName)
            // only the inbox while waiting: no stream subscriptions before a key
            assertEquals(setOf(FollowerEngine.INBOX), relay.subscriptions.keys)
        }

    @Test fun lookingUpShowsWhoIsInvitingAndSavesOrSendsNothing() =
        runTest {
            val e = engine()
            val invite = lookedUp(e)
            assertEquals("Ana", invite.profile?.name)
            assertEquals(created.link.token, invite.token)
            assertFalse(lookup.started)
            // no key, no record, no request until the person taps Follow
            assertNull(secure.read(FollowerStore.NAME))
            assertEquals(FollowState.NotFollowing, e.state.value)
            assertTrue(lookup.published.isEmpty())
            assertTrue(relay.published.isEmpty())
        }

    /** Your own source goes on beside a request (#392): one reading and one treatment of it are here. */
    private suspend fun ownHistory() {
        readings.upsert(listOf(Reading(Instant.ofEpochSecond(NOW - 60), 111, null, SourceId.LibreLinkUp)))
        treatments.replace(
            TreatmentRecord(
                Treatment(
                    entryId,
                    TreatmentKind.Carbs,
                    30.0,
                    Instant.ofEpochSecond(NOW - 60),
                    modifiedAt = Instant.ofEpochSecond(NOW - 60),
                    origin = TreatmentOrigin.Phone,
                ),
            ),
        )
    }

    private suspend fun ownHistoryStays(at: String) {
        assertEquals(at, listOf(111), readings.range(Instant.EPOCH, Instant.ofEpochSecond(NOW + 60)).map { it.mgdl })
        assertTrue(at, treatments.get(entryId) != null)
    }

    /** Asks beside a source and connects for the answer; the request sent. */
    private fun TestScope.askedBeside(e: FollowerEngine): SignedEvent {
        val invite = lookedUp(e)
        backgroundScope.launch { e.join(invite, null, asked) }
        runCurrent()
        attach(e)
        return relay.published.single { it.kind == Wire.KIND_WRAP }
    }

    private fun following(e: FollowerEngine) = e.state.value as FollowState.Following

    private val asked = AskedBeside("theirs")

    /** The request as it was asked: its own key is the engine's to fill in. */
    private val FollowState?.beside: AskedBeside? get() = (this as? FollowState.Following)?.beside?.copy(request = "")

    @Test fun aRequestBesideASourceTouchesNothingOfItAndHearsOnlyTheAnswer() =
        runTest {
            ownHistory()
            val e = engine()
            val request = askedBeside(e)
            ownHistoryStays("asked")
            assertEquals(asked, e.state.value.beside)
            // that history never shows under the name of the person who is only asked
            assertEquals(LinkState(null, null, revoked = true), links.last())

            val (wearer, published) = approve(request)
            deliverAll(published)
            runCurrent()
            // allowed: the person is told, and nothing of theirs comes in before they tap *Follow*
            assertEquals(listOf(FollowerNotice.Allowed), notices)
            assertEquals(FollowStatus.Active, following(e).status)
            assertEquals(setOf(FollowerEngine.INBOX), relay.subscriptions.keys)
            val live =
                PublishReadings(ctx)
                    .onReadings(wearer, listOf(Reading(Instant.ofEpochSecond(NOW - 30), 123, 0.5, SourceId.Libre3)), NOW)
                    .filter { it.kind == Wire.KIND_LIVE }
            deliverAll(live)
            runCurrent()
            assertTrue(received.isEmpty())
            ownHistoryStays("allowed")

            // a restart in between finds the offer, and doesn't tell it twice
            val again = engine()
            again.load()
            runCurrent()
            assertEquals(FollowStatus.Active to asked, following(again).let { it.status to again.state.value.beside })
            assertEquals(1, notices.size)

            // the change that changed nothing (someone else shows here by now) leaves the offer
            var took: Boolean? = null
            backgroundScope.launch { took = e.take { false } }
            runCurrent()
            assertEquals(false, took)
            assertEquals(asked, e.state.value.beside)
            backgroundScope.launch { took = e.take { true } }
            runCurrent()
            assertEquals(true, took)
            assertNull(e.state.value.beside)
            assertEquals("the person tapped it: nothing to tell", 1, notices.size)
            deliverAll(published + live)
            runCurrent()
            assertEquals(listOf(123), received.flatten().map { it.mgdl })
        }

    @Test fun aRequestBesideASourceThatEndsOtherwiseLeavesTheHistory() =
        runTest {
            ownHistory()
            val e = engine()
            val request = askedBeside(e)
            // a restart while it waits: still beside
            val again = engine()
            again.load()
            runCurrent()
            assertEquals(FollowStatus.Requested to asked, following(again).let { it.status to again.state.value.beside })

            val handled = HandleInbox(ctx)(created.step.state, request, NOW)
            val declined =
                DenyRequest(ctx)(
                    handled.step.state,
                    handled.step.state.pending
                        .single()
                        .follower,
                    NOW,
                )!!
            deliverAll(declined.publish)
            runCurrent()
            assertEquals(FollowStatus.Declined, following(e).status)
            ownHistoryStays("declined")
            backgroundScope.launch { assertTrue(e.unfollow(keepHistory = false)) }
            runCurrent()
            assertEquals(FollowState.NotFollowing, e.state.value)
            ownHistoryStays("closed")
        }

    @Test fun anInviteThatExpiredWhileThePersonDecidedIsRefused() =
        runTest {
            val e = engine()
            val invite = lookedUp(e)
            var result: JoinResult? = null
            backgroundScope.launch { result = e.join(invite.copy(expiry = NOW - 1), null) }
            runCurrent()
            assertEquals(JoinResult.Expired, result)
            assertNull(secure.read(FollowerStore.NAME))
        }

    @Test fun anInviteThatNeverAppearsIsNotFoundAndNothingIsSaved() =
        runTest {
            val e = engine(timeoutMs = 10_000)
            var result: InviteLookup? = null
            backgroundScope.launch { result = e.lookUp(created.link.link) }
            advanceTimeBy(30_000)
            runCurrent()
            assertEquals(InviteLookup.Failed(JoinResult.NotFound), result)
            assertNull(secure.read(FollowerStore.NAME))
            assertEquals(FollowState.NotFollowing, e.state.value)
        }

    @Test fun anythingButAnInviteLinkIsRefusedAtOnce() =
        runTest {
            val e = engine()
            var result: InviteLookup? = null
            backgroundScope.launch { result = e.lookUp("https://example.com/join#abc") }
            runCurrent()
            assertEquals(InviteLookup.Failed(JoinResult.InvalidLink), result)
        }

    @Test fun approvedFollowerGetsTheKeyRosterAndReadings() =
        runTest {
            val e = engine()
            val (wearer, published) = approve(joined(e))
            deliverAll(published)
            runCurrent()
            val s = e.state.value as FollowState.Following
            assertEquals(FollowStatus.Active, s.status)
            assertTrue(relay.subscriptions.keys.containsAll(listOf(FollowerEngine.CHUNKS, FollowerEngine.LIVE, FollowerEngine.TREATMENTS)))

            val live =
                PublishReadings(
                    ctx,
                ).onReadings(wearer, listOf(Reading(Instant.ofEpochSecond(NOW - 30), 123, 0.5, SourceId.Libre3)), NOW)
            deliverAll(live.filter { it.kind == Wire.KIND_LIVE })
            runCurrent()
            assertEquals(listOf(123), received.flatten().map { it.mgdl })
            assertEquals(SourceId.Relay, received.flatten().single().source)
            assertEquals(SourceStatus.Live(Instant.ofEpochSecond(NOW - 30)), e.status.value)
            assertEquals(Instant.ofEpochSecond(NOW - 30), links.last()?.lastHeardAt)
        }

    /** The wearer's phone corrects its newest reading under one time; the older event may come last (two ways, two relays). */
    @Test fun aCorrectedReadingHoldsWhicheverEventComesLast() =
        runTest {
            val e = engine()
            val (wearer, published) = approve(joined(e))
            deliverAll(published)
            runCurrent()
            val publisher = PublishReadings(ctx)

            fun said(mgdl: Int, at: Long) =
                publisher
                    .onReadings(wearer, listOf(Reading(Instant.ofEpochSecond(NOW - 60), mgdl, null, SourceId.MiniMed)), at)
                    .filter { it.kind == Wire.KIND_LIVE }
            val old = said(72, NOW - 30)
            val new = said(52, NOW)
            deliverAll(old + new)
            runCurrent()
            assertEquals(listOf(72, 52), received.flatten().map { it.mgdl })
            received.clear()
            val later = said(50, NOW + 10)
            val last = said(49, NOW + 20)
            deliverAll(last + later)
            runCurrent()
            assertEquals("the older event changes nothing", listOf(49), received.flatten().map { it.mgdl })
        }

    /**
     * The phone asleep: while the wearer's readings come nothing else wakes it; once they stop, the link is looked at, twice
     * more 5 minutes apart, then as rarely as the health check; the next reading starts it over.
     */
    @Test fun aLinkThatGoesQuietInTheSleepIsLookedAt() =
        runTest {
            val phone = SleepingPhone(this, clock)
            val e = engine(wakes = phone.wakes)
            var (wearer, published) = approve(joined(e))
            deliverAll(published)
            runCurrent()
            val publisher = PublishReadings(ctx)

            suspend fun reading() {
                val at = clock.now().epochSecond
                val r = Reading(Instant.ofEpochSecond(at - 5), 123, 0.5, SourceId.Libre3)
                deliverAll(publisher.onReadings(wearer, listOf(r), at).filter { it.kind == Wire.KIND_LIVE })
                runCurrent()
            }
            repeat(30) {
                reading()
                phone.sleep(60)
            }
            assertEquals("a minute's readings wake the phone by themselves", emptyList<Long>(), phone.rings)
            assertEquals(0, relay.checks)

            val quiet = phone.nowS
            phone.sleep(2 * 3600)
            assertEquals(listOf(115L, 415L, 715L), phone.rings.take(3).map { it - quiet })
            assertTrue(
                "${phone.rings}",
                phone.rings
                    .drop(2)
                    .zipWithNext { a, b -> b - a }
                    .all { it in 900..910 },
            )
            assertEquals(phone.rings.size, relay.checks)

            val before = relay.checks
            reading()
            phone.sleep(430)
            assertEquals(before + 1, relay.checks)
        }

    /** #55: the wearer's new sensor reaches the follower while it warms up, before any reading (and its end after). */
    @Test fun aWarmUpAndASensorEndArriveWithoutAReading() =
        runTest {
            val e = engine()
            val (wearer, published) = approve(joined(e))
            deliverAll(published)
            runCurrent()
            val publisher = PublishReadings(ctx)
            val fresh = SensorLife(NOW - 60, NOW + 15 * Wire.DAY, NOW + 3540)
            deliverAll(publisher.onSensor(wearer, fresh, NOW))
            runCurrent()
            assertEquals(SensorState.WarmingUp(Instant.ofEpochSecond(NOW + 3540)), e.sensor.value)
            assertTrue(received.isEmpty())
            // it never gave a reading and ended early, after its warm-up
            clock.instant = Instant.ofEpochSecond(NOW + 3600)
            deliverAll(publisher.onSensor(wearer, fresh.copy(end = NOW + 3590), NOW + 3600))
            runCurrent()
            val end = Instant.ofEpochSecond(NOW + 3590)
            assertEquals("the hub says that it ended: no reading here is no news of it", SensorState.PastEnd(end), e.sensor.value)
            assertTrue(received.isEmpty())
            // the wearer's phone says it
            val ended = StatusPayload("sensor", "ended", "libre3", null, 1800)
            deliverAll(PublishStatus(ctx).onStatus(wearer, ended, NOW + 3600))
            runCurrent()
            assertEquals(SensorState.Ended, e.sensor.value)
        }

    /** #343: the wearer's sensor past its end is that here too while its readings come. */
    @Test fun aSensorPastItsEndStaysThatWhileReadingsCome() =
        runTest {
            val e = engine()
            val (wearer, published) = approve(joined(e))
            deliverAll(published)
            runCurrent()
            val publisher = PublishReadings(ctx)
            val life = SensorLife(NOW - 15 * Wire.DAY, NOW + 60, NOW - 15 * Wire.DAY + 3600)
            deliverAll(publisher.onSensor(wearer, life, NOW))
            runCurrent()
            val end = Instant.ofEpochSecond(NOW + 60)
            assertEquals(SensorState.Active(end), e.sensor.value)
            clock.instant = Instant.ofEpochSecond(NOW + 600)
            val r = Reading(Instant.ofEpochSecond(NOW + 590), 123, 0.5, SourceId.Libre3)
            deliverAll(publisher.onReadings(wearer, listOf(r), NOW + 600).filter { it.kind == Wire.KIND_LIVE })
            runCurrent()
            assertEquals(SensorState.PastEnd(end), e.sensor.value)
        }

    @Test fun aStrangerSigningLiveEventsIsNotBelieved() =
        runTest {
            val e = engine()
            val (wearer, published) = approve(joined(e))
            deliverAll(published)
            runCurrent()
            val forged = wearer.copy(deviceHex = crypto.generate().secret.revealHex())
            val live =
                PublishReadings(
                    ctx,
                ).onReadings(forged, listOf(Reading(Instant.ofEpochSecond(NOW - 30), 40, null, SourceId.Libre3)), NOW)
            deliverAll(live.filter { it.kind == Wire.KIND_LIVE })
            runCurrent()
            assertTrue(received.isEmpty())
        }

    @Test fun declinedAndRemovedAreToldOnce() =
        runTest {
            val e = engine()
            val request = joined(e)
            val handled = HandleInbox(ctx)(created.step.state, request, NOW)
            val denied =
                DenyRequest(ctx)(
                    handled.step.state,
                    handled.step.state.pending
                        .single()
                        .follower,
                    NOW,
                )!!
            clock.instant = (Instant.ofEpochSecond(NOW + 5))
            deliverAll(denied.publish)
            runCurrent()
            assertEquals(FollowStatus.Declined, (e.state.value as FollowState.Following).status)
            assertEquals(listOf(FollowerNotice.Declined), notices)
        }

    /**
     * #181: the wearer never answered and the invite expired. The wearer's phone can't allow it any more, so the
     * follower stops waiting at the invite's expiry: *Expired*, told once, and the page offers to join again.
     */
    @Test fun anUnansweredInviteEndsAtItsExpiry() =
        runTest {
            val e = engine()
            joined(e)
            val expiry = created.expiry
            assertEquals(FollowStatus.Requested, (e.state.value as FollowState.Following).status)
            clock.instant = Instant.ofEpochSecond(expiry - 60)
            advanceTimeBy((expiry - NOW - 60) * 1000)
            runCurrent()
            assertEquals("still waiting before the expiry", FollowStatus.Requested, (e.state.value as FollowState.Following).status)
            clock.instant = Instant.ofEpochSecond(expiry + 1)
            advanceTimeBy(62_000 + FollowerEngine.INBOX_WAIT_MS)
            runCurrent()
            assertEquals(FollowStatus.Expired, (e.state.value as FollowState.Following).status)
            assertEquals(listOf(FollowerNotice.Expired), notices)
        }

    /** #181: a phone that was off past the invite's expiry stops waiting as soon as it connects again. */
    @Test fun anInviteThatExpiredWhileThePhoneWasOffEndsOnConnect() =
        runTest {
            joined(engine())
            clock.instant = Instant.ofEpochSecond(created.expiry + 3600)
            val again = engine()
            attach(again)
            // once the relays were read to their end: the answer may wait there
            assertEquals(FollowStatus.Requested, following(again).status)
            relay.endOfStored(FollowerEngine.INBOX)
            advanceTimeBy(FollowerEngine.INBOX_MORE_MS + 2_000)
            runCurrent()
            assertEquals(FollowStatus.Expired, (again.state.value as FollowState.Following).status)
            assertEquals(listOf(FollowerNotice.Expired), notices)
        }

    /**
     * #392: allowed in time while this phone was off past the invite's end. The key waits on the relays: they are read before the
     * request is called unanswered, and it is heard later too (the wearer's phone may have been offline when it allowed).
     */
    @Test fun allowedInTimeWhileThisPhoneWasOffIsAllowed() =
        runTest {
            val request = askedBeside(engine())
            val (_, published) = approve(request)
            clock.instant = Instant.ofEpochSecond(created.expiry + 3600)
            val again = engine()
            attach(again)
            assertTrue("not called unanswered before the relays were read: $notices", notices.isEmpty())
            deliverAll(published)
            relay.endOfStored(FollowerEngine.INBOX)
            advanceTimeBy(FollowerEngine.INBOX_WAIT_MS + 5_000)
            runCurrent()
            assertEquals(FollowStatus.Active, following(again).status)
            assertTrue("never called unanswered: $notices", FollowerNotice.Expired !in notices)
        }

    /** #392: the wearer's phone was the one offline: it allowed in time and its key came after the end of the invite. */
    @Test fun aKeyThatComesAfterTheRequestEndedIsStillTaken() =
        runTest {
            val request = askedBeside(engine())
            val (_, published) = approve(request)
            clock.instant = Instant.ofEpochSecond(created.expiry + 3600)
            val again = engine()
            attach(again)
            // no relay answers at all: it ends after its wait all the same
            advanceTimeBy(FollowerEngine.INBOX_WAIT_MS + 5_000)
            runCurrent()
            assertEquals(FollowStatus.Expired to listOf(FollowerNotice.Expired), following(again).status to notices)
            deliverAll(published)
            runCurrent()
            assertEquals(FollowStatus.Active, following(again).status)
        }

    /**
     * #392: an answer given in time counts for as long as nobody closed the request, however long this phone was off. The relays
     * keep the key for 30 days: they are asked from when the request was made, not for the last days alone.
     */
    @Test fun allowedInTimeAndHeardDaysLaterIsAllowed() =
        runTest {
            for (days in listOf(2L, 4L, 29L)) {
                lookupFirst = true
                lookup.stored.clear()
                relay.published.clear()
                val phone = InMemorySecureStore()
                clock.instant = Instant.ofEpochSecond(NOW)
                val (_, published) = approve(askedBeside(engine(secureStore = phone)))
                clock.instant = Instant.ofEpochSecond(NOW + days * Wire.DAY)
                val again = engine(secureStore = phone)
                attach(again)
                // the wraps of these tests carry the computer's own time: what a relay would leave out is in the filter
                val since =
                    relay.subscriptions
                        .getValue(FollowerEngine.INBOX)
                        .single()
                        .since!!
                assertTrue("$days days: an answer's time is up to 2 days before it was given", since <= NOW - 2 * Wire.DAY)
                deliverAll(published)
                runCurrent()
                assertEquals("$days days", FollowStatus.Active, following(again).status)
            }
        }

    /**
     * #392: the relays dropped the key (30 days, or sooner): the request goes out again, also after the invite's end, and the
     * wearer's phone answers one it allowed with the key. One that it never allowed hears nothing.
     */
    @Test fun aRequestThatEndedIsAskedAboutAgainAndAFollowerTheyListGetsTheKey() =
        runTest {
            val (wearer, _) = approve(askedBeside(engine()))
            clock.instant = Instant.ofEpochSecond(NOW + 40 * Wire.DAY)
            relay.published.clear()
            val again = engine()
            attach(again)
            relay.endOfStored(FollowerEngine.INBOX)
            advanceTimeBy(FollowerEngine.INBOX_WAIT_MS + 5_000)
            runCurrent()
            assertEquals(FollowStatus.Expired, following(again).status)
            val request = relay.published.single { it.kind == Wire.KIND_WRAP }
            val unknown = HandleInbox(ctx)(wearer0, request, NOW + 40 * Wire.DAY)
            assertTrue(unknown.step.publish.isEmpty() && unknown.signal == null)
            deliverAll(HandleInbox(ctx)(wearer, request, NOW + 40 * Wire.DAY).step.publish)
            runCurrent()
            assertEquals(FollowStatus.Active, following(again).status)
            assertEquals("told once that it expired", 1, notices.count { it == FollowerNotice.Expired })
        }

    /** #392: the wearer may have allowed a request that ended here unanswered: closing it, or asking with a new link, tells them. */
    @Test fun closingARequestThatExpiredTellsTheWearerWhoAllowedIt() =
        runTest {
            val sender = leaveSender()
            for (replaced in listOf(false, true)) {
                lookupFirst = true
                lookup.stored.clear()
                relay.published.clear()
                leaveRelay.published.clear()
                clock.instant = Instant.ofEpochSecond(NOW)
                val phone = InMemorySecureStore()
                val e = engine(secureStore = phone, leaves = sender)
                val (wearer, _) = approve(askedBeside(e))
                val invite = Invite(wearer0.identity(crypto).public, "u".repeat(22), created.expiry + 9_000, emptyList(), null)
                clock.instant = Instant.ofEpochSecond(created.expiry + 3600)
                advanceTimeBy((created.expiry - NOW) * 1000 + 3_600_000)
                runCurrent()
                assertEquals(FollowStatus.Expired, following(e).status)
                backgroundScope.launch { if (replaced) e.join(invite, null, asked) else e.cancelRequest() }
                advanceTimeBy(1_000)
                runCurrent()
                val leave = leaveRelay.published.lastOrNull { it.kind == Wire.KIND_WRAP }
                assertTrue("replaced=$replaced: nothing sent", leave != null)
                val heard = HandleInbox(ctx)(wearer, leave!!, created.expiry + 3700)
                assertTrue("replaced=$replaced: ${heard.signal}", heard.signal is InboxSignal.FollowerLeft)
            }
        }

    /** #392: *Different code* ends a join before anything of theirs came: the history here was here before it. */
    @Test fun codesThatDifferDeleteNoHistory() =
        runTest {
            ownHistory()
            val e = engine()
            val offer = OpenNearbyPairing(ctx)(wearer0, NOW)
            val nonce =
                offer.step.state.invites
                    .single { it.token == offer.token }
                    .pairNonce!!
            val id = wearer0.identity(crypto).public
            val pairing = BleMessages.Pairing(id, emptyList(), offer.token, offer.expiry, null, NearbyPairing.commit(nonce))
            backgroundScope.launch { e.joinNearby(NearbyOffer("phone", pairing), null, keepHistory = true) }
            runCurrent()
            attach(e)
            backgroundScope.launch { e.confirmNearby(same = false) }
            runCurrent()
            assertEquals(FollowState.NotFollowing, e.state.value)
            ownHistoryStays("codes differ")
        }

    /** #392: a Keystore that refuses for a moment at the start: the request is there, and nothing is decided until it is read. */
    @Test fun aRecordThatCantBeReadAtAStartIsReadAgain() =
        runTest {
            askedBeside(engine())
            var refused = 3
            val hiccup =
                object : SecureStore by secure {
                    override suspend fun read(name: String): ByteArray? {
                        if (refused-- > 0) throw SecretUnreadableException(name, transient = true, cause = IllegalStateException("locked"))
                        return secure.read(name)
                    }
                }
            val again = engine(secureStore = hiccup)
            var read: FollowState? = null
            backgroundScope.launch { read = again.awaitRecord() }
            runCurrent()
            assertEquals(FollowState.Unreadable(true), again.state.value)
            assertNull("nothing to decide by yet", read)
            advanceTimeBy(60_000)
            runCurrent()
            assertEquals(asked, read.beside)
        }

    /** #392: with nothing left to read only the health check wakes the phone: it stays awake for the answer, and for the change. */
    @Test fun theHealthCheckWaitsForTheAnswer() =
        runTest {
            val e = engine()

            suspend fun check(at: String, done: Boolean, block: suspend () -> Unit) {
                val job = backgroundScope.launch { e.hearAnswer() }
                runCurrent()
                block()
                runCurrent()
                assertEquals(at, done, job.isCompleted)
                job.cancel()
            }
            check("nobody asked", done = true) {}
            assertEquals(0, relay.checks)
            val request = askedBeside(e)
            check("the relays haven't answered", done = false) {}
            assertEquals("the relays are asked again", 1, relay.checks)
            check("read, no answer yet", done = true) {
                relay.endOfStored(FollowerEngine.INBOX)
                advanceTimeBy(3_000)
            }
            check("no relay in reach", done = true) { advanceTimeBy(9_000) }
            val (_, published) = approve(request)
            check("allowed: told, and the rest is the person's", done = true) {
                deliverAll(published)
                relay.endOfStored(FollowerEngine.INBOX)
                advanceTimeBy(3_000)
            }
            assertEquals(listOf(FollowerNotice.Allowed), notices)
            check("offered", done = true) {}
        }

    /** #392, finding 2: she allowed the wrong request and took it back while this phone was off: the relays hand over both, in any order. */
    @Test fun allowedAndTakenBackInOneBurstIsNoOffer() =
        runTest {
            for (keyFirst in listOf(true, false)) {
                lookupFirst = true
                lookup.stored.clear()
                relay.published.clear()
                notices.clear()
                val phone = InMemorySecureStore()
                val (wearer, key) = approve(askedBeside(engine(secureStore = phone)))
                val follower = wearer.activeFollowers().single().key
                val removed =
                    RemoveFollower(ctx)(wearer, follower, NOW + 60)!!
                        .publish
                        .filter { it.kind == Wire.KIND_WRAP && it.tag("p") == follower }
                val again = engine(secureStore = phone)
                attach(again)
                deliverAll(if (keyFirst) key + removed else removed + key)
                runCurrent()
                assertEquals(
                    "keyFirst=$keyFirst",
                    FollowStatus.Revoked to asked,
                    following(again).let {
                        it.status to
                            again.state.value.beside
                    },
                )
                assertEquals("the last word stays: $notices", FollowerNotice.Withdrawn, notices.last())
                var took: Boolean? = true
                backgroundScope.launch { took = again.take { error("nothing may change") } }
                runCurrent()
                assertNull("keyFirst=$keyFirst", took)
            }
        }

    /** #392: before the source goes the relays are read once more: with nobody in reach, or taken back meanwhile, it stays. */
    @Test fun theTapKnowsWhatTheWearerSaidLast() =
        runTest {
            val e = engine()
            deliverAll(approve(askedBeside(e)).second)
            var known: Boolean? = null
            val offline = backgroundScope.launch { known = e.upToDate() }
            runCurrent()
            assertEquals(1, relay.checks)
            assertNull(known)
            advanceTimeBy(FollowerEngine.HEAR_MS + 1)
            runCurrent()
            assertEquals(false, known)
            offline.cancel()
            backgroundScope.launch { known = e.upToDate() }
            runCurrent()
            relay.endOfStored(FollowerEngine.INBOX)
            runCurrent()
            assertEquals(true, known)
        }

    /** #392: *Cancel request* ends one that waits and one that is offered, and they are told; a follow that was taken isn't a request. */
    @Test fun aRequestIsCancelledOrTakenNeverBoth() =
        runTest {
            ownHistory()
            val e = engine()
            val (_, published) = approve(askedBeside(e))
            var done: Boolean? = null
            deliverAll(published)
            backgroundScope.launch { done = e.cancelRequest() }
            runCurrent()
            assertEquals("offered, not taken", true, done)
            assertEquals(FollowState.NotFollowing, e.state.value)
            ownHistoryStays("an offer cancelled")
            backgroundScope.launch { assertNull(e.take { error("nothing may change") }) }
            runCurrent()

            lookupFirst = true
            lookup.stored.clear()
            relay.published.clear()
            val taken = engine(secureStore = InMemorySecureStore())
            deliverAll(approve(askedBeside(taken)).second)
            backgroundScope.launch { taken.take { true } }
            backgroundScope.launch { done = taken.cancelRequest() }
            runCurrent()
            assertEquals("the link is the source: *Stop following*", false, done)
            assertEquals(FollowStatus.Active, following(taken).status)

            lookupFirst = true
            val other = engine(secureStore = InMemorySecureStore())
            val invite = lookedUp(other)
            backgroundScope.launch { other.join(invite, null, asked) }
            runCurrent()
            backgroundScope.launch { done = other.cancelRequest() }
            runCurrent()
            assertEquals(true, done)
            assertEquals(FollowState.NotFollowing, other.state.value)
            ownHistoryStays("cancelled")
        }

    /** #392: nothing reads here, so the link is the source at once: Sukrara on your other phone keeps your history, as it says. */
    @Test fun yourOtherPhoneKeepsYourHistoryAndSomeoneElsesDoesNot() =
        runTest {
            ownHistory()
            val e = engine(secureStore = InMemorySecureStore())
            val invite = lookedUp(e)
            backgroundScope.launch { e.join(invite, null, keepHistory = true) }
            runCurrent()
            ownHistoryStays("yours")
            backgroundScope.launch { e.unfollow(keepHistory = true) }
            runCurrent()
            backgroundScope.launch { e.join(invite, null) }
            runCurrent()
            assertTrue(readings.all.isEmpty())
            assertNull(treatments.get(entryId))
        }

    /** #392: the same dose is on both phones under two ids (a pen read on both, typed on both): it counts once. */
    @Test fun aDoseThatBothPhonesHaveCountsOnce() =
        runTest {
            fun dose(id: String, at: Long, units: Double) =
                TreatmentRecord(
                    Treatment(
                        id,
                        TreatmentKind.RapidInsulin,
                        units,
                        Instant.ofEpochSecond(at),
                        modifiedAt = Instant.ofEpochSecond(at),
                        origin = TreatmentOrigin.Phone,
                    ),
                )
            val e = engine()
            val request = askedBeside(e)
            // two equal doses a minute apart and another one, all from this phone's own log
            treatments.replace(dose("aaaaaaaa-0d3e-4c5f-8a7b-000000000001", NOW - 600, 4.0))
            treatments.replace(dose("aaaaaaaa-0d3e-4c5f-8a7b-000000000002", NOW - 540, 4.0))
            treatments.replace(dose("aaaaaaaa-0d3e-4c5f-8a7b-000000000003", NOW - 3600, 2.0))
            val (wearer, published) = approve(request)
            deliverAll(published)
            runCurrent()
            backgroundScope.launch { e.take { true } }
            runCurrent()
            deliverAll(published)
            runCurrent()

            suspend fun counts() =
                treatments.records(Instant.EPOCH, Instant.ofEpochSecond(NOW + 60)).map { it.treatment.amount }.sorted()
            val theirs = SyncTreatments(ctx, InMemoryTreatmentsRepository())
            val one = dose("bbbbbbbb-0d3e-4c5f-8a7b-000000000001", NOW - 590, 4.0)
            val two = dose("bbbbbbbb-0d3e-4c5f-8a7b-000000000002", NOW - 530, 4.0)
            relay.deliver(FollowerEngine.TREATMENTS, theirs.publish(wearer, one, NOW)!!)
            relay.deliver(FollowerEngine.TREATMENTS, theirs.publish(wearer, two, NOW)!!)
            runCurrent()
            assertEquals(listOf(2.0, 4.0, 4.0), counts())
            // corrected on the wearer's phone later: still one dose, the corrected one
            val fixed = one.copy(treatment = one.treatment.copy(amount = 3.0, modifiedAt = Instant.ofEpochSecond(NOW + 5)))
            relay.deliver(FollowerEngine.TREATMENTS, theirs.publish(wearer, fixed, NOW + 5)!!)
            runCurrent()
            assertEquals(listOf(2.0, 3.0, 4.0), counts())
        }

    @Test fun removedFollowerShowsRevokedAndStopsReading() =
        runTest {
            val e = engine()
            val (wearer, published) = approve(joined(e))
            deliverAll(published)
            runCurrent()
            val follower = wearer.activeFollowers().single().key
            clock.instant = (Instant.ofEpochSecond(NOW + 60))
            val removed = RemoveFollower(ctx)(wearer, follower, NOW + 60)!!
            deliverAll(removed.publish.filter { it.kind == Wire.KIND_WRAP && it.tag("p") == follower })
            runCurrent()
            assertEquals(FollowStatus.Revoked, (e.state.value as FollowState.Following).status)
            assertTrue(links.last()!!.revoked)
            assertEquals(listOf(FollowerNotice.Revoked), notices)
        }

    @Test fun aWriterEntryIsSentUnderTheNewestEpochAndMarkedDeliveredOnOk() =
        runTest {
            val e = engine()
            val (wearer, published) = approve(joined(e))
            deliverAll(published)
            runCurrent()
            val follower = wearer.activeFollowers().single().key
            val writer = SetWriter(ctx)(wearer, follower, true, NOW + 1)!!
            clock.instant = (Instant.ofEpochSecond(NOW + 2))
            deliverAll(writer.publish.filter { it.kind == Wire.KIND_DATA })
            runCurrent()
            assertTrue(e.canWrite())
            val entry =
                TreatmentRecord(
                    Treatment(
                        "t1",
                        TreatmentKind.Carbs,
                        20.0,
                        Instant.ofEpochSecond(NOW),
                        "",
                        Instant.ofEpochSecond(NOW + 2),
                        false,
                        TreatmentOrigin.Follower,
                    ),
                    creator = follower,
                    delivery = TreatmentDelivery.Pending,
                )
            treatments.upsertIfNewer(entry)
            relay.published.clear()
            e.publishTreatment(entry)
            runCurrent()
            val sent = relay.published.single()
            assertEquals(follower, sent.pubkey)
            assertEquals(Wire.treatmentsC(wearer.sid), sent.tag("c"))
            relay.ok(sent.id)
            runCurrent()
            assertEquals(TreatmentDelivery.Delivered, treatments.get("t1")!!.delivery)
        }

    /** A writer that may add entries, connected, with entry [entryId] stored pending: the engine and the wearer's state. */
    private suspend fun TestScope.writerWithEntry(): Triple<FollowerEngine, OwnerState, TreatmentRecord> {
        val e = engine()
        val (wearer, published) = approve(joined(e))
        deliverAll(published)
        runCurrent()
        val follower = wearer.activeFollowers().single().key
        val writer = SetWriter(ctx)(wearer, follower, true, NOW + 1)!!
        clock.instant = (Instant.ofEpochSecond(NOW + 2))
        deliverAll(writer.publish.filter { it.kind == Wire.KIND_DATA })
        runCurrent()
        val entry =
            TreatmentRecord(
                Treatment(
                    entryId,
                    TreatmentKind.Carbs,
                    20.0,
                    Instant.ofEpochSecond(NOW),
                    "",
                    Instant.ofEpochSecond(NOW + 2),
                    false,
                    TreatmentOrigin.Follower,
                ),
                creator = follower,
                delivery = TreatmentDelivery.Pending,
            )
        treatments.upsertIfNewer(entry)
        relay.published.clear()
        return Triple(e, writer.state, entry)
    }

    /** #75: nothing took it in 2 minutes → *Not sent*; *Retry* sends it again (pending); a late OK still delivers it. */
    @Test fun aWriterEntryNothingTookIsNotSentUntilRetriedOrAccepted() =
        runTest {
            val (e, _, entry) = writerWithEntry()
            e.publishTreatment(entry)
            runCurrent()
            val first = relay.published.single()
            advanceTimeBy(FollowerEngine.UNSENT_MS - 1_000)
            runCurrent()
            assertEquals(TreatmentDelivery.Pending, treatments.get(entryId)!!.delivery)
            advanceTimeBy(2_000)
            runCurrent()
            assertEquals(TreatmentDelivery.Failed, treatments.get(entryId)!!.delivery)
            // Retry (TreatmentLog.retry): pending again and sent at once as a new event
            val again = treatments.get(entryId)!!.copy(delivery = TreatmentDelivery.Pending)
            treatments.replace(again)
            e.publishTreatment(again)
            runCurrent()
            assertEquals(2, relay.published.size)
            assertEquals(TreatmentDelivery.Pending, treatments.get(entryId)!!.delivery)
            // the first send's OK arrives late: the same version, so it counts
            relay.ok(first.id)
            runCurrent()
            assertEquals(TreatmentDelivery.Delivered, treatments.get(entryId)!!.delivery)
            // and a delivered entry never turns into Not sent afterwards
            advanceTimeBy(FollowerEngine.UNSENT_MS + 1_000)
            runCurrent()
            assertEquals(TreatmentDelivery.Delivered, treatments.get(entryId)!!.delivery)
        }

    /** The wearer's echo of our entry (same version, e.g. over Bluetooth with no relay) means the wearer has it. */
    @Test fun theWearersEchoDeliversOurEntry() =
        runTest {
            val (e, wearer, entry) = writerWithEntry()
            e.publishTreatment(entry)
            runCurrent()
            relay.published.single()
            // the wearer merged it and publishes the same version from its log, signed by its device key (the echo)
            val echo = SyncTreatments(ctx, InMemoryTreatmentsRepository()).publish(wearer, entry, NOW + 3)
            deliverAll(listOf(echo))
            runCurrent()
            assertEquals(TreatmentDelivery.Delivered, treatments.get(entryId)!!.delivery)
        }

    /** The wearer's phone sends [p] at [at], signed by its device key. */
    private fun sent(
        wearer: OwnerState,
        p: TreatmentPayload,
        at: Long,
    ) = ctx.events.treatment(wearer.device(crypto), wearer.readKey(crypto).public, wearer.sid, p, at)

    /** contracts/treatments/received.json: what is in the follower's log after each entry (the Mac's the same, #324). */
    @Test fun whatAFollowerKeepsOfAnEntry() =
        runTest {
            val e = engine()
            val (wearer, published) = approve(joined(e))
            deliverAll(published)
            runCurrent()
            val cases =
                Json
                    .parseToJsonElement(Contracts.file("treatments/received.json").readText())
                    .jsonObject
                    .getValue("cases")
                    .jsonArray
            assertTrue(cases.size > 10)
            cases.forEachIndexed { i, case ->
                val c = case.jsonObject
                val name = c.getValue("name").jsonPrimitive.content
                val id = "6f1c2b9a-0d3e-4c5f-8a7b-0123456789%02x".format(i)
                val body =
                    JsonObject(c.getValue("entry").jsonObject + mapOf("v" to JsonPrimitive(Wire.TREATMENT_V), "id" to JsonPrimitive(id)))
                val p = runCatching { TreatmentCodec.decode(body) }.getOrNull()
                val kept = c.getValue("kept") as? JsonObject
                assertEquals(name, kept != null, p != null)
                if (p == null || kept == null) return@forEachIndexed
                deliverAll(listOf(sent(wearer, p, NOW + i)))
                runCurrent()
                val t = treatments.get(id)?.let(TreatmentWire::toPayload)
                assertNotNull("$name: not in the log", t)
                val got =
                    buildJsonObject {
                        put("k", t!!.kind)
                        put("a", t.amount)
                        put("n", t.note)
                        put("del", t.deleted)
                        put("o", t.origin)
                        t.siteType?.let { put("st", it) }
                        t.siteDays?.let { put("sd", it) }
                    }
                val expected = JsonObject(kept + ("a" to JsonPrimitive(kept.getValue("a").jsonPrimitive.double)))
                assertEquals(name, expected, got)
            }
        }

    /**
     * A set change an earlier version dropped (or one a full phone refused) is marked as held without being in the log: the
     * wearer's phone sending it again brings it in, instead of being refused as already held.
     */
    @Test fun whatIsHeldButNotInTheLogComesInAgain() =
        runTest {
            val first = engine()
            val invite = lookedUp(first)
            backgroundScope.launch { first.join(invite, Profile("Bea", null)) }
            runCurrent()
            val before = backgroundScope.launch { first.readings.collect {} }
            runCurrent()
            val (wearer, published) = approve(relay.published.single { it.kind == Wire.KIND_WRAP })
            deliverAll(published)
            runCurrent()
            val change = TreatmentPayload(entryId, "site", 0.0, NOW, "", NOW * 1000, false, "phone", siteType = "omnipod-5", siteDays = 3)
            deliverAll(listOf(sent(wearer, change, NOW + 1)))
            runCurrent()
            treatments.deleteAll()
            // the wearer's phone starts: the same version again, before and after this phone's next start
            deliverAll(listOf(sent(wearer, change, NOW + 2)))
            runCurrent()
            assertNull(treatments.get(entryId))
            before.cancel()
            runCurrent()
            attach(engine())
            deliverAll(listOf(sent(wearer, change, NOW + 3)))
            runCurrent()
            assertEquals(
                3,
                treatments
                    .get(entryId)
                    ?.treatment
                    ?.site
                    ?.days,
            )
        }

    private suspend fun logged() = stored.get(entryId)?.treatment

    private fun dose(
        units: Double,
        u: Long,
        deleted: Boolean = false,
    ) = TreatmentPayload(entryId, "rapid", units, NOW, "", u, deleted, "phone")

    /** #324: a full phone refuses the wearer's correction of a dose: the relay's next copy of the same event is taken. */
    @Test fun aCorrectionAFullPhoneRefusedIsTakenFromTheNextCopy() =
        runTest {
            val e = engine()
            val (wearer, published) = approve(joined(e))
            deliverAll(published)
            deliverAll(listOf(sent(wearer, dose(10.0, NOW * 1000), NOW + 1)))
            runCurrent()
            assertEquals(10.0, logged()!!.amount, 0.0)
            val corrected = sent(wearer, dose(1.0, NOW * 1000 + 1), NOW + 2)
            full = true
            deliverAll(listOf(corrected))
            runCurrent()
            assertEquals(10.0, logged()!!.amount, 0.0)
            full = false
            deliverAll(listOf(corrected))
            runCurrent()
            assertEquals(1.0, logged()!!.amount, 0.0)
        }

    @Test fun anEditHeldButNotStoredComesInAgain() = heldButNotStored(deleted = false)

    @Test fun aDeleteHeldButNotStoredComesInAgain() = heldButNotStored(deleted = true)

    /**
     * #324: an earlier version marked an edit or a delete as held although the phone had no room for it. After the next start
     * the wearer's copy of it is taken, and an older version of the entry never comes back over it.
     */
    private fun heldButNotStored(deleted: Boolean) =
        runTest {
            val first = engine()
            val invite = lookedUp(first)
            backgroundScope.launch { first.join(invite, Profile("Bea", null)) }
            runCurrent()
            val before = backgroundScope.launch { first.readings.collect {} }
            runCurrent()
            val (wearer, published) = approve(relay.published.single { it.kind == Wire.KIND_WRAP })
            deliverAll(published)
            val old = dose(10.0, NOW * 1000)
            val new = dose(1.0, NOW * 1000 + 1, deleted)
            deliverAll(listOf(sent(wearer, old, NOW + 1)))
            runCurrent()
            val had = stored.get(entryId)!!
            deliverAll(listOf(sent(wearer, new, NOW + 2)))
            runCurrent()
            stored.replace(had)
            before.cancel()
            runCurrent()
            attach(engine())
            deliverAll(listOf(sent(wearer, new, NOW + 3), sent(wearer, old, NOW + 4)))
            runCurrent()
            assertEquals(1.0, logged()!!.amount, 0.0)
            assertEquals(deleted, logged()!!.deleted)
        }

    @Test fun stopFollowingWipesTheWearersDataAndTheKey() =
        runTest {
            val e = engine()
            val (wearer, published) = approve(joined(e))
            deliverAll(published)
            runCurrent()
            val live =
                PublishReadings(
                    ctx,
                ).onReadings(wearer, listOf(Reading(Instant.ofEpochSecond(NOW - 30), 123, 0.5, SourceId.Libre3)), NOW)
            deliverAll(live.filter { it.kind == Wire.KIND_LIVE })
            runCurrent()
            readings.upsert(received.flatten())
            var done = false
            backgroundScope.launch { done = e.unfollow() }
            runCurrent()
            assertTrue(done)
            assertNull(secure.read(FollowerStore.NAME))
            assertTrue(readings.range(Instant.EPOCH, Instant.ofEpochSecond(NOW + 1)).isEmpty())
            assertEquals(FollowState.NotFollowing, e.state.value)
            assertNull(links.last())
            assertFalse(relay.started)
        }

    /**
     * PROTOCOL-v2 "Leave": *Stop following* seals a `leave` with the follower key before the key goes, keeps only the
     * signed wrap in the outbox, and sends it to every relay until two keep it (one isn't enough: it may drop it); while
     * none has it, the network watch and the WorkManager job bring it back.
     */
    @Test fun stopFollowingTellsTheWearerUntilTwoRelaysKeepIt() =
        runTest {
            val leaves = leaveSender()
            val e = engine(leaves = leaves)
            val request = joined(e)
            val (_, published) = approve(request)
            deliverAll(published)
            runCurrent()
            var done = false
            backgroundScope.launch { done = e.unfollow() }
            runCurrent()
            assertTrue(done)
            assertNull(secure.read(FollowerStore.NAME))
            val waiting =
                outbox.data
                    .first()
                    .leaves
                    .single()
            assertEquals("Ana", waiting.wearer)
            assertEquals(Wire.DEFAULT_RELAYS, waiting.relays)
            // what the outbox keeps is the wrap only: sealed by the key that's gone, readable only by the wearer
            val wrap = SignedEvent.parse(waiting.wrapJson)!!
            assertEquals(waiting.eventId, wrap.id)
            val opened = crypto.unwrap(wearer0.identity(crypto).secret, wrap)!!
            assertEquals(crypto.unwrap(wearer0.identity(crypto).secret, request)!!.sender, opened.sender)
            assertEquals(Rumor.Leave, RumorCodec.decode(opened.kind, opened.content))
            assertEquals((NOW + Wire.TTL_LEAVE).toString(), wrap.tag("expiration"))
            // sent at once on its own connection, with a throwaway key for AUTH
            assertEquals(listOf(wrap), leaveRelay.published)
            leaveRelay.ok(wrap.id, "wss://nos.lol")
            runCurrent()
            assertTrue(
                "told",
                outbox.data
                    .first()
                    .leaves
                    .single()
                    .told,
            )
            leaveRelay.ok(wrap.id, "wss://relay.example", accepted = true)
            leaveRelay.ok(wrap.id, "wss://nostr.mom", accepted = false, message = "blocked: not on the list")
            runCurrent()
            assertEquals(
                "a relay not on the list and a refusal don't count",
                1,
                outbox.data
                    .first()
                    .leaves
                    .single()
                    .accepted.size,
            )
            leaveRelay.ok(wrap.id, "wss://relay.primal.net", message = "duplicate: already have this event")
            runCurrent()
            assertTrue(
                "two relays keep it: done",
                outbox.data
                    .first()
                    .leaves
                    .isEmpty(),
            )
            assertFalse(leaveRelay.started)
            assertEquals(0, retries)
        }

    @Test fun aLeaveNoRelayTookWaitsForTheNetworkAndTheJob() =
        runTest {
            val leaves = leaveSender()
            val e = engine(leaves = leaves)
            val (_, published) = approve(joined(e))
            deliverAll(published)
            runCurrent()
            backgroundScope.launch { e.unfollow() }
            runCurrent()
            advanceTimeBy(LeaveSender.WAIT_MS + 1)
            runCurrent()
            val waiting =
                outbox.data
                    .first()
                    .leaves
                    .single()
            assertFalse(waiting.told)
            assertEquals(1, retries)
            assertEquals(1, leaveNetwork.open)
            // the network comes back: sent again, and kept this time
            leaveRelay.published.clear()
            leaveNetwork.networkBack()
            runCurrent()
            assertEquals(waiting.eventId, leaveRelay.published.single().id)
            leaveRelay.ok(waiting.eventId, "wss://nos.lol/")
            leaveRelay.ok(waiting.eventId, "wss://relay.snort.social", accepted = false, message = "duplicate: already have this event")
            runCurrent()
            assertTrue(
                outbox.data
                    .first()
                    .leaves
                    .isEmpty(),
            )
            assertEquals(0, leaveNetwork.open)
        }

    /** Cancel while the request waits tells the wearer too (its request goes); a follow that ended, or tell = false, doesn't. */
    @Test fun aWaitingRequestIsWithdrawnButAnEndedFollowSendsNothing() =
        runTest {
            val e = engine(leaves = leaveSender())
            joined(e)
            backgroundScope.launch { e.unfollow() }
            runCurrent()
            assertEquals(
                1,
                outbox.data
                    .first()
                    .leaves.size,
            )

            outbox.update { LeaveOutbox() }
            relay.published.clear()
            lookupFirst = true
            val again = engine(leaves = leaveSender())
            joined(again)
            backgroundScope.launch { again.unfollow(tell = false) }
            runCurrent()
            assertTrue(
                "different code: nothing is sent",
                outbox.data
                    .first()
                    .leaves
                    .isEmpty(),
            )

            relay.published.clear()
            lookupFirst = true
            val declined = engine(leaves = leaveSender())
            val request = joined(declined)
            val handled = HandleInbox(ctx)(created.step.state, request, NOW)
            val no =
                DenyRequest(ctx)(
                    handled.step.state,
                    handled.step.state.pending
                        .single()
                        .follower,
                    NOW,
                )!!
            deliverAll(no.publish.filter { it.kind == Wire.KIND_WRAP })
            runCurrent()
            assertEquals(FollowStatus.Declined, (declined.state.value as FollowState.Following).status)
            backgroundScope.launch { declined.unfollow() }
            runCurrent()
            assertTrue(
                "declined: the wearer knows already",
                outbox.data
                    .first()
                    .leaves
                    .isEmpty(),
            )
        }

    @Test fun theRecordSurvivesARestartAndAnUnreadableOneIsKept() =
        runTest {
            val e = engine()
            val (_, published) = approve(joined(e))
            deliverAll(published)
            runCurrent()
            val again = engine()
            again.load()
            assertEquals(FollowStatus.Active, (again.state.value as FollowState.Following).status)
            assertNotNull(secure.read(FollowerStore.NAME))
            val record = FollowerCodec.decode(crypto, secure.read(FollowerStore.NAME)!!.decodeToString())!!
            // the record never prints a key
            assertFalse(
                record.toString().contains(
                    record.stream.follower.secret
                        .revealHex(),
                ),
            )
        }

    /**
     * #265: a record saved before the sharing format moved keeps the follow (keys, epochs, devices); its cached roster and
     * settings of the old version are dropped with their marks, so the wearer's republished ones are taken as new.
     */
    @Test fun aRecordWithAnOlderVersionsCachedRosterAndSettingsKeepsTheFollow() =
        runTest {
            val e = engine()
            val (_, published) = approve(joined(e))
            deliverAll(published)
            runCurrent()
            val saved =
                kotlinx.serialization.json.Json
                    .parseToJsonElement(secure.read(FollowerStore.NAME)!!.decodeToString())
                    .let { it as JsonObject }
            val old =
                JsonObject(
                    saved +
                        mapOf(
                            "settings" to JsonPrimitive("""{"v":2,"type":"settings","u":50,"graph":{},"alerts":{}}"""),
                            "settingsU" to JsonPrimitive(50),
                            "roster" to JsonPrimitive("""{"v":2,"epoch":1,"devices":[],"relays":[]}"""),
                            "rosterCreatedAt" to JsonPrimitive(NOW),
                        ),
                )
            val record = FollowerCodec.decode(crypto, old.toString())!!
            assertEquals(FollowStatus.Active, record.stream.status)
            assertNull(record.settings)
            assertEquals(-1L, record.stream.settingsU)
            assertNull(record.stream.roster)
            assertEquals(-1L, record.stream.rosterCreatedAt)
        }

    @Test fun aRecordTheKeystoreCantOpenStillGivesTheWearersLastSettings() =
        runTest {
            val payload = SettingsPayload(NOW, JsonObject(mapOf("low" to JsonPrimitive(80))), JsonObject(emptyMap()))
            settingsCache.update { WearerSettingsCache(SettingsCodec.encode(payload)) }
            val locked =
                object : SecureStore {
                    override suspend fun read(
                        name: String,
                    ): ByteArray = throw SecretUnreadableException(name, transient = true, cause = IllegalStateException("locked"))

                    override suspend fun write(
                        name: String,
                        bytes: ByteArray,
                    ) = Unit

                    override suspend fun delete(name: String) = Unit
                }
            val e = engine(secureStore = locked)
            e.load()
            assertEquals(payload, e.wearerSettings.first())
        }

    @Test fun aJoinThatCantForgetThePreviousWearersSettingsDoesntHappen() =
        runTest {
            settingsCache.update { WearerSettingsCache("{}") }
            cacheWritesFail = true
            val e = engine()
            val invite = lookedUp(e)
            var failed: Throwable? = null
            backgroundScope.launch { runCatching { e.join(invite, null) }.onFailure { failed = it } }
            runCurrent()
            assertTrue(failed is java.io.IOException)
            // no record: nothing can later open as "unreadable" and fall back to the previous wearer's thresholds
            assertNull(secure.read(FollowerStore.NAME))
        }

    @Test fun notFollowingForgetsTheWearersSettings() =
        runTest {
            settingsCache.update { WearerSettingsCache("{}") }
            val e = engine()
            e.load()
            assertNull(e.wearerSettings.first())
            assertNull(settingsCache.data.first().payload)
        }

    @Test fun missingHoursOnlyWhileTheStreamIsLive() {
        val now = 10 * Wire.HOUR + 600
        assertNull(FollowerEngine.missingHours(listOf(now - 3600), now))
        val stored = listOf(now - 60, now - 2 * Wire.HOUR)
        val missing = FollowerEngine.missingHours(stored, now)!!
        assertEquals(11, missing.size)
        assertFalse(Wire.hourOf(now - 2 * Wire.HOUR) in missing)
    }
}

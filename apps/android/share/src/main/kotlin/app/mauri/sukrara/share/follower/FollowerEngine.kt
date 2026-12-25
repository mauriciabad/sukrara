// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.follower

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.LinkUpdate
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SensorPhase
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SensorTiming
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.core.model.pump.PumpAlarmsNow
import app.mauri.sukrara.core.model.storage.HistoryImport
import app.mauri.sukrara.core.model.storage.ImportEntry
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.TreatmentDelivery
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.core.model.wake.SleepPoll
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.protocol.KeyPair
import app.mauri.sukrara.protocol.NostrCrypto
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.ble.BleMessages
import app.mauri.sukrara.protocol.event.AlertPayload
import app.mauri.sukrara.protocol.event.EventFactory
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.event.Rumor
import app.mauri.sukrara.protocol.event.SensorLife
import app.mauri.sukrara.protocol.event.SettingsCodec
import app.mauri.sukrara.protocol.event.SettingsPayload
import app.mauri.sukrara.protocol.event.TreatmentCodec
import app.mauri.sukrara.protocol.event.WireReading
import app.mauri.sukrara.protocol.follow.FollowResult
import app.mauri.sukrara.protocol.follow.FollowStatus
import app.mauri.sukrara.protocol.follow.FollowUpdate
import app.mauri.sukrara.protocol.follow.FollowerState
import app.mauri.sukrara.protocol.follow.Item
import app.mauri.sukrara.protocol.follow.NearbyPair
import app.mauri.sukrara.protocol.follow.PendingLeave
import app.mauri.sukrara.protocol.follow.StreamFollower
import app.mauri.sukrara.protocol.invite.Invite
import app.mauri.sukrara.protocol.invite.InviteFailure
import app.mauri.sukrara.protocol.invite.InviteLink
import app.mauri.sukrara.protocol.invite.Invites
import app.mauri.sukrara.protocol.invite.NearbyPairing
import app.mauri.sukrara.share.ble.NearbyEvent
import app.mauri.sukrara.share.ble.NearbyLink
import app.mauri.sukrara.share.ble.NearbyStatus
import app.mauri.sukrara.share.ble.NearbyTransport
import app.mauri.sukrara.share.ble.NearbyTransportFactory
import app.mauri.sukrara.share.owner.usecase.TreatmentWire
import app.mauri.sukrara.share.transport.NetworkWatch
import app.mauri.sukrara.share.transport.RelayFilter
import app.mauri.sukrara.share.transport.RelayInbound
import app.mauri.sukrara.share.transport.RelayStatus
import app.mauri.sukrara.share.transport.RelayTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant

/** Following as the person sees it. */
sealed interface FollowState {
    data object Loading : FollowState

    data object NotFollowing : FollowState

    /** The Keystore refused to open the follower record (often temporary). Nothing is wiped; the stored data stays. */
    data class Unreadable(val transient: Boolean) : FollowState

    /** The record is damaged: Stop following, then join again. */
    data object Damaged : FollowState

    data class Following(
        val status: FollowStatus,
        val wearer: Profile?,
        /** The 4 digits the wearer may be asked to type when the invite was tried by more than one phone. */
        val code: String,
        val canWrite: Boolean,
        val lastHeardAt: Instant?,
        val relays: Map<String, RelayStatus>,
        /** Joined with *Pair nearby* and not following yet: the code both phones compare. */
        val pairing: PairingCheck? = null,
        /** What the wearer's phone last said about its source (#265); null = nothing yet. */
        val source: WearerSource? = null,
        /** Asked for beside what is here, which goes on until the person taps *Follow* on an allowed one; null = the link is the source. */
        val beside: AskedBeside? = null,
        /** The wearer's key (hex), to tell whether a new invite is the same person's; never shown. */
        val identity: String? = null,
    ) : FollowState
}

/**
 * A *Pair nearby* join waiting (PROTOCOL-v2 §Nearby pairing): [code] = the 6 digits both phones show (null until the
 * wearer's phone answered); [confirmed] = the person said the wearer's phone shows the same.
 */
data class PairingCheck(val code: String?, val confirmed: Boolean)

/**
 * How a join went. [CodesDiffered]: a *Pair nearby* join the person ended because the two phones showed different codes;
 * [UpdateToJoin] / [InviterUpdates]: the invite is of a newer / older version (docs/48 "When versions differ").
 */
enum class JoinResult {
    Joined,
    InvalidLink,
    NotFound,
    Offline,
    Expired,
    WrongWearer,
    AlreadyFollowing,
    KeyStoreFailed,
    CodesDiffered,
    UpdateToJoin,
    InviterUpdates,
}

/**
 * What looking up an invite link found: the invite, with who is inviting (shown with *Follow* / *Cancel* before
 * anything is sent), or why there is none ([Failed.result] is never [JoinResult.Joined]).
 */
sealed interface InviteLookup {
    data class Found(val invite: Invite) : InviteLookup

    data class Failed(val result: JoinResult) : InviteLookup
}

/** What the wearer told this follower (a notification on the info channel). */
enum class FollowerNotice {
    InviteUsed,
    Declined,
    Revoked,
    Expired,

    /** They allow this phone, whose own source goes on until the person taps *Follow* ([AskedBeside]). */
    Allowed,

    /** Allowed, and removed again before the person followed: nothing changed here. */
    Withdrawn,
}

/**
 * A wearer's phone in Bluetooth range with *Pair nearby* open ([phone] = its current address). [update]: its offer is of
 * another version (docs/48 "When versions differ"), which side updates; such an offer is listed but can't be joined
 * (its [pairing] has only who offers).
 */
data class NearbyOffer(val phone: String, val pairing: BleMessages.Pairing, val update: FollowUpdate? = null)

/** *Find phones nearby*: what limits the search ([status]) and the phones offering pairing now. */
data class NearbySearch(val status: NearbyStatus, val offers: List<NearbyOffer>)

/**
 * An offer *Find phones nearby* holds: read at [seen] (epoch s); [tried] = when the next connection to its phone began
 * (null = not reached again since). It stays listed until that connection goes [FollowerEngine.NEARBY_OFFER_DROP_S]
 * without it, or its phone isn't reached for [FollowerEngine.NEARBY_OFFER_LOST_S].
 */
internal data class Listed(val offer: NearbyOffer, val seen: Long, val tried: Long? = null) {
    fun listed(now: Long): Boolean =
        offer.pairing.expiry > now &&
            (tried == null || now - tried <= FollowerEngine.NEARBY_OFFER_DROP_S) &&
            now - seen <= FollowerEngine.NEARBY_OFFER_LOST_S
}

/** A relay pool for [relays] that answers NIP-42 AUTH as [authKey] (F, or the invite key while joining). */
fun interface RelayTransportFactory {
    fun create(relays: List<String>, authKey: () -> KeyPair?): RelayTransport
}

/**
 * The follower role (PROTOCOL-v2 §Follower): joins with an invite link, keeps the follower record (F, the read keys)
 * in the SecureStore, and — exactly while the monitoring service hosts it as the role's [ReadingSource] — keeps the
 * relay subscriptions, feeds every event to [StreamFollower] (the acceptance rules, pinned by the sync fixtures) and
 * hands what it accepts on: readings to the hub, the wearer's sensor, treatments to the log, `alert` events and the
 * mirrored settings to the alert runtime, notices to [onNotice]. Sends the access request, rekey and history
 * requests, and a writer's treatment entries. One use-case at a time (serial dispatcher + one lock). Logs nothing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FollowerEngine(
    private val crypto: NostrCrypto,
    private val store: FollowerStore,
    private val transports: RelayTransportFactory,
    private val readingsRepo: ReadingsRepository,
    private val treatments: TreatmentsRepository,
    private val clock: Clock,
    dispatcher: CoroutineDispatcher,
    /** The hub's link (`GlucoseHub.setLink`): wearer name, last heard, removed. */
    private val setLink: (LinkState?) -> Unit = {},
    private val onNotice: (FollowerNotice, Profile?) -> Unit = { _, _ -> },
    private val joinTimeoutMs: Long = JOIN_TIMEOUT_MS,
    /** The Bluetooth path to the wearer's phone (null: relays only). */
    private val nearbyTransports: NearbyTransportFactory? = null,
    /**
     * A plain (not secret) copy of the wearer's newest mirrored settings, so a Keystore that can't open the record at
     * start still gives the alert runtime and the card the wearer's settings instead of this phone's own.
     */
    private val settingsCache: StateStore<WearerSettingsCache>? = null,
    /** The network came back: the relays reconnect at once. Watched only while connected (the service hosts it). */
    private val network: NetworkWatch = NetworkWatch.None,
    /** Carries the `leave` that *Stop following* makes (PROTOCOL-v2 "Leave"); null: nothing is sent (tests). */
    private val leaves: LeaveSender? = null,
    /** The wearer's pump to this phone's pump hub while hosted (PROTOCOL-v2 "Pump"). */
    pumpHub: PumpAttach = PumpAttach.None,
    /** The wearer has no pump: a followed one only replayed at start leaves this phone's hub. */
    pumpGone: suspend () -> Unit = {},
    /** Empties this phone's pump stores (a new wearer, or *Stop following* without keeping the history). */
    private val forgetPump: suspend () -> Unit = {},
    /** Wakes a sleeping phone when the wearer's readings stop coming ([checkLink]). */
    wakes: Wakes = Wakes.none { clock.now().toEpochMilli() },
) : ReadingSource {
    private val pump = FollowerPump(pumpHub, pumpGone)
    private val serial = dispatcher.limitedParallelism(1)
    private val lock = Mutex()
    private val events = EventFactory(crypto)

    private val _state = MutableStateFlow<FollowState>(FollowState.Loading)
    val state: StateFlow<FollowState> = _state.asStateFlow()

    private val _sensor = MutableStateFlow<SensorState>(SensorState.None)
    override val sensor: StateFlow<SensorState> = _sensor.asStateFlow()

    private val _status = MutableStateFlow<SourceStatus>(SourceStatus.NotStarted)
    override val status: StateFlow<SourceStatus> = _status.asStateFlow()

    /**
     * Accepted `alert` events are remembered as seen at once (dedupe), so none may be dropped on the way: buffered
     * until the alert runtime (one collector) takes them.
     */
    private val _alerts = Channel<AlertPayload>(Channel.UNLIMITED)

    /** The wearer's pump alarms from the newest pump event, for this phone's pump alerts (contracts/alerts/SPEC.md §8). */
    val pumpAlarms: StateFlow<PumpAlarmsNow?> get() = pump.alarms

    /** The wearer's `alert` events, for the follower's own alert runtime (which keeps its mute to itself). One collector. */
    val alerts: Flow<AlertPayload> = _alerts.receiveAsFlow()

    private val latestSettings = MutableStateFlow<SettingsPayload?>(null)
    private val loadedOnce = CompletableDeferred<Unit>()

    /**
     * The wearer's newest mirrored settings (null = none received). Nothing before the record is read, so the alert
     * runtime never judges with "none" for a moment at start.
     */
    val wearerSettings: Flow<SettingsPayload?> =
        flow {
            loadedOnce.await()
            emitAll(latestSettings)
        }

    private val _refused = MutableStateFlow(0)

    /** Events refused since the app started (bad signature, an unknown device or key…; Settings › Advanced). */
    val refused: StateFlow<Int> = _refused.asStateFlow()

    private val _nearbyStatus = MutableStateFlow<NearbyStatus>(NearbyStatus.Stopped)

    /** The Bluetooth link to the wearer's phone (Following page); following goes on over the internet in every state. */
    val nearbyStatus: StateFlow<NearbyStatus> = _nearbyStatus.asStateFlow()

    /** When the wearer's phone said each of the last readings (its event's time) and what: an older event changes none. */
    private val said = java.util.TreeMap<Long, Pair<Long, Int>>()

    @Volatile private var nearby: NearbyTransport? = null

    private var record: FollowerRecord? = null
    private var follower: StreamFollower? = null
    private var loaded = false
    private var persistedAt = 0L

    // the connection (while attached)
    @Volatile private var transport: RelayTransport? = null
    private var networkWatch: AutoCloseable? = null
    private var sink: ProducerScope<List<Reading>>? = null
    private var jobs = emptyList<Job>()
    private var subscribed = emptyMap<String, RelayFilter>()
    private var relayUrls = emptyList<String>()
    private var historyScheduled = false
    private val treatmentCreatedAt = HashMap<String, Long>()
    private val secureRandom = SecureRandom()

    private fun now() = clock.now().epochSecond

    private fun randomBytes(n: Int) = ByteArray(n).also(secureRandom::nextBytes)

    private suspend fun <T> locked(block: suspend () -> T): T = withContext(serial) { lock.withLock { block() } }

    /** Whether a follower record exists (the monitoring service runs this source only then). */
    suspend fun isFollowing(): Boolean =
        locked {
            loadLocked()
            record != null || _state.value is FollowState.Unreadable
        }

    /** Reads the record once (the app's `ready`). */
    suspend fun load() = locked { loadLocked() }

    /**
     * The follow, once its record can be read: a Keystore that refuses (often for a moment) is asked again, 5 s later doubling to
     * 5 min, and nothing is decided about a follow before that. While the link is hosted [retryLoad] does it too.
     */
    suspend fun awaitRecord(): FollowState {
        var wait = RETRY_FIRST_MS
        while (true) {
            load()
            state.value.takeIf { it !is FollowState.Unreadable }?.let { return it }
            delay(wait)
            wait = minOf(wait * 2, RETRY_MAX_MS)
        }
    }

    /**
     * The health check's, while a request waits beside another source: the relays are asked again, and this returns once they
     * were read. The phone is awake for as long as this takes: with a source that has nothing left to read no service runs, and
     * the answer comes only then. At most [HEAR_MS].
     */
    suspend fun hearAnswer() {
        val waits =
            locked {
                loadLocked()
                record?.let { it.beside != null && it.stream.waits } == true
            }
        if (!waits) return
        withTimeoutOrNull(HEAR_MS) {
            readInbox()
            delay(HEAR_MORE_MS)
        }
    }

    /**
     * What this phone knows of a request is what the wearer said last: a relay was read just now, or their phone is here over
     * Bluetooth. False = nobody in reach within [HEAR_MS], so they may have taken it back.
     */
    suspend fun upToDate(): Boolean =
        nearbyStatus.value is NearbyStatus.Connected || withTimeoutOrNull(HEAR_MS) { readInbox() } != null

    /** Asks the relays for this phone's messages again, and returns once one of them handed them all over. */
    private suspend fun readInbox() {
        inboxRead.value = false
        // a process that just started connects a moment later, and reads them then
        transport?.check(INBOX)
        nearby?.refresh()
        inboxRead.first { it }
    }

    /** No answer yet, or none in time: one can still come ([FollowStatus.Expired]). */
    private val FollowerState.waits: Boolean
        get() = status == FollowStatus.New || status == FollowStatus.Requested || status == FollowStatus.Expired

    private suspend fun loadLocked() {
        if (loaded && _state.value !is FollowState.Unreadable) return
        loaded = true
        val l = store.load()
        when (l) {
            FollowerStore.Load.Missing -> setSettings(null)

            // the record can't be read now: the wearer's settings from the plain copy until it can
            is FollowerStore.Load.Unreadable, FollowerStore.Load.Damaged -> latestSettings.value = cachedSettings()

            is FollowerStore.Load.Loaded -> setSettings(l.record.settings)
        }
        loadedOnce.complete(Unit)
        when (l) {
            FollowerStore.Load.Missing -> {
                record = null
                _state.value = FollowState.NotFollowing
                setLink(null)
            }

            is FollowerStore.Load.Unreadable -> {
                _state.value = FollowState.Unreadable(l.transient)
            }

            FollowerStore.Load.Damaged -> {
                _state.value = FollowState.Damaged
            }

            is FollowerStore.Load.Loaded -> {
                adopt(l.record)
            }
        }
    }

    private fun adopt(r: FollowerRecord) {
        record = r
        follower = StreamFollower(crypto, r.stream)
        persistedAt = now()
        latestSettings.value = r.settings
        _sensor.value = sensorState(r)
        render()
    }

    // ------------------------------------------------------------------------------------------------ joining

    /**
     * Opens the invite behind [text] (its wrap on the default relays, AUTH as the invite key, up to [joinTimeoutMs]:
     * the wearer's phone may still be publishing it). Only reads: no key is made, nothing is saved or sent, so the
     * person sees who is inviting before asking ([join]).
     */
    suspend fun lookUp(text: String): InviteLookup {
        val link = InviteLink.parse(text) ?: return InviteLookup.Failed(JoinResult.InvalidLink)
        if (!canJoin()) return InviteLookup.Failed(JoinResult.AlreadyFollowing)
        val key = Invites.inviteKey(crypto, link)
        val lookup = transports.create(Wire.DEFAULT_RELAYS) { key }
        val opened: Invites.Result
        var anyAnswered = false
        lookup.start()
        try {
            val filter = RelayFilter(kinds = listOf(Wire.KIND_WRAP), p = listOf(key.public.hex))
            // waits between lookups (each lookup itself ends at its relays' end-of-stored)
            var waited = 0L
            var result: Invites.Result
            while (true) {
                val found = lookup.fetch(listOf(filter), FETCH_TIMEOUT_MS)
                anyAnswered = anyAnswered || found.answered > 0
                result = Invites.open(crypto, link, found.events, now())
                val failed = result as? Invites.Result.Failed ?: break
                if (failed.reason != InviteFailure.NothingFound && failed.reason != InviteFailure.DoesNotOpen) break
                if (waited + JOIN_RETRY_MS > joinTimeoutMs) break
                delay(JOIN_RETRY_MS)
                waited += JOIN_RETRY_MS
            }
            opened = result
            // docs/48: the inviter's Sukrara is older: the frozen `version` notice tells its phone (from a key of its
            // own: nothing of this phone's is made before Follow)
            val older = (result as? Invites.Result.Failed)?.takeIf { it.reason == InviteFailure.Older }?.inviter
            if (older != null) {
                val now = now()
                lookup.publish(events.gift(crypto.generate(), older, Rumor.Version, now, now + Wire.TTL_VERSION))
                delay(VERSION_PUBLISH_MS)
            }
        } finally {
            lookup.stop()
        }
        return when (opened) {
            is Invites.Result.Opened -> {
                InviteLookup.Found(opened.invite)
            }

            is Invites.Result.Failed -> {
                InviteLookup.Failed(
                    when (opened.reason) {
                        InviteFailure.Expired -> JoinResult.Expired
                        InviteFailure.FingerprintMismatch -> JoinResult.WrongWearer
                        InviteFailure.Newer -> JoinResult.UpdateToJoin
                        InviteFailure.Older -> JoinResult.InviterUpdates
                        else -> if (anyAnswered) JoinResult.NotFound else JoinResult.Offline
                    },
                )
            }
        }
    }

    /**
     * The person tapped *Follow* on the invite [lookUp] found: makes a new follower key F and saves the record. The
     * access request goes out once the monitoring service connects. A follow that ended (declined, used by another
     * phone, removed) is replaced; a running one isn't. An invite that expired while the person decided is refused.
     * [beside]: there is something here that this must not touch ([AskedBeside]). [keepHistory]: there is a history here, and
     * it is the wearer's: it stays (false: nobody's is, so what is left of one goes). A wearer whose request ended here
     * unanswered is told: they may have allowed it.
     */
    suspend fun join(
        invite: Invite,
        me: Profile?,
        beside: AskedBeside? = null,
        keepHistory: Boolean = false,
    ): JoinResult {
        if (invite.expiry <= now()) return JoinResult.Expired
        if (!canJoin()) return JoinResult.AlreadyFollowing
        return joinWith(invite, me, beside = beside, keepHistory = keepHistory)
    }

    /**
     * *Find phones nearby* (setup's join step): while collected, scans for wearers' phones, reads each one's INFO
     * without writing anything else (no identity yet: every phone is "unknown", B§6) and lists those offering *Pair
     * nearby*. Every phone is looked at again after [NEARBY_RECHECK_S], offering or not (one that opens pairing while
     * the list shows appears within about 10 s). An offer leaves the list once it stops: its next INFO without it, no
     * answer within [NEARBY_OFFER_DROP_S] of the next connection to its phone ([NearbyEvent.Connecting]), or its phone
     * not even reached for [NEARBY_OFFER_LOST_S] (gone out of range, stopped advertising). The drop counts from the
     * connection, not from the last answer, so a re-check the scan-start budget holds back never takes an offer from
     * under the person's finger. Nothing is trusted: an offer is just a name and a picture until both phones show the
     * same pairing code and the person says so ([confirmNearby]). Offers claiming to last longer than 10 minutes are
     * not listed.
     */
    fun findNearby(): Flow<NearbySearch> =
        channelFlow {
            val nb = nearbyTransports?.create(NearbyLink.Identity())
            if (nb == null) {
                send(NearbySearch(NearbyStatus.Unsupported, emptyList()))
                return@channelFlow
            }
            // by token (a phone's address rotates): a phone that stopped offering or went out of range leaves the list
            // after a missed check
            val offers = MutableStateFlow<Map<String, Listed>>(emptyMap())
            // the older wearers this search told (docs/48: once a search)
            val told = mutableSetOf<String>()
            val ticks =
                flow {
                    while (true) {
                        emit(Unit)
                        delay(1_000)
                    }
                }
            nb.start()
            try {
                launch {
                    nb.events.collect { e ->
                        when (e) {
                            // its offer's check starts now (the first connection since it was read)
                            is NearbyEvent.Connecting -> {
                                offers.update { all ->
                                    all.mapValues { (_, l) ->
                                        if (l.offer.phone == e.phone &&
                                            l.tried == null
                                        ) {
                                            l.copy(tried = now())
                                        } else {
                                            l
                                        }
                                    }
                                }
                            }

                            is NearbyEvent.Info -> {
                                val p = e.pairing
                                val others = offers.value.filterValues { it.offer.phone != e.phone }
                                val o = e.other
                                offers.value =
                                    when {
                                        p != null -> {
                                            others + (p.token to Listed(NearbyOffer(e.phone, p), now()))
                                        }

                                        // another version: listed by who offers, saying who updates (docs/48)
                                        o != null -> {
                                            val update = if (e.version > Wire.V) FollowUpdate.ThisApp else FollowUpdate.Wearer
                                            val listed = o.copy(expiry = now() + NEARBY_OFFER_LOST_S)
                                            if (update == FollowUpdate.Wearer && told.add(o.identity.hex)) launch { tellNearby(o) }
                                            others + ("v:${o.identity.hex}" to Listed(NearbyOffer(e.phone, listed, update), now()))
                                        }

                                        else -> {
                                            others
                                        }
                                    }
                                // on to the next phone; this one is looked at again soon, offering or not
                                nb.leave(e.phone, NEARBY_RECHECK_S)
                            }

                            is NearbyEvent.Event -> {
                                Unit
                            }
                        }
                    }
                }
                combine(nb.status, offers, ticks) { status, o, _ ->
                    val t = now()
                    NearbySearch(status, o.values.filter { it.listed(t) }.map { it.offer })
                }.collect { send(it) }
            } finally {
                nb.stop()
            }
        }

    /**
     * Joins the wearer whose phone offered *Pair nearby* (no relay lookup: the offer is the invite). The request
     * carries a fresh pairing nonce made now, after the offer's commitment was read (PROTOCOL-v2 §Nearby pairing).
     */
    suspend fun joinNearby(
        offer: NearbyOffer,
        me: Profile?,
        beside: AskedBeside? = null,
        keepHistory: Boolean = false,
    ): JoinResult {
        when (offer.update) {
            FollowUpdate.ThisApp -> return JoinResult.UpdateToJoin
            FollowUpdate.Wearer -> return JoinResult.InviterUpdates
            null -> Unit
        }
        val p = offer.pairing
        if (p.expiry <= now()) return JoinResult.Expired
        if (!canJoin()) return JoinResult.AlreadyFollowing
        return joinWith(Invite(p.identity, p.token, p.expiry, p.relays, p.profile), me, p.commit, beside, keepHistory)
    }

    /**
     * docs/48: a *Pair nearby* offer of an older version: the frozen `version` notice tells the wearer's phone (from a
     * key of its own, as for an older invite: nothing of this phone's exists before a join), so its *Pair nearby* says
     * to update.
     */
    private suspend fun tellNearby(offer: BleMessages.Pairing) {
        val key = crypto.generate()
        val relays = offer.relays.ifEmpty { Wire.DEFAULT_RELAYS }
        val pool = transports.create(relays) { key }
        pool.start()
        try {
            val now = now()
            pool.publish(events.gift(key, offer.identity, Rumor.Version, now, now + Wire.TTL_VERSION))
            delay(VERSION_PUBLISH_MS)
        } finally {
            pool.stop()
        }
    }

    /**
     * The person compared the codes on both phones: [same] uses the wearer's key (held, or the next one); a different
     * code ends this follow (the key F goes, nothing is sent). False when there was nothing to confirm.
     */
    suspend fun confirmNearby(same: Boolean): Boolean {
        if (!same) {
            val waiting = locked { record?.stream?.pair?.let { !it.confirmed } == true }
            // the phone that answered isn't the wearer's: nothing is sent (PROTOCOL-v2 "Leave"), and nothing of theirs ever came:
            // the history here was here before
            return waiting && unfollow(keepHistory = true, tell = false)
        }
        return locked {
            val f = follower ?: return@locked false
            val r = record ?: return@locked false
            val before = f.state
            val result = f.confirmPairing() ?: return@locked false
            val next = r.copy(stream = f.state)
            commit(next, force = true)
            if (result is FollowResult.Accepted) afterKey(before, next)
            true
        }
    }

    private suspend fun joinWith(
        invite: Invite,
        me: Profile?,
        commit: String? = null,
        beside: AskedBeside? = null,
        keepHistory: Boolean = false,
    ): JoinResult =
        locked {
            if (!canJoinLocked()) return@locked JoinResult.AlreadyFollowing
            val f = crypto.generate()
            val pair = commit?.let { NearbyPair(invite.token, it, NearbyPairing.nonce(randomBytes(NearbyPairing.NONCE_BYTES))) }
            val stream =
                FollowerState(
                    follower = f,
                    identity = invite.identity,
                    relays = invite.relays.ifEmpty { Wire.DEFAULT_RELAYS },
                    pair = pair,
                )
            val r =
                FollowerRecord(
                    stream = stream,
                    token = invite.token,
                    code = Invites.matchCode(f.public, invite.token),
                    me = me,
                    wearer = invite.profile,
                    joinedAt = now(),
                    inviteExpiry = invite.expiry,
                    beside = beside?.copy(request = f.public.hex),
                )
            // the request that ended here: they may have allowed it, and their phone would go on listing this one
            val replaced = leaveOf(record)
            replaced?.let { leaves?.add(it.first) }
            // never mix a previous person's history in; beside what is here nothing is theirs yet
            wipeData(history = beside == null && !keepHistory)
            if (!store.save(r)) {
                replaced?.let { leaves?.drop(it.first.eventId) }
                return@locked JoinResult.KeyStoreFailed
            }
            replaced?.let { leaves?.kick() }
            loaded = true
            treatmentCreatedAt.clear()
            setSettings(null)
            adopt(r)
            // attached already (a follow that had ended): reconnect with the new key
            sink?.let { out ->
                disconnect()
                connect(out)
            }
            JoinResult.Joined
        }

    /**
     * The person tapped *Follow* on a request the wearer allowed ([AskedBeside]): [change] makes that link this phone's source, and
     * what the wearer sends counts from here on. Under this engine's lock, so a request is taken, taken back by the wearer or
     * cancelled, never two of them. [cut]: the source was changed already and Android ended the app before the rest: finished
     * whatever the wearer said since. Null = they don't allow it (any more); false = [change] changed nothing.
     */
    suspend fun take(
        cut: Boolean = false,
        change: suspend (AskedBeside) -> Boolean,
    ): Boolean? =
        locked {
            val r = record?.takeIf { cut || it.stream.status == FollowStatus.Active } ?: return@locked null
            if (!change(r.beside ?: return@locked null)) return@locked false
            commit(r.copy(beside = null), force = true)
            // attached already: connected anew for all of it
            sink?.let { out ->
                disconnect()
                connect(out)
            }
            true
        }

    private suspend fun canJoin() = locked { canJoinLocked() }

    private suspend fun canJoinLocked(): Boolean {
        loadLocked()
        return when (val s = _state.value) {
            is FollowState.Following -> s.status in ENDED
            FollowState.Unreadable(true) -> false
            else -> true
        }
    }

    // ------------------------------------------------------------------------------------------------ leaving

    /**
     * Stop following: the record (F, the read keys) and the wearer's readings and treatments go, the connection closes.
     * While approved, waiting for the wearer's answer or ended without one, the wearer is told ([tell], PROTOCOL-v2 "Leave"): a `leave`
     * sealed by F is saved in the outbox before F goes, written to the wearer's phone if it's connected over Bluetooth,
     * and sent to the relays by [LeaveSender] until two keep it. [tell] false: *Different code* in a nearby pairing (the
     * phone that answered isn't the wearer's). [keepHistory]: the readings and treatments stay (one person, one link:
     * the person kept the history; the wearer's settings go either way). False when the Keystore refused the delete (the
     * person can try again; nothing was sent).
     */
    suspend fun unfollow(
        keepHistory: Boolean = false,
        tell: Boolean = true,
    ): Boolean = locked { unfollowLocked(keepHistory, tell) }

    /**
     * *Cancel request* on a follow asked for beside the source in use, allowed or not (the wearer is told), or closing one that
     * ended. False when the link is the source by now: *Stop following* is its way out.
     */
    suspend fun cancelRequest(): Boolean =
        locked { if (record?.beside == null) false else unfollowLocked(keepHistory = true, tell = true) }

    private suspend fun unfollowLocked(
        keepHistory: Boolean,
        tell: Boolean,
    ): Boolean {
        val out = sink
        val leave = if (tell) leaveOf(record) else null
        // saved before the key goes: a crash after the delete can't lose it
        leave?.let { leaves?.add(it.first) }
        // the data first: a crash before the key delete is healed by the next unfollow / join
        // (the history of a source that went on beside a request is never the link's to delete)
        wipeData(history = !keepHistory && record?.beside == null)
        val deleted = store.delete()
        if (deleted) {
            // the wearer's phone nearby takes it at once (still connected here); the relays get it either way
            leave?.let { (pending, wrap) -> if (sendNearby(wrap)) leaves?.tookNearby(pending.eventId) }
            disconnect()
            record = null
            follower = null
            setSettings(null)
            _sensor.value = SensorState.None
            _status.value = SourceStatus.NotStarted
            _state.value = FollowState.NotFollowing
            setLink(null)
            leave?.let { leaves?.kick() }
        } else {
            leave?.let { leaves?.drop(it.first.eventId) }
            // still following: back online (the stored data is gone; the backfill brings it again)
            disconnect()
            out?.let { connect(it) }
        }
        return deleted
    }

    /**
     * The `leave` for [r] while the wearer may know this key (approved, its request waits, or it ended here unanswered: they may
     * have allowed it in time and this phone never heard), with the outbox entry.
     */
    private fun leaveOf(r: FollowerRecord?): Pair<PendingLeave, SignedEvent>? {
        val stream = r?.stream ?: return null
        val identity = stream.identity ?: return null
        if (stream.status !in setOf(FollowStatus.Requested, FollowStatus.Expired, FollowStatus.Active)) return null
        val now = now()
        val wrap = events.gift(stream.follower, identity, Rumor.Leave, now, now + Wire.TTL_LEAVE)
        val relays = stream.relays.ifEmpty { Wire.DEFAULT_RELAYS }
        val name = Profile.shownName(r.wearer?.name.orEmpty())
        return PendingLeave(wrap.toJson(), wrap.id, relays, now + Wire.TTL_LEAVE, name) to wrap
    }

    /** Writes [ev] to the wearer's phone over Bluetooth when one proved it's the wearer's; false otherwise or after 3 s. */
    private suspend fun sendNearby(ev: SignedEvent): Boolean {
        val nb = nearby ?: return false
        return withTimeoutOrNull(NEARBY_LEAVE_MS) { nb.send(ev) } == true
    }

    /**
     * This phone deleted the stored history while it follows (a change of whose glucose on the link): the relays are
     * asked for the wearer's readings and treatments again (docs/44 Appendix G finding 10).
     */
    suspend fun refetch() =
        locked {
            subscribed = emptyMap()
            resubscribe()
        }

    private suspend fun wipeData(history: Boolean = true) {
        // their pump's alarms are no longer this phone's to ring (contracts/alerts/SPEC.md §8)
        pump.forget()
        if (history) {
            readingsRepo.deleteAll()
            treatments.deleteAll()
            forgetPump()
        }
        // the previous wearer's settings too, and a failed write fails like the deletes above: a record that later
        // can't be opened must never run the previous person's thresholds from the plain copy
        latestSettings.value = null
        settingsCache?.update { WearerSettingsCache() }
    }

    // ------------------------------------------------------------------------------------------------ the source

    /**
     * Collected by the hub while the monitoring service runs: connected exactly that long. While a request waits or is offered
     * beside another source the app collects it instead: only the wearer's answer comes through then ([besideHears]), no reading.
     */
    override val readings: Flow<List<Reading>> =
        channelFlow {
            locked { connect(this) }
            try {
                awaitCancellation()
            } finally {
                withContext(NonCancellable) {
                    locked {
                        // another collector took the connection over (*Follow* tapped: the service reads the link now)
                        if (sink === this@channelFlow) {
                            // what changed since the last save (last heard, alerts seen) survives the stop
                            record?.let { commit(it, force = true) }
                            disconnect()
                        }
                    }
                }
            }
        }

    /** Bluetooth turned on / Nearby devices allowed (the Following page): the Bluetooth path looks again. */
    fun refreshNearby() {
        nearby?.refresh()
    }

    /** The network came back: reconnect now instead of waiting out the backoff. */
    fun reconnectNow() {
        transport?.reconnectNow()
    }

    override fun onBluetoothOn() = Unit

    override fun onBluetoothOff() = Unit

    private suspend fun connect(out: ProducerScope<List<Reading>>) {
        loadLocked()
        if (sink != null && sink !== out) disconnect()
        sink = out
        val r = record
        if (r == null) {
            // an unreadable record: keep trying (5 s doubling to 5 min) while attached; nothing is wiped meanwhile
            if (_state.value is FollowState.Unreadable) {
                _status.value = SourceStatus.Connecting
                jobs = listOf(out.launch { retryLoad(out) })
            }
            return
        }
        safely { forgetUnstored() }
        val urls = r.stream.relays.ifEmpty { Wire.DEFAULT_RELAYS }
        val t = transports.create(urls) { record?.stream?.follower }
        transport = t
        relayUrls = urls
        historyScheduled = false
        inboxRead.value = false
        subscribed = emptyMap()
        _status.value = SourceStatus.Connecting
        jobs =
            listOf(
                out.launch(start = CoroutineStart.UNDISPATCHED) { t.inbound.collect { m -> locked { safely { onInbound(m) } } } },
                out.launch { t.status.collect { locked { render() } } },
            )
        resubscribe()
        t.start()
        networkWatch?.close()
        networkWatch = network.watch(::reconnectNow)
        startNearby(out, r)
        checks.value = 0
        if (r.beside == null) {
            pump.start(out, r.pump)
            if (r.stream.status == FollowStatus.Active) watchLink(MAX_GAP_S + OVERDUE_S)
        }
        if (r.stream.waits) {
            // past the invite's end too: no request can be allowed by then, but a wearer who allowed this one in time answers it
            // with the key, whatever the relays still keep of the first answer
            sendRequest()
            if (r.stream.status != FollowStatus.Expired) watchExpiry(out, r.inviteExpiry)
        }
        resendPending()
        render()
    }

    /** Bluetooth runs beside the relays while attached; copies are deduplicated by event id (B§6 "Both transports"). */
    private fun startNearby(out: ProducerScope<List<Reading>>, r: FollowerRecord) {
        val nb = nearbyTransports?.create(nearbyIdentity(r)) ?: return
        nearby = nb
        jobs = jobs +
            out.launch(start = CoroutineStart.UNDISPATCHED) { nb.events.collect { e -> locked { safely { onNearby(e) } } } } +
            out.launch { nb.status.collect { _nearbyStatus.value = it } }
        nb.start()
    }

    private fun nearbyIdentity(r: FollowerRecord) = NearbyLink.Identity(r.stream.identity, r.stream.sid, r.stream.follower)

    private suspend fun onNearby(e: NearbyEvent) {
        when (e) {
            is NearbyEvent.Event -> {
                receive(e.event, NEARBY_VIA)
            }

            // another wearer's phone: leave it and keep looking (B§6 "Which owner")
            is NearbyEvent.Info -> {
                when (e.owner) {
                    BleMessages.Owner.Other -> {
                        nearby?.leave(e.phone, LEAVE_OTHER_PHONE_S)
                    }

                    // the phone proved it's the wearer's: entries still pending go to it now (no internet needed); a
                    // request still waiting (no key yet: the phone offers *Pair nearby*) goes over Bluetooth too
                    BleMessages.Owner.Ours -> {
                        if (record?.stream?.sid == null && follower?.state?.waits == true) sendRequest()
                        resendPending()
                    }

                    BleMessages.Owner.Unknown -> {
                        Unit
                    }
                }
            }

            is NearbyEvent.Connecting -> {
                Unit
            }
        }
    }

    private suspend fun retryLoad(out: ProducerScope<List<Reading>>) {
        var wait = RETRY_FIRST_MS
        while (true) {
            delay(wait)
            wait = minOf(wait * 2, RETRY_MAX_MS)
            val connected =
                locked {
                    loadLocked()
                    if (record == null) return@locked _state.value !is FollowState.Unreadable
                    // this job ends here: the connection's own jobs replace it
                    jobs = emptyList()
                    connect(out)
                    true
                }
            if (connected) return
        }
    }

    private val late = wakes.slot(::checkLink)

    /** The checks in a row that brought nothing. */
    private val checks = MutableStateFlow(0)

    /**
     * The wearer's readings wake a sleeping phone by themselves (the relay sends them). A connection that died in the sleep
     * brings none and nothing says so: OkHttp's pings and the backoff stop with the CPU. So when the next reading is overdue
     * ([OVERDUE_S] after it was due) the phone is woken once to ask the relays again, then [CHECK_AGAIN_S] later, then no more
     * often than monitoring's own health check. While readings come it costs no wake-up at all.
     */
    private fun watchLink(inS: Long) = late.plan(inS * 1000)

    private suspend fun checkLink() {
        val t = transport ?: return
        if ((_state.value as? FollowState.Following)?.status != FollowStatus.Active) return
        checks.value += 1
        val n = checks.value
        watchLink(if (n < 3) CHECK_AGAIN_S else SleepPoll.RARE_S)
        t.check(LIVE)
        nearby?.refresh()
        // the phone stays awake while the relays answer
        withTimeoutOrNull(CHECK_WAIT_MS) { checks.first { it == 0 } }
    }

    /** One message that fails (a store write) is dropped; it never ends the source (and the service with it). */
    private suspend fun safely(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Unit
        }
    }

    private fun disconnect() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        networkWatch?.close()
        networkWatch = null
        late.cancel()
        transport?.stop()
        transport = null
        nearby?.stop()
        nearby = null
        _nearbyStatus.value = NearbyStatus.Stopped
        pump.stop()
        sink = null
        subscribed = emptyMap()
        if (_status.value != SourceStatus.NotStarted) _status.value = SourceStatus.NotStarted
    }

    /**
     * #181: the invite expired while waiting for the wearer's answer. The wearer's phone refuses to allow a request on
     * an expired invite (`ApproveRequest`), so no answer can be given: the follow ends as [FollowStatus.Expired] with a
     * notice, and the page offers to join again. One given in time and heard later (their phone was offline) still counts.
     */
    private suspend fun expireIfUnanswered() {
        val r = record ?: return
        if (r.inviteExpiry <= 0 || r.inviteExpiry > now()) return
        val f = follower ?: return
        if (!f.expired()) return
        commit(r.copy(stream = f.state), force = true)
        onNotice(FollowerNotice.Expired, r.wearer)
    }

    /** A relay handed over everything it kept for this phone since it connected. */
    private val inboxRead = MutableStateFlow(false)

    /**
     * Ends the wait at the invite's expiry ([expireIfUnanswered]) while attached: once the relays were read, as the wearer may have
     * allowed this phone in time while it was off (#392). With no relay in reach it ends after [INBOX_WAIT_MS] all the same.
     */
    private fun watchExpiry(
        out: ProducerScope<List<Reading>>,
        expiry: Long,
    ) {
        if (expiry <= 0) return
        jobs = jobs +
            out.launch {
                delay((expiry - now()).coerceAtLeast(0) * 1000 + 1000)
                withTimeoutOrNull(INBOX_WAIT_MS) {
                    inboxRead.first { it }
                    // the other relays, and what is being read now
                    delay(INBOX_MORE_MS)
                }
                locked { safely { expireIfUnanswered() } }
            }
    }

    /**
     * The access request (gift wrap to I, 7 d): on every connect while waiting, as the Mac does, and after the invite's end until
     * the person closes it (PROTOCOL-v2 "Unanswered until it expires").
     */
    private suspend fun sendRequest() {
        val r = record ?: return
        val identity = r.stream.identity ?: return
        val request = Rumor.Request(r.token, r.me, r.stream.pair?.nonce)
        val wrap = events.gift(r.stream.follower, identity, request, now(), now() + Wire.TTL_REQUEST)
        send(wrap)
        val f = follower ?: return
        if (f.state.status != FollowStatus.Expired) f.requested()
        commit(r.copy(stream = f.state, requestedAt = now()), force = true)
    }

    /** The REQ filters (same as the Mac follower's `FollowerSession.filters`). */
    private suspend fun filters(): Map<String, RelayFilter> {
        val s = follower?.state ?: return emptyMap()
        val now = now()
        // an answer counts whenever it is heard: from when this was asked, however long ago (a wrap's time is up to 2 days back)
        val asked = record?.joinedAt?.takeIf { it > 0 && s.status != FollowStatus.Active } ?: now
        val out =
            mutableMapOf(
                INBOX to
                    RelayFilter(
                        kinds = listOf(Wire.KIND_WRAP),
                        p = listOf(s.follower.public.hex),
                        since = minOf(now, asked) - 3 * Wire.DAY,
                    ),
            )
        val sid = s.sid
        val identity = s.identity
        // beside another source only the answer is asked for
        if (sid == null || identity == null || s.status != FollowStatus.Active || record?.beside != null) return out
        out[ROSTER] = RelayFilter(kinds = listOf(Wire.KIND_DATA), authors = listOf(identity.hex), d = listOf(Wire.rosterD(sid)))
        if (s.devices.isEmpty()) return out
        val devices = s.devices.sorted()
        val newest = readingsRepo.range(Instant.ofEpochSecond(now - 7 * Wire.DAY), Instant.ofEpochSecond(now + Wire.HOUR)).lastOrNull()
        out[CHUNKS] =
            RelayFilter(
                kinds = listOf(Wire.KIND_DATA),
                authors = devices,
                c = listOf(Wire.glucoseC(sid)),
                since = chunkSince(newest?.t?.epochSecond, now),
            )
        out[LIVE] = RelayFilter(kinds = listOf(Wire.KIND_LIVE, Wire.KIND_ALERT), authors = devices, since = now - 120)
        // the mirrored settings and the wearer's source status (#265): one subscription
        out[SETTINGS] =
            RelayFilter(
                kinds = listOf(Wire.KIND_DATA),
                authors = devices,
                d = listOf(Wire.settingsD(sid), Wire.statusD(sid), Wire.pumpD(sid)),
            )
        out[TREATMENTS] =
            RelayFilter(
                kinds = listOf(Wire.KIND_DATA),
                authors = (devices + s.writers).distinct().sorted(),
                c = listOf(Wire.treatmentsC(sid)),
                since = now - Wire.TTL_TREATMENT,
            )
        return out
    }

    private suspend fun resubscribe() {
        val t = transport ?: return
        val next = filters()
        (subscribed.keys - next.keys).forEach(t::close)
        next.forEach { (id, f) -> if (subscribed[id] != f) t.subscribe(id, listOf(f)) }
        subscribed = next
    }

    // ------------------------------------------------------------------------------------------------ inbound

    private suspend fun onInbound(m: RelayInbound) {
        when (m) {
            is RelayInbound.Event -> {
                receive(m.event, m.relay)
            }

            is RelayInbound.Ok -> {
                if (m.accepted) markDelivered(m.eventId)
            }

            is RelayInbound.EndOfStored -> {
                when (m.subscription) {
                    CHUNKS -> scheduleHistoryCheck()
                    INBOX -> inboxRead.value = true
                }
            }

            else -> {
                Unit
            }
        }
    }

    /** Ids of our own pending treatment events → entry id (marked Delivered when a relay accepts). */
    private val pendingEvents = HashMap<String, Pair<String, Instant>>()

    /** Beside another source this phone hears the wearer's messages to it alone (the answer, a removal): nothing of theirs yet. */
    private fun besideHears(ev: SignedEvent) = record?.beside == null || ev.kind == Wire.KIND_WRAP

    private suspend fun receive(ev: SignedEvent, relay: String) {
        if (!besideHears(ev)) return
        val f = follower ?: return
        val r = record ?: return
        val before = f.state
        val result = f.onEvent(ev, now())
        var next = r.copy(stream = f.state)
        var resubscribe = false
        when (result) {
            is FollowResult.Ignored -> {
                result.rekey?.let { rekey ->
                    r.stream.identity?.let {
                        send(
                            events.gift(
                                r.stream.follower,
                                it,
                                rekey,
                                now(),
                                now() + Wire.TTL_REQUEST,
                            ),
                        )
                    }
                }
            }

            is FollowResult.Rejected -> {
                _refused.update { it + 1 }
            }

            is FollowResult.Accepted -> {
                when (val item = result.item) {
                    is Item.Key -> {
                        resubscribe = true
                    }

                    is Item.Roster -> {
                        next = next.copy(wearer = item.roster.profile ?: next.wearer)
                        resubscribe = before.devices.sorted() != f.state.devices.sorted() || before.writers != f.state.writers
                    }

                    is Item.Chunk -> {
                        next = heard(next, item.chunk.readings, relay, ev.createdAt)
                        item.chunk.pump?.let { pump.onChunk(item.chunk.hour, it) }
                    }

                    is Item.Live -> {
                        item.live.reading?.let { next = heard(next, listOf(it), relay, ev.createdAt) }
                        if (item.sensorChanged) {
                            next = next.copy(sensor = item.live.sensor)
                        }
                    }

                    is Item.Alert -> {
                        _alerts.trySend(item.alert)
                    }

                    is Item.Treatment -> {
                        var stored = false
                        try {
                            storeTreatment(item, relay)
                            stored = true
                        } finally {
                            // a full phone: never heard, so the relay's or the wearer's next copy of it is taken (#324)
                            if (!stored) follower = StreamFollower(crypto, before)
                        }
                    }

                    is Item.Settings -> {
                        next = next.copy(settings = item.settings)
                        setSettings(item.settings)
                    }

                    // the phone spoke: heard at its time, never later than now (#265)
                    is Item.Status -> {
                        next =
                            next.copy(
                                status = HeardStatus(item.status, item.at),
                                lastHeardAt = maxOf(next.lastHeardAt ?: 0, minOf(now(), item.at)),
                            )
                    }

                    // the wearer's pump (docs/54 P1): its own time, struck apart from glucose by the hub
                    is Item.Pump -> {
                        next = next.copy(pump = item.pump)
                        pump.onPump(item.pump)
                    }

                    Item.Revoked -> {
                        resubscribe = true
                        // never followed: the offer is taken back
                        onNotice(if (next.beside == null) FollowerNotice.Revoked else FollowerNotice.Withdrawn, next.wearer)
                    }

                    Item.InviteUsed -> {
                        onNotice(FollowerNotice.InviteUsed, next.wearer)
                    }

                    Item.Declined -> {
                        onNotice(FollowerNotice.Declined, next.wearer)
                    }

                    // the code shows on the page; the record is saved below (trust changed)
                    is Item.Pair -> {
                        Unit
                    }
                }
            }
        }
        val trustChanged =
            before.copy(seen = emptyMap(), rekeyAt = emptyMap(), alertsSeen = emptyMap(), sensorCreatedAt = 0) !=
                f.state.copy(seen = emptyMap(), rekeyAt = emptyMap(), alertsSeen = emptyMap(), sensorCreatedAt = 0)
        _sensor.value = sensorState(next)
        commit(
            next,
            force =
                trustChanged || next.wearer != r.wearer || next.settings != r.settings || next.sensor != r.sensor ||
                    next.status != r.status || next.pump != r.pump,
        )
        afterKey(before, next, resubscribe)
    }

    /**
     * After [next] was committed: a first key or a new epoch makes the Bluetooth link prove who we are; other relays
     * reconnect; changed filters resubscribe.
     */
    private suspend fun afterKey(before: FollowerState, next: FollowerRecord, resubscribe: Boolean = true) {
        val f = follower ?: return
        if (before.sid != f.state.sid || before.epochs.keys != f.state.epochs.keys) nearby?.update(nearbyIdentity(next))
        val out = sink
        if (out != null && transport != null && next.stream.relays.isNotEmpty() && next.stream.relays != relayUrls) {
            // a key delivery or roster moved the stream to other relays: connect there (outside this collector,
            // which the reconnect cancels)
            out.launch {
                locked {
                    if (sink === out) {
                        disconnect()
                        connect(out)
                    }
                }
            }
        } else if (resubscribe) {
            resubscribe()
        }
    }

    /**
     * Readings to the hub (it stores them; the stored history is the source of truth for every surface), tagged by the
     * way they came [via]: `nearby` over Bluetooth, `relay` over the internet (one reading per measurement either way:
     * the rank rule keeps the first copy).
     */
    private suspend fun heard(r: FollowerRecord, wire: List<WireReading>, via: String, createdAt: Long): FollowerRecord {
        if (wire.isEmpty()) return r
        val source = if (via == NEARBY_VIA) SourceId.Nearby else SourceId.Relay
        val batch = wire.sortedBy { it.t }.map { Reading(Instant.ofEpochSecond(it.t), it.sgv, it.rate, source) }
        // the wearer's phone may correct a reading: what it said last holds, whichever way came first
        val news =
            wire
                .filterTo(
                    HashSet(),
                ) { w -> said[w.t].let { it == null || it.second == w.sgv || it.first <= createdAt } }
                .map { it.t }
        batch.filter { it.t.epochSecond in news }.takeIf { it.isNotEmpty() }?.let { sink?.send(it) }
        for (w in wire) if (w.t in news) said[w.t] = maxOf(createdAt, said[w.t]?.first ?: 0) to w.sgv
        while (said.size > SAID_KEPT) said.pollFirstEntry()
        val newest = batch.last().t
        val known = r.lastHeardAt ?: 0
        if (newest.epochSecond > known) {
            checks.value = 0
            val gap = (newest.epochSecond - known).coerceIn(MIN_GAP_S, MAX_GAP_S)
            watchLink((newest.epochSecond + gap + OVERDUE_S - now()).coerceIn(OVERDUE_S, MAX_GAP_S + OVERDUE_S))
        }
        if (_status.value !is SourceStatus.Live || (_status.value as SourceStatus.Live).lastReadingAt < newest) {
            _status.value = SourceStatus.Live(newest)
        }
        // the reading's time, not arrival: a re-fetched backfill after a restart never makes a silent wearer look fresh
        return r.copy(lastHeardAt = maxOf(r.lastHeardAt ?: 0, minOf(now(), newest.epochSecond)))
    }

    /**
     * An entry of the last days whose held version isn't what the log has (a set change an earlier version dropped, #324; an
     * edit or a delete a full phone refused, the log still with the version before) counts as never heard: the wearer's
     * phone sends its last 30 days again when it starts, and "already held" would refuse it for good. The log takes only a
     * newer version than its own, so nothing goes back or doubles. Who made it stays known.
     */
    private suspend fun forgetUnstored() {
        val r = record ?: return
        val s = follower?.state ?: return
        val since = (now() - Wire.TTL_TREATMENT) * 1000
        val gone =
            s.held
                .filter { (id, version) ->
                    version.first >= since &&
                        treatments.get(id).let { it == null || it.treatment.modifiedAt.toEpochMilli() < version.first }
                }.keys
        if (gone.isEmpty()) return
        val stream = s.copy(held = s.held - gone)
        follower = StreamFollower(crypto, stream)
        commit(r.copy(stream = stream), force = true)
    }

    private suspend fun storeTreatment(item: Item.Treatment, relay: String) {
        val p = item.treatment
        val stored = treatments.get(p.id)
        val record =
            TreatmentRecord(
                treatment = TreatmentWire.toTreatment(p),
                creator = record?.stream?.creators?.get(p.id) ?: item.author,
                author = item.author,
                via = relay,
                receivedAt = clock.now(),
                delivery = TreatmentDelivery.Delivered,
                penJson = TreatmentWire.penJson(p),
            )
        val twin = if (stored == null && !p.deleted) twinOf(record) else null
        if (twin != null) {
            treatments.takeOver(twin.treatment.id, record)
        } else if (item.override && stored != null) {
            treatments.replace(record)
        } else if (!treatments.upsertIfNewer(record) && stored != null && stored.onItsWay() &&
            item.author in follower?.state?.devices.orEmpty() && record.treatment.modifiedAt >= stored.treatment.modifiedAt
        ) {
            // the wearer's echo of our own entry (same version, so not stored again): the wearer has it
            treatments.replace(stored.copy(delivery = TreatmentDelivery.Delivered))
        }
    }

    /**
     * The entry of this phone's own log that is the same dose or meal as [theirs], new here: the history from before the link
     * stays when it is the same person's, and a pen read on both phones, an entry typed on both or an import has an id on each
     * (#392). By THE import path's rule ([HistoryImport.pairs]); one to one, as the wearer's takes its place: they correct it.
     */
    private suspend fun twinOf(theirs: TreatmentRecord): TreatmentRecord? {
        val at = theirs.treatment.at
        val reach = Duration.ofSeconds(HistoryImport.SAME_PUMP_ENTRY_S + 1)
        val own = treatments.records(at - reach, at + reach).filter { it.fromLink || (it.creator == null && it.author == null) }
        if (own.isEmpty()) return null
        return HistoryImport.pairs(own, listOf(ImportEntry(theirs))).values.singleOrNull()
    }

    private fun TreatmentRecord.onItsWay() = delivery == TreatmentDelivery.Pending || delivery == TreatmentDelivery.Failed

    // ------------------------------------------------------------------------------------------------ writer

    /** May add entries now (active, F in the roster's writers). */
    fun canWrite(): Boolean = record?.canWrite == true

    /** F's public key while following (a writer's entries carry it as creator). */
    fun followerKey(): String? =
        record
            ?.stream
            ?.follower
            ?.public
            ?.hex

    /**
     * A writer's entry stored on this phone (add / edit / delete, a *Retry*): sent at once under the newest epoch, and
     * again on every connect until a relay or the wearer's phone takes it. Not taken within [UNSENT_MS] (or it can't
     * be sent now: not connected, not allowed to write) → [TreatmentDelivery.Failed] (*Not sent* with *Retry*).
     */
    suspend fun publishTreatment(entry: TreatmentRecord) =
        locked {
            val ev = treatmentEvent(entry)
            if (ev == null) {
                markFailed(entry.treatment.id, entry.treatment.modifiedAt)
                return@locked
            }
            pendingEvents[ev.id] = entry.treatment.id to entry.treatment.modifiedAt
            send(ev)
            watchUnsent(entry.treatment.id, entry.treatment.modifiedAt)
        }

    /** [UNSENT_MS] after a send, the version still on its way is *Not sent*; right away when nothing is connected. */
    private suspend fun watchUnsent(
        id: String,
        version: Instant,
    ) {
        val out = sink
        if (out == null || transport == null) {
            markFailed(id, version)
            return
        }
        // finished watches leave the list (it is cancelled on disconnect)
        jobs = jobs.filter { it.isActive } +
            out.launch {
                delay(UNSENT_MS)
                locked { markFailed(id, version) }
            }
    }

    private suspend fun markFailed(
        id: String,
        version: Instant,
    ) {
        val stored = treatments.get(id) ?: return
        if (stored.delivery == TreatmentDelivery.Pending && stored.treatment.modifiedAt == version) {
            treatments.replace(stored.copy(delivery = TreatmentDelivery.Failed))
        }
    }

    private fun treatmentEvent(entry: TreatmentRecord): SignedEvent? {
        val r = record?.takeIf { it.canWrite } ?: return null
        val s = r.stream
        val sid = s.sid ?: return null
        val newest = s.epochs.values.maxByOrNull { it.n } ?: return null
        val payload =
            TreatmentWire
                .toPayload(
                    entry,
                ).copy(origin = TreatmentCodec.ORIGIN_FOLLOWER, primed = null, pen = null, penDoses = null)
        val at = maxOf(now(), (treatmentCreatedAt[payload.id] ?: 0) + 1)
        treatmentCreatedAt[payload.id] = at
        return events.treatment(s.follower, newest.key.public, sid, payload, at)
    }

    /** Every entry still on its way (*Sending…* or *Not sent*) goes again: pending, and watched like a first send. */
    private suspend fun resendPending() {
        if (record?.canWrite != true || record?.beside != null) return
        treatments
            .changedSince(Instant.ofEpochSecond(now() - Wire.TTL_TREATMENT))
            .filter { it.onItsWay() }
            .forEach { stored ->
                val entry = stored.copy(delivery = TreatmentDelivery.Pending)
                if (stored.delivery != entry.delivery) treatments.replace(entry)
                treatmentEvent(entry)?.let { ev ->
                    pendingEvents[ev.id] = entry.treatment.id to entry.treatment.modifiedAt
                    send(ev)
                    watchUnsent(entry.treatment.id, entry.treatment.modifiedAt)
                }
            }
    }

    private suspend fun markDelivered(eventId: String) {
        val (id, version) = pendingEvents.remove(eventId) ?: return
        val stored = treatments.get(id) ?: return
        // only the version that event carried: a newer edit stays pending until its own event is accepted; a late OK
        // after *Not sent* still counts
        if (stored.onItsWay() && stored.treatment.modifiedAt == version) {
            treatments.replace(stored.copy(delivery = TreatmentDelivery.Delivered))
        }
    }

    // ------------------------------------------------------------------------------------------------ history

    /** After the chunk backfill (its first end-of-stored), 90 s later and once more 90 s after that. */
    private fun scheduleHistoryCheck() {
        val out = sink ?: return
        if (historyScheduled) return
        historyScheduled = true
        jobs = jobs +
            out.launch {
                repeat(2) {
                    delay(HISTORY_DELAY_MS)
                    locked { checkHistory() }
                }
            }
    }

    /**
     * PROTOCOL-v2 "Missing history": once after the backfill (90 s after connecting), the hours of the last 12 without a
     * stored reading, asked for at most every 30 min, and only while the stream is live (a real gap has nothing to ask).
     */
    private suspend fun checkHistory() {
        val r = record?.takeIf { it.stream.status == FollowStatus.Active } ?: return
        val identity = r.stream.identity ?: return
        val now = now()
        if (now - r.historyAskedAt < HISTORY_INTERVAL) return
        val stored =
            readingsRepo.range(Instant.ofEpochSecond(now - 13 * Wire.HOUR), Instant.ofEpochSecond(now + Wire.HOUR)).map {
                it.t.epochSecond
            }
        val since = missingHours(stored, now)?.minOrNull() ?: return
        send(events.gift(r.stream.follower, identity, Rumor.History(since), now, now + Wire.TTL_HISTORY_REQUEST))
        commit(r.copy(historyAskedAt = now), force = true)
    }

    // ------------------------------------------------------------------------------------------------ plumbing

    /** To the relays and the wearer's phone nearby (written only once it proved it's the wearer's). */
    private fun send(ev: SignedEvent) {
        transport?.publish(ev)
        val nb = nearby ?: return
        // a write response says only that the phone got the frames: the entry stays pending until a relay's OK or
        // the wearer's echo (which stores it as delivered)
        sink?.launch { nb.send(ev) }
    }

    /** The wearer's mirrored settings now, and in the plain copy (none = forgotten: not following any more). */
    private suspend fun setSettings(p: SettingsPayload?) {
        latestSettings.value = p
        val text = p?.let(SettingsCodec::encode)
        val cache = settingsCache ?: return
        runCatching { cache.update { if (it.payload == text) it else WearerSettingsCache(text) } }
            .onFailure { if (it is CancellationException) throw it }
    }

    private suspend fun cachedSettings(): SettingsPayload? =
        runCatching {
            settingsCache
                ?.data
                ?.first()
                ?.payload
                ?.let(SettingsCodec::decode)
        }.onFailure { if (it is CancellationException) throw it }
            .getOrNull()

    /** The record in memory at once; on disk when what it trusts changed, or every [PERSIST_EVERY] otherwise. */
    private suspend fun commit(r: FollowerRecord, force: Boolean) {
        val allowed = r.beside != null && r.stream.status == FollowStatus.Active && record?.stream?.status != FollowStatus.Active
        record = r
        // the relays' answer, or the codes compared nearby: told once, and nothing else happens before the person's tap
        if (allowed) onNotice(FollowerNotice.Allowed, r.wearer)
        if (force || now() - persistedAt >= PERSIST_EVERY) {
            if (store.save(r)) persistedAt = now()
        }
        render()
    }

    private fun render() {
        val r = record ?: return
        val revoked = r.stream.status == FollowStatus.Revoked
        _state.value =
            FollowState.Following(
                status = r.stream.status,
                wearer = r.wearer,
                code = r.code,
                canWrite = r.canWrite,
                lastHeardAt = r.lastHeardAt?.let(Instant::ofEpochSecond),
                relays = transport?.status?.value.orEmpty(),
                pairing =
                    r.stream.pair
                        ?.takeIf { r.stream.status == FollowStatus.New || r.stream.status == FollowStatus.Requested }
                        ?.let { PairingCheck(it.code, it.confirmed) },
                source = r.status?.let(::wearerSource),
                beside = r.beside,
                identity = r.stream.identity?.hex,
            )
        val update =
            when (r.stream.update) {
                FollowUpdate.ThisApp -> LinkUpdate.ThisApp
                FollowUpdate.Wearer -> LinkUpdate.Wearer
                null -> null
            }
        setLink(
            if (r.beside == null) {
                LinkState(
                    r.wearer?.name,
                    r.lastHeardAt?.let(Instant::ofEpochSecond),
                    revoked,
                    r.stream.status == FollowStatus.Active,
                    update,
                    r.status?.let(::wearerSource),
                )
            } else {
                // what shows here is another person's, never under the name of the one who is only asked: a link that was the source is over
                LinkState(null, null, revoked = true)
            },
        )
        tellVersion(r)
    }

    private fun wearerSource(h: HeardStatus) =
        WearerSource(
            h.status.src,
            h.status.st,
            h.status.sensor,
            h.status.until?.let(Instant::ofEpochSecond),
            h.status.every,
            Instant.ofEpochSecond(h.at),
        )

    /** When this follower last sent its `version` notice (in memory: once a run, then at most daily). */
    private var versionToldAt = Long.MIN_VALUE / 2

    /**
     * docs/48: the wearer's events are older than this app reads, and the wearer's phone can't read this app's: the
     * frozen `version` notice (PROTOCOL-v2 "Version notice") tells it, so its own Sharing page says to update.
     */
    private fun tellVersion(r: FollowerRecord) {
        if (r.stream.update != FollowUpdate.Wearer) return
        val identity = r.stream.identity ?: return
        val now = now()
        if (now - versionToldAt < Wire.DAY) return
        versionToldAt = now
        send(events.gift(r.stream.follower, identity, Rumor.Version, now, now + Wire.TTL_VERSION))
    }

    /**
     * The wearer's sensor as [r] knows it. Past its end it ends when the wearer's readings stop coming, or at once when the
     * wearer's phone said it ended (its status `ended`) and no reading is newer (contracts/sensor/life.json `phases`). Only the
     * second is said here: [said] is empty after each start, so the hub decides the first, from the stored readings.
     */
    private fun sensorState(r: FollowerRecord): SensorState {
        val life = r.sensor ?: return SensorState.None
        val now = now()
        if (now < life.warmupEnd) return SensorState.WarmingUp(Instant.ofEpochSecond(life.warmupEnd))
        val newest = said.lastEntry()?.key
        // before the end only the dates count: a sensor that failed early sends its new end
        val endedAt = r.status?.takeIf { it.status.st == "ended" && now >= life.end }?.at
        val phase = SensorTiming.phase(life.start, life.start, life.end, newest, now, endedAt)
        return when (phase) {
            SensorPhase.WARMING, SensorPhase.ACTIVE -> SensorState.Active(Instant.ofEpochSecond(life.end))
            SensorPhase.PAST_END -> SensorState.PastEnd(Instant.ofEpochSecond(life.end))
            SensorPhase.ENDED -> if (endedAt != null) SensorState.Ended else SensorState.PastEnd(Instant.ofEpochSecond(life.end))
        }
    }

    companion object {
        const val JOIN_TIMEOUT_MS = 25_000L
        private const val JOIN_RETRY_MS = 3_000L

        /** How long the lookup stays connected for its `version` notice to reach the relays. */
        private const val VERSION_PUBLISH_MS = 2_000L
        private const val FETCH_TIMEOUT_MS = 8_000L
        private const val HISTORY_DELAY_MS = 90_000L

        /** A writer's entry no relay or wearer's phone took this long after a send is *Not sent* (PROTOCOL-v2 Writers). */
        const val UNSENT_MS = 120_000L
        private const val HISTORY_INTERVAL = 30 * 60L

        /** The wearer's readings come every minute to five; the next is overdue this long after it was due ([watchLink]). */
        private const val MIN_GAP_S = 60L
        private const val MAX_GAP_S = 300L

        /** Readings [said] remembers: a day of one a minute. */
        private const val SAID_KEPT = 1440
        const val OVERDUE_S = 120L
        const val CHECK_AGAIN_S = 300L
        private const val CHECK_WAIT_MS = 6_000L
        private const val PERSIST_EVERY = 300L
        private const val RETRY_FIRST_MS = 5_000L
        private const val RETRY_MAX_MS = 300_000L

        /** How long the end of a wait for the wearer's answer waits for the relays, and for the slower ones after the first. */
        const val INBOX_WAIT_MS = 30_000L
        const val INBOX_MORE_MS = 5_000L

        /** How long the health check stays for a waiting request's answer (a receiver has 9 s), and for the slower relays. */
        const val HEAR_MS = 8_000L
        private const val HEAR_MORE_MS = 1_000L
        private val ENDED = setOf(FollowStatus.Declined, FollowStatus.InviteUsed, FollowStatus.Revoked, FollowStatus.Expired)

        const val NEARBY_VIA = "ble"

        /** PROTOCOL-v2 "Bluetooth link": another wearer's phone is avoided for 10 minutes (link-rules.json). */
        const val LEAVE_OTHER_PHONE_S = 600L

        /** How long *Stop following* waits for the wearer's phone to take the `leave` over Bluetooth. */
        const val NEARBY_LEAVE_MS = 3_000L

        /**
         * *Find phones nearby*: every phone is read again after this long, offering *Pair nearby* or not (one may open
         * pairing in a moment: it is listed within about 10 s; link-rules.json `nothing_to_pair`). About one scan start
         * per read, within the app's 4 per 30 s ([app.mauri.sukrara.share.ble.ScanStartBudget]) for a phone or two.
         */
        const val NEARBY_RECHECK_S = 5L

        /** An offer whose phone doesn't offer it again within this long of the next connection to it leaves the list. */
        const val NEARBY_OFFER_DROP_S = 12L

        /**
         * An offer whose phone isn't even reached for this long (out of range, stopped advertising) leaves the list:
         * longer than a re-check the scan-start budget holds back (at most its 30 s window after [NEARBY_RECHECK_S]).
         */
        const val NEARBY_OFFER_LOST_S = 60L

        const val INBOX = "inbox"
        const val ROSTER = "roster"
        const val CHUNKS = "chunks"
        const val LIVE = "live"
        const val SETTINGS = "settings"
        const val TREATMENTS = "treatments"

        /** Chunk backfill: an hour before the newest stored reading, at least the last 13 h, at most 7 days. */
        fun chunkSince(newestStored: Long?, now: Long): Long =
            maxOf(
                now - 7 * Wire.DAY,
                minOf(
                    now - 13 * Wire.HOUR,
                    (newestStored ?: now) - Wire.HOUR,
                ),
            )

        /** Hour starts of the last 12 whole hours without a stored reading; null while the newest is > 15 min old. */
        fun missingHours(stored: List<Long>, now: Long): List<Long>? {
            val newest = stored.maxOrNull() ?: return null
            if (now - newest > 15 * 60) return null
            val current = Wire.hourOf(now)
            val have = stored.map(Wire::hourOf).toSet()
            return (1..12).map { current - it * Wire.HOUR }.filter { it !in have }
        }
    }
}

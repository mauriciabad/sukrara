// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.ClockBehind
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SensorAction
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.SystemClock
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.event.AlertCodec
import app.mauri.sukrara.protocol.event.Avatar
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.event.SensorLife
import app.mauri.sukrara.share.owner.ApproveResult
import app.mauri.sukrara.share.owner.OwnerEngine
import app.mauri.sukrara.share.owner.OwnerIdentityStore
import app.mauri.sukrara.share.owner.OwnerNearby
import app.mauri.sukrara.share.owner.OwnerShareState
import app.mauri.sukrara.share.owner.RelayPolicy
import app.mauri.sukrara.share.owner.usecase.MirroredSettingsSource
import app.mauri.sukrara.share.owner.usecase.OwnerContext
import app.mauri.sukrara.share.owner.usecase.PublishReadings
import app.mauri.sukrara.share.owner.usecase.RandomBytes
import app.mauri.sukrara.share.owner.usecase.WearerSettings
import app.mauri.sukrara.share.owner.usecase.WearerStatus
import app.mauri.sukrara.share.transport.NetworkWatch
import app.mauri.sukrara.share.transport.RelayAccess
import app.mauri.sukrara.share.transport.RelayPool
import app.mauri.sukrara.share.transport.RelaySocket
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.security.SecureRandom
import java.time.Duration
import java.time.Instant
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.setUnhandledExceptionHook

/**
 * Sharing your own glucose from an iPhone: Android's [OwnerEngine] with iOS under it. Swift owns the readings and the log and
 * hands them over; the identity and the followers are the engine's alone. Everything said to it is done one after the other, in
 * the order it was said, so nothing of one history is ever taken for another's (#402). Any thread may call it.
 *
 * [tell] gets the whole state at every change, from the engine's thread. [testRelays]: a test's own relay instead of the real
 * ones; the app gives null. [radio]: null where nothing goes out over Bluetooth. [failed]: what the engine survived, for the app's log: the error's kind and place, never a word of it.
 */
@OptIn(ExperimentalNativeApi::class)
class WearerSharing(
    crypto: Crypto,
    sockets: Sockets,
    secrets: Secrets,
    handled: Handled,
    log: EntryLog,
    network: Network,
    radio: Radio?,
    testRelays: List<String>?,
    failed: (String) -> Unit,
    private val tell: (SharingNow) -> Unit,
) {
    private val scope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Survived.report("sharing", e) })
    private val todo = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val random = SecureRandom()
    private val nostr = SwiftCrypto(crypto)
    private val hub = Handed()

    /** Whose glucose goes out now: this iPhone's own history; null = nobody's. Written by what is in [todo] only. */
    private val history = MutableStateFlow<String?>(null)

    /** How much had gone out before the newest reading that goes out at once was handed over. */
    private var mark = 0L

    /** The first [history] was said. */
    private val told = MutableStateFlow(false)
    private val isOn = MutableStateFlow(true)

    /** Not before the app said so ([nearby]). */
    private val overBluetooth = MutableStateFlow(false)
    private val sensor = MutableStateFlow<SensorLife?>(null)
    private val settings = MutableStateFlow<WearerSettings?>(null)
    private val names = MutableStateFlow<String?>(null)
    private val telling = Mutex()

    /** The way to the relays: nothing of the glucose while nobody may read it, and what they took. */
    private val pool =
        Outgoing(
            RelayPool(
                Wire.DEFAULT_RELAYS,
                authKey = { engine.identityKey() },
                nostr,
                { url, onEvent ->
                    val s = sockets.open(url, SocketEvents(onEvent))
                    object : RelaySocket {
                        override fun send(text: String) = s.send(text)

                        override fun cancel() = s.cancel()
                    }
                },
                Dispatchers.Default,
                { Instant.now().epochSecond },
                access = testRelays?.let(RelayAccess::Local) ?: RelayAccess.Public,
            ),
            isRead = { engine.followerCount() > 0 },
            identity = { engine.identityKey()?.public?.hex },
        ) { Instant.now().epochSecond }

    private val nearby = radio?.let { SwiftNearby(nostr, it, isOn.combine(overBluetooth) { a, b -> a && b }, pool::mayGo, scope) }

    private val engine: OwnerEngine =
        OwnerEngine(
            OwnerContext(nostr, RandomBytes { n -> ByteArray(n).also(random::nextBytes) }),
            OwnerIdentityStore(SwiftSecrets(secrets)),
            pool,
            hub,
            SwiftHandled(handled),
            SwiftLog(log) { history.value },
            SystemClock,
            Dispatchers.Default,
            settings = MirroredSettingsSource { settings.filterNotNull() },
            nearby = nearby ?: OwnerNearby.None,
            relayPolicy = isOn.map { RelayPolicy(on = it) },
            sensor = sensor,
            network = NetworkWatch { back -> network.watch(back).let { end -> AutoCloseable { end() } } },
            mine = { history.value != null },
        )

    init {
        Survived.note = { what, e ->
            val place = e.getStackTrace().filter { "app.mauri.sukrara" in it }.take(3).joinToString(" < ") { it.substringAfter("app.mauri.sukrara").trim() }
            failed("$what: ${e::class.simpleName} $place")
        }
        // without it an error that nobody caught, in the relays' own work too, ends the app: then nothing rings until iOS starts it again
        setUnhandledExceptionHook { e -> Survived.report("sharing", e) }
        pool.listen(scope)
        scope.launch { for (what in todo) what() }
        scope.launch {
            combine(engine.state, history, told, isOn, names) { _, _, _, _, _ -> }
                .combine(pool.taken) { _, _ -> }
                .combine(changesNearby()) { _, _ -> }
                .collect { tellNow() }
        }
    }

    private fun changesNearby(): Flow<Unit> =
        nearby?.let { combine(it.standing, it.links, overBluetooth, engine.nearbyPairing) { _, _, _, _ -> } } ?: flowOf(Unit)

    /** The state as it is now: at every change, and before an answer, so that nobody hears *done* before what is done. */
    private suspend fun tellNow() = telling.withLock { tell(now(engine.state.value, history.value, told.value, isOn.value, names.value)) }

    /**
     * Whose glucose comes from here on: the id of this iPhone's own history, read from [kind] (contracts/sources); null: nobody's,
     * or someone else's. First of all after a start, and before anything of the new one. Nothing of the last one goes out after it.
     */
    fun history(id: String?, kind: String) =
        next {
            val spec = SourceKind.entries.firstOrNull { it.id == kind && Person.Yours in it.persons }?.let { SourceSpec(Person.Yours, it) }
            val mine = id?.takeIf { spec?.owner == true }
            if (mine != history.value || !told.value) {
                engine.stop()
                sensor.value = null
                hub.state.value = GlucoseState.Initial
                history.value = mine
                told.value = true
            }
            hub.state.value = hub.state.value.copy(spec = spec.takeIf { mine != null })
            if (mine != null) engine.start(scope)
        }

    /**
     * What the iPhone kept couldn't be read, or iOS woke the app: look again. A relay that isn't connected is tried at once,
     * one that seems to be is asked: iOS may have closed its socket meanwhile.
     */
    fun look() =
        next {
            if (history.value != null) engine.start(scope)
            pool.check(INBOX)
        }

    /**
     * Whether all that was handed over is with a relay now, told once it is or [atMost] ms later: until then the app asks iOS for
     * its time. What isn't there by then goes when the app runs again.
     */
    fun sent(atMost: Long, answer: (Boolean) -> Unit) =
        next({ answer(false) }) { scope.launch { answer(withTimeoutOrNull(atMost) { pool.settled(mark) } != null) } }

    /** New or corrected readings of [of]; [whole]: they replace all said before (the last 25 hours, after a start). */
    fun readings(of: String, new: List<Reading>, whole: Boolean) =
        next {
            if (of == history.value) {
                val added = new.map { app.mauri.sukrara.core.model.Reading(Instant.ofEpochMilli(it.at), it.mgdl, it.rate, SourceId(it.source)) }
                val from = Instant.now().minusSeconds(KEPT)
                val all = if (whole) added else hub.state.value.recent.associateBy { it.t }.plus(added.associateBy { it.t }).values
                val recent = all.filter { it.t >= from }.sortedBy { it.t }
                // one that fills a gap goes with the next chunk (PublishReadings): nothing to wait for now
                if (goesOutAtOnce(recent.lastOrNull(), hub.state.value.latest)) {
                    mark = pool.published
                    pool.isReadingNext = true
                }
                hub.state.value = hub.state.value.copy(recent = recent, latest = recent.lastOrNull())
            }
        }

    /** How it stands with the source, in the words of contracts/sources/status.json; [until] epoch seconds, 0 = not known. */
    fun source(of: String, says: String, until: Long) =
        next {
            if (of == history.value) {
                val at = Instant.now()
                val clock = if (says == "clockBehind") ClockBehind(at, Duration.ZERO) else null
                val now = hub.state.value.copy(clockBehind = clock)
                val ends = if (until > 0) Instant.ofEpochSecond(until) else null
                hub.state.value =
                    saying(now, says, at, ends) ?: checkNotNull(saying(now, "late", at, ends) ?: saying(now, "noReadings", at, ends)).also {
                        // never the last state for one that it isn't any more
                        Survived.report("a source's state", IllegalStateException(says))
                    }
            }
        }

    /** The sensor's life in epoch seconds; [start] 0 = none is known. */
    fun sensor(of: String, start: Long, end: Long, warmupEnd: Long) =
        next { if (of == history.value) sensor.value = if (start > 0) SensorLife(start, end, warmupEnd) else null }

    /** An entry of the log that was stored just now: new, changed or deleted. */
    fun entry(of: String, entry: Entry) = next { if (of == history.value) SwiftLog.record(entry)?.let { engine.publishTreatment(it) } }

    /** An alert that rang or ended here, as it travels (PROTOCOL-v2 "Alerts"). */
    fun alert(of: String, json: String) = next { if (of == history.value) engine.publishAlert(AlertCodec.decode(json)) }

    /** What followers may mirror (PROTOCOL-v2 "Settings"): two JSON objects. */
    fun settings(graph: String, alerts: String) =
        next { settings.value = WearerSettings(Json.parseToJsonElement(graph).jsonObject, Json.parseToJsonElement(alerts).jsonObject) }

    /** The switch: off, nothing leaves the iPhone. */
    fun turn(on: Boolean) = next { isOn.value = on }

    /** The switch of Bluetooth alone; with [turn] off nothing goes out there either. */
    fun nearby(on: Boolean) = next { overBluetooth.value = on }

    /**
     * *Pair nearby*: for 10 minutes a phone beside this one can ask to follow without a link, and both people compare a code. The
     * first one ever makes the identity, as [invite] does.
     */
    fun pair(answer: (Outcome) -> Unit) =
        ask(answer) {
            if (nearby == null || !overBluetooth.value) Outcome.NotNow else beginning() ?: if (engine.openNearbyPairing()) Outcome.Done else Outcome.NotNow
        }

    /** Nobody new can ask. Whoever has asked still gets the answer. */
    fun endPairing(answer: (Outcome) -> Unit) =
        ask(answer) {
            engine.closeNearbyPairing()
            Outcome.Done
        }

    /** How followers see you. Kept by the app until there is an identity ([invite]). */
    fun name(name: String, answer: (Outcome) -> Unit) =
        ask(answer) {
            names.value = name
            when (engine.state.value) {
                is OwnerShareState.Sharing -> if (engine.setProfile(profile(name))) Outcome.Done else Outcome.NotNow
                is OwnerShareState.AnotherAppSharingAsYou -> Outcome.NotNow
                else -> Outcome.Done
            }
        }

    /** The link is null unless the outcome is Done. The first one ever makes the identity. */
    fun invite(label: String, canAdd: Boolean, answer: (Outcome, String?, InviteNow?) -> Unit) =
        next({ answer(Outcome.NotKept, null, null) }) {
            val why = beginning()
            val link = if (why == null) engine.createInvite(label, canAdd) else null
            val made = (engine.state.value as? OwnerShareState.Sharing)?.invites?.lastOrNull()?.let(::invite)
            tellNow()
            if (link != null && made != null) answer(Outcome.Done, link, made) else answer(why ?: Outcome.NotNow, null, null)
        }

    /** Why nobody can be let in now; null = they can, with an identity to do it with. */
    private suspend fun beginning(): Outcome? {
        if (history.value == null) return Outcome.NotNow
        if (!isOn.value) return Outcome.Offline
        if (engine.state.value != OwnerShareState.NoIdentity) return null
        val name = names.value
        return if (name.isNullOrBlank()) Outcome.NotNow else if (engine.createIdentity(scope, profile(name))) null else Outcome.NotKept
    }

    /** [code]: as typed from their phone, or null. */
    fun allow(follower: String, canAdd: Boolean, code: String?, answer: (Outcome) -> Unit) =
        ask(answer) {
            // until the first one there was nobody who could read the log, the settings and the state: they stayed here
            val isFirst = engine.followerCount() == 0
            when (if (history.value == null) ApproveResult.Paused else engine.approve(follower, code, canAdd)) {
                ApproveResult.Allowed -> Outcome.Done.also { if (isFirst) engine.sendShared() }
                ApproveResult.Gone -> Outcome.Gone
                ApproveResult.Paused -> Outcome.NotNow
                ApproveResult.NeedsCode -> Outcome.OtherCode
            }
        }

    fun deny(follower: String, answer: (Outcome) -> Unit) = ask(answer) { change { engine.deny(follower) != null } }

    fun remove(follower: String, answer: (Outcome) -> Unit) = ask(answer) { change { engine.remove(follower) != null } }

    fun canAdd(follower: String, canAdd: Boolean, answer: (Outcome) -> Unit) = ask(answer) { change { engine.setWriter(follower, canAdd) != null } }

    /** Everyone hears that it ended: requests are denied, followers removed. What can't be read any more is given up instead. */
    fun stop(answer: (Outcome) -> Unit) =
        ask(answer) {
            if (history.value != null && engine.state.value == OwnerShareState.IdentityUnreadable(transient = false)) {
                return@ask if (engine.giveUp()) Outcome.Done else Outcome.NotNow
            }
            val s = engine.state.value as? OwnerShareState.Sharing
            if (s == null || history.value == null) {
                Outcome.NotNow
            } else {
                s.pending.forEach { engine.deny(it.follower) }
                s.followers.filter { it.active }.forEach { engine.remove(it.key) }
                val left = engine.state.value as? OwnerShareState.Sharing
                if (left != null && left.pending.isEmpty() && left.followers.none { it.active }) Outcome.Done else Outcome.NotNow
            }
        }

    /** The other phone that shared as you doesn't any more. */
    fun goOn(answer: (Outcome) -> Unit) =
        ask(answer) {
            engine.retryConflict()
            if (engine.state.value is OwnerShareState.Sharing) Outcome.Done else Outcome.NotNow
        }

    /** Ends everything, for good: a test's phone that is turned off. */
    fun close(done: () -> Unit) =
        next {
            engine.stop()
            done()
            todo.close()
        }

    private suspend fun change(what: suspend () -> Boolean): Outcome =
        if (engine.state.value !is OwnerShareState.Sharing || history.value == null) {
            Outcome.NotNow
        } else if (what()) {
            Outcome.Done
        } else {
            Outcome.Gone
        }

    private fun ask(answer: (Outcome) -> Unit, what: suspend () -> Outcome) = next({ answer(Outcome.NotKept) }) { answer(what().also { tellNow() }) }

    private fun next(failed: () -> Unit = {}, what: suspend () -> Unit) {
        todo.trySend {
            try {
                what()
            } catch (e: Throwable) {
                // only the end of all of it ends the queue, not a wait that was cancelled inside
                currentCoroutineContext().ensureActive()
                // what follows still has its turn; what was asked is answered
                Survived.report("sharing", e)
                failed()
            }
        }
    }

    private fun profile(name: String) = Profile(name.trim().take(Profile.MAX_NAME), (engine.state.value as? OwnerShareState.Sharing)?.profile?.avatar ?: Avatar.random(random))

    private fun now(s: OwnerShareState, history: String?, told: Boolean, on: Boolean, name: String?): SharingNow {
        val of = s as? OwnerShareState.Sharing
        val standing =
            when {
                !told -> Standing.Starting
                history == null -> Standing.NotYours
                else ->
                    when (s) {
                        OwnerShareState.Loading -> Standing.Starting
                        OwnerShareState.NoIdentity -> Standing.Never
                        is OwnerShareState.IdentityUnreadable -> if (s.transient) Standing.UnreadableForNow else Standing.Unreadable
                        is OwnerShareState.Sharing -> Standing.Sharing
                        is OwnerShareState.AnotherAppSharingAsYou ->
                            if (s.followersReceiving) Standing.Elsewhere else Standing.ElsewhereUnheard
                    }
            }
        val relays = of?.relays ?: (s as? OwnerShareState.AnotherAppSharingAsYou)?.relays.orEmpty()
        return SharingNow(
            standing,
            of?.profile?.name ?: name,
            on,
            relays.values.any { it.connected },
            of?.followers.orEmpty().filter { it.active }.sortedBy { it.since }.map {
                FollowerNow(it.key, it.name, it.since, it.key in of!!.writers, of.otherVersions[it.key].let { v -> if (v == null) 0 else if (v) 1 else -1 })
            },
            of?.pending.orEmpty().sortedBy { it.at }.map {
                RequestNow(it.follower, it.name, it.label, it.at, it.writer, it.code, it.needsTypedCode, it.token, it.nearby)
            },
            of?.invites.orEmpty().filter { !it.nearby && it.claimedBy == null && !it.done && it.expiry > Instant.now().epochSecond }.map(::invite),
            of?.updateNeeded == true,
            of?.followers.orEmpty().filter { it.left }.map { LeftNow(it.key, it.name, it.revoked ?: 0) }.sortedBy { it.at },
            pool.taken.value,
            nearby?.let { n ->
                NearbyNow(
                    overBluetooth.value,
                    n.standing.value,
                    n.links.value.map { DeviceNow(it.follower, it.device == "mac") },
                    of?.nearbyPaired.orEmpty().toList(),
                    engine.nearbyPairing.value?.expiry ?: 0,
                )
            },
        )
    }

    private fun invite(i: app.mauri.sukrara.share.owner.InviteRecord) = InviteNow(i.token, i.label, i.sentAt, i.expiry, i.writer)

    private companion object {
        /** What the engine sends again after a start, and an hour. */
        const val KEPT = 26 * 3600L

        /** Whether [newest] is a live event of its own (PublishReadings.onReadings): newer than the one [before], or that one corrected. */
        fun goesOutAtOnce(newest: app.mauri.sukrara.core.model.Reading?, before: app.mauri.sukrara.core.model.Reading?): Boolean =
            newest != null && (newest.t != before?.t || newest.mgdl != before.mgdl) && newest.t.isAfter(Instant.now().minusSeconds(PublishReadings.LIVE_MAX_AGE))

        /** The engine's subscription to what is sent to this identity. */
        const val INBOX = "inbox"

        /** [state] so that [WearerStatus] says [st] of it: the words stay Android's alone. null: no source of this kind says it. */
        fun saying(state: GlucoseState, st: String, at: Instant, until: Instant?): GlucoseState? {
            val sensors =
                listOf(SensorState.Active(null), SensorState.None, SensorState.BluetoothOff, SensorState.Ended, SensorState.WarmingUp(until)) +
                    SensorAction.entries.map { SensorState.ActionNeeded(it) }
            val sources =
                listOf(SourceStatus.Live(at), SourceStatus.Connecting, SourceStatus.Interrupted(at)) +
                    SourceProblem.entries.map { SourceStatus.Interrupted(at, it, until) }
            for (sensor in sensors) {
                for (source in sources) {
                    val s = state.copy(sensor = sensor, source = source)
                    if (WearerStatus.of(s)?.second == st) return s
                }
            }
            return null
        }
    }
}

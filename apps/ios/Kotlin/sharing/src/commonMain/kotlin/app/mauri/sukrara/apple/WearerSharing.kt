// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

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
import app.mauri.sukrara.share.owner.OwnerShareState
import app.mauri.sukrara.share.owner.RelayPolicy
import app.mauri.sukrara.share.owner.usecase.MirroredSettingsSource
import app.mauri.sukrara.share.owner.usecase.OwnerContext
import app.mauri.sukrara.share.owner.usecase.RandomBytes
import app.mauri.sukrara.share.owner.usecase.WearerSettings
import app.mauri.sukrara.share.owner.usecase.WearerStatus
import app.mauri.sukrara.share.transport.NetworkWatch
import app.mauri.sukrara.share.transport.RelayAccess
import app.mauri.sukrara.share.transport.RelayPool
import app.mauri.sukrara.share.transport.RelaySocket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.security.SecureRandom
import java.time.Instant
import kotlin.experimental.ExperimentalNativeApi

/**
 * Sharing your own glucose from an iPhone: Android's [OwnerEngine] with iOS under it. Swift owns the readings and the log and
 * hands them over; the identity and the followers are the engine's alone. Everything said to it is done one after the other, in
 * the order it was said, so nothing of one history is ever taken for another's (#402). Any thread may call it.
 *
 * [tell] gets the whole state at every change, from the engine's thread. [testRelays]: a test's own relay instead of the real
 * ones; the app gives null. [failed]: what the engine survived, for the app's log: the error's kind and place, never a word of it.
 */
@OptIn(ExperimentalNativeApi::class)
class WearerSharing(
    crypto: Crypto,
    sockets: Sockets,
    secrets: Secrets,
    handled: Handled,
    log: EntryLog,
    network: Network,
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

    /** The first [history] was said. */
    private val told = MutableStateFlow(false)
    private val isOn = MutableStateFlow(true)
    private val sensor = MutableStateFlow<SensorLife?>(null)
    private val settings = MutableStateFlow<WearerSettings?>(null)
    private val names = MutableStateFlow<String?>(null)
    private val telling = Mutex()

    private val pool =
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
        )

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
        scope.launch { for (what in todo) what() }
        scope.launch {
            combine(engine.state, history, told, isOn, names) { _, _, _, _, _ -> }.collect { tellNow() }
        }
    }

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

    /** What the iPhone kept couldn't be read, or iOS woke the app: look again, and connect at once. */
    fun look() =
        next {
            if (history.value != null) engine.start(scope)
            engine.reconnectNow()
        }

    /** New or corrected readings of [of]; [whole]: they replace all said before (the last 25 hours, after a start). */
    fun readings(of: String, new: List<Reading>, whole: Boolean) =
        next {
            if (of == history.value) {
                val added = new.map { app.mauri.sukrara.core.model.Reading(Instant.ofEpochMilli(it.at), it.mgdl, it.rate, SourceId(it.source)) }
                val from = Instant.now().minusSeconds(KEPT)
                val all = if (whole) added else hub.state.value.recent.associateBy { it.t }.plus(added.associateBy { it.t }).values
                val recent = all.filter { it.t >= from }.sortedBy { it.t }
                hub.state.value = hub.state.value.copy(recent = recent, latest = recent.lastOrNull())
            }
        }

    /** How it stands with the source, in the words of contracts/sources/status.json; [until] epoch seconds, 0 = not known. */
    fun source(of: String, says: String, until: Long) =
        next {
            if (of == history.value) {
                val at = Instant.now()
                hub.state.value = saying(hub.state.value, says, at, if (until > 0) Instant.ofEpochSecond(until) else null)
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
            var why = if (history.value == null) Outcome.NotNow else if (!isOn.value) Outcome.Offline else null
            if (why == null && engine.state.value == OwnerShareState.NoIdentity) {
                val name = names.value
                why = if (name.isNullOrBlank()) Outcome.NotNow else if (engine.createIdentity(scope, profile(name))) null else Outcome.NotKept
            }
            val link = if (why == null) engine.createInvite(label, canAdd) else null
            val made = (engine.state.value as? OwnerShareState.Sharing)?.invites?.lastOrNull()?.let(::invite)
            tellNow()
            if (link != null && made != null) answer(Outcome.Done, link, made) else answer(why ?: Outcome.NotNow, null, null)
        }

    /** [code]: as typed from their phone, or null. */
    fun allow(follower: String, canAdd: Boolean, code: String?, answer: (Outcome) -> Unit) =
        ask(answer) {
            when (if (history.value == null) ApproveResult.Paused else engine.approve(follower, code, canAdd)) {
                ApproveResult.Allowed -> Outcome.Done
                ApproveResult.Gone -> Outcome.Gone
                ApproveResult.Paused -> Outcome.NotNow
                ApproveResult.NeedsCode -> Outcome.OtherCode
            }
        }

    fun deny(follower: String, answer: (Outcome) -> Unit) = ask(answer) { change { engine.deny(follower) != null } }

    fun remove(follower: String, answer: (Outcome) -> Unit) = ask(answer) { change { engine.remove(follower) != null } }

    fun canAdd(follower: String, canAdd: Boolean, answer: (Outcome) -> Unit) = ask(answer) { change { engine.setWriter(follower, canAdd) != null } }

    /** Everyone hears that it ended: requests are denied, followers removed. */
    fun stop(answer: (Outcome) -> Unit) =
        ask(answer) {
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // what follows still has its turn; what was asked is answered
                Survived.report("sharing", e)
                failed()
            }
        }
    }

    private fun profile(name: String) = Profile(name.trim().take(Profile.MAX_NAME), Avatar.random(random))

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
                RequestNow(it.follower, it.name, it.label, it.at, it.inviteSentAt, it.writer, it.code, it.needsTypedCode, it.token)
            },
            of?.invites.orEmpty().filter { it.claimedBy == null && !it.done && it.expiry > Instant.now().epochSecond }.map(::invite),
            of?.updateNeeded == true,
            of?.followers.orEmpty().filter { it.left }.map { LeftNow(it.key, it.name, it.revoked ?: 0) }.sortedBy { it.at },
        )
    }

    private fun invite(i: app.mauri.sukrara.share.owner.InviteRecord) = InviteNow(i.token, i.label, i.sentAt, i.expiry, i.writer)

    private companion object {
        /** What the engine sends again after a start, and an hour. */
        const val KEPT = 26 * 3600L

        /** [state] so that [WearerStatus] says [st] of it: the words stay Android's alone. */
        fun saying(state: GlucoseState, st: String, at: Instant, until: Instant?): GlucoseState {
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
            error("no such state of a source")
        }
    }
}

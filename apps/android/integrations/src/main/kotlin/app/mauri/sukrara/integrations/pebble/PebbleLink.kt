// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import app.mauri.sukrara.core.data.settings.SchemaSettings
import app.mauri.sukrara.core.model.AlertControls
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.WristPost
import app.mauri.sukrara.core.model.WristRings
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.integrations.garmin.Payloads
import app.mauri.sukrara.integrations.garmin.PushedKey
import app.mauri.sukrara.integrations.garmin.UpdateSide
import app.mauri.sukrara.integrations.garmin.WatchEntries
import app.mauri.sukrara.integrations.garmin.WatchKey
import app.mauri.sukrara.integrations.garmin.WatchKind
import app.mauri.sukrara.integrations.garmin.WatchPayloadSource
import app.mauri.sukrara.integrations.garmin.WatchProfile
import app.mauri.sukrara.integrations.garmin.WatchWrites
import app.mauri.sukrara.integrations.garmin.from
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** One watch that the Pebble app has connected now, as the link sees it. */
data class PebbleWatch(
    val device: PebbleDevice,
    val delivered: Instant? = null,
    val failed: Instant? = null,
    /** What the last send ended in. */
    val last: PebbleSent? = null,
) {
    /** Sukrara's app or face that is open on it; null = something else. */
    val open: PebbleApp? get() = device.open?.let(PebbleApp::of)?.takeIf { it.profile != null }
}

/** What Settings › Share with apps › Pebble shows. */
data class PebbleLinkState(
    val settings: PebbleSettings = PebbleSettings(),
    /** The Pebble apps on this phone, and whether each is the real one. */
    val phoneApps: Map<PebblePhoneApp, PebbleTrust> = emptyMap(),
    /** Whether the chosen one said which watches it has; null = not asked yet. */
    val answering: Boolean? = null,
    val watches: List<PebbleWatch> = emptyList(),
    /** Sukrara's watch apps by the UUID they spoke with, and the packed form's version each reads. */
    val heard: Map<String, Int> = emptyMap(),
    /** The person hasn't let the watch app talk to Sukrara (asked in the Pebble app). */
    val notAllowed: Boolean = false,
    /** This phone has no key for the watch app to sign with ([WatchKey.error]): nothing logged or muted there is taken. */
    val keyless: Boolean = false,
) {
    /** The Pebble app Sukrara talks to now; null = off, none, or two and the person hasn't chosen. */
    val phoneApp: PebblePhoneApp? get() = if (settings.on) PebblePhoneApps.choose(phoneApps, settings.phoneApp) else null

    /** The watch app (its UUID) that reads an older version: the one to update. */
    val old: String? get() = heard.entries.firstOrNull { it.value < PebblePlan.VERSION }?.key

    /** THE VERSION RULE (contracts/apps/formats.json `watch-packed`): which side to update, null = none. */
    val update: UpdateSide?
        get() =
            when {
                heard.values.any { it > PebblePlan.VERSION } -> UpdateSide.Phone
                old != null -> UpdateSide.Watch
                else -> null
            }

    /** This phone's alerts go to a Pebble by the link's rules: on, and one of Sukrara's watch apps has been heard from. */
    val alerts: Boolean get() = settings.alerts && phoneApp != null && heard.isNotEmpty()
}

/** The person's choices (contracts/settings `apps.pebble…`). All that makes the watch buzz more or longer is off by itself. */
data class PebbleSettings(
    val on: Boolean = false,
    /** [PebblePhoneApp.key] of the one to use where both are installed. */
    val phoneApp: String = "",
    val alerts: Boolean = true,
    val opens: Boolean = false,
    val repeats: Boolean = false,
    val sound: Boolean = false,
    val throughQuiet: Boolean = false,
) {
    companion object {
        val On = SchemaSettings.bool("apps.pebble", default = false)
        val PhoneApp = SchemaSettings.text("apps.pebble.app", default = "")
        val Alerts = SchemaSettings.bool("apps.pebble.alerts", default = true)
        val Opens = SchemaSettings.bool("apps.pebble.opens", default = false)
        val Repeats = SchemaSettings.bool("apps.pebble.repeats", default = false)
        val Sound = SchemaSettings.bool("apps.pebble.sound", default = false)
        val ThroughQuiet = SchemaSettings.bool("apps.pebble.throughQuiet", default = false)

        fun flow(s: SettingsRepository): Flow<PebbleSettings> =
            combine(
                combine(s.flow(On), s.flow(PhoneApp), s.flow(Alerts)) { on, app, a -> PebbleSettings(on, app, a) },
                combine(s.flow(Opens), s.flow(Repeats), s.flow(Sound), s.flow(ThroughQuiet)) { o, r, n, q -> listOf(o, r, n, q) },
            ) { a, (o, r, n, q) -> a.copy(opens = o, repeats = r, sound = n, throughQuiet = q) }.distinctUntilChanged()
    }
}

/** What outlives a restart: which watch apps spoke, and the rings that no watch has yet. */
@Serializable
data class PebbleMemory(
    val heard: Map<String, Int> = emptyMap(),
    val owed: Set<String> = emptySet(),
)

/**
 * The phone's side of Sukrara on a Pebble (docs/68): the app that is open on each connected watch gets its payload
 * ([PebblePacker]) on every change and when it asks, and its writes are answered by [WatchWrites], as Garmin's are.
 *
 * **Alerts** ([takes]): one ring reaches a watch one way. Sukrara's own app or face says it when it is open there (or is
 * opened for it), and the phone's notification is then for the phone only; whenever that isn't certain, the notification
 * goes to the watch. The orders of events and what each ends in: docs/68 "One ring, one way" (PebbleRingTest).
 *
 * No line of its log has a value, an amount, the key or a watch's id.
 */
class PebbleLink(
    settings: SettingsRepository,
    payloadSource: (hasApp: Flow<Boolean>) -> WatchPayloadSource,
    private val port: PebblePort,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
    private val log: (String) -> Unit,
    entries: WatchEntries = WatchEntries.None,
    key: WatchKey? = null,
    alerts: AlertControls? = null,
    private val memory: StateStore<PebbleMemory>? = null,
    /** Whether the phone is locked now, for a ring that comes back from the watch's app. */
    private val locked: () -> Boolean = { true },
    /** Another app on this phone puts its notifications on another watch: what is for the phone only would miss that one. */
    private val otherWatch: () -> Boolean = { false },
    private val post: WristPost = WristPost { false },
    /** Keeps the phone awake until it is closed, for a while at most ([stayAwake]). */
    private val awake: () -> AutoCloseable = { AutoCloseable { } },
) : WristRings {
    private val _state = MutableStateFlow(PebbleLinkState())
    val state: StateFlow<PebbleLinkState> = _state.asStateFlow()

    private val chosen: Flow<PebbleSettings> = PebbleSettings.flow(settings)
    private val source =
        payloadSource(
            _state.map { s -> s.watches.any { it.open == PebbleApp.App } }.distinctUntilChanged(),
        )
    private val writes = WatchWrites(key, entries.from(WatchKind.Pebble), alerts, clock, ::trace, source::lately)
    private val pushedKey = PushedKey(key, ::trace) { none -> _state.update { it.copy(keyless = none) } }

    /**
     * The rings no watch is known to have, each [place]'s newest by its number: on their way ([saying]), or waiting for a watch
     * (none was there, or a restart cut the way): decided again when one is.
     */
    private val owed = MutableStateFlow(emptyMap<String, Long>())
    private val saying = ConcurrentHashMap.newKeySet<Long>()
    private val takenAt = ConcurrentHashMap<String, Instant>()
    private val number = AtomicLong()

    /** What each app on each watch has: a payload isn't sent to it twice. */
    private val got = ConcurrentHashMap<String, Payloads>()

    /** How many it has taken: an app that opens is both told of and asks, and one answer is enough. */
    private val given = ConcurrentHashMap<String, Int>()
    private val order = ConcurrentHashMap<String, Mutex>()

    /** The apps being opened for a ring, by watch and app ([at]), until they ask for their data. */
    private val asked = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val again = MutableStateFlow(0)

    /** What rang before it was known whether the alerts go to a watch ([missed]). */
    private val early = Channel<String>(Channel.UNLIMITED)

    @Volatile private var scope: CoroutineScope? = null

    @Volatile private var payloads: SharedFlow<Payloads>? = null

    /** The Pebble apps on this phone, looked at again now: the page is open, and one may just have been installed. */
    fun look() = _state.update { it.copy(phoneApps = port.installed()) }

    /** Sends again now, whatever the wait. */
    fun sendNow() = again.update { it + 1 }

    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    fun start(scope: CoroutineScope) {
        val app = _state.map { it.phoneApp }.distinctUntilChanged()
        val payloads =
            app.flatMapLatest { if (it == null) emptyFlow() else source.payloads() }.shareIn(scope, SharingStarted.Eagerly, 1)
        this.payloads = payloads
        this.scope = scope
        val read = CompletableDeferred<Unit>()
        scope.keep("pebble") {
            memory?.data?.first()?.let { m ->
                _state.update { it.copy(heard = m.heard + it.heard) }
                owed.update { m.owed.associateWith { 0L } + it }
            }
            chosen.collect { c ->
                _state.update { it.copy(settings = c, phoneApps = port.installed()) }
                read.complete(Unit)
            }
        }
        scope.keep("pebble") {
            // not before the settings are read: the Pebble app may have started Sukrara with a message, by the very same door
            read.await()
            app.collect { port.receive(it != null) }
        }
        scope.keep("pebble") {
            // with the settings, the Pebble apps on this phone and the watch apps that spoke it is known where the alerts go
            read.await()
            for (kind in early) {
                if (!_state.value.alerts) continue
                owe(scope, kind)
                scope.launch(io) { catchUp() }
            }
        }
        scope.keep("pebble") {
            // only while it is on: nobody without a Pebble pays for looking
            chosen.map { it.on }.distinctUntilChanged().collectLatest { on ->
                while (on) {
                    delay(CHECK_MS)
                    look()
                }
            }
        }
        scope.keep("pebble") {
            app.collectLatest { a ->
                if (a == null) {
                    _state.update { it.copy(answering = null, watches = emptyList()) }
                } else {
                    port.changes(a).onStart { emit(Unit) }.collectLatest { catchUp() }
                }
            }
        }
        scope.keep("pebble") {
            combine(payloads.debounce(SETTLE_MS), again) { p, _ -> p }.collectLatest { p -> withContext(io) { push(p) } }
        }
    }

    /** What the Pebble app says is connected and open now; true = something of Sukrara's has been opened since. */
    private suspend fun refresh(): Boolean {
        val app = _state.value.phoneApp ?: return false
        val now = port.watches(app)
        var opened = false
        _state.update { s ->
            val before = s.watches.associateBy { it.device.id }
            val watches = now?.map { d -> before[d.id]?.copy(device = d) ?: PebbleWatch(d) }
            opened = watches.orEmpty().any { it.open != null && it.device.open != before[it.device.id]?.device?.open }
            s.copy(answering = now != null, watches = watches ?: s.watches)
        }
        return opened
    }

    /**
     * Each watch with one of Sukrara's apps open gets [p]. Only a send with no answer, or refused by a busy watch, is tried
     * again, later each time: with something else open, out of reach or not allowed, the next try waits for that to change.
     */
    private suspend fun push(p: Payloads) {
        val done = ConcurrentHashMap.newKeySet<String>()
        var wait = RETRY_FIRST_MS
        while (true) {
            val app = _state.value.phoneApp ?: return
            val to =
                _state.value.watches.filter {
                    val open = it.device.open
                    it.open != null && open != null && it.device.id !in done && got[at(it.device.id, open)] !== p
                }
            val sent =
                coroutineScope {
                    to.map { w -> async { w.device.id to deliver(app, w.device.id, w.device.open!!, p, unlessHas = -1) } }.awaitAll()
                }
            for ((id, r) in sent) if (r != PebbleSent.NoAnswer && r != PebbleSent.Refused) done += id
            if (sent.none { it.first !in done }) return
            delay(wait)
            wait = (wait * 2).coerceAtMost(RETRY_MAX_MS)
        }
    }

    /**
     * [p] to the watch app [uuid] on [watch]; [ring]: the kind it is to announce now ([PebblePlan.KEY_RING]). [unlessHas]: not
     * sent when the app has [p] already and has taken more than this many ([given]); null = in any case.
     */
    private suspend fun deliver(
        app: PebblePhoneApp,
        watch: String,
        uuid: String,
        p: Payloads,
        ring: String? = null,
        unlessHas: Int? = null,
    ): PebbleSent {
        val to = PebbleApp.of(uuid) ?: return PebbleSent.Closed
        val profile = to.profile ?: return PebbleSent.Closed
        val at = at(watch, uuid)

        fun without(key: String) = trace("${to.key}: without $key, unknown to the contract")
        // one message at a time to a watch, so the last one built is the last one there
        val sent =
            order.getOrPut(watch) { Mutex() }.withLock {
                if (unlessHas != null && got[at] === p && (given[at] ?: 0) > unlessHas) return PebbleSent.Taken
                val bytes =
                    runCatching { PebblePacker.pack(payload(p, profile, to.logs), ::without) }
                        .onFailure { trace("${to.key}: a payload the contract doesn't have (${it.javaClass.simpleName})") }
                        .getOrNull() ?: return PebbleSent.NoAnswer
                val parts = mapOf(PebblePlan.KEY_PAYLOAD to bytes)
                port.send(app, uuid, watch, if (ring == null) parts else parts + (PebblePlan.KEY_RING to announce(ring))).also {
                    if (it == PebbleSent.Taken) {
                        got[at] = p
                        given.merge(at, 1, Int::plus)
                    }
                }
            }
        trace("${if (ring == null) "push" else "ring"} ${to.key}, ${p[profile]?.size ?: 0} keys: $sent")
        said(watch, uuid, sent)
        return sent
    }

    private fun at(
        watch: String,
        uuid: String,
    ) = "$watch/${uuid.lowercase()}"

    private suspend fun payload(
        p: Payloads,
        profile: WatchProfile,
        logs: Boolean,
    ): Map<String, Any?> {
        var out = p[profile].orEmpty() + ("sent" to clock.now().epochSecond.toInt())
        if (profile == WatchProfile.Face) p[WatchProfile.App]?.let { out = out + faceToo(it, clock.now().epochSecond) }
        if (logs) pushedKey.hex()?.let { out = out + ("key" to it) }
        return out
    }

    private fun announce(kind: String): ByteArray {
        val s = _state.value.settings
        val how = (if (s.repeats) 1 else 0) or (if (s.sound) 2 else 0) or (if (s.throughQuiet) 4 else 0)
        return byteArrayOf((1 shl KINDS.indexOf(kind)).toByte(), how.toByte())
    }

    private fun said(
        watch: String,
        uuid: String,
        sent: PebbleSent,
    ) {
        val at = clock.now()
        _state.update { s ->
            s.copy(
                notAllowed = if (sent == PebbleSent.NotAllowed) true else s.notAllowed && sent != PebbleSent.Taken,
                watches =
                    s.watches.mapNotNull { w ->
                        if (w.device.id != watch) return@mapNotNull w
                        if (sent == PebbleSent.NotConnected) return@mapNotNull null
                        val closed = sent == PebbleSent.Closed && w.device.open.equals(uuid, ignoreCase = true)
                        w.copy(
                            device = if (closed) w.device.copy(open = null) else w.device,
                            delivered = if (sent == PebbleSent.Taken) at else w.delivered,
                            failed = if (sent == PebbleSent.Taken) null else at,
                            last = sent,
                        )
                    },
            )
        }
    }

    // ---- what comes from the watch ([PebbleListener] has checked which app on the phone brings it)

    /** Whether messages of [app] are taken now. */
    internal fun listensTo(app: PebblePhoneApp): Boolean = _state.value.phoneApp == app

    /**
     * A message of the watch app [uuid]; true = taken (the watch gets it as the delivery's answer), false = the watch keeps it
     * and tries again. A write is answered from what Sukrara stored, in a message of its own.
     */
    internal suspend fun message(
        app: PebblePhoneApp,
        uuid: String,
        watch: String,
        parts: Map<Int, ByteArray>,
    ): Boolean {
        val from = PebbleApp.of(uuid)?.takeIf { it.profile != null } ?: return false
        val b = parts[PebblePlan.KEY_REQUEST]?.takeIf { it.size >= 2 } ?: return false
        heard(uuid, b[0].toInt() and 255)
        val to = named(watch, uuid)
        val ask = PebbleWrites.read(b)
        // another version's question: the watch reads the head of any answer
        if (ask is PebbleAsk.Payload || (b[0].toInt() != PebblePlan.VERSION && ask == null)) {
            // opened for a ring: the ring brings the payload
            val forRing = openedForRing(to, uuid)?.complete(Unit) ?: false
            // what is on its way to it at this moment, because Android said it opened, is its answer too
            val had = given[at(to, uuid)] ?: 0
            if (!forRing) scope?.launch(io) { payloadNow()?.let { deliver(app, to, uuid, it, unlessHas = had) } }
            return true
        }
        if (!from.logs) return false
        val answer =
            when (ask) {
                is PebbleAsk.Write -> {
                    val a = withContext(io) { writes.answer(ask.request) }
                    // nothing was stored or refused: the watch asks again
                    if (a.status.startsWith("5")) return false
                    PebbleWrites.answer(ask.id, a.body)
                }

                is PebbleAsk.OtherVersion -> {
                    PebbleWrites.otherVersion(ask.id)
                }

                else -> {
                    return false
                }
            }
        scope?.launch(io) {
            val sent = port.send(app, uuid, to, mapOf(PebblePlan.KEY_ANSWER to answer))
            trace("answer to a write: $sent")
        }
        return true
    }

    /** The [watch] that [uuid] speaks from, by the name it has where its messages go: Gravel names it otherwise when it brings one. */
    private fun named(
        watch: String,
        uuid: String,
    ): String {
        val here = _state.value.watches.map { it.device }
        if (here.any { it.id == watch }) return watch
        return here.singleOrNull { it.open.equals(uuid, ignoreCase = true) }?.id ?: watch
    }

    /** The ring that opened [uuid] on [watch], if one did; under a name the link doesn't know ([named]), any that opened [uuid]. */
    private fun openedForRing(
        watch: String,
        uuid: String,
    ): CompletableDeferred<Unit>? {
        asked.remove(at(watch, uuid))?.let { return it }
        if (_state.value.watches.any { it.device.id == watch }) return null
        return asked.keys.firstOrNull { it.endsWith(at("", uuid)) }?.let(asked::remove)
    }

    /** One of Sukrara's apps opened or closed on a watch. */
    internal suspend fun moved() {
        if (refresh()) sendNow()
    }

    private suspend fun payloadNow(): Payloads? = withTimeoutOrNull(PAYLOAD_MS) { payloads?.first() }

    private suspend fun heard(
        uuid: String,
        version: Int,
    ) {
        val id = uuid.lowercase()
        if (_state.value.heard[id] == version) return
        _state.update { it.copy(heard = it.heard + (id to version)) }
        remember()
    }

    private suspend fun remember() {
        memory?.update { PebbleMemory(_state.value.heard, owed.value.keys) }
    }

    // ---- alerts

    /** Where a ring goes: a watch, the app of Sukrara's on it that says it, and whether it has to be opened first. */
    private data class Way(
        val watch: String,
        val uuid: String,
        val open: Boolean,
    )

    override fun takes(
        kind: String,
        locked: Boolean,
        quiet: Boolean,
    ): Boolean {
        val s = _state.value
        val app = s.phoneApp
        // without the link, and with a watch that only the notification reaches, a ring is what it always was
        if (!s.alerts || app == null || kind !in KINDS) return false
        if (otherWatch()) return byNotification(kind)
        // contracts/alerts "On the wrist": what rings in the person's hand stays on the phone
        if (!locked) return true
        if (quiet) return shown(s) || (s.watches.isNotEmpty() && byNotification(kind))
        if (s.answering != true) return byNotification(kind)
        val scope = scope ?: return false
        if (s.watches.isEmpty()) {
            owe(scope, kind)
            // that is only what was last heard: one that is there after all has it a moment later, not when it next says something
            scope.launch(io) { catchUp() }
            return true
        }
        val ways = s.watches.map { way(s, it) ?: return byNotification(kind) }
        // the notification couldn't be built and its plain stand-in asks again (AlertNotifier.showPlain): the same ring
        val now = clock.now()
        if (owed.value[kind]?.let { it in saying } == true && takenAt[kind]?.let { now < it + SAME_RING } == true) return true
        takenAt[kind] = now
        // kept until a watch has it: a restart in between owes it
        val ring = owe(scope, kind, onItsWay = true)
        scope.launch(io) {
            // not before this: the phone's own ring waits for the answer above
            hold().use {
                try {
                    val said = withTimeoutOrNull(RING_MS) { say(app, kind, ways) } ?: false
                    if (!said) refresh()
                    val gone = !said && _state.value.let { it.answering == true && it.watches.isEmpty() }
                    // no watch is left: it waits for one, as if none had been there
                    if (!gone && paid(kind, ring) && !said) giveToNotification(kind)
                } finally {
                    saying -= ring
                }
            }
        }
        return true
    }

    /** It rang before this link knew that the alerts go to a watch: owed since then, as with no watch in reach. */
    override fun missed(
        kind: String,
        locked: Boolean,
    ) {
        if (locked && kind in KINDS) early.trySend(kind)
    }

    /** The notification has [kind]'s ring for the watch: an older one of its [place] that no watch had is told with it. */
    private fun byNotification(kind: String): Boolean {
        val before = owed.getAndUpdate { it.without(kind) }
        if (before != before.without(kind)) scope?.launch(io) { remember() }
        return false
    }

    private fun Map<String, Long>.without(kind: String) = filterKeys { place(it) != place(kind) }

    private fun way(
        s: PebbleLinkState,
        w: PebbleWatch,
    ): Way? {
        if (s.settings.opens && w.open != PebbleApp.App) {
            listOf(PebbleApp.App.id, PebbleApp.App.test).firstOrNull { s.reads(it) }?.let { return Way(w.device.id, it, open = true) }
        }
        return s.speaks(w)?.let { Way(w.device.id, it, open = false) }
    }

    private fun PebbleLinkState.reads(uuid: String) = heard[uuid.lowercase()] == PebblePlan.VERSION

    /** Sukrara's app or face that is open on [w] and reads what this link writes (its UUID); null = something else. */
    private fun PebbleLinkState.speaks(w: PebbleWatch): String? = w.device.open?.takeIf { w.open != null && reads(it) }

    /**
     * A ring that Do Not Disturb or its channel keeps silent on this phone is on every watch by the glucose's own message, which has what is up: nothing vibrates
     * for it, nothing is opened, and no watch is owed it. False: a notification, which the Pebble app treats as any other of a silent phone.
     */
    private fun shown(s: PebbleLinkState) =
        s.answering == true && !s.notAllowed && s.watches.isNotEmpty() && s.watches.all { s.speaks(it) != null }

    /** True once the app on every one of the [ways]' watches took [kind]: it vibrates before it answers (the payload's README). */
    private suspend fun say(
        app: PebblePhoneApp,
        kind: String,
        ways: List<Way>,
    ): Boolean {
        // the runtime says what is on the wrist right after it rang: the watch shows the alert it buzzes for
        val p = withTimeoutOrNull(WRIST_MS) { payloads?.first { kind in rings(it) } } ?: return false
        return coroutineScope {
            ways
                .map { w ->
                    async {
                        val there = if (w.open) opened(app, w) else w.watch
                        there != null && deliver(app, there, w.uuid, p, ring = kind) == PebbleSent.Taken
                    }
                }.awaitAll()
                .all { it }
        }
    }

    /** Opens Sukrara on the watch and waits until it asks for its payload; null = it didn't. */
    private suspend fun opened(
        app: PebblePhoneApp,
        w: Way,
    ): String? {
        // two alerts of one moment open it once
        val new = CompletableDeferred<Unit>()
        val at = at(w.watch, w.uuid)
        val here = asked.putIfAbsent(at, new) ?: new
        try {
            if (here === new && !port.open(app, w.uuid, w.watch)) return null
            return withTimeoutOrNull(OPEN_MS) { here.await() }?.let { w.watch }
        } finally {
            // opened by the person later, it gets its payload as ever
            asked.remove(at, here)
        }
    }

    private fun rings(p: Payloads): List<String> =
        (p[WatchProfile.App]?.get("ring") as? List<*>).orEmpty().mapNotNull { (it as? Map<*, *>)?.get("k") as? String }

    /**
     * The phone's notification, which was for the phone only, reaches the watch: seen meanwhile (unlocked, swiped), it doesn't. A watch
     * can give a ring back before Android has its notification up (#427), or while the phone rings on the glucose notification, so it is
     * looked for again for a moment; a newer ring of its [place] has a way of its own.
     */
    private fun giveToNotification(kind: String) {
        scope?.launch(io) {
            hold().use {
                for (wait in UP_MS) {
                    delay(wait)
                    if (!locked() || owed.value.keys.any { place(it) == place(kind) }) return@launch
                    if (runCatching { post.toWatch(kind) }.getOrDefault(false)) return@launch trace("ring to the notification: up")
                }
                trace("ring to the notification: over")
            }
        }
    }

    /**
     * The phone stays awake until this is closed: every wait on a ring's way to the watch stands still while the phone sleeps, and nothing
     * else keeps it awake once its own ring is over. Only for a ring: glucose that comes with the next waking is struck in time by itself.
     */
    private fun hold(): AutoCloseable? = runCatching(awake).getOrNull()

    private fun owe(
        scope: CoroutineScope,
        kind: String,
        onItsWay: Boolean = false,
    ): Long {
        val ring = number.incrementAndGet()
        if (onItsWay) saying += ring
        owed.update { it.without(kind) + (kind to ring) }
        scope.launch(io) { remember() }
        return ring
    }

    /** [kind]'s [ring] is owed no more; false = it wasn't: a newer one of its kind has taken its place. */
    private fun paid(
        kind: String,
        ring: Long,
    ): Boolean {
        var was = false
        owed.update { o -> (if (o[kind] == ring) o - kind else o).also { was = o[kind] == ring } }
        // written down apart: whoever pays gives the ring its way in the same step, which nothing may cut
        if (was) scope?.launch(io) { remember() }
        return was
    }

    /** What the Pebble app has connected and open now, and what of the rings waits for that ([settleOwed]). */
    private suspend fun catchUp() {
        val waits = owed.value.values.any { it !in saying }
        (if (waits) hold() else null).use {
            moved()
            settleOwed()
        }
    }

    /** A watch is back: what rang without one, and still stands unseen, goes its way as if it rang now, without the phone's sound. */
    private suspend fun settleOwed() {
        if (owed.value.values.all { it in saying } || _state.value.watches.isEmpty()) return
        // the app or face that was open there says so a moment after the watch connects
        delay(BACK_MS)
        refresh()
        if (_state.value.watches.isEmpty()) return
        val p = payloadNow() ?: return
        // nothing here suspends: a ring is owed or on its way at every moment
        for ((kind, ring) in owed.value) {
            if (ring in saying || !paid(kind, ring) || !locked()) continue
            // what stands there now: a very low may have become a low since, which rings no more by itself
            val now = rings(p).firstOrNull { place(it) == place(kind) } ?: continue
            // and as this phone would ring for it now
            val quiet = runCatching { post.quiet(now) }.getOrDefault(false)
            if (!takes(now, locked = true, quiet)) giveToNotification(now)
        }
    }

    /** Times, results and kinds of app only. */
    private fun trace(line: String) {
        runCatching { android.util.Log.i(TAG, line) }
        log(line)
    }

    companion object {
        const val TAG = "Sukrara.Pebble"

        /** The payload's `ring` kinds in the contract's order: a bit each in the message's [PebblePlan.KEY_RING]. */
        internal val KINDS: List<String> =
            PebblePlan.fields
                .first { it.key == "ring" }
                .let { ((it.node as Node.List).of as Node.Object).keys.first { k -> k.first == "k" }.second as Node.Word }
                .of
                .map { it as String }

        /**
         * What a Pebble's face has beside the face profile (packed.json `also`), from the [app]'s payload: its `ring`, as it can
         * vibrate, and the treatments of its chart's 3 h, without their ids: a face writes nothing.
         */
        internal fun faceToo(
            app: Map<String, Any?>,
            now: Long,
        ): Map<String, Any?> {
            val tx = app["tx"] as? Map<*, *>
            val shown =
                (tx?.get("t") as? List<*>)
                    .orEmpty()
                    .withIndex()
                    .filter { now - (it.value as Int) <= FACE_S }
                    .map { it.index }
            return mapOf(
                "ring" to app["ring"],
                "tx" to
                    listOf("t", "k", "a").associateWith { k -> shown.map { (tx?.get(k) as List<*>)[it] } } + ("i" to emptyList<String>()),
            )
        }

        private const val FACE_S = 3 * 3600L

        /** Which of the phone's alert notifications a kind is in (`:core:alerts` AlertGroup): one at a time in each. */
        private fun place(kind: String) =
            when (kind) {
                "no_data" -> "no_data"
                "falling_fast", "rising_fast" -> "rate"
                else -> "level"
            }

        private const val CHECK_MS = 60_000L
        private const val SETTLE_MS = 3_000L
        private const val RETRY_FIRST_MS = 15_000L
        private const val RETRY_MAX_MS = 120_000L
        private const val PAYLOAD_MS = 10_000L

        /** How long a ring waits for the payload that has it. */
        private const val WRIST_MS = 3_000L

        /** How long a ring waits for Sukrara to open on the watch. */
        private const val OPEN_MS = 8_000L

        /** After this the notification says it, whatever became of the rest. */
        internal val RING_MS = Duration.ofSeconds(20).toMillis()
        private const val BACK_MS = 3_000L
        private val SAME_RING: Duration = Duration.ofSeconds(2)

        /**
         * The waits before each look for a ring's notification; the last but one is after the phone's own ring (10 s), which nothing cuts, and
         * makes it. Android may name it only a moment later (#427), so there is one more.
         */
        private val UP_MS = longArrayOf(0, 500, 1_500, 3_000, 6_000, 1_000)
    }
}

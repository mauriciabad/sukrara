// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.transport

import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.protocol.KeyPair
import app.mauri.sukrara.protocol.NostrCrypto
import app.mauri.sukrara.protocol.RelayOk
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.UnsignedEvent
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.WireReader
import app.mauri.sukrara.share.fromOutside
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import java.lang.Math
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min
import kotlin.math.pow
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Reconnect delays: 2 s doubling to 5 min, each scaled by a random 50–100 % so many phones don't reconnect in the same
 * instant (Mac `Backoff`, same numbers). Reset only by a connection that stayed open [resetAfterSeconds] after the
 * relay's first message, or by [RelayTransport.reconnectNow]: a relay that answers and then closes (#263: nostr.mom,
 * every 2 s on the Mac) waits longer each time.
 */
data class Backoff(val baseSeconds: Double = 2.0, val capSeconds: Double = 300.0, val resetAfterSeconds: Long = 60) {
    fun delayMs(attempt: Int, jitter: Double): Long = (min(capSeconds, baseSeconds * 2.0.pow(min(attempt, 20))) * jitter * 1000).toLong()
}

/**
 * The relay connection (mirrors the Mac `RelayPool`): one WebSocket per relay, reconnect with [Backoff] (a suspended
 * delay, never a busy loop), subscriptions and an outbox re-sent after every reconnect (gift wraps must reach relays
 * that were down; a newer live / addressable event replaces the older one; how long: [clean]), NIP-42 AUTH as [authKey] when a relay
 * closes a REQ or answers an EVENT with `auth-required` (PROTOCOL-v2 "Relay answers"). All state lives on one serial
 * dispatcher. Events are not deduped here, but an event for a subscription that isn't open or doesn't match its filter
 * is dropped before anyone verifies it, and a relay sending more than [EVENT_BURST] events at once or
 * [EVENTS_PER_SECOND] after that loses its socket (PROTOCOL-v2 "Relay rules"; Mac `RelayPool`, same numbers).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RelayPool(
    relays: List<String>,
    /** The key relays' gift wraps are addressed to (owner: I), asked for when a relay wants NIP-42 AUTH. */
    private val authKey: () -> KeyPair?,
    private val crypto: NostrCrypto,
    private val sockets: WebSocketFactory,
    dispatcher: CoroutineDispatcher,
    private val nowSeconds: () -> Long,
    private val backoff: Backoff = Backoff(),
    private val jitter: () -> Double = { 0.5 + Math.random() / 2 },
    /** Which relays [relays] become ([RelayAccess.Public]: the secure ones; the app passes its `LaunchPlan`'s). */
    access: RelayAccess = RelayAccess.Public,
) : RelayTransport {
    private val urls = access.connectTo(relays).distinct()
    private val serial = dispatcher.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + serial)

    private class Connection(val job: Job) {
        var socket: RelaySocket? = null
        var open = false

        /** Said something since [check] asked. */
        var heard = false
        var challenge: String? = null
        var authEventId: String? = null
        var authPending = false

        /** Token bucket of EVENT messages: [EVENT_BURST] at most, refilled by [EVENTS_PER_SECOND]. */
        var budget = EVENT_BURST.toDouble()
        var budgetAt = 0L

        /** When its socket was made (epoch s). */
        var madeAt = 0L

        /** Ends the wait for the next try ([run]) when its time passed. */
        val due = Channel<Unit>(Channel.CONFLATED)

        /** When the oldest event the relay hasn't answered since went out (epoch s, 0 = none), and whether it ever answers. */
        var askedAt = 0L
        var answers = false
    }

    private val connections = mutableMapOf<String, Connection>()
    private val subscriptions = linkedMapOf<String, List<RelayFilter>>()
    private val outbox = linkedMapOf<String, Waiting>()

    /** An event published [at] (epoch s), sent again with every connection until [clean] lets it go. */
    private class Waiting(val event: SignedEvent, val at: Long) {
        val ends = event.expiration

        /** A relay keeps it ([RelayOk.kept]). */
        var taken = false
    }

    private val _inbound = MutableSharedFlow<RelayInbound>(extraBufferCapacity = INBOUND_BUFFER)
    override val inbound: SharedFlow<RelayInbound> = _inbound.asSharedFlow()

    private val _status = MutableStateFlow(urls.associateWith { RelayStatus(connected = false) })
    override val status: StateFlow<Map<String, RelayStatus>> = _status.asStateFlow()

    override fun start() {
        scope.launch { urls.filter { connections[it] == null }.forEach(::launchRelay) }
    }

    override fun stop() {
        scope.launch {
            connections.values.forEach {
                it.job.cancel()
                it.socket?.cancel()
            }
            connections.clear()
            _status.value = urls.associateWith { RelayStatus(connected = false) }
        }
    }

    /** Releases the pool for good. */
    fun close() {
        connections.values.forEach { it.socket?.cancel() }
        scope.cancel()
    }

    override fun reconnectNow() {
        scope.launch { connections.filterValues { !it.open }.keys.forEach(::again) }
    }

    override fun check(id: String) {
        scope.launch {
            val open = connections.filterValues { it.open }
            connections.filterValues { !it.open }.keys.forEach(::again)
            open.values.forEach { c ->
                c.heard = false
                subscriptions[id]?.let { c.socket?.send(req(id, it)) }
            }
            delay(CHECK_MS)
            open.forEach { (url, c) -> if (!c.heard && connections[url] === c) again(url) }
        }
    }

    /** A new connection to [url] in place of the one it has. */
    private fun again(url: String) {
        connections.remove(url)?.let {
            it.job.cancel()
            it.socket?.cancel()
        }
        launchRelay(url)
    }

    /**
     * A publish is the one thing that surely runs on the wearer's sleeping phone, with each reading: OkHttp's pings and the
     * backoff's delay count the CPU's uptime, so a dead socket was found, and a relay tried again, hours late. A relay whose
     * wait is over is tried now; one that answered before but not what went out [UNANSWERED_S] ago, or whose connection hangs
     * as long, is connected again.
     */
    private fun revive() {
        val now = nowSeconds()
        val gone =
            connections.filterValues {
                if (it.open) {
                    it.answers && it.askedAt > 0 && now - it.askedAt >= UNANSWERED_S
                } else {
                    it.socket != null &&
                        now - it.madeAt >= UNANSWERED_S
                }
            }
        gone.keys.forEach(::again)
        connections.values.forEach { if (!it.open) it.due.trySend(Unit) }
    }

    override fun subscribe(id: String, filters: List<RelayFilter>) {
        scope.launch {
            if (subscriptions[id] == filters) return@launch
            subscriptions[id] = filters
            broadcast(req(id, filters))
        }
    }

    override fun close(id: String) {
        scope.launch {
            if (subscriptions.remove(id) !=
                null
            ) {
                broadcast(JsonArray(listOf(JsonPrimitive("CLOSE"), JsonPrimitive(id))).toString())
            }
        }
    }

    override fun publish(event: SignedEvent) {
        scope.launch {
            val now = nowSeconds()
            clean(now)
            val key = outboxKey(event)
            outbox.remove(key)
            outbox[key] = Waiting(event, now)
            revive()
            connections.values.forEach { if (it.open && it.askedAt == 0L) it.askedAt = now }
            broadcast(eventMessage(event))
        }
    }

    override fun forget(which: (SignedEvent) -> Boolean) {
        scope.launch {
            if (!outbox.values.removeAll { which(it.event) }) return@launch
            // a connection that is still being made holds what was handed to it, and sends it once it opens
            connections.filterValues { it.socket != null && !it.open }.keys.forEach(::again)
        }
    }

    /**
     * What isn't sent any more: after [OUTBOX_SECONDS] what a relay has, and a live reading or an alert, which must never come late
     * as if it were of now; and whatever has expired. All else waits for a relay however long the phone is offline: a dose, an
     * *Allow*, the new key after a *Remove*. Nothing else would send them again before the next start.
     */
    private fun clean(now: Long) =
        outbox.values.removeAll {
            it.ends?.let { ends -> ends <= now } == true || (now - it.at > OUTBOX_SECONDS && (it.taken || it.event.kind in OF_NOW))
        }

    override suspend fun fetch(filters: List<RelayFilter>, timeoutMs: Long): FetchResult {
        val id = "q-" + UUID.randomUUID().toString().take(8)
        val events = linkedMapOf<String, SignedEvent>()
        val answered = mutableSetOf<String>()
        val done = Channel<Unit>(Channel.CONFLATED)
        val collector =
            scope.launch {
                inbound.onSubscription { subscribe(id, filters) }.collect { m ->
                    when {
                        m is RelayInbound.Event && m.subscription == id -> events.getOrPut(m.event.id) { m.event }
                        m is RelayInbound.EndOfStored && m.subscription == id -> answered += m.relay
                        m is RelayInbound.Closed && m.subscription == id -> answered += m.relay
                    }
                    if (settled(answered)) done.trySend(Unit)
                }
            }
        // a relay that fails also settles the query (its status changes, not inbound)
        val failures = scope.launch { status.collect { if (settled(answered)) done.trySend(Unit) } }
        try {
            withTimeoutOrNull(timeoutMs) { done.receive() }
        } finally {
            // also when the caller goes: the listeners live in the pool's scope, the query in every resend (#263)
            collector.cancel()
            failures.cancel()
            close(id)
        }
        return withContext(serial) { FetchResult(events.values.toList(), answered.size) }
    }

    /**
     * Every relay has answered the query (EOSE / CLOSED) or has failed since it was asked: the newest copy may sit on
     * a relay that connects late, so one quick relay never ends a query alone.
     */
    private fun settled(answered: Set<String>): Boolean =
        urls.all { url ->
            host(url) in answered || status.value[url]?.let { !it.connected && it.lastError != null } == true
        }

    private fun launchRelay(url: String) {
        lateinit var connection: Connection
        // a follower's readings and the wearer's followers come and go through it: a connection that fails in any way
        // starts over, its socket closed, what was subscribed and unsent going again ([resend])
        connection =
            Connection(
                scope.keep("relay", first = RESTART_FIRST, most = RESTART_MOST) {
                    try {
                        run(url, connection)
                    } finally {
                        connection.socket?.cancel()
                        connection.socket = null
                        connection.open = false
                        setStatus(url, RelayStatus(connected = false, lastError = "failed"))
                    }
                },
            )
        connections[url] = connection
    }

    private suspend fun run(url: String, connection: Connection) {
        var attempt = 0
        while (true) {
            // Bounded: a relay that floods faster than we handle loses its socket instead of filling memory.
            val events = Channel<SocketEvent>(INBOUND_QUEUE)
            val flooded = AtomicBoolean(false)
            val socket =
                sockets.connect(url) {
                    if (events.trySend(it).isFailure && !events.isClosedForSend) {
                        flooded.set(true)
                        events.close()
                    }
                }
            connection.socket = socket
            connection.madeAt = nowSeconds()
            connection.open = false
            connection.challenge = null
            connection.authEventId = null
            connection.authPending = false
            connection.budget = EVENT_BURST.toDouble()
            connection.budgetAt = nowSeconds()
            resend(socket)
            var reason: String? = null
            var openedAt: Long? = null
            for (e in events) {
                if (flooded.get()) break
                when (e) {
                    is SocketEvent.Message -> {
                        if (e.text.length > MAX_MESSAGE_CHARS) {
                            reason = TOO_BIG
                            break
                        }
                        connection.heard = true
                        connection.askedAt = 0
                        if (!connection.open) {
                            connection.open = true
                            openedAt = nowSeconds()
                            setStatus(url, RelayStatus(connected = true))
                        }
                        if (!handle(e.text, url, connection, socket)) {
                            reason = TOO_MANY_EVENTS
                            break
                        }
                    }

                    is SocketEvent.Closed -> {
                        reason = e.reason
                        break
                    }
                }
            }
            // the first of the relay's close, a too-big message or the flood wins (a late flood callback never
            // overwrites an earlier reason)
            val why = reason ?: if (flooded.get()) FLOODED else "closed"
            // a connection that held starts the delays over; one that answers and then closes, floods or oversends
            // doesn't
            val held = openedAt?.let { nowSeconds() - it >= backoff.resetAfterSeconds } == true
            if (held && why != TOO_BIG && why != FLOODED && why != TOO_MANY_EVENTS) attempt = 0
            events.close()
            socket.cancel()
            connection.socket = null
            connection.open = false
            setStatus(url, RelayStatus(connected = false, lastError = why, retryAttempt = attempt + 1))
            val wait = backoff.delayMs(attempt, jitter())
            val since = nowSeconds()
            // by the clock too: the delay alone stops while the phone sleeps ([revive])
            withTimeoutOrNull(wait) {
                do connection.due.receive() while (nowSeconds() - since in 0 until (wait + 999) / 1000)
            }
            attempt++
        }
    }

    /** False when the relay sent more events than its budget: its socket is dropped. */
    private suspend fun handle(text: String, url: String, connection: Connection, socket: RelaySocket): Boolean {
        val msg = fromOutside("relay message") { WireReader.read(text) } as? JsonArray ?: return true

        fun str(i: Int) = (msg.getOrNull(i) as? JsonPrimitive)?.takeIf { it.isString }?.content
        val relay = host(url)
        when (str(0)) {
            "EVENT" -> {
                if (!spend(connection)) return false
                val filters = str(1)?.let { subscriptions[it] } ?: return true
                val ev = fromOutside("relay message") { SignedEvent.of(msg.getOrNull(2)) } ?: return true
                // not what we asked for: never verified, never seen by the engines
                if (filters.none { it.matches(ev) }) return true
                _inbound.emit(RelayInbound.Event(ev, str(1)!!, relay))
            }

            "EOSE" -> {
                str(1)?.let { _inbound.emit(RelayInbound.EndOfStored(it, relay)) }
            }

            "AUTH" -> {
                connection.challenge = str(1)
                if (connection.authPending) authenticate(url, connection, socket)
            }

            "CLOSED" -> {
                val sub = str(1).orEmpty()
                val reason = str(2).orEmpty()
                if (reason.startsWith("auth-required") && authKey() != null) {
                    connection.authPending = true
                    authenticate(url, connection, socket)
                } else {
                    _inbound.emit(RelayInbound.Closed(sub, reason, relay))
                }
            }

            "OK" -> {
                val ok = RelayOk.of(msg) ?: return true
                connection.answers = true
                if (ok.eventId == connection.authEventId) {
                    if (ok.accepted) resend(socket)
                    return true
                }
                if (ok.kept) outbox.values.find { it.event.id == ok.eventId }?.taken = true
                // NIP-42 on a write: AUTH (once per connection), then the outbox goes again on this socket
                if (ok.authRequired && authKey() != null) {
                    connection.authPending = true
                    authenticate(url, connection, socket)
                }
                _inbound.emit(RelayInbound.Ok(ok, relay, url))
            }
        }
        return true
    }

    private fun spend(connection: Connection): Boolean {
        val now = nowSeconds()
        connection.budget =
            min(EVENT_BURST.toDouble(), connection.budget + (now - connection.budgetAt).coerceAtLeast(0) * EVENTS_PER_SECOND)
        connection.budgetAt = now
        if (connection.budget < 1) return false
        connection.budget -= 1
        return true
    }

    /** NIP-42: kind 22242 with the relay URL and the challenge, signed by [authKey]; once per connection. */
    private fun authenticate(url: String, connection: Connection, socket: RelaySocket) {
        val key = authKey() ?: return
        val challenge = connection.challenge ?: return
        if (connection.authEventId != null) return
        val ev = crypto.sign(key, UnsignedEvent(KIND_AUTH, "", listOf(listOf("relay", url), listOf("challenge", challenge)), nowSeconds()))
        connection.authEventId = ev.id
        connection.authPending = false
        socket.send("[\"AUTH\",${ev.toJson()}]")
    }

    private fun resend(socket: RelaySocket) {
        clean(nowSeconds())
        subscriptions.forEach { (id, filters) -> socket.send(req(id, filters)) }
        outbox.values.forEach { socket.send(eventMessage(it.event)) }
    }

    /** To every open socket; one that fails is closed, and its next connection gets everything ([resend]). */
    private fun broadcast(text: String) =
        connections.values.forEach { c -> runCatching { c.socket?.send(text) }.onFailure { c.socket?.cancel() } }

    private fun setStatus(url: String, s: RelayStatus) = _status.update { it + (url to s) }

    private fun req(id: String, filters: List<RelayFilter>) =
        "[\"REQ\",${JsonPrimitive(id)},${filters.joinToString(",") { it.toJson() }}]"

    private fun eventMessage(ev: SignedEvent) = "[\"EVENT\",${ev.toJson()}]"

    /** A newer live event or addressable event (same author and `d`) replaces the older one in the outbox. */
    private fun outboxKey(ev: SignedEvent): String =
        when {
            ev.kind == Wire.KIND_LIVE -> "live:${ev.pubkey}"
            ev.kind == Wire.KIND_DATA && ev.tag("d") != null -> "d:${ev.pubkey}:${ev.tag("d")}"
            else -> ev.id
        }

    private fun host(url: String) = url.substringAfter("://").substringBefore('/')

    internal companion object {
        private const val KIND_AUTH = 22242
        private const val OUTBOX_SECONDS = 3600L

        /** What is only worth something at once ([clean]). */
        private val OF_NOW = setOf(Wire.KIND_LIVE, Wire.KIND_ALERT)
        private const val INBOUND_BUFFER = 1024

        /** A connection whose handling failed (not its relay: that is [backoff]'s) starts over after this, then slower. */
        private val RESTART_FIRST = 2.seconds
        private val RESTART_MOST = 1.minutes

        /** Socket events waiting for [run]; more than this means the relay floods us and its socket is dropped. */
        const val INBOUND_QUEUE = 4096

        /**
         * The longest relay message kept (in chars, so at least 1 MiB of UTF-8, like the Mac's URLSession default).
         * Our events are a few KB; anything this big is a broken or hostile relay and its socket is dropped. OkHttp
         * has already buffered the message by then (it has no incoming limit); dropping it keeps the backoff growing (no reset), so a relay that repeats it is
         * retried less and less often.
         */
        const val MAX_MESSAGE_CHARS = WireReader.MAX_CHARS

        /** Status-line reasons (never relay content). */
        const val TOO_BIG = "message too big"
        const val FLOODED = "too many messages"
        const val TOO_MANY_EVENTS = "too many events"

        /** Events a relay may send at once (a full start: chunks, 30 days of treatments, wraps) … */
        const val EVENT_BURST = 2000

        /** … and per second after that. */
        const val EVENTS_PER_SECOND = 20

        /** How long [check] waits for a connected relay to say anything. */
        const val CHECK_MS = 4_000L

        /** A relay that leaves an event unanswered this long is gone (the readings come every minute or five). */
        const val UNANSWERED_S = 45L
    }
}

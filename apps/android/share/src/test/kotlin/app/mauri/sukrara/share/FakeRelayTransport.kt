// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share

import app.mauri.sukrara.protocol.RelayOk
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.share.transport.FetchResult
import app.mauri.sukrara.share.transport.RelayFilter
import app.mauri.sukrara.share.transport.RelayInbound
import app.mauri.sukrara.share.transport.RelayStatus
import app.mauri.sukrara.share.transport.RelayTransport
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * An in-memory relay for tests: records what is published, serves [stored] to [fetch], and lets a test push events
 * to a subscription. Never opens a socket. [answering] = how many relays answer a fetch (0 = offline); [hosts]: the relays.
 */
class FakeRelayTransport(var answering: Int = 1, hosts: List<String> = listOf("fake.relay")) : RelayTransport {
    val published = mutableListOf<SignedEvent>()

    /** What a pool that no relay answers would still send: all of it but what has a newer version, or was to be forgotten. */
    val waiting = mutableListOf<SignedEvent>()
    val stored = mutableListOf<SignedEvent>()
    val subscriptions = mutableMapOf<String, List<RelayFilter>>()
    var started = false

    private val _inbound = MutableSharedFlow<RelayInbound>(extraBufferCapacity = 256)
    override val inbound: SharedFlow<RelayInbound> = _inbound
    override val status: StateFlow<Map<String, RelayStatus>> =
        MutableStateFlow(hosts.associate { "wss://$it" to RelayStatus(connected = true) })

    override fun start() {
        started = true
    }

    override fun stop() {
        started = false
    }

    override fun subscribe(id: String, filters: List<RelayFilter>) {
        subscriptions[id] = filters
    }

    override fun close(id: String) {
        subscriptions.remove(id)
    }

    override fun publish(event: SignedEvent) {
        published += event
        event.tag("d")?.let { d -> waiting.removeAll { it.pubkey == event.pubkey && it.tag("d") == d } }
        waiting += event
    }

    override fun forget(which: (SignedEvent) -> Boolean) {
        waiting.removeAll(which)
    }

    /** How often the engine asked to reconnect now (the network came back). */
    var reconnects = 0

    override fun reconnectNow() {
        reconnects++
    }

    /** How often the engine asked whether the relays are still there. */
    var checks = 0

    override fun check(id: String) {
        checks++
    }

    override suspend fun fetch(filters: List<RelayFilter>, timeoutMs: Long): FetchResult =
        if (answering == 0) FetchResult(emptyList(), 0) else FetchResult(stored.filter { e -> filters.any { it.matches(e) } }, answering)

    /** A relay delivers [event] on subscription [id]. */
    suspend fun deliver(id: String, event: SignedEvent, relay: String = "fake.relay") = _inbound.emit(RelayInbound.Event(event, id, relay))

    /** It has given all it keeps for the subscription [id]. */
    suspend fun ended(id: String, relay: String = "fake.relay") = _inbound.emit(RelayInbound.EndOfStored(id, relay))

    suspend fun ok(eventId: String) = _inbound.emit(RelayInbound.Ok(RelayOk(eventId, true), "fake.relay", "wss://fake.relay"))

    /**
     * The relay whose connection was opened with [url] answers [eventId] with NIP-01 `["OK", id, accepted, message]`
     * (a pool tags each answer with that URL and its host).
     */
    suspend fun ok(
        eventId: String,
        url: String,
        accepted: Boolean = true,
        message: String = "",
    ) = _inbound.emit(RelayInbound.Ok(RelayOk(eventId, accepted, message), url.substringAfter("://").substringBefore('/'), url))
}

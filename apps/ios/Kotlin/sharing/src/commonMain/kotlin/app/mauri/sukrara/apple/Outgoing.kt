// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.share.transport.RelayInbound
import app.mauri.sukrara.share.transport.RelayTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

/**
 * The relays as the iPhone's sharing uses them. What this phone signs of the glucose, the log and the alerts goes out only while
 * somebody was allowed to read it ([isRead]): encrypted as it is, before the first *Allow* and after the end not even that leaves.
 * And it knows what a relay took, because iOS lets the app run a moment at a time.
 */
internal class Outgoing(
    private val relays: RelayTransport,
    private val isRead: () -> Boolean,
    /** Who signs what is about the sharing itself (followers, backup); everything else is about the glucose. */
    private val identity: () -> String?,
    private val now: () -> Long,
) : RelayTransport by relays {
    /** [open]: handed to the relays and not taken by any yet, with the time. */
    private data class Sent(val open: Map<String, Long> = emptyMap(), val readings: Set<String> = emptySet(), val count: Long = 0)

    private val sent = MutableStateFlow(Sent())

    /** When a relay last took a reading (epoch s, 0 = none yet). */
    val taken = MutableStateFlow(0L)

    val published: Long get() = sent.value.count

    /** The next live event, or the next of this hour's readings with an interval, brings a reading; other live ones say only how long the sensor lasts. */
    @Volatile var isReadingNext = false

    fun listen(scope: CoroutineScope) =
        scope.launch {
            relays.inbound.collect { m ->
                if (m is RelayInbound.Ok && m.accepted && m.eventId in sent.value.open) {
                    if (m.eventId in sent.value.readings) taken.value = now()
                    sent.update { it.copy(open = it.open - m.eventId, readings = it.readings - m.eventId) }
                }
            }
        }

    /** Nothing of the glucose, not even encrypted, while nobody may read it. */
    fun mayGo(event: SignedEvent): Boolean = event.kind !in ABOUT_GLUCOSE || event.pubkey == identity() || isRead()

    override fun publish(event: SignedEvent) {
        val isReading = isReadingNext && (event.kind == Wire.KIND_LIVE || isThisHour(event))
        if (isReading) isReadingNext = false
        if (!mayGo(event)) return
        val at = now()
        sent.update { s ->
            // what no relay took in that time comes again with the next connection, and nobody waits for it now
            val open = s.open.filterValues { at - it in 0 until STILL_NEW } + (event.id to at)
            val readings = s.readings.filterTo(HashSet()) { it in open }
            if (isReading) readings += event.id
            Sent(open, readings, s.count + 1)
        }
        relays.publish(event)
    }

    /** What isn't sent any more, nobody waits for. */
    override fun forget(which: (SignedEvent) -> Boolean) =
        relays.forget { e ->
            which(e).also { isGone ->
                if (isGone) sent.update { it.copy(open = it.open - e.id, readings = it.readings - e.id) }
            }
        }

    override fun stop() {
        sent.update { it.copy(open = emptyMap(), readings = emptySet()) }
        relays.stop()
    }

    /** The readings of the hour it was made in (EventFactory.chunk): nothing else of the glucose ends so many days after a full hour. */
    private fun isThisHour(event: SignedEvent) =
        event.kind == Wire.KIND_DATA && event.tag("c") != null && event.expiration == Wire.hourOf(event.createdAt) + Wire.TTL_CHUNK_AFTER_HOUR

    /** Comes back once something has gone out after [mark]. */
    suspend fun goes(mark: Long) {
        sent.first { it.count > mark }
    }

    /** Comes back once something has gone out after [mark] and a relay has all of it. */
    suspend fun settled(mark: Long) {
        sent.first { it.count > mark && it.open.isEmpty() }
    }

    private companion object {
        val ABOUT_GLUCOSE = setOf(Wire.KIND_LIVE, Wire.KIND_ALERT, Wire.KIND_DATA)
        const val STILL_NEW = 45L
    }
}

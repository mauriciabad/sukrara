// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.share.transport.FetchResult
import app.mauri.sukrara.share.transport.RelayFilter
import app.mauri.sukrara.share.transport.RelayInbound
import app.mauri.sukrara.share.transport.RelayStatus
import app.mauri.sukrara.share.transport.RelayTransport
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** What leaves the iPhone, and what iOS's time is held for. Everything here is made up. */
class OutgoingTest {
    /** The relays of an iPhone without internet: all of it waits. */
    private class Waiting : RelayTransport {
        val all = mutableListOf<SignedEvent>()
        override val inbound = MutableSharedFlow<RelayInbound>()
        override val status = MutableStateFlow(emptyMap<String, RelayStatus>())

        override fun start() = Unit

        override fun stop() = Unit

        override fun subscribe(id: String, filters: List<RelayFilter>) = Unit

        override fun close(id: String) = Unit

        override fun publish(event: SignedEvent) {
            all += event
        }

        override fun forget(which: (SignedEvent) -> Boolean) {
            all.removeAll(which)
        }

        override fun reconnectNow() = Unit

        override fun check(id: String) = Unit

        override suspend fun fetch(filters: List<RelayFilter>, timeoutMs: Long) = FetchResult(emptyList(), 0)
    }

    private val relays = Waiting()
    private var isRead = true
    private val out = Outgoing(relays, { isRead }, { "identity" }) { 1_000 }

    private fun event(id: String, kind: Int, by: String) = SignedEvent(id, by, 1_000, kind, emptyList(), "", "")

    /** Before anybody was allowed and after the end only what is about the sharing itself leaves. */
    @Test fun nothingOfTheGlucoseLeavesWhileNobodyFollows() {
        isRead = false
        out.publish(event("dose", Wire.KIND_DATA, "device"))
        out.publish(event("reading", Wire.KIND_LIVE, "device"))
        out.publish(event("ended", Wire.KIND_WRAP, "once"))
        out.publish(event("roster", Wire.KIND_DATA, "identity"))
        assertEquals(listOf("ended", "roster"), relays.all.map { it.id })
    }

    /** With an upload interval no live event brings a reading: the next of this hour's readings does. Doses and older hours aren't it. */
    @Test fun thisHoursReadingsAreAReadingToo() {
        fun data(id: String, expires: Long, made: Long = 7_300, c: String? = "c") =
            SignedEvent(id, "device", made, Wire.KIND_DATA, listOfNotNull(c?.let { listOf("c", it) }, listOf("expiration", "$expires")), "", "")
        val hour = 7_200 + Wire.TTL_CHUNK_AFTER_HOUR
        out.isReadingNext = true
        out.publish(data("dose", 7_300 + Wire.TTL_TREATMENT))
        out.publish(data("status", hour, made = 7_200, c = null))
        out.publish(data("the hour before", hour - 3_600))
        assertEquals(true, out.isReadingNext)
        out.publish(data("this hour", hour))
        assertEquals(false, out.isReadingNext)
    }

    /** Between two uploads nothing goes out for a reading: that isn't waited for longer than it takes to know. */
    @Test fun whetherSomethingGoesOutIsKnownBeforeARelayHasIt() =
        runBlocking {
            assertNull(withTimeoutOrNull(100) { out.goes(0) })
            out.publish(event("readings", Wire.KIND_DATA, "device"))
            assertNotNull(withTimeout(1_000) { out.goes(0) })
            assertNull(withTimeoutOrNull(100) { out.settled(-1) })
        }

    /** What the engine takes back when somebody is removed leaves the relays' queue, and iOS's time isn't held for it. */
    @Test fun whatIsForgottenIsNotWaitedFor() =
        runBlocking {
            out.publish(event("dose", Wire.KIND_DATA, "device"))
            assertNull(withTimeoutOrNull(100) { out.settled(0) })
            out.forget { it.pubkey == "device" }
            assertEquals(emptyList(), relays.all)
            assertNotNull(withTimeout(1_000) { out.settled(0) })
        }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.transport

import app.mauri.sukrara.protocol.UnsignedEvent
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.testing.OutsideMessages
import app.mauri.sukrara.protocol.testing.OutsideMessages.onAPhonesThread
import app.mauri.sukrara.share.OwnerFixtures.crypto
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pool against fake sockets and virtual time: no network, no real relay. */
class RelayPoolTest {
    private class FakeSocket(val onEvent: (SocketEvent) -> Unit) : RelaySocket {
        val sent = mutableListOf<String>()
        var cancelled = false

        override fun send(text: String): Boolean = sent.add(text)

        override fun cancel() {
            cancelled = true
        }
    }

    private val sockets = mutableListOf<FakeSocket>()
    private val factory = WebSocketFactory { _, onEvent -> FakeSocket(onEvent).also { sockets += it } }
    private val identity = crypto.generate()

    private fun TestScope.pool(
        relays: List<String> = listOf("wss://a.example"),
        access: RelayAccess = RelayAccess.Public,
        now: () -> Long = { 1_000L },
    ) = RelayPool(
        relays,
        { identity },
        crypto,
        factory,
        StandardTestDispatcher(testScheduler),
        now,
        jitter = { 1.0 },
        access = access,
    )

    @Test fun anOffPoolOpensNothing() =
        runTest {
            val p = pool(Wire.DEFAULT_RELAYS, RelayAccess.Off)
            p.start()
            runCurrent()
            assertEquals(0, sockets.size)
            assertEquals(emptySet<String>(), p.status.value.keys)
            p.close()
        }

    @Test fun aLocalPoolOpensOnlyTheLocalRelay() =
        runTest {
            val p = pool(Wire.DEFAULT_RELAYS, RelayAccess.Local(listOf("ws://10.0.2.2:7447")))
            p.start()
            runCurrent()
            assertEquals(1, sockets.size)
            assertEquals(setOf("ws://10.0.2.2:7447"), p.status.value.keys)
            p.close()
        }

    @Test fun onlySecureRelaysAreOpened() =
        runTest {
            val p = pool(listOf("ws://cleartext.example", "wss://a.example"))
            p.start()
            runCurrent()
            assertEquals(1, sockets.size)
            assertEquals(setOf("wss://a.example"), p.status.value.keys)
            p.close()
        }

    @Test fun reconnectsWithDoublingBackoffAndResendsSubscriptionsAndOutbox() =
        runTest {
            val p = pool()
            p.start()
            p.subscribe("inbox", listOf(RelayFilter(kinds = listOf(Wire.KIND_WRAP), p = listOf(identity.public.hex))))
            val ev = crypto.sign(identity, UnsignedEvent(Wire.KIND_ALERT, "x", emptyList(), 1_000))
            p.publish(ev)
            runCurrent()
            sockets[0].onEvent(SocketEvent.Message("[\"EOSE\",\"inbox\"]"))
            runCurrent()
            assertTrue(
                p.status.value
                    .getValue("wss://a.example")
                    .connected,
            )

            sockets[0].onEvent(SocketEvent.Closed("test"))
            runCurrent()
            assertFalse(
                p.status.value
                    .getValue("wss://a.example")
                    .connected,
            )
            advanceTimeBy(1_999)
            assertEquals("no reconnect before the 2 s backoff", 1, sockets.size)
            advanceTimeBy(2)
            assertEquals(2, sockets.size)
            assertTrue(sockets[1].sent.any { it.startsWith("[\"REQ\",\"inbox\"") })
            assertTrue(sockets[1].sent.any { it.contains(ev.id) })

            // fails again without the relay saying anything: the next wait doubles
            sockets[1].onEvent(SocketEvent.Closed("test"))
            advanceTimeBy(3_999)
            assertEquals(2, sockets.size)
            advanceTimeBy(2)
            assertEquals(3, sockets.size)
            p.close()
        }

    /**
     * #263: nostr.mom answered every connection and closed it, and the Mac reconnected every 2 s for days. A relay that
     * answers and then closes waits longer each time.
     */
    @Test fun aRelayThatAnswersThenClosesWaitsLongerEachTime() =
        runTest {
            val p = pool()
            p.start()
            runCurrent()
            listOf(2_000L, 4_000L, 8_000L, 16_000L, 32_000L).forEachIndexed { i, wait ->
                sockets[i].onEvent(SocketEvent.Message("[\"NOTICE\",\"bye\"]"))
                sockets[i].onEvent(SocketEvent.Closed("going away"))
                runCurrent()
                advanceTimeBy(wait - 1)
                assertEquals("no reconnect before ${wait / 1000} s", i + 1, sockets.size)
                advanceTimeBy(2)
                assertEquals(i + 2, sockets.size)
            }
            p.close()
        }

    /** A connection that stayed open a minute after the relay's first message starts the delays over. */
    @Test fun aConnectionThatHeldStartsTheDelaysOver() =
        runTest {
            val p = pool(now = { testScheduler.currentTime / 1000 })
            p.start()
            runCurrent()
            listOf(2_000L, 4_000L, 2_000L).forEachIndexed { i, wait ->
                sockets[i].onEvent(SocketEvent.Message("[\"NOTICE\",\"hi\"]"))
                runCurrent()
                if (i == 2) advanceTimeBy(Backoff().resetAfterSeconds * 1000)
                sockets[i].onEvent(SocketEvent.Closed("going away"))
                runCurrent()
                advanceTimeBy(wait - 1)
                assertEquals("no reconnect before ${wait / 1000} s", i + 1, sockets.size)
                advanceTimeBy(2)
                assertEquals(i + 2, sockets.size)
            }
            p.close()
        }

    @Test fun reconnectNowSkipsTheBackoff() =
        runTest {
            val p = pool()
            p.start()
            runCurrent()
            sockets[0].onEvent(SocketEvent.Closed("offline"))
            runCurrent()
            p.reconnectNow()
            runCurrent()
            assertEquals(2, sockets.size)
            p.close()
        }

    private fun event(at: Long) = crypto.sign(identity, UnsignedEvent(Wire.KIND_LIVE, "x$at", emptyList(), at))

    /** The wearer's phone asleep: the CPU runs a moment at each reading, so the backoff's delay never ends by itself. */
    @Test fun aReadingTriesARelayAgainWhoseWaitIsOverByTheClock() =
        runTest {
            var now = 1_000L
            val p = pool(now = { now })
            p.start()
            runCurrent()
            sockets[0].onEvent(SocketEvent.Closed("offline"))
            runCurrent()
            now += 1
            p.publish(event(now))
            runCurrent()
            assertEquals("the 2 s aren't over", 1, sockets.size)
            now += 60
            p.publish(event(now))
            runCurrent()
            assertEquals(2, sockets.size)
            assertTrue("what waited goes out with it", sockets[1].sent.any { it.contains("x$now") })
            p.close()
        }

    /** A socket that died with nothing said: OkHttp's pings count the CPU's time, the next reading finds it. */
    @Test fun aRelayThatLeavesAReadingUnansweredIsConnectedAgain() =
        runTest {
            var now = 1_000L
            val p = pool(now = { now })
            p.start()
            p.publish(event(now))
            runCurrent()
            sockets[0].onEvent(SocketEvent.Message("[\"OK\",\"${event(now).id}\",true,\"\"]"))
            runCurrent()
            now += 60
            p.publish(event(now))
            runCurrent()
            assertEquals(1, sockets.size)
            now += 60
            p.publish(event(now))
            runCurrent()
            assertEquals(2, sockets.size)
            assertTrue(sockets[0].cancelled)
            assertTrue("the newest reading goes on the new one", sockets[1].sent.any { it.contains("x$now") })
            p.close()
        }

    @Test fun aRelayThatNeverAnswersWritesIsLeftAlone() =
        runTest {
            var now = 1_000L
            val p = pool(now = { now })
            p.start()
            runCurrent()
            sockets[0].onEvent(SocketEvent.Message("[\"NOTICE\",\"hello\"]"))
            runCurrent()
            repeat(5) {
                now += 60
                p.publish(event(now))
                runCurrent()
            }
            assertEquals(1, sockets.size)
            p.close()
        }

    @Test fun checkAsksAgainAndReplacesTheRelayThatSaysNothing() =
        runTest {
            val p = pool(listOf("wss://a.example", "wss://b.example", "wss://c.example"))
            p.start()
            p.subscribe("live", listOf(RelayFilter(kinds = listOf(Wire.KIND_LIVE))))
            runCurrent()
            sockets.take(2).forEach { it.onEvent(SocketEvent.Message("[\"EOSE\",\"live\"]")) }
            sockets[2].onEvent(SocketEvent.Closed("offline"))
            runCurrent()
            p.check("live")
            runCurrent()
            assertEquals("the one waiting is tried now", 4, sockets.size)
            assertEquals(2, sockets[0].sent.count { it.startsWith("[\"REQ\",\"live\"") })
            sockets[0].onEvent(SocketEvent.Message("[\"EOSE\",\"live\"]"))
            runCurrent()
            advanceTimeBy(RelayPool.CHECK_MS + 1)
            runCurrent()
            assertFalse(sockets[0].cancelled)
            assertTrue(sockets[1].cancelled)
            assertEquals(5, sockets.size)
            p.close()
        }

    @Test fun authRequiredAnswersTheChallengeOnceAndResends() =
        runTest {
            val p = pool()
            p.start()
            p.subscribe("inbox", listOf(RelayFilter(kinds = listOf(Wire.KIND_WRAP))))
            runCurrent()
            val s = sockets[0]
            s.onEvent(SocketEvent.Message("[\"AUTH\",\"challenge-1\"]"))
            s.onEvent(SocketEvent.Message("[\"CLOSED\",\"inbox\",\"auth-required: wraps\"]"))
            runCurrent()
            val auth = s.sent.filter { it.startsWith("[\"AUTH\"") }
            assertEquals(1, auth.size)
            assertTrue(auth.single().contains("challenge-1"))
            p.close()
        }

    @Test fun fetchWaitsForEveryRelayBeforeEnding() =
        runTest {
            val p = pool(listOf("wss://a.example", "wss://b.example"))
            p.start()
            runCurrent()
            val ev = crypto.sign(identity, UnsignedEvent(Wire.KIND_DATA, "x", listOf(listOf("d", "z")), 1_000))
            val result = async { p.fetch(listOf(RelayFilter(authors = listOf(identity.public.hex))), 10_000) }
            runCurrent()
            val sub = Regex("\\[\"REQ\",\"([^\"]+)\"").find(sockets[0].sent.last())!!.groupValues[1]
            sockets[0].onEvent(SocketEvent.Message("[\"EOSE\",\"$sub\"]"))
            runCurrent()
            assertFalse("one quick relay doesn't end the query", result.isCompleted)
            sockets[1].onEvent(SocketEvent.Message("[\"EVENT\",\"$sub\",${ev.toJson()}]"))
            sockets[1].onEvent(SocketEvent.Message("[\"EOSE\",\"$sub\"]"))
            runCurrent()
            val r = result.await()
            assertEquals(2, r.answered)
            assertEquals(listOf(ev.id), r.events.map { it.id })
            p.close()
        }

    @Test fun aFailedRelaySettlesTheFetch() =
        runTest {
            val p = pool(listOf("wss://a.example", "wss://b.example"))
            p.start()
            runCurrent()
            val result = async { p.fetch(listOf(RelayFilter(kinds = listOf(1))), 10_000) }
            runCurrent()
            val sub = Regex("\\[\"REQ\",\"([^\"]+)\"").find(sockets[0].sent.last())!!.groupValues[1]
            sockets[0].onEvent(SocketEvent.Message("[\"EOSE\",\"$sub\"]"))
            sockets[1].onEvent(SocketEvent.Closed("refused"))
            runCurrent()
            assertEquals(1, result.await().answered)
            p.close()
        }

    /**
     * #263: a fetch whose caller goes (a restore or retry the person left) closes its query: no listener stays in the
     * long-lived owner pool and no REQ is sent again at every reconnect.
     */
    @Test fun aCancelledFetchClosesItsQuery() =
        runTest {
            val p = pool()
            p.start()
            runCurrent()
            val fetch = launch { p.fetch(listOf(RelayFilter(kinds = listOf(1))), 10_000) }
            runCurrent()
            val sub = Regex("\\[\"REQ\",\"([^\"]+)\"").find(sockets[0].sent.last())!!.groupValues[1]
            fetch.cancel()
            runCurrent()
            assertTrue("the query is closed", sockets[0].sent.contains("[\"CLOSE\",\"$sub\"]"))
            sockets[0].onEvent(SocketEvent.Closed("going away"))
            runCurrent()
            advanceTimeBy(2_001)
            assertEquals(2, sockets.size)
            assertFalse("not asked again after a reconnect", sockets[1].sent.any { it.contains(sub) })
            p.close()
        }

    @Test fun aNewerLiveEventReplacesTheOlderInTheOutbox() =
        runTest {
            val p = pool()
            p.start()
            runCurrent()
            val first = crypto.sign(identity, UnsignedEvent(Wire.KIND_LIVE, "1", emptyList(), 1_000))
            val second = crypto.sign(identity, UnsignedEvent(Wire.KIND_LIVE, "2", emptyList(), 1_001))
            p.publish(first)
            p.publish(second)
            runCurrent()
            sockets[0].onEvent(SocketEvent.Closed("x"))
            advanceTimeBy(2_001)
            assertFalse(sockets[1].sent.any { it.contains(first.id) })
            assertTrue(sockets[1].sent.any { it.contains(second.id) })
            p.close()
        }

    /** One event of each kind that the wearer's phone sends, by its kind and first word. */
    private fun sent(kind: Int, what: String, ends: Long) =
        crypto.sign(
            if (kind == Wire.KIND_WRAP) crypto.generate() else identity,
            UnsignedEvent(kind, what, listOf(listOf("d", what), listOf("expiration", "$ends")), 1_000),
        )

    /** A hike without coverage: the dose, the key for a new follower and the chunk of the hour are there two hours later. */
    @Test fun whatNoRelayTookGoesOutAfterHoursWithoutInternet() =
        runTest {
            var now = 1_000L
            val p = pool { now }
            val day = Wire.DAY
            val dose = sent(Wire.KIND_DATA, "dose", now + 30 * day)
            val chunk = sent(Wire.KIND_DATA, "chunk", now + 7 * day)
            val key = sent(Wire.KIND_WRAP, "key", now + 30 * day)
            val short = sent(Wire.KIND_WRAP, "short", now + 1_800)
            listOf(dose, chunk, key, short).forEach(p::publish)
            // a reading comes every minute all the while: what is thrown away is thrown away then
            repeat(120) {
                now += 60
                p.publish(event(now))
            }
            p.start()
            runCurrent()
            for (ev in listOf(dose, chunk, key)) assertTrue(sockets[0].sent.any { it.contains(ev.id) })
            assertFalse("expired", sockets[0].sent.any { it.contains(short.id) })
            p.close()
        }

    /** An old value must never look like one of now: neither with the next reading nor with a connection that comes without one. */
    @Test fun anOldReadingOrAlertNeverGoesOutLate() =
        runTest {
            var now = 1_000L
            val p = pool { now }
            val reading = event(now)
            val alert = crypto.sign(identity, UnsignedEvent(Wire.KIND_ALERT, "low", emptyList(), now))
            p.publish(alert)
            p.publish(reading)
            runCurrent()
            now += 3_601
            p.start()
            runCurrent()
            assertTrue(sockets[0].sent.none { it.contains(reading.id) || it.contains(alert.id) })
            p.close()
        }

    /** What a relay has goes again for an hour, to the ones that were away, and no longer. */
    @Test fun whatARelayHasIsLetGoAfterAnHour() =
        runTest {
            var now = 1_000L
            val p = pool { now }
            val taken = sent(Wire.KIND_DATA, "taken", now + Wire.DAY)
            val refused = sent(Wire.KIND_DATA, "refused", now + Wire.DAY)
            p.start()
            p.publish(taken)
            p.publish(refused)
            runCurrent()
            sockets[0].onEvent(SocketEvent.Message("[\"OK\",\"${taken.id}\",true,\"\"]"))
            sockets[0].onEvent(SocketEvent.Message("[\"OK\",\"${refused.id}\",false,\"rate-limited: slow down\"]"))
            runCurrent()
            now += 600
            sockets[0].onEvent(SocketEvent.Closed("x"))
            advanceTimeBy(2_001)
            assertTrue(sockets[1].sent.any { it.contains(taken.id) })
            now += 3_601
            sockets[1].onEvent(SocketEvent.Closed("x"))
            advanceTimeBy(4_001)
            assertFalse(sockets[2].sent.any { it.contains(taken.id) })
            assertTrue(sockets[2].sent.any { it.contains(refused.id) })
            p.close()
        }

    /** #402: what a phone without internet still had to send of the glucose goes nowhere once it shows another person's. */
    @Test fun whatIsForgottenIsNotSentByALaterConnection() =
        runTest {
            val p = pool()
            val device = crypto.generate()
            val dose = crypto.sign(device, UnsignedEvent(Wire.KIND_ALERT, "dose", emptyList(), 1_000))
            val roster = crypto.sign(identity, UnsignedEvent(Wire.KIND_ALERT, "roster", emptyList(), 1_000))
            p.publish(dose)
            p.publish(roster)
            p.forget { it.pubkey == device.public.hex }
            p.start()
            runCurrent()
            assertFalse(sockets[0].sent.any { it.contains(dose.id) })
            assertTrue(sockets[0].sent.any { it.contains(roster.id) })
            p.close()
        }

    /** A connection that is still being made was handed everything already: what is forgotten meanwhile isn't sent once it opens. */
    @Test fun whatIsForgottenWhileARelayStillConnectsIsNotSent() =
        runTest {
            val p = pool()
            p.start()
            runCurrent()
            val key = sent(Wire.KIND_WRAP, "key", 100_000)
            val dose = sent(Wire.KIND_DATA, "dose", 100_000)
            p.publish(key)
            p.publish(dose)
            runCurrent()
            assertTrue(sockets.single().sent.any { it.contains(key.id) })
            p.forget { it.id == key.id }
            runCurrent()
            assertTrue(sockets.first().cancelled)
            assertEquals(2, sockets.size)
            assertTrue(sockets.last().sent.none { it.contains(key.id) })
            assertTrue(sockets.last().sent.any { it.contains(dose.id) })
            // nothing of it is there any more: the new connection is left alone, and so is one that is open
            p.forget { it.id == key.id }
            sockets.last().onEvent(SocketEvent.Message("[\"NOTICE\",\"hello\"]"))
            runCurrent()
            p.forget { it.id == dose.id }
            runCurrent()
            assertEquals(2, sockets.size)
            p.close()
        }

    @Test fun anOversizedMessageDropsTheSocketAndNothingReachesInbound() =
        runTest {
            val p = pool()
            val inbound = mutableListOf<RelayInbound>()
            backgroundScope.launch { p.inbound.collect { inbound += it } }
            p.start()
            p.subscribe("inbox", listOf(RelayFilter(kinds = listOf(Wire.KIND_WRAP))))
            runCurrent()
            val huge = "[\"EOSE\",\"" + "x".repeat(RelayPool.MAX_MESSAGE_CHARS) + "\"]"
            sockets[0].onEvent(SocketEvent.Message(huge))
            runCurrent()
            assertTrue(sockets[0].cancelled)
            val status = p.status.value.getValue("wss://a.example")
            assertFalse(status.connected)
            assertEquals(RelayPool.TOO_BIG, status.lastError)
            assertTrue(inbound.isEmpty())
            advanceTimeBy(2_001)
            assertEquals("it reconnects after the backoff like any failure", 2, sockets.size)
            p.close()
        }

    @Test fun aFloodFasterThanTheQueueDropsTheSocket() =
        runTest {
            val p = pool()
            p.start()
            runCurrent()
            // the pool's dispatcher doesn't run while we push: the queue fills and the next push trips it
            repeat(RelayPool.INBOUND_QUEUE + 1) { sockets[0].onEvent(SocketEvent.Message("[\"EOSE\",\"s$it\"]")) }
            sockets[0].onEvent(SocketEvent.Message("[\"EOSE\",\"late\"]"))
            runCurrent()
            assertTrue(sockets[0].cancelled)
            assertEquals(
                RelayPool.FLOODED,
                p.status.value
                    .getValue("wss://a.example")
                    .lastError,
            )
            p.close()
        }

    @Test fun aRelayThatAnswersThenOversendsKeepsItsGrowingBackoff() =
        runTest {
            val p = pool()
            p.start()
            runCurrent()
            val huge = "[\"EOSE\",\"" + "x".repeat(RelayPool.MAX_MESSAGE_CHARS) + "\"]"
            // 2 s, then 4 s: a normal message first (which marks the socket open) doesn't bring the 2 s back
            listOf(2_000L, 4_000L).forEachIndexed { i, wait ->
                sockets[i].onEvent(SocketEvent.Message("[\"EOSE\",\"ok\"]"))
                sockets[i].onEvent(SocketEvent.Message(huge))
                runCurrent()
                assertEquals(
                    RelayPool.TOO_BIG,
                    p.status.value
                        .getValue("wss://a.example")
                        .lastError,
                )
                advanceTimeBy(wait - 1)
                assertEquals(i + 1, sockets.size)
                advanceTimeBy(2)
                assertEquals(i + 2, sockets.size)
            }
            p.close()
        }

    @Test fun aRelayClosingAfterItsMessagesKeepsItsReason() =
        runTest {
            val p = pool()
            p.start()
            runCurrent()
            sockets[0].onEvent(SocketEvent.Message("[\"EOSE\",\"ok\"]"))
            sockets[0].onEvent(SocketEvent.Closed("going away"))
            runCurrent()
            assertEquals(
                "going away",
                p.status.value
                    .getValue("wss://a.example")
                    .lastError,
            )
            p.close()
        }

    @Test fun onlyEventsMatchingAnOpenSubscriptionReachInbound() =
        runTest {
            val p = pool()
            val inbound = mutableListOf<RelayInbound.Event>()
            backgroundScope.launch { p.inbound.collect { if (it is RelayInbound.Event) inbound += it } }
            p.start()
            p.subscribe("own", listOf(RelayFilter(kinds = listOf(Wire.KIND_DATA), authors = listOf(identity.public.hex))))
            runCurrent()
            val ours = crypto.sign(identity, UnsignedEvent(Wire.KIND_DATA, "x", listOf(listOf("d", "z")), 1_000))
            val otherKind = crypto.sign(identity, UnsignedEvent(Wire.KIND_LIVE, "x", emptyList(), 1_000))
            val stranger = crypto.sign(crypto.generate(), UnsignedEvent(Wire.KIND_DATA, "x", listOf(listOf("d", "z")), 1_000))
            sockets[0].onEvent(SocketEvent.Message("[\"EVENT\",\"own\",${otherKind.toJson()}]"))
            sockets[0].onEvent(SocketEvent.Message("[\"EVENT\",\"own\",${stranger.toJson()}]"))
            sockets[0].onEvent(SocketEvent.Message("[\"EVENT\",\"never-opened\",${ours.toJson()}]"))
            sockets[0].onEvent(SocketEvent.Message("[\"EVENT\",\"own\",${ours.toJson()}]"))
            runCurrent()
            p.close("own")
            runCurrent()
            sockets[0].onEvent(SocketEvent.Message("[\"EVENT\",\"own\",${ours.toJson()}]"))
            runCurrent()
            assertEquals(listOf(ours.id), inbound.map { it.event.id })
            p.close()
        }

    /** The longest message a relay may send, all of it one inside the other: dropped, and the next one is read. */
    @Test fun aDamagedMessageIsDroppedAndTheRelayStays() =
        onAPhonesThread {
            runTest {
                val p = pool()
                val inbound = mutableListOf<RelayInbound.Event>()
                backgroundScope.launch { p.inbound.collect { if (it is RelayInbound.Event) inbound += it } }
                p.start()
                p.subscribe("own", listOf(RelayFilter(kinds = listOf(Wire.KIND_DATA), authors = listOf(identity.public.hex))))
                runCurrent()
                val ours = crypto.sign(identity, UnsignedEvent(Wire.KIND_DATA, "x", listOf(listOf("d", "z")), 1_000))
                val room = RelayPool.MAX_MESSAGE_CHARS - "[\"EVENT\",\"own\",]".length
                for (arrays in listOf(false, true)) {
                    sockets[0].onEvent(SocketEvent.Message("[\"EVENT\",\"own\",${OutsideMessages.deep(ours, room, arrays)}]"))
                }
                sockets[0].onEvent(SocketEvent.Message("[\"EVENT\",\"own\",${ours.toJson()}]"))
                runCurrent()
                assertEquals(listOf(ours), inbound.map { it.event })
                assertFalse(sockets[0].cancelled)
                assertEquals(1, sockets.size)
                p.close()
            }
        }

    @Test fun aRelaySendingMoreEventsThanItsBudgetLosesItsSocket() =
        runTest {
            val p = pool()
            p.start()
            p.subscribe("own", listOf(RelayFilter(kinds = listOf(Wire.KIND_DATA))))
            runCurrent()
            val ev = crypto.sign(identity, UnsignedEvent(Wire.KIND_DATA, "x", listOf(listOf("d", "z")), 1_000))
            // the clock stands still: no refill
            repeat(RelayPool.EVENT_BURST) { sockets[0].onEvent(SocketEvent.Message("[\"EVENT\",\"own\",${ev.toJson()}]")) }
            runCurrent()
            assertFalse("a full start's burst is fine", sockets[0].cancelled)
            sockets[0].onEvent(SocketEvent.Message("[\"EVENT\",\"own\",${ev.toJson()}]"))
            runCurrent()
            assertTrue(sockets[0].cancelled)
            assertEquals(
                RelayPool.TOO_MANY_EVENTS,
                p.status.value
                    .getValue("wss://a.example")
                    .lastError,
            )
            p.close()
        }

    /** #315: a socket that fails while it is opened or written to is replaced; what was asked and unsent goes again. */
    @Test fun aConnectionThatFailsStartsOver() =
        runTest {
            var opened = 0
            val pool =
                RelayPool(
                    listOf("wss://a.example"),
                    { identity },
                    crypto,
                    { _, onEvent ->
                        opened++
                        if (opened == 1) error("no socket")
                        if (opened == 2) {
                            object : RelaySocket {
                                override fun send(text: String): Boolean = error("broken pipe")

                                override fun cancel() = Unit
                            }
                        } else {
                            FakeSocket(onEvent).also { sockets += it }
                        }
                    },
                    StandardTestDispatcher(testScheduler),
                    { 1_000L },
                    jitter = { 1.0 },
                )
            pool.subscribe("inbox", listOf(RelayFilter(kinds = listOf(Wire.KIND_WRAP), p = listOf(identity.public.hex))))
            pool.start()
            runCurrent()
            assertFalse(
                pool.status.value
                    .getValue("wss://a.example")
                    .connected,
            )
            advanceTimeBy(30_000)
            assertEquals(3, opened)
            assertTrue(sockets.single().sent.any { it.startsWith("[\"REQ\",\"inbox\"") })
            pool.close()
        }
}

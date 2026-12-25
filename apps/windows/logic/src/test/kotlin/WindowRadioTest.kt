// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.SystemClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.protocol.PublicKeyHex
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.Wire as Protocol
import app.mauri.sukrara.protocol.ble.BleFraming
import app.mauri.sukrara.protocol.ble.BleMessages
import app.mauri.sukrara.protocol.ble.Reassembler
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.share.FakeRelayTransport
import app.mauri.sukrara.share.OwnerFixtures.crypto
import app.mauri.sukrara.share.ble.NearbyCentralCore
import app.mauri.sukrara.share.ble.NearbyEvent
import app.mauri.sukrara.share.ble.NearbyLink
import app.mauri.sukrara.share.ble.NearbyStatus
import app.mauri.sukrara.share.ble.NearbyTransport
import app.mauri.sukrara.share.follower.FollowerEngine
import app.mauri.sukrara.share.follower.FollowerStore
import app.mauri.sukrara.share.follower.JoinResult
import app.mauri.sukrara.share.owner.OwnerNearby
import java.util.Base64
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** This side of the window's radio ([WindowRadio], [PairNearby]): the test is the window, one message at a time. */
class WindowRadioTest {
    @Volatile private var time = 1_000_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** What the radio is asked, the frames apart. */
    private val asked: MutableList<ToWindow> = CopyOnWriteArrayList()
    private val sent = ConcurrentLinkedQueue<SendFrame>()
    private val logged: MutableList<String> = CopyOnWriteArrayList()
    private val radio = WindowRadio(scope, { if (it is SendFrame) sent += it else asked += it }, { time }, { logged += it }, checkMs = 10)
    private val me = crypto.generate()

    private class Herself(
        val sid: String,
        val follower: PublicKeyHex,
    ) : OwnerNearby.Host {
        val got: MutableList<SignedEvent> = CopyOnWriteArrayList()

        override fun sid() = sid

        override fun followers() = listOf(follower)

        override fun onEvent(
            event: SignedEvent,
            peer: String,
        ) {
            got += event
        }
    }

    private val ana = Herself("aa".repeat(32), me.public)
    private val bea = Herself("bb".repeat(32), crypto.generate().public)
    private val anas = PhoneNearby("A1").apply { start(ana) }
    private val beas = PhoneNearby("B1").apply { start(bea) }
    private val fromPhone = ArrayDeque<ByteArray>()

    @After fun over() = scope.cancel()

    private fun following() = radio.create(NearbyLink.Identity(crypto.generate().public, ana.sid, me))

    private fun hears(
        phone: String,
        bytes: ByteArray,
    ) = radio.hear(Frame(phone, Base64.getEncoder().encodeToString(bytes)))

    /** [phone] connects, and all there is to say is said. */
    private fun opens(phone: PhoneNearby) {
        fromPhone.clear()
        sent.clear()
        assertTrue(phone.connects(Connection({ fromPhone += it }, {})))
        radio.hear(Nearby("open", phone.address, PhoneNearby.MTU))
        moves(phone)
    }

    private fun moves(phone: PhoneNearby) {
        while (true) {
            val here = fromPhone.removeFirstOrNull()
            if (here != null) {
                hears(phone.address, here)
            } else {
                val m = sent.poll() ?: return
                assertEquals("written to another", phone.address, m.phone)
                radio.hear(Wrote(m.phone, phone.writes(Base64.getDecoder().decode(m.frame))))
            }
        }
    }

    private fun closes(phone: PhoneNearby) {
        phone.hangUp()
        radio.hear(Nearby("closed", phone.address))
    }

    private fun until(
        what: String,
        so: () -> Boolean,
    ) {
        val end = System.nanoTime() + 5_000_000_000
        while (!so()) {
            assertTrue("not $what in 5 s; asked: $asked", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    private fun NearbyTransport.heard(): List<NearbyEvent> = CopyOnWriteArrayList<NearbyEvent>().also { all -> scope.launch { events.collect { all += it } } }

    private fun event(content: String = "x") =
        SignedEvent("1".repeat(64), crypto.generate().public.hex, 1, Protocol.KIND_LIVE, emptyList(), content, "2".repeat(128))

    @Test fun offUntilSomebodyLooks() {
        val a = following()
        val b = following()
        assertEquals(emptyList<ToWindow>(), asked)
        a.start()
        b.start()
        a.stop()
        assertEquals(listOf<ToWindow>(Radio(true)), asked)
        b.stop()
        b.start()
        assertEquals(listOf<ToWindow>(Radio(true), Radio(false)), asked)
        assertEquals(NearbyStatus.Stopped, b.status.value)
    }

    @Test fun hersIsGreetedAndTakesWhatIsSent() =
        runBlocking {
            val t = following()
            val heard = t.heard()
            t.start()
            opens(anas)
            assertEquals(NearbyStatus.Connected(1), t.status.value)
            until("known") { heard.size == 2 }
            assertEquals(NearbyEvent.Connecting("A1"), heard[0])
            assertEquals(BleMessages.Owner.Ours to "A1", (heard[1] as NearbyEvent.Info).let { it.owner to it.phone })
            // longer than one frame
            val long = event("y".repeat(2_000))
            val told = async(Dispatchers.Default) { t.send(long) }
            until("written") { sent.isNotEmpty() }
            assertFalse(told.isCompleted)
            moves(anas)
            assertTrue(told.await())
            assertEquals(listOf(long), ana.got)
            // gone in the middle of another: it isn't sent, and an answer that comes late is nobody's
            val lost = async(Dispatchers.Default) { t.send(long) }
            until("written") { sent.isNotEmpty() }
            closes(anas)
            assertFalse(lost.await())
            assertEquals(NearbyStatus.Searching, t.status.value)
            sent.clear()
            radio.hear(Wrote("A1", true))
            opens(anas)
            assertEquals(NearbyStatus.Connected(1), t.status.value)
            // whether a phone was ever found is asked of the log, which has no address
            assertEquals(listOf("looks for a phone", "a phone is connected", "the phone is gone", "a phone is connected"), logged)
        }

    /** Another person's phone is never "connected", is told nothing but the greeting, and is left. */
    @Test fun anothersPhone() =
        runBlocking {
            val t = following()
            val heard = t.heard()
            t.start()
            opens(beas)
            assertEquals(NearbyStatus.Searching, t.status.value)
            until("known") { heard.any { it is NearbyEvent.Info } }
            assertEquals(BleMessages.Owner.Other, (heard.last() as NearbyEvent.Info).owner)
            assertFalse(t.send(event()))
            t.leave("B1", 600)
            assertEquals(LeavePhone("B1", 600), asked.last())
            assertEquals(listOf("HELLO"), beas.heard)
            // what it still says counts for nothing, nor does its going, once hers is there
            opens(anas)
            hears("B1", BleFraming.frames(9, BleMessages.event(event()), PhoneNearby.MTU).first())
            radio.hear(Nearby("closed", "B1"))
            assertEquals(NearbyStatus.Connected(1), t.status.value)
            // leaving one that isn't connected touches nobody
            t.leave("C1", 600)
            assertEquals(NearbyStatus.Connected(1), t.status.value)
        }

    /** A phone is left alone as somebody else's for that search only: the next one may be for just that phone, and so is *Reconnect now*. */
    @Test fun aNewSearchLeavesNobodyAlone() {
        val t = following()
        t.start()
        opens(beas)
        t.leave("B1", 600)
        val pairing = radio.create(NearbyLink.Identity())
        pairing.start()
        assertEquals(LeavePhone("B1", 0), asked.last())
        pairing.leave("B1", 600)
        radio.again()
        assertEquals(listOf(LeavePhone("B1", 0), Radio(false), Radio(true)), asked.takeLast(3))
        // once is enough
        radio.again()
        assertEquals(listOf(LeavePhone("B1", 0), Radio(false), Radio(true), Radio(false), Radio(true)), asked.takeLast(5))
    }

    /** Half a message of one phone and half of the next one's are no message. */
    @Test fun twoPhonesNeverMix() {
        val t = following()
        val heard = t.heard()
        t.start()
        val halves = BleFraming.frames(7, BleMessages.event(event()), PhoneNearby.MTU)
        assertTrue(halves.size > 1)
        opens(beas)
        halves.dropLast(1).forEach { hears("B1", it) }
        closes(beas)
        opens(anas)
        hears("A1", halves.last())
        // an address comes back as another connection
        closes(anas)
        opens(anas)
        halves.dropLast(1).forEach { hears("B1", it) }
        hears("A1", halves.last())
        halves.forEach { hears("A1", it) }
        until("one") { heard.any { it is NearbyEvent.Event } }
        Thread.sleep(100)
        assertEquals(1, heard.count { it is NearbyEvent.Event })
    }

    /** From her yes on nothing more is taken from the connection that waited for it: the next one, over her history, brings it all. */
    @Test fun whatComesBehindHerYesIsLeftForTheNextConnection() {
        val waits = radio.create(NearbyLink.Identity(crypto.generate().public, null, me))
        val heard = waits.heard()
        waits.start()
        opens(anas)
        val (before, behind) = listOf(event("before"), event("behind").copy(id = "3".repeat(64)))
        anas.publish(before)
        moves(anas)
        until("one") { heard.any { it is NearbyEvent.Event } }
        waits.update(NearbyLink.Identity(crypto.generate().public, ana.sid, me))
        anas.publish(behind)
        moves(anas)
        waits.stop()
        val next = following()
        val now = next.heard()
        next.start()
        opensAgain()
        until("it all") { now.count { it is NearbyEvent.Event } == 1 && now.last() == NearbyEvent.Event(behind) }
        assertEquals(listOf(NearbyEvent.Event(before)), heard.filterIsInstance<NearbyEvent.Event>())
    }

    @Test fun aSilentPhoneIsGreetedThenLeft() {
        val t = following()
        t.start()
        opens(anas)
        time += NearbyCentralCore.SILENCE_HELLO_MS + 1
        until("greeted") { sent.isNotEmpty() }
        val greeting = sent.poll()
        radio.hear(Wrote("A1", true))
        assertNotNull(greeting)
        time += NearbyCentralCore.SILENCE_DROP_MS
        until("left") { asked.last() == LeavePhone("A1", 0) }
        assertEquals(NearbyStatus.Searching, t.status.value)
        opensAgain()
        assertEquals(NearbyStatus.Connected(1), t.status.value)
    }

    private fun opensAgain() {
        anas.hangUp()
        radio.hear(Nearby("closed", "A1"))
        opens(anas)
    }

    /** One whose connections fail is left alone longer each time, the window's own 3 s in it, and *Reconnect now* tries it at once. */
    @Test fun whatFailsIsTriedLessOften() {
        val t = following()
        t.start()

        fun fails() {
            radio.hear(Nearby("open", "A1", 23))
            assertEquals("A1", sent.poll().phone)
            radio.hear(Wrote("A1", false))
            radio.hear(Nearby("closed", "A1"))
            sent.clear()
        }
        repeat(3) { fails() }
        // it hung up by itself
        radio.hear(Nearby("open", "A1", 23))
        radio.hear(Nearby("closed", "A1"))
        assertEquals(listOf(0, 3, 9, 21), asked.filterIsInstance<LeavePhone>().map { it.seconds })
        sent.clear()
        asked.clear()
        radio.again()
        assertEquals(listOf(LeavePhone("A1", 0), Radio(false), Radio(true)), asked)
        opens(anas)
        asked.clear()
        closes(anas)
        assertEquals("hers: the window looks again by itself", emptyList<ToWindow>(), asked)
        t.stop()
        asked.clear()
        radio.again()
        assertEquals("nobody looks", emptyList<ToWindow>(), asked)
    }

    /** The last that began to look has the radio, and the one before gets it back; a phone is greeted anew by each. */
    @Test fun oneRadioForTwo() {
        val first = following()
        first.start()
        opens(anas)
        val second = radio.create(NearbyLink.Identity())
        val heard = second.heard()
        second.start()
        assertEquals(LeavePhone("A1", 0), asked.last())
        assertEquals(NearbyStatus.Searching, first.status.value)
        opensAgain()
        until("known") { heard.any { it is NearbyEvent.Info } }
        assertEquals(BleMessages.Owner.Unknown, (heard.last() as NearbyEvent.Info).owner)
        first.leave("A1", 600)
        assertEquals("not its phone now", LeavePhone("A1", 0), asked.last())
        second.stop()
        assertEquals(LeavePhone("A1", 0), asked.last())
        opensAgain()
        assertEquals(NearbyStatus.Connected(1), first.status.value)
        first.stop()
        assertEquals(1, asked.count { it == Radio(true) })
        assertEquals(Radio(false), asked.last())
    }

    @Test fun whyThereIsNone() {
        val t = following()
        t.start()
        opens(anas)
        for ((word, status) in
            listOf(
                "off" to NearbyStatus.BluetoothOff, "refused" to NearbyStatus.NeedsPermission, "missing" to NearbyStatus.Unsupported,
                "searching" to NearbyStatus.Searching,
            )) {
            radio.hear(Nearby(word))
            assertEquals(status, t.status.value)
        }
        radio.hear(Nearby("off"))
        val another = following().also { it.start() }
        assertEquals(NearbyStatus.BluetoothOff, another.status.value)
    }

    /** Nothing a phone or the window says ends anything. */
    @Test fun rubbish() {
        val t = following()
        for (m in listOf(Nearby("open", "A1", 185), Frame("A1", "AAEAAAABbWFkZSB1cA=="), Wrote("A1", true), Nearby("closed", "A1"))) radio.hear(m)
        assertEquals("nobody looks", emptyList<ToWindow>(), asked + sent)
        t.start()
        radio.hear(Nearby("closed"))
        radio.hear(Nearby("open"))
        radio.hear(Nearby("dancing"))
        opens(anas)
        radio.hear(Frame("A1", "%%%"))
        radio.hear(Frame("A1", ""))
        radio.hear(Wrote("A1", true))
        assertEquals(NearbyStatus.Connected(1), t.status.value)
        opensAgain()
        assertEquals(NearbyStatus.Connected(1), t.status.value)
    }

    // region Pair nearby

    private val relay = FakeRelayTransport()
    private val engine by lazy {
        FollowerEngine(
            crypto,
            FollowerStore(InMemorySecureStore(), crypto),
            { _, _ -> relay },
            InMemoryReadingsRepository(),
            InMemoryTreatmentsRepository(),
            SystemClock,
            Dispatchers.Default,
            nearbyTransports = radio,
        )
    }

    /** The phone at [address] is read, whose Sukrara of version [v] offers *Pair nearby* as [name]; null = it doesn't. */
    private fun reads(
        address: String,
        name: String?,
        v: Int = Protocol.V,
    ) {
        val left = asked.count { it is LeavePhone }
        val rx = Reassembler(System::currentTimeMillis)
        radio.hear(Nearby("open", address, 517))
        val hello = rx.add(Base64.getDecoder().decode(sent.poll()!!.frame))!!
        radio.hear(Wrote(address, true))
        val now = System.currentTimeMillis() / 1_000
        val offer = name?.let { BleMessages.Pairing(keys.getValue(it), emptyList(), "token-of-$it".padEnd(20, '-'), now + 300, Profile(it, null), "c".repeat(64)) }
        val info = BleMessages.info("cc".repeat(32), BleMessages.parseHello(BleMessages.parse(hello)!!.body)!!.nonce, offer, now).decodeToString()
        BleFraming.frames(1, info.replaceFirst("\"v\":${Protocol.V}", "\"v\":$v").encodeToByteArray(), 517).forEach { hears(address, it) }
        // it is left at once, for the next one
        until("left") { asked.count { it is LeavePhone } > left }
        assertEquals(LeavePhone(address, 5), asked.last())
        radio.hear(Nearby("closed", address))
    }

    private val keys = listOf("Ana", "Bea").associateWith { crypto.generate().public }

    @Test fun whoOffersToBeFollowed() =
        runBlocking {
            val pairs = PairNearby({ engine }, flowOf(true))
            pairs.start(scope)

            suspend fun now() = pairs.offers.first()
            Thread.sleep(200)
            assertEquals("nobody asked for it", emptyList<ToWindow>(), asked)
            pairs.search(true)
            until("looked for") { asked == listOf<ToWindow>(Radio(true)) }
            reads("A1", "Ana")
            reads("B1", "Bea")
            until("two") { runBlocking { now().size == 2 } }
            // each at its place, whoever is read again
            reads("A1", "Ana")
            Thread.sleep(100)
            assertEquals(listOf("Ana" to null, "Bea" to null), now().map { it.name to it.update })
            val (ana, bea) = now().map { it.id }
            assertFalse("the token stays here", "token" in ana)
            // she closes it, and Bea's Sukrara is another version now
            reads("A1", null)
            reads("B1", "Bea", v = Protocol.V + 1)
            until("newer") { runBlocking { now().map { it.name to it.update } == listOf("Bea" to "this") } }
            assertEquals(JoinResult.UpdateToJoin, engine.joinNearby(pairs.offer(now().single().id)!!, null))
            reads("B1", "Bea", v = Protocol.V - 1)
            until("older") { runBlocking { now().singleOrNull()?.update == "wearer" } }
            assertEquals(JoinResult.InviterUpdates, engine.joinNearby(pairs.offer(now().single().id)!!, null))
            // the page goes as the person asks: what was on it is still known
            pairs.search(false)
            until("over") { asked.last() == Radio(false) && runBlocking { now().isEmpty() } }
            assertNotNull(pairs.offer(bea))
            assertEquals(JoinResult.Joined, engine.joinNearby(pairs.offer(ana)!!, Profile("A PC", null)))
        }

    // endregion
}

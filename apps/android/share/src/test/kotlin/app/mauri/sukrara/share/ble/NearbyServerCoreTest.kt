// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.ble

import app.mauri.sukrara.protocol.PublicKeyHex
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.ble.BleFraming
import app.mauri.sukrara.protocol.ble.BleMessages
import app.mauri.sukrara.protocol.ble.HelloProof
import app.mauri.sukrara.protocol.ble.Reassembler
import app.mauri.sukrara.protocol.testing.OutsideMessages
import app.mauri.sukrara.protocol.testing.OutsideMessages.onAPhonesThread
import app.mauri.sukrara.share.OwnerFixtures.crypto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wearer's side of the Bluetooth link (fake GATT: frames shuttled between [NearbyServerCore] and a follower's
 * [NearbyLink]): INFO + backlog, the identity proof, pushes ahead of the backlog, and the B§8 limits.
 */
class NearbyServerCoreTest {
    private var nowMs = 1_792_000_000_000L
    private val sid = "74767bf125c92e2efb705d29cb173f5bafda20bce46bf81e1a0a603e854c913a"
    private val identity = crypto.generate().public
    private val mom = crypto.generate()
    private var followers = listOf(mom.public)
    private var pairing: BleMessages.Pairing? = null
    private val core =
        NearbyServerCore(
            crypto,
            object : NearbyServerCore.Host {
                override fun sid() = sid

                override fun followers(): Collection<PublicKeyHex> = followers

                override fun pairing() = pairing
            },
        ) { nowMs }
    private val nowS get() = nowMs / 1000

    /** A follower device: its link, and the messages it received, in order. */
    private inner class Device(val id: String, follower: Boolean = true, val mtu: Int = 185) {
        val link = NearbyLink(NearbyLink.Identity(identity, sid.takeIf { follower }, mom.takeIf { follower }), crypto) { nowMs }
        private val rx = Reassembler { nowMs }
        val received = mutableListOf<BleMessages.Message>()
        val later = mutableListOf<NearbyServerCore.Effect.HelloLater>()
        val disconnected = mutableListOf<String>()

        fun connect(nonce: String = NearbyLink.nonce()) {
            core.connected(id)
            core.mtu(id, mtu)
            serve(core.subscribed(id, true))
            write(link.connected(mtu, nonce))
        }

        fun write(effects: List<NearbyLink.Effect>) {
            var pending = effects
            while (true) {
                val w = pending.filterIsInstance<NearbyLink.Effect.Write>().firstOrNull() ?: return
                val (ok, out) = core.write(id, w.frame, toRx = true, prepared = false, offset = 0)
                serve(out)
                pending = link.wrote(ok)
            }
        }

        /** The stack sends every notification at once. */
        fun serve(effects: List<NearbyServerCore.Effect>) {
            for (e in effects) {
                when (e) {
                    is NearbyServerCore.Effect.Notify -> {
                        rx.add(e.frame)?.let { received += BleMessages.parse(it)!! }
                        link.received(e.frame)
                        serve(core.notificationSent(e.peer))
                    }

                    is NearbyServerCore.Effect.HelloLater -> {
                        later += e
                    }

                    is NearbyServerCore.Effect.Disconnect -> {
                        disconnected += e.peer
                    }

                    is NearbyServerCore.Effect.Incoming, is NearbyServerCore.Effect.Version -> {
                        Unit
                    }
                }
            }
        }

        fun events() = received.filter { it.type == "EVENT" }.map { SignedEvent.parse(it.body.toString())!! }
    }

    private fun event(
        kind: Int,
        tags: List<List<String>> = emptyList(),
        expires: Long = nowS + Wire.HOUR,
        n: Int = 0,
        at: Long = nowS,
    ) =
        SignedEvent(
            id = "%064x".format(kind * 1000 + n + tags.hashCode().toLong().and(0xffff)),
            pubkey = identity.hex,
            createdAt = at,
            kind = kind,
            tags = tags + listOf(listOf("expiration", expires.toString())),
            content = "c".repeat(200),
            sig = "0".repeat(128),
        )

    private fun data(d: String, c: String? = null, expires: Long = nowS + Wire.DAY, at: Long = nowS) =
        event(Wire.KIND_DATA, listOfNotNull(listOf("d", d), c?.let { listOf("c", it) }), expires, at = at)

    /** The hour [ago] hours ago, as the wearer's phone stamps it. */
    private fun hour(ago: Long, expires: Long = nowS + Wire.DAY) =
        data(Wire.chunkD(sid, Wire.hourOf(nowS) - ago * Wire.HOUR), Wire.glucoseC(sid), expires, nowS - ago)

    @Test fun helloGetsInfoThenTheBacklogInOrderWithoutExpiredEvents() {
        val (now, before, first) = listOf(hour(0), hour(1), hour(2))
        val roster = data(Wire.rosterD(sid))
        val settings = data(Wire.settingsD(sid))
        val alert = event(Wire.KIND_ALERT)
        val treatment = data(Wire.treatmentD(sid, "t1"), c = Wire.treatmentsC(sid))
        val live = event(Wire.KIND_LIVE)
        val wrap = event(Wire.KIND_WRAP)
        // as after a start: the day's hours at once, the newest first, then the one of now as it goes on
        listOf(before, first, now, live, settings, alert, treatment, wrap, roster, hour(3, expires = nowS - 1)).forEach { core.publish(it) }

        val mac = Device("mac")
        mac.connect()
        assertEquals("INFO", mac.received.first().type)
        assertTrue(mac.link.verified)
        assertEquals(listOf(roster, settings, alert, treatment, live, now, before, first, wrap), mac.events())
    }

    /** Somebody was removed before their phone came near: what waited for them stays here, the rest is there. */
    @Test fun whatIsForgottenIsInNoBacklog() {
        val key = event(Wire.KIND_WRAP, listOf(listOf("p", mom.public.hex)))
        val ended = event(Wire.KIND_WRAP, listOf(listOf("p", mom.public.hex)), n = 1)
        val chunk = data(Wire.chunkD(sid, 0))
        val treatment = data(Wire.treatmentD(sid, "t1"), c = Wire.treatmentsC(sid))
        listOf(key, chunk, treatment, event(Wire.KIND_LIVE)).forEach { core.publish(it) }
        core.forgetEvents { it.kind == Wire.KIND_WRAP || it.kind == Wire.KIND_LIVE || it.id == treatment.id }
        core.publish(ended)

        val mac = Device("mac")
        mac.connect()
        assertEquals(listOf(chunk, ended), mac.events())
    }

    @Test fun theIdentityProofNamesTheLinkOnlyForAnActiveFollowerAndNoReplay() {
        val phone = Device("a")
        phone.connect(nonce = "0a0b")
        assertEquals(listOf(NearbyServerCore.Named(mom.public.hex, "phone", nowMs)), core.named())

        // someone replaying that HELLO (same nonce, same proof) from another address isn't named
        val replay = HelloProof.sign(crypto, mom, sid, "0a0b", "phone")
        core.connected("b")
        core.subscribed("b", true)
        BleFraming.frames(1, BleMessages.hello("0a0b", replay), 185).forEach { core.write("b", it, true, false, 0) }
        assertEquals(1, core.named().size)

        // a device that isn't a follower (or was removed) stays unnamed
        followers = emptyList()
        Device("c").connect()
        assertEquals(1, core.named().size)
        assertEquals(listOf(NearbyServerCore.Effect.Disconnect("a")), core.forget(mom.public.hex))
        assertTrue(core.named().isEmpty())
    }

    /** docs/48: a named follower's HELLO says its version (its row says another one); an unnamed one says nothing. */
    @Test fun aNamedHelloSaysItsVersion() {
        fun hello(peer: String, v: Int, proof: Boolean): List<NearbyServerCore.Effect> {
            core.connected(peer)
            core.subscribed(peer, true)
            val nonce = "0c0${peer.length}"
            val id = if (proof) HelloProof.sign(crypto, mom, sid, nonce, "phone") else null
            val frame =
                BleMessages
                    .hello(nonce, id)
                    .decodeToString()
                    .replace("\"v\":${Wire.V}", "\"v\":$v")
                    .toByteArray()
            return BleFraming.frames(1, frame, 185).flatMap { core.write(peer, it, true, false, 0).second }
        }
        assertEquals(
            listOf(NearbyServerCore.Effect.Version(mom.public.hex, Wire.V + 1L)),
            hello("a", Wire.V + 1, proof = true).filterIsInstance<NearbyServerCore.Effect.Version>(),
        )
        assertTrue(hello("bb", Wire.V + 1, proof = false).none { it is NearbyServerCore.Effect.Version })
    }

    @Test fun liveAndAlertPushesGoAheadOfALongBacklog() {
        repeat(30) { core.publish(data(Wire.chunkD(sid, it * 3600L))) }
        val slow = Device("slow", mtu = 23)
        core.connected("slow")
        core.subscribed("slow", true)
        // the HELLO arrives; the stack is slow: take only the first notification
        val hello =
            slow.link
                .connected(23, "aa")
                .filterIsInstance<NearbyLink.Effect.Write>()
                .single()
        var pending = hello
        var out = core.write("slow", pending.frame, true, false, 0)
        while (out.second.none { it is NearbyServerCore.Effect.Notify }) {
            pending =
                slow.link
                    .wrote(true)
                    .filterIsInstance<NearbyLink.Effect.Write>()
                    .single()
            out = core.write("slow", pending.frame, true, false, 0)
        }
        val live = event(Wire.KIND_LIVE, n = 1)
        core.publish(live)
        // drain: the live event completes before the 30 chunks do
        val rx = Reassembler { nowMs }
        val order = mutableListOf<String>()
        var effects = out.second
        while (true) {
            val n = effects.filterIsInstance<NearbyServerCore.Effect.Notify>().firstOrNull() ?: break
            rx.add(n.frame)?.let { m ->
                BleMessages.parse(m)!!.let {
                    order +=
                        if (it.type == "EVENT") SignedEvent.parse(it.body.toString())!!.kind.toString() else it.type
                }
            }
            effects = core.notificationSent("slow")
        }
        assertEquals("INFO", order.first())
        assertTrue(order.indexOf(Wire.KIND_LIVE.toString()) < order.lastIndexOf(Wire.KIND_DATA.toString()))
    }

    @Test fun pairNearbyIsOfferedInInfoOnlyWhileOpen() {
        val finder = Device("finder", follower = false)
        finder.connect()
        val closed = finder.received.first { it.type == "INFO" }.body as kotlinx.serialization.json.JsonObject
        assertEquals(null, BleMessages.pairing(closed, nowS))

        pairing = BleMessages.Pairing(identity, listOf("wss://relay.example"), "AAAAAAAAAAAAAAAAAAAAAA", nowS + 600, null, "c".repeat(64))
        val other = Device("other", follower = false)
        other.connect()
        val open = other.received.first { it.type == "INFO" }.body as kotlinx.serialization.json.JsonObject
        assertEquals(pairing, BleMessages.pairing(open, nowS))
    }

    @Test fun aSecondHelloWithinFiveSecondsIsAnsweredWhenDue() {
        val d = Device("a")
        d.connect()
        val before = d.received.size
        d.write(d.link.hello("bb"))
        assertEquals(before, d.received.size)
        assertEquals(NearbyServerCore.BACKLOG_GAP_MS, d.later.single().delayMs)
        nowMs += NearbyServerCore.BACKLOG_GAP_MS
        d.serve(core.helloDue("a"))
        assertEquals("INFO", d.received[before].type)
    }

    @Test fun malformedFramesAndTooManyCentralsAreRefused() {
        core.connected("x")
        assertEquals(false to listOf(NearbyServerCore.Effect.Disconnect("x")), core.write("x", byteArrayOf(0, 1, 0), true, false, 0))
        assertFalse(core.write("x", BleFraming.frames(1, "[]".toByteArray(), 23).single(), false, false, 0).first)
        assertFalse(core.write("x", BleFraming.frames(1, "[]".toByteArray(), 23).single(), true, false, offset = 3).first)

        repeat(NearbyServerCore.MAX_CENTRALS) { core.connected("p$it") }
        assertEquals(listOf(NearbyServerCore.Effect.Disconnect("p8")), core.connected("p8"))
    }

    /**
     * The longest message a phone nobody knows yet may write within its minute's bytes, all of it one inside the other:
     * dropped, that phone stays connected and its next event is read.
     */
    @Test fun aDamagedMessageFromAnyPhoneIsDroppedAndTheNextIsRead() {
        core.connected("a", mtu = 517)
        core.subscribed("a", true)
        val ev = event(Wire.KIND_WRAP)
        onAPhonesThread {
            for (arrays in listOf(false, true)) {
                val damaged = "[\"EVENT\",${OutsideMessages.deep(ev, LONGEST_WRITTEN, arrays)}]".toByteArray()
                for (f in BleFraming.frames(1, damaged, 517)) {
                    assertEquals(true to emptyList<NearbyServerCore.Effect>(), core.write("a", f, true, false, 0))
                }
                nowMs += 60_000
            }
            val next = BleFraming.frames(2, BleMessages.event(ev), 517).flatMap { core.write("a", it, true, false, 0).second }
            assertEquals(listOf(NearbyServerCore.Effect.Incoming(ev, "a")), next)
        }
    }

    @Test fun eventsFromACentralGoToTheEngineAndForwardSkipsTheSender() {
        val a = Device("a")
        val b = Device("b")
        a.connect()
        b.connect()
        val ev = event(Wire.KIND_DATA, listOf(listOf("d", "x")))
        val frames = BleFraming.frames(5, BleMessages.event(ev), 185)
        val incoming = frames.flatMap { core.write("a", it, true, false, 0).second }
        assertEquals(listOf(NearbyServerCore.Effect.Incoming(ev, "a")), incoming)
        val aBefore = a.events().size
        val forwarded = core.forward(ev, except = "a")
        b.serve(forwarded)
        assertEquals(ev, b.events().last())
        assertEquals(aBefore, a.events().size)
        assertTrue(forwarded.none { it is NearbyServerCore.Effect.Notify && it.peer == "a" })
    }

    private companion object {
        /** About all that fits the 256 KiB a minute the wearer's phone takes from one, each frame's header with it. */
        const val LONGEST_WRITTEN = 255 * 1024 - 4096
    }
}

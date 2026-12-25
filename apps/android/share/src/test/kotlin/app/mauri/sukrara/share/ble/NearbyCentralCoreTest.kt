// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.ble

import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.ble.BleFraming
import app.mauri.sukrara.protocol.ble.BleMessages
import app.mauri.sukrara.protocol.ble.Reassembler
import app.mauri.sukrara.share.OwnerFixtures.crypto
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the follower's side does over any radio, with one that only notes what it is asked. */
class NearbyCentralCoreTest {
    private val sid = "74767bf125c92e2efb705d29cb173f5bafda20bce46bf81e1a0a603e854c913a"
    private var time = 1_000_000L
    private val rx = Reassembler { time }

    private inner class FakeRadio : NearbyCentralCore.Radio {
        override var phone: String? = null
        val core: NearbyCentralCore =
            NearbyCentralCore(NearbyLink.Identity(crypto.generate().public, sid, crypto.generate()), crypto, this)
        val nonces = mutableListOf<String>()
        val written = mutableListOf<ByteArray>()
        var reconnects = 0

        override fun now() = time

        override fun post(block: () -> Unit) = true.also { block() }

        override fun write(frame: ByteArray) {
            written += frame
            val message = rx.add(frame)?.let(BleMessages::parse) ?: return
            if (message.type == "HELLO") nonces += BleMessages.parseHello(message.body)!!.nonce
        }

        override fun reconnect() {
            reconnects++
            phone = null
            core.gone()
            core.searching()
        }

        /** Connected and greeted. */
        fun connects() {
            phone = "ana"
            core.connecting("ana")
            core.connected(MTU)
            core.wrote(true)
        }

        fun proves(stream: String = sid) {
            val info = BleMessages.info(stream, nonces.last(), null, 0)
            core.received(BleFraming.frames(1, info, MTU).single())
        }
    }

    private val radio = FakeRadio()
    private val core = radio.core

    @Test fun connectedOnlyOnceThePhoneProvedItIsTheirs() =
        runTest {
            radio.connects()
            assertEquals(NearbyEvent.Connecting("ana"), core.events.first())
            assertFalse("written to a phone nobody knows", core.send(event()))
            radio.proves("another")
            assertEquals(NearbyEvent.Info(BleMessages.Owner.Other, "ana"), core.events.first())
            assertEquals(NearbyStatus.Stopped, core.status.value)
            radio.proves()
            assertEquals(NearbyStatus.Connected(1), core.status.value)
            val sent = async { core.send(event()) }
            runCurrent()
            assertFalse(sent.isCompleted)
            core.wrote(true)
            assertTrue(sent.await())
        }

    @Test fun aSilenceIsGreetedAgainThenLeft() {
        radio.connects()
        pass(NearbyCentralCore.SILENCE_HELLO_MS)
        assertEquals(1, radio.nonces.size)
        pass(1)
        assertEquals(2, radio.nonces.size)
        core.wrote(true)
        pass(NearbyCentralCore.SILENCE_DROP_MS - NearbyCentralCore.SILENCE_HELLO_MS - 1)
        assertEquals("greeted once", 2, radio.nonces.size)
        assertEquals(0, radio.reconnects)
        pass(1)
        assertEquals(1, radio.reconnects)
        pass(NearbyCentralCore.SILENCE_DROP_MS)
        assertEquals("nobody is connected", 1, radio.reconnects)
    }

    @Test fun aPhoneThatSpeaksIsNotSilent() {
        radio.connects()
        repeat(5) {
            pass(NearbyCentralCore.SILENCE_HELLO_MS - 1)
            radio.proves()
        }
        assertEquals(1, radio.nonces.size)
        assertEquals(0, radio.reconnects)
    }

    @Test fun aWriteThatFailsEndsTheConnectionAndWhatWasQueued() =
        runTest {
            radio.connects()
            radio.proves()
            val sent = async { core.send(event()) }
            runCurrent()
            core.wrote(false)
            assertFalse(sent.await())
            assertEquals(1, radio.reconnects)
            assertEquals(NearbyStatus.Searching, core.status.value)
        }

    @Test fun theWaitDoublesUpToAMinuteAndStartsOverOnceItIsTheirs() {
        assertEquals(listOf(3L, 6L, 12L, 24L, 48L, 60L, 60L), List(7) { core.failed() / 1_000 })
        radio.connects()
        radio.proves()
        assertEquals(3_000L, core.failed())
    }

    @Test fun aNewKeyGreetsAgain() {
        core.update(NearbyLink.Identity())
        assertTrue("nobody is connected", radio.written.isEmpty())
        radio.connects()
        core.update(NearbyLink.Identity())
        assertEquals("the same key", 1, radio.nonces.size)
        core.update(NearbyLink.Identity(crypto.generate().public))
        assertEquals(2, radio.nonces.size)
    }

    @Test fun nothingWaitsOnceItStopped() =
        runTest {
            radio.connects()
            radio.proves()
            val sent = async { core.send(event()) }
            runCurrent()
            core.stop()
            assertFalse(sent.await())
            assertFalse(core.send(event()))
            assertEquals(NearbyStatus.Stopped, core.status.value)
        }

    private fun pass(ms: Long) {
        time += ms
        core.check()
    }

    private fun event() =
        SignedEvent(
            id = "1".repeat(64),
            pubkey = crypto.generate().public.hex,
            createdAt = 1,
            kind = 21078,
            tags = emptyList(),
            content = "x",
            sig = "2".repeat(128),
        )

    private companion object {
        const val MTU = 517
    }
}

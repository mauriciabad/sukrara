// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.protocol.KeyPair
import app.mauri.sukrara.protocol.NostrCrypto
import app.mauri.sukrara.protocol.PublicKeyHex
import app.mauri.sukrara.protocol.SecretKey
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.UnsignedEvent
import app.mauri.sukrara.protocol.Unwrapped
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.ble.BleFraming
import app.mauri.sukrara.share.owner.OwnerNearby
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.concurrent.Volatile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What iOS does otherwise than Android, on a made-up radio: a queue that fills up, and links that can't be ended from here. */
class SwiftNearbyTest {
    private class Air : Radio {
        var events: RadioEvents? = null
        var room = Int.MAX_VALUE
        val sent = mutableListOf<Pair<String, ByteArray>>()

        override fun open(events: RadioEvents) {
            this.events = events
            events.state(RadioState.On)
        }

        override fun close() {
            events = null
        }

        override fun send(frame: ByteArray, to: String): Boolean {
            if (room == 0) return false
            room--
            sent += to to frame
            return true
        }
    }

    private object NoCrypto : NostrCrypto {
        override fun generate(): KeyPair = error("not here")

        override fun keyPair(secret: SecretKey): KeyPair? = null

        override fun sign(signer: KeyPair, event: UnsignedEvent): SignedEvent = error("not here")

        override fun verify(event: SignedEvent) = false

        override fun encrypt(sender: SecretKey, recipient: PublicKeyHex, plaintext: String): String = error("not here")

        override fun decrypt(recipient: SecretKey, sender: PublicKeyHex, payload: String): String? = null

        override fun giftWrap(
            sender: KeyPair,
            recipient: PublicKeyHex,
            rumorKind: Int,
            rumorContent: String,
            rumorCreatedAt: Long,
            expiration: Long,
        ): SignedEvent = error("not here")

        override fun unwrap(recipient: SecretKey, wrap: SignedEvent): Unwrapped? = null

        override fun nsec(secret: SecretKey): String = error("not here")

        override fun parseNsec(nsec: String): SecretKey? = null

        override fun npub(key: PublicKeyHex): String = error("not here")

        override fun ncryptsec(secret: SecretKey, password: String, logN: Int, keySecurity: Int): String = error("not here")

        override fun parseNcryptsec(ncryptsec: String, password: String): SecretKey? = null
    }

    private class Host : OwnerNearby.Host {
        @Volatile var isWanted = true

        override fun sid() = "ab".repeat(32)

        override fun followers(): Collection<PublicKeyHex> = emptyList()

        override fun wanted() = isWanted

        override fun onEvent(event: SignedEvent, peer: String) = Unit
    }

    private val air = Air()
    private val host = Host()
    private val isOn = MutableStateFlow(true)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var now = 0L
    private val nearby = SwiftNearby(NoCrypto, air, isOn, { true }, scope) { now }

    private fun event(content: String) = SignedEvent(content, "device", 1_000, Wire.KIND_LIVE, emptyList(), content, "")

    private fun test(what: suspend () -> Unit) =
        runBlocking {
            nearby.start(host)
            until { nearby.standing.value == NearbyStanding.On }
            try {
                what()
            } finally {
                scope.cancel()
            }
        }

    private suspend fun until(what: () -> Boolean) = withTimeout(5_000) { while (!what()) delay(5) }

    private suspend fun write(device: String, vararg parts: WritePart): Boolean {
        var answer: Boolean? = null
        air.events!!.wrote(device, 182, parts.toList()) { answer = it }
        until { answer != null }
        return answer!!
    }

    private val hello = BleFraming.frames(1, """["HELLO",{"v":5,"nonce":"00112233445566778899aabbccddeeff"}]""".encodeToByteArray(), 185).single()

    @Test fun aFullQueueLosesNothingAndKeepsTheOrder() =
        test {
            air.events!!.listens("a", 182)
            air.room = 1
            nearby.publish(event("one".repeat(100)))
            until { air.sent.size == 1 }
            nearby.publish(event("two"))
            delay(50)
            assertEquals(1, air.sent.size)
            air.room = Int.MAX_VALUE
            air.events!!.ready()
            until { air.sent.any { (_, f) -> BleFraming.header(f)!!.msgId == 2 } }
            val order = air.sent.map { (_, f) -> BleFraming.header(f)!!.let { it.msgId to it.idx } }
            assertEquals(order.distinct().sortedWith(compareBy({ it.first }, { it.second })), order)
        }

    @Test fun aDeviceThatBreaksTheRulesIsRefusedUntilItConnectsAgain() =
        test {
            air.events!!.listens("a", 182)
            assertFalse(write("a", WritePart(0, byteArrayOf(1))))
            // iOS can't end the link: nothing more goes either way
            assertFalse(write("a", WritePart(0, hello)))
            nearby.publish(event("one"))
            delay(50)
            assertEquals(0, air.sent.size)
            air.events!!.left("a")
            air.events!!.listens("a", 182)
            nearby.publish(event("two"))
            until { air.sent.isNotEmpty() }
        }

    @Test fun aLongWriteIsOneFrame() =
        test {
            air.events!!.listens("a", 182)
            assertTrue(write("a", WritePart(0, hello.copyOfRange(0, 20)), WritePart(20, hello.copyOfRange(20, hello.size))))
            // the INFO
            until { air.sent.isNotEmpty() }
            assertFalse(write("a", WritePart(0, hello.copyOfRange(0, 20)), WritePart(30, hello.copyOfRange(30, hello.size))))
        }

    /** iOS never says that one is gone that didn't listen. */
    @Test fun thoseWhoOnlyWriteDontKeepOthersOut() =
        test {
            for (n in 1..8) assertTrue(write("silent $n", WritePart(0, hello)))
            assertFalse(write("ninth", WritePart(0, hello)))
            now += 61_000
            assertTrue(write("tenth", WritePart(0, hello)))
        }

    @Test fun offNothingIsOpen() =
        test {
            isOn.value = false
            until { nearby.standing.value == NearbyStanding.Off }
            assertEquals(null, air.events)
            isOn.value = true
            until { air.events != null }
            host.isWanted = false
            nearby.refresh()
            until { air.events == null }
        }
}

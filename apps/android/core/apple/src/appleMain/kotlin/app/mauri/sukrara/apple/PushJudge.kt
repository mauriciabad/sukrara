// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(NativeRuntimeApi::class)

package app.mauri.sukrara.apple

import app.mauri.sukrara.alerts.AlertEffect
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertMachine
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertRole
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.protocol.KeyPair
import app.mauri.sukrara.protocol.NostrCrypto
import app.mauri.sukrara.protocol.PublicKeyHex
import app.mauri.sukrara.protocol.SecretKey
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.UnsignedEvent
import app.mauri.sukrara.protocol.Unwrapped
import app.mauri.sukrara.protocol.follow.FollowResult
import app.mauri.sukrara.protocol.follow.FollowerState
import app.mauri.sukrara.protocol.follow.Item
import app.mauri.sukrara.protocol.follow.StreamFollower
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi

/** What the Swift side implements over NostrSDK: only the reading half, in plain strings. */
interface OpeningCrypto {
    fun verify(eventJson: String): Boolean

    fun decrypt(
        secret: String,
        sender: String,
        payload: String,
    ): String?

    /** `[sender, kind, content, createdAt]` or null. */
    fun unwrap(
        secret: String,
        wrapJson: String,
    ): List<String>?

    /** The hex key of an nsec, or null. */
    fun secretOf(nsec: String): String?

    fun publicOf(secret: String): String?
}

private class Opening(private val c: OpeningCrypto) : NostrCrypto {
    override fun verify(event: SignedEvent) = c.verify(event.toJson())

    override fun decrypt(recipient: SecretKey, sender: PublicKeyHex, payload: String) = c.decrypt(recipient.revealHex(), sender.hex, payload)

    override fun unwrap(recipient: SecretKey, wrap: SignedEvent) =
        c.unwrap(recipient.revealHex(), wrap.toJson())?.let { (from, kind, content, at) -> Unwrapped(PublicKeyHex(from), kind.toInt(), content, at.toLong()) }

    private fun no(): Nothing = error("an extension only opens")

    override fun generate(): KeyPair = no()

    override fun keyPair(secret: SecretKey): KeyPair? = c.publicOf(secret.revealHex())?.let { KeyPair(secret, PublicKeyHex(it)) }

    override fun sign(signer: KeyPair, event: UnsignedEvent): SignedEvent = no()

    override fun encrypt(sender: SecretKey, recipient: PublicKeyHex, plaintext: String): String = no()

    override fun giftWrap(sender: KeyPair, recipient: PublicKeyHex, rumorKind: Int, rumorContent: String, rumorCreatedAt: Long, expiration: Long): SignedEvent = no()

    override fun nsec(secret: SecretKey): String = no()

    override fun parseNsec(nsec: String): SecretKey? = c.secretOf(nsec)?.let(SecretKey::ofHex)

    override fun npub(key: PublicKeyHex): String = no()

    override fun ncryptsec(secret: SecretKey, password: String, logN: Int, keySecurity: Int): String = no()

    override fun parseNcryptsec(ncryptsec: String, password: String): SecretKey? = no()
}

/** The notification extension's work: open a pushed event, let the rules judge its reading. */
class PushJudge(
    crypto: OpeningCrypto,
    followerSecret: String,
    followerPublic: String,
    identity: String,
) {
    private val follower =
        StreamFollower(Opening(crypto), FollowerState(KeyPair(SecretKey.ofHex(followerSecret)!!, PublicKeyHex(followerPublic)), PublicKeyHex(identity)))
    private val machine = AlertMachine(AlertRole.FOLLOWER_OWN, AlertSettings())
    private val mgdl = MutableStateFlow(0)

    /** The newest value opened. */
    val newest: StateFlow<Int> = mgdl

    /** The verdict of one event, as the fixtures write it. */
    fun open(
        eventJson: String,
        now: Long,
    ): String {
        val r = follower.onEvent(SignedEvent.parse(eventJson) ?: return "not an event", now)
        ((r as? FollowResult.Accepted)?.item as? Item.Live)?.live?.reading?.let { mgdl.value = it.sgv }
        return r.code
    }

    /** What the alert rules do with a reading. */
    @Throws(IllegalArgumentException::class)
    fun judge(
        mgdl: Int,
        rate: Double?,
        now: Long,
    ): List<AlertEffect> {
        require(mgdl > 0) { "not a glucose value" }
        return machine.handle(AlertInput.Reading(AlertReading(now, mgdl, rate)), now)
    }

    /** The same, as the kinds that ring: for a framework that shows Swift nothing of the engine. */
    fun rings(
        mgdl: Int,
        rate: Double?,
        now: Long,
    ): List<String> = judge(mgdl, rate, now).filterIsInstance<AlertEffect.Fire>().map { it.firing.kind.wire }

    suspend fun judgeLater(
        mgdl: Int,
        now: Long,
    ): List<AlertEffect> {
        delay(10)
        return judge(mgdl, null, now)
    }
}

/** What an extension sets first and does when it is done. */
object Memory {
    fun small(heapBytes: Long) {
        GC.autotune = false
        GC.targetHeapBytes = heapBytes
    }

    fun collect() = GC.collect()
}

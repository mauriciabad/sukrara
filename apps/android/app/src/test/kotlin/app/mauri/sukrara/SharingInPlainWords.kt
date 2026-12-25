// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.GlucoseHub
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.core.testing.InMemorySecureStore
import app.mauri.sukrara.protocol.KeyPair
import app.mauri.sukrara.protocol.NostrCrypto
import app.mauri.sukrara.protocol.PublicKeyHex
import app.mauri.sukrara.protocol.SecretKey
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.UnsignedEvent
import app.mauri.sukrara.protocol.Unwrapped
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.event.ReadingsCodec
import app.mauri.sukrara.protocol.event.TreatmentCodec
import app.mauri.sukrara.share.owner.EpochKey
import app.mauri.sukrara.share.owner.FollowerRecord
import app.mauri.sukrara.share.owner.OwnerEngine
import app.mauri.sukrara.share.owner.OwnerIdentityStore
import app.mauri.sukrara.share.owner.OwnerState
import app.mauri.sukrara.share.owner.SeenWraps
import app.mauri.sukrara.share.owner.usecase.OwnerContext
import app.mauri.sukrara.share.owner.usecase.RandomBytes
import app.mauri.sukrara.share.transport.FetchResult
import app.mauri.sukrara.share.transport.RelayFilter
import app.mauri.sukrara.share.transport.RelayInbound
import app.mauri.sukrara.share.transport.RelayStatus
import app.mauri.sukrara.share.transport.RelayTransport
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random

/** The crypto of a test that reads what goes out: nothing is encrypted, everything verifies. Made-up keys only. */
object PlainCrypto : NostrCrypto {
    private val random = Random(402)

    override fun generate(): KeyPair = keyPair(SecretKey.ofBytes(random.nextBytes(32))!!)

    override fun keyPair(secret: SecretKey) = KeyPair(secret, PublicKeyHex(secret.revealHex()))

    override fun sign(
        signer: KeyPair,
        event: UnsignedEvent,
    ): SignedEvent {
        val id = MessageDigest.getInstance("SHA-256").digest("${signer.public}$event".toByteArray())
        return SignedEvent(
            id.joinToString("") { "%02x".format(it) },
            signer.public.hex,
            event.createdAt,
            event.kind,
            event.tags,
            event.content,
            "",
        )
    }

    override fun verify(event: SignedEvent) = true

    override fun encrypt(
        sender: SecretKey,
        recipient: PublicKeyHex,
        plaintext: String,
    ) = plaintext

    override fun decrypt(
        recipient: SecretKey,
        sender: PublicKeyHex,
        payload: String,
    ) = payload

    override fun giftWrap(
        sender: KeyPair,
        recipient: PublicKeyHex,
        rumorKind: Int,
        rumorContent: String,
        rumorCreatedAt: Long,
        expiration: Long,
    ) = sign(sender, UnsignedEvent(Wire.KIND_WRAP, rumorContent, listOf(listOf("p", recipient.hex)), rumorCreatedAt))

    override fun unwrap(
        recipient: SecretKey,
        wrap: SignedEvent,
    ): Unwrapped? = null

    override fun nsec(secret: SecretKey) = secret.revealHex()

    override fun parseNsec(nsec: String) = SecretKey.ofHex(nsec)

    override fun npub(key: PublicKeyHex) = key.hex

    override fun ncryptsec(
        secret: SecretKey,
        password: String,
        logN: Int,
        keySecurity: Int,
    ) = secret.revealHex()

    override fun parseNcryptsec(
        ncryptsec: String,
        password: String,
    ) = SecretKey.ofHex(ncryptsec)
}

/** A relay that keeps all it is given, also what waits for a connection as the real one's outbox does ([sent] once started). */
class PlainRelay : RelayTransport {
    private val waiting = CopyOnWriteArrayList<SignedEvent>()
    val sent = CopyOnWriteArrayList<SignedEvent>()

    @Volatile private var started = false

    override val inbound: Flow<RelayInbound> = MutableSharedFlow()
    override val status: StateFlow<Map<String, RelayStatus>> = MutableStateFlow(emptyMap())

    @Synchronized
    override fun start() {
        started = true
        sent += waiting
        waiting.clear()
    }

    @Synchronized
    override fun stop() {
        started = false
    }

    override fun subscribe(
        id: String,
        filters: List<RelayFilter>,
    ) = Unit

    override fun close(id: String) = Unit

    @Synchronized
    override fun publish(event: SignedEvent) {
        if (started) sent += event else waiting += event
    }

    @Synchronized
    override fun forget(which: (SignedEvent) -> Boolean) {
        waiting.removeIf(which)
    }

    override fun reconnectNow() = Unit

    override fun check(id: String) = Unit

    override suspend fun fetch(
        filters: List<RelayFilter>,
        timeoutMs: Long,
    ) = FetchResult(emptyList(), 1)

    /** The ids of the treatments that went out. */
    val treatments: Set<String>
        get() = sent.filter { it.tag("c") == Wire.treatmentsC(SID) }.mapTo(HashSet()) { TreatmentCodec.decode(it.content).id }

    /** The glucose values that went out, live and in the hours' chunks. */
    val glucose: Set<Int>
        get() =
            sent.flatMapTo(HashSet()) { e ->
                when {
                    e.kind == Wire.KIND_LIVE -> listOfNotNull(ReadingsCodec.decodeLive(e.content).reading?.sgv)
                    e.tag("c") == Wire.glucoseC(SID) -> ReadingsCodec.decodeChunk(e.content).readings.map { it.sgv }
                    else -> emptyList()
                }
            }

    /** How many alerts went out. */
    val alerts: Int get() = sent.count { it.kind == Wire.KIND_ALERT }
}

const val SID = "0123456789abcdef0123456789abcdef"

private fun key(n: Int) = "%064x".format(n)

/** The sharing of someone with a follower, over [relay], on [hub] and [log]; [identity] false = nobody shares here yet. */
suspend fun sharing(
    relay: PlainRelay,
    hub: GlucoseHub,
    log: TreatmentsRepository,
    clock: Clock,
    dispatcher: CoroutineDispatcher,
    mine: suspend () -> Boolean = { true },
    identity: Boolean = true,
): OwnerEngine {
    val store = OwnerIdentityStore(InMemorySecureStore())
    if (identity) {
        store.save(
            OwnerState(
                identityHex = key(1),
                deviceHex = key(2),
                sid = SID,
                epochs = listOf(EpochKey(1, key(3))),
                followers = listOf(FollowerRecord(key(4), "Pau", clock.now().epochSecond - 1000)),
            ),
        )
    }
    val random = Random(1)
    return OwnerEngine(
        OwnerContext(PlainCrypto, RandomBytes { random.nextBytes(it) }),
        store,
        relay,
        hub,
        SeenWraps.None,
        log,
        clock,
        dispatcher,
        mine = mine,
    )
}

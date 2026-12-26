// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.GlucoseHub
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.storage.SecretUnreadableException
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.core.model.storage.StoredSpan
import app.mauri.sukrara.core.model.storage.TreatmentDelivery
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.protocol.KeyPair
import app.mauri.sukrara.protocol.NostrCrypto
import app.mauri.sukrara.protocol.PublicKeyHex
import app.mauri.sukrara.protocol.SecretKey
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.UnsignedEvent
import app.mauri.sukrara.protocol.Unwrapped
import app.mauri.sukrara.protocol.event.TreatmentCodec
import app.mauri.sukrara.share.owner.SeenWraps
import app.mauri.sukrara.share.owner.usecase.TreatmentWire
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.time.Instant
import kotlin.coroutines.resume

/** The app's NostrSDK as the engine knows it. */
internal class SwiftCrypto(private val swift: Crypto) : NostrCrypto {
    override fun generate(): KeyPair = keyPair(SecretKey.ofHex(swift.generate())!!)!!

    override fun keyPair(secret: SecretKey): KeyPair? =
        swift.publicKey(secret.revealHex())?.let(PublicKeyHex::parse)?.let { KeyPair(secret, it) }

    override fun sign(signer: KeyPair, event: UnsignedEvent): SignedEvent =
        event(swift.sign(signer.secret.revealHex(), event.kind, event.content, event.tags, event.createdAt))

    override fun verify(event: SignedEvent): Boolean = swift.verify(event.toJson())

    override fun encrypt(sender: SecretKey, recipient: PublicKeyHex, plaintext: String): String =
        checkNotNull(swift.encrypt(sender.revealHex(), recipient.hex, plaintext)) { "not encrypted" }

    override fun decrypt(recipient: SecretKey, sender: PublicKeyHex, payload: String): String? =
        swift.decrypt(recipient.revealHex(), sender.hex, payload)

    override fun giftWrap(
        sender: KeyPair,
        recipient: PublicKeyHex,
        rumorKind: Int,
        rumorContent: String,
        rumorCreatedAt: Long,
        expiration: Long,
    ): SignedEvent = event(swift.giftWrap(sender.secret.revealHex(), recipient.hex, rumorKind, rumorContent, rumorCreatedAt, expiration))

    override fun unwrap(recipient: SecretKey, wrap: SignedEvent): Unwrapped? =
        swift.unwrap(recipient.revealHex(), wrap.toJson())?.let { o ->
            PublicKeyHex.parse(o.sender)?.let { Unwrapped(it, o.kind, o.content, o.createdAt) }
        }

    private fun event(json: String?): SignedEvent = checkNotNull(json?.let(SignedEvent::parse)) { "not signed" }

    override fun nsec(secret: SecretKey): String = checkNotNull(swift.nsec(secret.revealHex())) { "no nsec" }

    override fun parseNsec(nsec: String): SecretKey? = swift.secret(nsec)?.let(SecretKey::ofHex)

    override fun npub(key: PublicKeyHex): String = checkNotNull(swift.npub(key.hex)) { "no npub" }

    override fun ncryptsec(secret: SecretKey, password: String, logN: Int, keySecurity: Int): String =
        checkNotNull(swift.ncryptsec(secret.revealHex(), password, logN, keySecurity)) { "no ncryptsec" }

    override fun parseNcryptsec(ncryptsec: String, password: String): SecretKey? = swift.secret(ncryptsec, password)?.let(SecretKey::ofHex)
}

internal class SwiftSecrets(private val swift: Secrets) : SecureStore {
    override suspend fun read(name: String): ByteArray? {
        val s = swift.read(name)
        if (s.locked || s.damaged) throw SecretUnreadableException(name, transient = s.locked, cause = null)
        return s.text?.encodeToByteArray()
    }

    override suspend fun write(name: String, bytes: ByteArray) {
        check(swift.write(name, bytes.decodeToString())) { "not kept" }
    }

    override suspend fun delete(name: String) = check(swift.remove(name)) { "still there" }
}

internal class SwiftHandled(private val swift: Handled) : SeenWraps {
    override suspend fun seen(id: String): Boolean = swift.has(id)

    override suspend fun mark(id: String, at: Long) = swift.add(id, at)
}

/** Swift's log of the history that is this iPhone's own [now]; with none it has no entries and takes none (#402). */
internal class SwiftLog(private val swift: EntryLog, private val now: () -> String?) : TreatmentsRepository {
    override suspend fun get(id: String): TreatmentRecord? = of<Entry?>(null) { h, a -> swift.find(h, id, a) }?.let(::record)

    override suspend fun changedSince(since: Instant): List<TreatmentRecord> =
        of(emptyList<Entry>()) { h, a -> swift.changed(h, since.toEpochMilli(), a) }.mapNotNull(::record)

    override suspend fun upsertIfNewer(record: TreatmentRecord): Boolean = of(false) { h, a -> swift.store(h, entry(record), a) }

    /** The answer, unless it came after the history had changed. */
    private suspend fun <T> of(none: T, ask: (String, (T) -> Unit) -> Unit): T {
        val history = now() ?: return none
        val answer = suspendCancellableCoroutine { c -> ask(history) { if (c.isActive) c.resume(it) } }
        return if (now() == history) answer else none
    }

    // the engine asks none of these: they are the app's own, and Swift's
    override suspend fun recent(since: Instant, newest: Int): List<TreatmentRecord> = no()

    override fun between(from: Instant, to: Instant): Flow<List<Treatment>> = no()

    override fun since(from: Instant): Flow<List<Treatment>> = no()

    override suspend fun replace(record: TreatmentRecord) = no()

    override suspend fun span(from: Instant?, to: Instant?): StoredSpan = no()

    override suspend fun records(from: Instant, to: Instant): List<TreatmentRecord> = no()

    override suspend fun deleteAll(before: Instant?) = no()

    private fun no(): Nothing = error("Swift's")

    companion object {
        /** null: not an entry of this version. */
        fun record(e: Entry): TreatmentRecord? =
            runCatching { TreatmentCodec.decode(e.json) }.getOrNull()?.let { p ->
                TreatmentRecord(
                    TreatmentWire.toTreatment(p),
                    creator = e.creator,
                    author = e.author,
                    delivery = TreatmentDelivery.Local,
                    penJson = TreatmentWire.penJson(p),
                )
            }

        fun entry(r: TreatmentRecord): Entry = Entry(TreatmentCodec.encode(TreatmentWire.toPayload(r)), r.creator, r.author)
    }
}

/** What Swift handed over of the glucose, as the engine reads it. Nobody else writes it. */
internal class Handed : GlucoseHub {
    override val state = MutableStateFlow(GlucoseState.Initial)

    override suspend fun ingest(readings: List<app.mauri.sukrara.core.model.Reading>, from: SourceId) = Unit

    override fun setSource(status: SourceStatus) = Unit

    override fun setSensor(sensor: SensorState) = Unit

    override fun setAlerts(alerts: AlertUiState) = Unit

    override fun setLink(link: LinkState?) = Unit
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.owner.usecase

import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.TreatmentDelivery
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.protocol.PublicKeyHex
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.event.OtherVersion
import app.mauri.sukrara.protocol.event.TreatmentCodec
import app.mauri.sukrara.protocol.event.TreatmentPayload
import app.mauri.sukrara.protocol.event.WriterScope
import app.mauri.sukrara.share.owner.OwnerState
import app.mauri.sukrara.share.transport.RelayFilter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant

/**
 * The wearer's treatment log to followers (PROTOCOL-v2 §Treatments): every version of the merged log goes out signed by
 * the device key D under the current epoch — a change at once, the last 30 days again on start, a new epoch, a new
 * follower and weekly — and writer entries (followers allowed to add entries) are accepted under the writer scope,
 * merged into [repository] and echoed. Not thread-safe: the engine calls it on its serial dispatcher.
 */
class SyncTreatments(private val ctx: OwnerContext, private val repository: TreatmentsRepository) {
    /** Why a writer event wasn't merged (tests and diagnostics; never logged with its content). */
    enum class Verdict {
        Accepted,
        Older,
        NotWriter,
        UnknownEpoch,
        Undecryptable,
        Invalid,
        NotCreator,
        OtherVersion,

        /** The log couldn't take it, and hasn't got it (a full disk). */
        NotKept,
        ;

        /** What the writer logged isn't in the log, and could be: this phone can't read it yet, or couldn't keep it. */
        val isMissing get() = this == UnknownEpoch || this == Undecryptable || this == OtherVersion || this == NotKept
    }

    /** [newer]: with [Verdict.OtherVersion], whether the writer's entry is of a newer version (this phone updates). */
    data class Received(val verdict: Verdict, val echo: SignedEvent? = null, val newer: Boolean? = null)

    private val createdAt = HashMap<String, Long>()

    /** The event for a version stored locally (the phone's add / edit / delete / undo, the pens). */
    fun publish(s: OwnerState, record: TreatmentRecord, now: Long): SignedEvent = event(s, TreatmentWire.toPayload(record), now)

    /** The whole log of the last 30 days, tombstones included, under the current epoch; stamps [OwnerState.treatmentsPublishedAt]. */
    suspend fun republish(s: OwnerState, now: Long): Step {
        val since = Instant.ofEpochSecond(now - REPUBLISH_WINDOW)
        val events =
            repository
                .changedSince(since)
                .filterNot {
                    it.fromLink
                }.sortedBy { it.treatment.at }
                .map { event(s, TreatmentWire.toPayload(it), now) }
        return Step(s.copy(treatmentsPublishedAt = now), events)
    }

    fun republishDue(s: OwnerState, now: Long): Boolean = now - s.treatmentsPublishedAt >= Wire.DAY * 7

    /** The writers' entries of the last 30 days (null without writers: no subscription). */
    fun writerFilter(s: OwnerState, now: Long): RelayFilter? =
        s.activeWriters().takeIf { it.isNotEmpty() }?.let {
            RelayFilter(
                kinds = listOf(Wire.KIND_DATA),
                authors = it.sorted(),
                c = listOf(Wire.treatmentsC(s.sid)),
                since =
                    now - REPUBLISH_WINDOW,
            )
        }

    /** A writer's event: accepted only from an active roster writer, for a new id or one it created, then echoed by D. */
    suspend fun receive(s: OwnerState, ev: SignedEvent, now: Long, via: String?): Received {
        val author = ev.pubkey
        if (ev.kind != Wire.KIND_DATA || author !in s.activeWriters() || !ctx.crypto.verify(ev)) return Received(Verdict.NotWriter)
        val epoch =
            s.epochs.firstOrNull { Wire.gk(s.readKey(ctx.crypto, it).public) == ev.tag("gk") } ?: return Received(Verdict.UnknownEpoch)
        val plain =
            ctx.crypto.decrypt(s.readKey(ctx.crypto, epoch).secret, PublicKeyHex(author), ev.content)
                ?: return Received(Verdict.Undecryptable)
        val tr =
            try {
                TreatmentCodec.decode(plain)
            } catch (e: OtherVersion) {
                return Received(Verdict.OtherVersion, newer = e.newer)
            } catch (_: Exception) {
                return Received(Verdict.Invalid)
            }
        if (ev.tag("d") != Wire.treatmentD(s.sid, tr.id)) return Received(Verdict.Invalid)
        val stored = repository.get(tr.id)
        if (!WriterScope.ownerAllows(author, stored?.creator, inOwnLog = stored != null)) return Received(Verdict.NotCreator)
        // a writer always sends `follower` (and never pen keys); the log keeps the first writer as the creator
        val wire = tr.copy(origin = TreatmentCodec.ORIGIN_FOLLOWER, primed = null, pen = null, penDoses = null)
        val record =
            TreatmentRecord(
                treatment = TreatmentWire.toTreatment(wire),
                creator = stored?.creator ?: author,
                author = author,
                via = via,
                receivedAt = Instant.ofEpochSecond(now),
                delivery = TreatmentDelivery.Delivered,
            )
        if (!repository.upsertIfNewer(record)) {
            val kept = repository.get(tr.id)?.treatment?.modifiedAt
            return Received(if (kept != null && kept >= record.treatment.modifiedAt) Verdict.Older else Verdict.NotKept)
        }
        return Received(Verdict.Accepted, event(s, wire, now))
    }

    /** `created_at` strictly increases per entry, or relays keep the older version. */
    private fun event(s: OwnerState, tr: TreatmentPayload, now: Long): SignedEvent {
        val at = maxOf(now, (createdAt[tr.id] ?: 0) + 1)
        createdAt[tr.id] = at
        return ctx.events.treatment(s.device(ctx.crypto), s.readKey(ctx.crypto).public, s.sid, tr, at)
    }

    companion object {
        const val REPUBLISH_WINDOW = 30 * Wire.DAY
    }
}

/** [TreatmentRecord] ⇄ the wire entry (contracts/treatments SPEC §1: `t` seconds, `u` milliseconds, pen keys as stored). */
object TreatmentWire {
    private val KINDS =
        mapOf(
            TreatmentKind.RapidInsulin to "rapid",
            TreatmentKind.LongInsulin to "long",
            TreatmentKind.Carbs to "carbs",
            TreatmentKind.Note to "note",
            TreatmentKind.SiteChange to "site",
        )

    fun toPayload(r: TreatmentRecord): TreatmentPayload {
        val t = r.treatment
        val pen = r.penJson?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
        return TreatmentPayload(
            id = t.id,
            kind = KINDS.getValue(t.kind),
            amount = t.amount,
            t = t.at.epochSecond,
            note = t.note,
            u = t.modifiedAt.toEpochMilli(),
            deleted = t.deleted,
            origin = t.origin.wire,
            primed = pen?.get("pr")?.jsonPrimitive?.doubleOrNull,
            pen = pen?.get("pen")?.jsonPrimitive?.contentOrNull,
            penDoses = pen?.get("pd") as? JsonArray,
            siteType = t.site?.type,
            siteDays = t.site?.days,
        )
    }

    fun toTreatment(p: TreatmentPayload): Treatment =
        Treatment(
            id = p.id,
            kind = KINDS.entries.first { it.value == p.kind }.key,
            amount = p.amount,
            at = Instant.ofEpochSecond(p.t),
            note = p.note,
            modifiedAt = Instant.ofEpochMilli(p.u),
            deleted = p.deleted,
            origin = TreatmentOrigin.entries.firstOrNull { it.wire == p.origin } ?: TreatmentOrigin.Follower,
            site = if (p.kind == "site") SiteSet(p.siteType, p.siteDays) else null,
        )

    /**
     * The pen keys (`pr`, `pen`, `pd`) as the store keeps them ([TreatmentRecord.penJson], the inverse of [toPayload]'s),
     * so a follower's copy of a pen entry knows its doses (home's pen entry sheet, read-only there); null = not a pen
     * entry.
     */
    fun penJson(p: TreatmentPayload): String? {
        val pen = p.pen ?: return null
        return buildJsonObject {
            p.primed?.let { put("pr", it) }
            put("pen", pen)
            p.penDoses?.let { put("pd", it) }
        }.toString()
    }
}

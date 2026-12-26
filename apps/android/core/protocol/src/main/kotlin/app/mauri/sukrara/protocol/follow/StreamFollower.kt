// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.protocol.follow

import app.mauri.sukrara.protocol.KeyPair
import app.mauri.sukrara.protocol.NostrCrypto
import app.mauri.sukrara.protocol.PublicKeyHex
import app.mauri.sukrara.protocol.SecretKey
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.event.AlertCodec
import app.mauri.sukrara.protocol.event.AlertPayload
import app.mauri.sukrara.protocol.event.ChunkPayload
import app.mauri.sukrara.protocol.event.InvalidPayload
import app.mauri.sukrara.protocol.event.LivePayload
import app.mauri.sukrara.protocol.event.OtherVersion
import app.mauri.sukrara.protocol.event.PumpCodec
import app.mauri.sukrara.protocol.event.PumpPayload
import app.mauri.sukrara.protocol.event.ReadingsCodec
import app.mauri.sukrara.protocol.event.RosterCodec
import app.mauri.sukrara.protocol.event.RosterPayload
import app.mauri.sukrara.protocol.event.Rumor
import app.mauri.sukrara.protocol.event.RumorCodec
import app.mauri.sukrara.protocol.event.SettingsCodec
import app.mauri.sukrara.protocol.event.SettingsPayload
import app.mauri.sukrara.protocol.event.StatusCodec
import app.mauri.sukrara.protocol.event.StatusPayload
import app.mauri.sukrara.protocol.event.TreatmentCodec
import app.mauri.sukrara.protocol.event.TreatmentPayload
import app.mauri.sukrara.protocol.event.WriterScope
import app.mauri.sukrara.protocol.invite.NearbyPairing

/**
 * Where a follower stands with the wearer. [Expired]: the invite (or the nearby offer) expired before the wearer
 * answered; the wearer's phone refuses to allow a request on an expired invite, so no answer can come (#181). Local
 * only: nothing on the wire says it, the follower knows the invite's expiry.
 */
enum class FollowStatus { New, Requested, Active, Declined, InviteUsed, Revoked, Expired }

/**
 * THE VERSION RULE (docs/48 "When versions differ"): the wearer's events are of another version, so the app to update
 * is [ThisApp] (theirs is newer) or the [Wearer]'s.
 */
enum class FollowUpdate { ThisApp, Wearer }

/** A read key the follower holds: epoch [n] and its key pair (secret redacted in logs). */
data class Epoch(val n: Int, val key: KeyPair)

/**
 * A *Pair nearby* join (PROTOCOL-v2 §Nearby pairing): the offer's [token] and commitment [commit], this follower's
 * [nonce]; [code] once the wearer opened its nonce; [confirmed] once the person saw the same code on the wearer's
 * phone; [held] = a key delivery that came before that (used only on confirmation).
 */
data class NearbyPair(
    val token: String,
    val commit: String,
    val nonce: String,
    val code: String? = null,
    val confirmed: Boolean = false,
    val held: HeldKey? = null,
) {
    override fun toString() = "NearbyPair(code=${code != null}, confirmed=$confirmed, held=${held != null})"
}

/** A key delivery kept until the person confirms the pairing code, with its rumor `created_at`. */
data class HeldKey(val delivery: Rumor.KeyDelivery, val sentAt: Long)

/**
 * Everything a follower must remember to judge the next event: who the wearer is, which keys it trusts, and the dedupe /
 * ordering marks. Not the data itself (readings, treatments, settings are stored by the follower engine). The engine
 * persists it (the epochs hold secrets: SecureStore).
 */
data class FollowerState(
    val follower: KeyPair,
    val identity: PublicKeyHex?,
    val status: FollowStatus = FollowStatus.New,
    val sid: String? = null,
    val epochs: Map<String, Epoch> = emptyMap(),
    val devices: List<String> = emptyList(),
    val writers: List<String> = emptyList(),
    val relays: List<String> = emptyList(),
    val roster: RosterPayload? = null,
    val rosterEpoch: Int = -1,
    val rosterCreatedAt: Long = -1,
    val sensorCreatedAt: Long = -1,
    val settingsU: Long = -1,
    /** `created_at` of the newest accepted source status (PROTOCOL-v2 "Source status"): an older one is ignored. */
    val statusAt: Long = -1,
    /** `created_at` of the newest accepted pump event (PROTOCOL-v2 "Pump"): an older one is ignored. */
    val pumpAt: Long = -1,
    /** Treatment id → key that signed the first accepted version (writer scope). */
    val creators: Map<String, String> = emptyMap(),
    /** Treatment id → `(u, o)` of the version held (merge order and writer scope). */
    val held: Map<String, Pair<Long, String>> = emptyMap(),
    /** Alert `(id, state, n)` → its `at`, kept for [Wire.ALERT_MAX_AGE]. */
    val alertsSeen: Map<Triple<String, Boolean, Int>, Long> = emptyMap(),
    /**
     * Event id → expiration (or created_at + 31 d when it has none), pruned once passed; at most [SEEN_LIMIT], the least
     * recently seen dropped first (iteration order = recency).
     */
    val seen: Map<String, Long> = emptyMap(),
    val rekeyAt: Map<String, Long> = emptyMap(),
    /** Rumor `created_at` of the newest key delivery / revoked notice: a re-approval after a revoke wins by time. */
    val lastKeyAt: Long = 0,
    val revokedAt: Long = 0,
    /** Joined with *Pair nearby*: the numeric comparison, until and after the person confirmed it. */
    val pair: NearbyPair? = null,
    /**
     * The newest message of the wearer's phone was of another version: which app to update; null once this app read a
     * newer one. Not persisted: a phone in use sends again within its upload interval, an hour at most.
     */
    val update: FollowUpdate? = null,
) {
    override fun toString() = "FollowerState(status=$status, epochs=${epochs.values.map { it.n }}, devices=${devices.size})"
}

/** What the follower made of one event. [code] is the `verdict:what` string of the OGS / sync fixtures. */
sealed interface FollowResult {
    val code: String

    data class Accepted(val item: Item) : FollowResult {
        override val code get() = "accepted:${item.what}"
    }

    data class Rejected(val reason: String, val detail: String = "") : FollowResult {
        override val code get() = "rejected:$reason"
    }

    /** Not an error: duplicate, expired, older, unknown epoch… [rekey] = a rekey request to send to the wearer. */
    data class Ignored(val reason: String, val rekey: Rumor.Rekey? = null) : FollowResult {
        override val code get() = "ignored:$reason"
    }
}

/** The accepted content, for the follower engine to store. */
sealed interface Item {
    val what: String

    data class Key(val epoch: Int) : Item {
        override val what = "key"
    }

    data class Roster(val roster: RosterPayload) : Item {
        override val what = "roster"
    }

    data class Chunk(val chunk: ChunkPayload) : Item {
        override val what = "chunk"
    }

    /** A live event. [sensorChanged]: it is the newest one, so [live].sensor replaces the follower's (null = cleared). */
    data class Live(val live: LivePayload, val sensorChanged: Boolean) : Item {
        override val what = if (live.reading != null) "live" else "sensor"
    }

    data class Alert(val alert: AlertPayload) : Item {
        override val what = "alert"
    }

    /** [override]: replace whatever is held for the id, whatever its `u` (wearer beats a forged writer copy). */
    data class Treatment(val treatment: TreatmentPayload, val author: String, val override: Boolean) : Item {
        override val what = "treatment"
    }

    data class Settings(val settings: SettingsPayload) : Item {
        override val what = "settings"
    }

    /** The wearer's source status, written at [at] (its `created_at`): the newest one. */
    data class Status(val status: StatusPayload, val at: Long) : Item {
        override val what = "status"
    }

    /** The wearer's pump, written at [at] (its `created_at`): the newest one ([PumpPayload.none]: no pump any more). */
    data class Pump(val pump: PumpPayload, val at: Long) : Item {
        override val what = "pump"
    }

    data object Revoked : Item {
        override val what = "revoked"
    }

    data object InviteUsed : Item {
        override val what = "invite-used"
    }

    data object Declined : Item {
        override val what = "declined"
    }

    /** The wearer opened its pairing nonce: both phones show [code]. */
    data class Pair(val code: String) : Item {
        override val what = "pair"
    }
}

/**
 * The follower's acceptance rules (PROTOCOL-v2 §Acceptance rules, §Treatments, §Alerts, §Sensor life, §Settings),
 * transport-independent: relays and Bluetooth feed the same [onEvent]. A port of the reference follower
 * (`poc/spec/reference/ogs/follower.py`) plus the settings rule. Pure and single-threaded: the follower engine owns one
 * instance and calls it from one coroutine.
 */
class StreamFollower(
    private val crypto: NostrCrypto,
    initial: FollowerState,
    /**
     * A device of the wearer's says that it was `at` (epoch s) as it sent something, `live` = just now: with this device's clock
     * behind, what comes isn't from the future (#396). Answers what time it is then; null = as [onEvent] was told.
     */
    private val heard: (at: Long, live: Boolean) -> Long? = { _, _ -> null },
) {
    var state: FollowerState = initial
        private set

    /** When the wearer's phone sent the newest message that told its version ([spoke]); a start goes on from the marks it kept. */
    private var spokeAt = maxOf(initial.sensorCreatedAt, initial.statusAt)

    /**
     * The invite expired unanswered ([FollowStatus.Expired]); false when it was answered (or never asked), a nearby
     * join's key held for the code comparison included (the wearer allowed it in time).
     */
    fun expired(): Boolean {
        if (state.status != FollowStatus.New && state.status != FollowStatus.Requested) return false
        if (state.pair?.held != null) return false
        state = state.copy(status = FollowStatus.Expired)
        return true
    }

    /** The follower sent its access request: waits for a key, `invite-used` or `declined`. */
    fun requested() {
        state = state.copy(status = FollowStatus.Requested)
    }

    /**
     * The person saw the same pairing code on the wearer's phone: a key held until now is used ([FollowResult] of that
     * key), otherwise the next one is. Null when there is no code to confirm yet (or no nearby join).
     */
    fun confirmPairing(): FollowResult? {
        val p = state.pair ?: return null
        if (p.code == null || p.confirmed) return null
        state = state.copy(pair = p.copy(confirmed = true, held = null))
        val held = p.held ?: return FollowResult.Ignored("confirmed")
        return try {
            onKey(held.delivery, held.sentAt)
        } catch (e: InvalidPayload) {
            FollowResult.Rejected("invalid", e.reason)
        }
    }

    fun onEvent(ev: SignedEvent, now: Long): FollowResult {
        prune(now)
        state.seen[ev.id]?.let { until ->
            // seen again: the most recent now
            state = state.copy(seen = state.seen - ev.id + (ev.id to until))
            return FollowResult.Ignored("duplicate")
        }
        if (!crypto.verify(ev)) return FollowResult.Rejected("bad-signature")
        val seen = state.seen + (ev.id to (ev.expiration ?: (ev.createdAt + 31 * Wire.DAY)))
        state = state.copy(seen = if (seen.size > SEEN_LIMIT) seen.entries.drop(seen.size - SEEN_LIMIT).associate { it.toPair() } else seen)
        if (ev.isExpired(now)) return FollowResult.Ignored("expired")
        val result =
            try {
                if (ev.kind == Wire.KIND_WRAP) onWrap(ev, now) else onStreamEvent(ev, now)
            } catch (e: OtherVersion) {
                // read only after its signature, epoch and author passed: a stranger can't ask for an update
                spoke(e, ev.pubkey, ev.createdAt, now)
                FollowResult.Rejected("version", e.v.toString())
            } catch (e: InvalidPayload) {
                FollowResult.Rejected("invalid", e.reason)
            }
        if (result is FollowResult.Accepted && ev.kind != Wire.KIND_WRAP) spoke(null, ev.pubkey, ev.createdAt, now)
        return result
    }

    /**
     * THE VERSION RULE (PROTOCOL-v2 "Another version"): the message the wearer's phone sent last says who updates, not the
     * one that came last. At a start the relays bring back what it sent before its own update (#408), so a message of an
     * older version counts only within [Wire.VERSION_WINDOW]. [other] = null: this app read the message. Another
     * follower's entry ([author]) says nothing of the wearer's phone.
     */
    private fun spoke(other: OtherVersion?, author: String, sentAt: Long, now: Long) {
        if (author != state.identity?.hex && author !in state.devices) return
        val at = minOf(sentAt, now)
        if (other == null) {
            if (at < spokeAt) return
            spokeAt = at
            if (state.update != null) state = state.copy(update = null)
        } else if (at > spokeAt && (other.newer || now - at <= Wire.VERSION_WINDOW)) {
            spokeAt = at
            state = state.copy(update = if (other.newer) FollowUpdate.ThisApp else FollowUpdate.Wearer)
        }
    }

    private fun prune(now: Long) {
        val s = state
        if (s.seen.values.any { it <= now } || s.alertsSeen.values.any { now - it > Wire.ALERT_MAX_AGE }) {
            state =
                s.copy(seen = s.seen.filterValues { it > now }, alertsSeen = s.alertsSeen.filterValues { now - it <= Wire.ALERT_MAX_AGE })
        }
    }

    private fun onStreamEvent(ev: SignedEvent, told: Long): FollowResult {
        if (state.status == FollowStatus.Revoked) return FollowResult.Ignored("revoked")
        val gk = ev.tag("gk") ?: return FollowResult.Ignored("no-gk")
        val author = ev.pubkey
        val epoch = state.epochs[gk] ?: return unknownEpoch(ev, gk, told)
        val sid = state.sid ?: return FollowResult.Ignored("no-sid")
        val now = if (author in state.devices) heard(ev.createdAt, ev.kind == Wire.KIND_LIVE) ?: told else told
        return when (ev.kind) {
            Wire.KIND_DATA -> {
                onData(ev, epoch, sid, author, now)
            }

            Wire.KIND_LIVE, Wire.KIND_ALERT -> {
                if (author !in state.devices) return notInRosterYet(ev, "author-not-device")
                val plain = decrypt(epoch, author, ev.content)
                if (ev.kind == Wire.KIND_LIVE) onLive(ev, ReadingsCodec.decodeLive(plain), now) else onAlert(AlertCodec.decode(plain), now)
            }

            else -> {
                FollowResult.Ignored("unknown-kind")
            }
        }
    }

    /**
     * Readable later once the key arrives, so not marked seen. A rekey request only for an event signed by I or a roster
     * device that is newer than our latest key (a backfill of old hours isn't a missed rotation), ≤ 1 per `gk` per
     * 5 min. Its `have` names the newest epoch we hold, as every wearer sends it.
     */
    private fun unknownEpoch(ev: SignedEvent, gk: String, now: Long): FollowResult {
        state = state.copy(seen = state.seen - ev.id)
        val s = state
        val trusted = ev.pubkey == s.identity?.hex || ev.pubkey in s.devices
        val throttled = now - (s.rekeyAt[gk] ?: Long.MIN_VALUE / 2) < Wire.REKEY_THROTTLE
        if (s.status == FollowStatus.Active && trusted && ev.createdAt > s.lastKeyAt && !throttled) {
            state = s.copy(rekeyAt = s.rekeyAt + (gk to now))
            val have =
                s.epochs
                    .maxByOrNull { it.value.n }
                    ?.key
                    .orEmpty()
            return FollowResult.Ignored("unknown-epoch", Rumor.Rekey(have))
        }
        return FollowResult.Ignored("unknown-epoch")
    }

    /**
     * The author isn't in the roster we hold. Rejected, but not remembered as seen: the roster that adds it may still
     * be on its way (a writer's entry or a BLE backlog arriving first), and the event is judged again when it returns.
     */
    private fun notInRosterYet(ev: SignedEvent, reason: String): FollowResult {
        state = state.copy(seen = state.seen - ev.id)
        return FollowResult.Rejected(reason)
    }

    private fun decrypt(epoch: Epoch, author: String, content: String): String {
        val sender = PublicKeyHex.parse(author) ?: throw InvalidPayload("bad author")
        return crypto.decrypt(epoch.key.secret, sender, content) ?: throw InvalidPayload("does not decrypt")
    }

    private fun onData(ev: SignedEvent, epoch: Epoch, sid: String, author: String, now: Long): FollowResult {
        val d = ev.tag("d")
        val c = ev.tag("c")
        return when {
            d == Wire.rosterD(sid) -> {
                onRoster(ev, epoch, author)
            }

            d == Wire.settingsD(sid) -> {
                onSettings(ev, epoch, author)
            }

            d == Wire.statusD(sid) -> {
                onStatus(ev, epoch, author, now)
            }

            d == Wire.pumpD(sid) -> {
                onPump(ev, epoch, author, now)
            }

            c == Wire.treatmentsC(sid) -> {
                onTreatment(ev, epoch, sid, author)
            }

            c == Wire.glucoseC(sid) -> {
                if (author !in state.devices) return notInRosterYet(ev, "author-not-device")
                val chunk = ReadingsCodec.decodeChunk(decrypt(epoch, author, ev.content))
                if (d != Wire.chunkD(sid, chunk.hour)) return FollowResult.Rejected("d-mismatch")
                val future = now + FUTURE_TOLERANCE
                if (chunk.hour > future || chunk.readings.any { it.t > future } ||
                    chunk.pump
                        ?.times()
                        .orEmpty()
                        .any { it > future }
                ) {
                    return FollowResult.Rejected("reading-in-future")
                }
                FollowResult.Accepted(Item.Chunk(chunk))
            }

            else -> {
                FollowResult.Ignored("unknown-30078")
            }
        }
    }

    private fun onRoster(ev: SignedEvent, epoch: Epoch, author: String): FollowResult {
        if (author != state.identity?.hex) return FollowResult.Rejected("roster-not-by-identity")
        val roster = RosterCodec.decode(decrypt(epoch, author, ev.content))
        if (roster.epoch != epoch.n) return FollowResult.Rejected("roster-epoch-mismatch", "${roster.epoch} under gk of epoch ${epoch.n}")
        val s = state
        if (compareValuesBy(roster.epoch to ev.createdAt, s.rosterEpoch to s.rosterCreatedAt, { it.first }, { it.second }) <= 0) {
            return FollowResult.Ignored("roster-older")
        }
        state =
            s.copy(
                roster = roster,
                rosterEpoch = roster.epoch,
                rosterCreatedAt = ev.createdAt,
                devices = roster.devices,
                writers = roster.writers,
                relays = roster.relays.ifEmpty { s.relays },
            )
        return FollowResult.Accepted(Item.Roster(roster))
    }

    private fun onSettings(ev: SignedEvent, epoch: Epoch, author: String): FollowResult {
        if (author !in state.devices) return notInRosterYet(ev, "author-not-device")
        val settings = SettingsCodec.decode(decrypt(epoch, author, ev.content))
        if (settings.u <= state.settingsU) return FollowResult.Ignored("settings-older")
        state = state.copy(settingsU = settings.u)
        return FollowResult.Accepted(Item.Settings(settings))
    }

    /** A clock ahead would keep a dead phone "connected": a status from the future is rejected; the newest wins. */
    private fun onStatus(ev: SignedEvent, epoch: Epoch, author: String, now: Long): FollowResult {
        if (author !in state.devices) return notInRosterYet(ev, "author-not-device")
        val status = StatusCodec.decode(decrypt(epoch, author, ev.content))
        if (ev.createdAt > now + FUTURE_TOLERANCE) return FollowResult.Rejected("status-in-future")
        if (ev.createdAt <= state.statusAt) return FollowResult.Ignored("status-older")
        state = state.copy(statusAt = ev.createdAt)
        return FollowResult.Accepted(Item.Status(status, ev.createdAt))
    }

    /** The pump as the status: from a roster device, not from a clock ahead, the newest wins (PROTOCOL-v2 "Pump"). */
    private fun onPump(ev: SignedEvent, epoch: Epoch, author: String, now: Long): FollowResult {
        if (author !in state.devices) return notInRosterYet(ev, "author-not-device")
        val pump = PumpCodec.decode(decrypt(epoch, author, ev.content))
        if (ev.createdAt > now + FUTURE_TOLERANCE) return FollowResult.Rejected("pump-in-future")
        if (ev.createdAt <= state.pumpAt) return FollowResult.Ignored("pump-older")
        state = state.copy(pumpAt = ev.createdAt)
        return FollowResult.Accepted(Item.Pump(pump, ev.createdAt))
    }

    private fun onTreatment(ev: SignedEvent, epoch: Epoch, sid: String, author: String): FollowResult {
        val s = state
        val fromDevice = author in s.devices
        if (!fromDevice && author !in s.writers) return notInRosterYet(ev, "author-not-in-roster")
        val tr = TreatmentCodec.decode(decrypt(epoch, author, ev.content))
        if (ev.tag("d") != Wire.treatmentD(sid, tr.id)) return FollowResult.Rejected("d-mismatch")
        val creator = s.creators[tr.id]
        val held = s.held[tr.id]
        val override =
            when (WriterScope.follower(author, fromDevice, tr.origin, creator, held?.second, s.devices)) {
                WriterScope.Verdict.Ignore -> return FollowResult.Ignored("treatment-held-by-wearer")
                WriterScope.Verdict.Reject -> return FollowResult.Rejected("writer-not-creator")
                WriterScope.Verdict.Override -> true
                WriterScope.Verdict.Accept -> false
            }
        val creators = if (creator == null || override) s.creators + (tr.id to author) else s.creators
        val newer = held == null || compareValuesBy(tr.u to tr.origin, held, { it.first }, { it.second }) > 0
        if (!override && !newer) {
            state = s.copy(creators = creators)
            return FollowResult.Ignored("treatment-older")
        }
        state = s.copy(creators = creators, held = s.held + (tr.id to (tr.u to tr.origin)))
        return FollowResult.Accepted(Item.Treatment(tr, author, override))
    }

    private fun onLive(ev: SignedEvent, live: LivePayload, now: Long): FollowResult {
        val reading = live.reading
        if (reading != null && reading.t > now + FUTURE_TOLERANCE) return FollowResult.Rejected("reading-in-future")
        val newest = ev.createdAt >= state.sensorCreatedAt
        if (newest) state = state.copy(sensorCreatedAt = ev.createdAt)
        return FollowResult.Accepted(Item.Live(live, newest))
    }

    private fun onAlert(alert: AlertPayload, now: Long): FollowResult {
        if (now - alert.at > Wire.ALERT_MAX_AGE) return FollowResult.Ignored("alert-stale")
        // an escalated copy of a firing (#39: the same id again with `esc`) and an answer are news, not duplicates
        val key = Triple(alert.id + "|" + alert.state + (alert.esc?.let { "|esc$it" } ?: ""), alert.fire, alert.n)
        if (key in state.alertsSeen) return FollowResult.Ignored("alert-duplicate")
        state = state.copy(alertsSeen = state.alertsSeen + (key to alert.at))
        return FollowResult.Accepted(Item.Alert(alert))
    }

    private fun onWrap(ev: SignedEvent, now: Long): FollowResult {
        if (ev.tag("p") != state.follower.public.hex) return FollowResult.Ignored("wrap-not-for-us")
        val u = crypto.unwrap(state.follower.secret, ev) ?: return FollowResult.Rejected("unwrap")
        if (u.kind != Wire.KIND_TO_FOLLOWER || u.sender != state.identity) return FollowResult.Rejected("wrap-not-from-identity")
        // a wrap's own time is made up (NIP-59): its message has the real one
        val rumor =
            try {
                RumorCodec.decode(u.kind, u.content)
            } catch (e: OtherVersion) {
                spoke(e, u.sender.hex, u.createdAt, now)
                return FollowResult.Rejected("version", e.v.toString())
            }
        spoke(null, u.sender.hex, u.createdAt, now)
        val s = state
        return when (rumor) {
            is Rumor.KeyDelivery -> {
                onKey(rumor, u.createdAt)
            }

            Rumor.Revoked -> {
                when {
                    u.createdAt < s.lastKeyAt -> {
                        FollowResult.Ignored("revoked-before-latest-key")
                    }

                    s.status == FollowStatus.Revoked -> {
                        FollowResult.Ignored("revoked-already")
                    }

                    else -> {
                        state = s.copy(status = FollowStatus.Revoked, revokedAt = u.createdAt)
                        FollowResult.Accepted(Item.Revoked)
                    }
                }
            }

            Rumor.InviteUsed, Rumor.Declined -> {
                val item = if (rumor == Rumor.InviteUsed) Item.InviteUsed else Item.Declined
                if (s.status != FollowStatus.Requested) return FollowResult.Ignored(item.what)
                state = s.copy(status = if (rumor == Rumor.InviteUsed) FollowStatus.InviteUsed else FollowStatus.Declined)
                FollowResult.Accepted(item)
            }

            is Rumor.PairNonce -> {
                onPairNonce(rumor.nonce)
            }

            else -> {
                FollowResult.Ignored("unknown-type")
            }
        }
    }

    /**
     * The wearer opened its nonce `nb` (only for a nearby join still waiting, once): it must match the offer's
     * commitment, else it isn't from the phone that made the offer. Then both phones can show the code.
     */
    private fun onPairNonce(nonce: String): FollowResult {
        val s = state
        val p = s.pair
        val identity = s.identity
        if (p == null || identity == null || s.status != FollowStatus.Requested) return FollowResult.Ignored("pair")
        if (p.code != null) return FollowResult.Ignored("pair-known")
        if (NearbyPairing.commit(nonce) != p.commit) return FollowResult.Rejected("pair-commit")
        val code = NearbyPairing.code(identity, s.follower.public, p.token, p.nonce, nonce)
        state = s.copy(pair = p.copy(code = code))
        return FollowResult.Accepted(Item.Pair(code))
    }

    /**
     * A key delivery sealed by I. A delivery newer than the revoked notice re-approves a removed follower (the wearer
     * invited it again); otherwise a revoked follower stays revoked. A nearby join holds it until the person confirmed.
     */
    private fun onKey(k: Rumor.KeyDelivery, sentAt: Long): FollowResult {
        val s = state
        // nearby: nothing from the stream is used until the person compared the codes (PROTOCOL-v2 §Nearby pairing)
        val p = s.pair
        if (p != null && !p.confirmed) {
            if (p.held == null || sentAt >= p.held.sentAt) state = s.copy(pair = p.copy(held = HeldKey(k, sentAt)))
            return FollowResult.Ignored("unconfirmed")
        }
        if (s.sid != null && k.sid != s.sid) return FollowResult.Rejected("sid-changed")
        val secret: SecretKey = crypto.parseNsec(k.readKeyNsec) ?: throw InvalidPayload("bad read key")
        val key = crypto.keyPair(secret) ?: throw InvalidPayload("bad read key")
        val gk = Wire.gk(key.public)
        val lastKeyAt = maxOf(s.lastKeyAt, sentAt)
        val status = if (s.status == FollowStatus.Revoked && s.revokedAt >= lastKeyAt) FollowStatus.Revoked else FollowStatus.Active
        if (gk in s.epochs) {
            if (s.status != FollowStatus.Revoked || status == FollowStatus.Revoked) return FollowResult.Ignored("key-known")
            state = s.copy(status = status, lastKeyAt = lastKeyAt)
            return FollowResult.Accepted(Item.Key(k.epoch))
        }
        val newest = s.epochs.values.maxOfOrNull { it.n } ?: 0
        val latest = k.epoch >= newest
        // A newer epoch's key outranks every roster of older epochs: a late or refreshed roster from the
        // replaced device can't bring its devices back before the new epoch's roster arrives.
        val raise = k.epoch > s.rosterEpoch
        state =
            s.copy(
                sid = k.sid,
                epochs = s.epochs + (gk to Epoch(k.epoch, key)),
                devices = if (latest && k.devices.isNotEmpty()) k.devices else s.devices,
                relays = if (latest && k.relays.isNotEmpty()) k.relays else s.relays,
                rosterEpoch = if (raise) k.epoch else s.rosterEpoch,
                rosterCreatedAt = if (raise) -1 else s.rosterCreatedAt,
                status = status,
                lastKeyAt = lastKeyAt,
            )
        return FollowResult.Accepted(Item.Key(k.epoch))
    }

    companion object {
        /** A reading more than 5 min in the future is rejected (reference follower). */
        private const val FUTURE_TOLERANCE = 300L

        /** The most event ids remembered as seen (PROTOCOL-v2 "Relay rules"; the Mac's `seenLimit`). */
        const val SEEN_LIMIT = 5000
    }
}

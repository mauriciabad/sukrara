// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.protocol.ble

import app.mauri.sukrara.protocol.Hex
import app.mauri.sukrara.protocol.KeyPair
import app.mauri.sukrara.protocol.NostrCrypto
import app.mauri.sukrara.protocol.PublicKeyHex
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.UnsignedEvent
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.WireJson
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.invite.NearbyPairing
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * BLE share messages: the UTF-8 of a Nostr-style JSON array (B§3).
 *  - `["HELLO", {"v":5,"nonce":<hex>,"id"?:<sig hex>}]` follower → wearer;
 *  - `["INFO", {"v":5,"nonce","m", "i"?, "relays"?, "pair"?}]` wearer → follower (`i`/`relays`/`pair` only while
 *    "Pair nearby" is open);
 *  - `["EVENT", <nostr event>]` both ways, verified by the engines like any relay event.
 */
object BleMessages {
    data class Message(val type: String, val body: JsonElement)

    data class Hello(val nonce: String, val id: String?)

    /**
     * Pairing offer inside INFO: the invite token, its expiry, the wearer's profile and [commit] = `c`, the wearer's
     * commitment to its pairing nonce (PROTOCOL-v2 §Nearby pairing).
     */
    data class Pairing(
        val identity: PublicKeyHex,
        val relays: List<String>,
        val token: String,
        val expiry: Long,
        val profile: Profile?,
        val commit: String,
    )

    fun event(event: SignedEvent): ByteArray = "[\"EVENT\",${event.toJson()}]".encodeToByteArray()

    fun hello(nonce: String, id: String?): ByteArray =
        message(
            "HELLO",
            buildJsonObject {
                put("v", Wire.V)
                put("nonce", nonce)
                id?.let { put("id", it) }
            },
        )

    /** INFO: `nonce` + `m` always; `i`, `relays`, `pair` only for an open, unexpired [pairing]. */
    fun info(sid: String, nonce: String, pairing: Pairing?, now: Long): ByteArray =
        message(
            "INFO",
            buildJsonObject {
                put("v", Wire.V)
                put("nonce", nonce)
                put("m", infoM(sid, nonce))
                if (pairing != null && pairing.expiry > now) {
                    put("i", pairing.identity.hex)
                    put("relays", buildJsonArray { pairing.relays.forEach { add(JsonPrimitive(it)) } })
                    put(
                        "pair",
                        buildJsonObject {
                            put("t", pairing.token)
                            put("x", pairing.expiry)
                            pairing.profile?.let { put("profile", it.toJson()) }
                            put("c", pairing.commit)
                        },
                    )
                }
            },
        )

    /**
     * The *Pair nearby* offer in an INFO body (B§7.3): the wearer's identity `i`, its `wss://` relays, the invite token
     * and expiry, the wearer's profile and its commitment `c`. null when there is none, it's malformed, has no
     * commitment, is expired at [now], claims to last longer than 10 minutes plus clock skew (so a fake offer can't
     * stay listed) or is of another version ([otherOffer]).
     */
    fun pairing(info: JsonObject, now: Long): Pairing? {
        if (version(info) != Wire.V) return null
        val identity = (info["i"] as? JsonPrimitive)?.content?.let(PublicKeyHex::parse) ?: return null
        val pair = info["pair"] as? JsonObject ?: return null
        val token = (pair["t"] as? JsonPrimitive)?.content?.takeIf { TOKEN.matches(it) } ?: return null
        val expiry =
            (pair["x"] as? JsonPrimitive)?.content?.toLongOrNull()?.takeIf { NearbyPairing.offerExpiryOk(it, now) } ?: return null
        val commit = (pair["c"] as? JsonPrimitive)?.content?.takeIf(NearbyPairing::isHex64) ?: return null
        val relays = (info["relays"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()
        return Pairing(identity, Wire.validRelays(relays), token, expiry, Profile.of(pair["profile"]), commit)
    }

    /**
     * INFO's `v`, frozen like the HELLO's (formats.json `info`: every version reads it). An INFO without one is taken as
     * this version's.
     */
    fun version(info: JsonObject): Int = (info["v"] as? JsonPrimitive)?.content?.toIntOrNull() ?: Wire.V

    /**
     * A *Pair nearby* offer of another version (docs/48 "When versions differ"): an INFO whose [version] isn't this
     * app's and that carries the frozen `i` and `pair`. Only who offers is read (the profile when this version still
     * reads it): nothing of it can be joined. Its token, expiry and commitment are empty.
     */
    fun otherOffer(info: JsonObject): Pairing? {
        if (version(info) == Wire.V) return null
        val identity = (info["i"] as? JsonPrimitive)?.content?.let(PublicKeyHex::parse) ?: return null
        val pair = info["pair"] as? JsonObject ?: return null
        val relays = (info["relays"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()
        val profile = runCatching { Profile.of(pair["profile"]) }.getOrNull()
        return Pairing(identity, Wire.validRelays(relays), token = "", expiry = 0, profile = profile, commit = "")
    }

    private val TOKEN = Regex("[A-Za-z0-9_-]{16,64}")

    private fun message(type: String, body: JsonElement): ByteArray =
        buildJsonArray {
            add(JsonPrimitive(type))
            add(body)
        }.toString().encodeToByteArray()

    /** null for anything that isn't `[type, body]`. */
    fun parse(bytes: ByteArray): Message? =
        runCatching {
            val arr = WireJson.parseToJsonElement(bytes.decodeToString()) as JsonArray
            Message((arr[0] as JsonPrimitive).content, arr[1])
        }.getOrNull()

    /** The HELLO's nonce (1–64 hex) and identity proof (128 hex) if well-formed. */
    fun parseHello(body: JsonElement): Hello? {
        val o = body as? JsonObject ?: return null
        val nonce = (o["nonce"] as? JsonPrimitive)?.content?.takeIf { Hex.isHex(it, 1, 64) } ?: return null
        val id = (o["id"] as? JsonPrimitive)?.content?.takeIf { Hex.isHex(it, 128, 128) }
        return Hello(nonce, id)
    }

    /** `m = H("cgm2:ble:" + sid + ":" + nonce)`: proves the wearer holds the stream's `sid` without naming it. */
    fun infoM(sid: String, nonce: String) = Wire.h("cgm2:ble:$sid:$nonce")

    enum class Owner { Ours, Other, Unknown }

    /**
     * Is the phone that sent [info] our wearer (PROTOCOL-v2 "Bluetooth link", *Which owner*;
     * contracts/protocol/ble/link-rules.json)? [nonces] = those our last HELLOs carried. Once we know [sid], `m` is
     * checked first: only `m` over one of our nonces can make it ours (`i` is public while any wearer pairs, so a copied
     * `i` never does), and an `i` naming another identity still makes it other. Before [sid] (request pending): `i` = our
     * identity is ours, another `i` is other, no `i` (or no identity yet) is unknown — receive, but don't write.
     */
    fun owner(info: JsonObject, identity: PublicKeyHex?, sid: String?, nonces: Collection<String>): Owner {
        val i = (info["i"] as? JsonPrimitive)?.content?.ifEmpty { null }
        if (sid != null) {
            val n = (info["nonce"] as? JsonPrimitive)?.content
            val m = (info["m"] as? JsonPrimitive)?.content
            if (n == null || n !in nonces || m != infoM(sid, n)) return Owner.Other
            return if (identity != null && i != null && i != identity.hex) Owner.Other else Owner.Ours
        }
        return when {
            identity == null || i == null -> Owner.Unknown
            i == identity.hex -> Owner.Ours
            else -> Owner.Other
        }
    }
}

/**
 * The HELLO identity proof (B§5/B§6): the follower key's BIP-340 signature of a kind-21080 event (created_at 0, no tags,
 * never sent) whose content is `H("cgm2:ble-id:" + sid + ":" + nonce + ":" + dev)`, `dev` = `phone` | `mac`.
 */
object HelloProof {
    const val KIND = 21080
    val DEVICES = listOf("phone", "mac")

    fun content(sid: String, nonce: String, dev: String) = Wire.h("cgm2:ble-id:$sid:$nonce:$dev")

    fun sign(crypto: NostrCrypto, follower: KeyPair, sid: String, nonce: String, dev: String): String =
        crypto.sign(follower, UnsignedEvent(KIND, content(sid, nonce, dev), emptyList(), 0)).sig

    /** The (follower key, device) among [followers] whose proof [sig] signs for [nonce], or null. */
    fun identify(
        crypto: NostrCrypto,
        sig: String,
        sid: String,
        nonce: String,
        followers: Collection<PublicKeyHex>,
    ): Pair<PublicKeyHex, String>? {
        if (!Hex.isHex(sig, 128, 128)) return null
        for (f in followers) {
            for (dev in DEVICES) {
                if (crypto.verify(proofEvent(f, content(sid, nonce, dev), sig))) return f to dev
            }
        }
        return null
    }

    /** The proof as a full event: NIP-01 id over `[0,pubkey,0,21080,[],content]` (content is hex: nothing to escape). */
    private fun proofEvent(f: PublicKeyHex, content: String, sig: String): SignedEvent {
        val id = Hex.encode(Hex.sha256("[0,\"${f.hex}\",0,$KIND,[],\"$content\"]".encodeToByteArray()))
        return SignedEvent(id, f.hex, 0, KIND, emptyList(), content, sig)
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// Writes vectors.json (PROTOCOL-push.md) with node:crypto, on purpose not with the relay's own code (WebCrypto), so that
// each checks the other. `node generate.mjs` writes, `node generate.mjs --check` compares.
// Every key here is public: the X25519 ones are RFC 9180's test vector A.1, the others count 00 01 02 …
import * as c from "node:crypto";
import { readFileSync, writeFileSync } from "node:fs";

const file = new URL("vectors.json", import.meta.url);
const b64 = (bytes) => Buffer.from(bytes).toString("base64url");
const count = (from, size) => Buffer.from(Array.from({ length: size }, (_, i) => from + i));
const hmac = (key, ...data) => c.createHmac("sha256", key).update(Buffer.concat(data.map((d) => Buffer.from(d)))).digest();

const relayPrivate = Buffer.from("4612c550263fc8ad58375df3f557aac531d26850903e55a9f23f21d8534e8ac8", "hex");
const ephemeral = Buffer.from("52c4a758a802cd8b936eceea314432798d5baf2d7e9235dc084ab1b9cfa2f736", "hex");
const privateKey = (raw) =>
  c.createPrivateKey({ key: Buffer.concat([Buffer.from("302e020100300506032b656e04220420", "hex"), raw]), format: "der", type: "pkcs8" });
const publicRaw = (raw) => c.createPublicKey(privateKey(raw)).export({ format: "der", type: "spki" }).subarray(-32);

function seal(receiver, info, plain) {
  const enc = publicRaw(ephemeral);
  const spki = Buffer.concat([Buffer.from("302a300506032b656e032100", "hex"), receiver]);
  const publicKey = c.createPublicKey({ key: spki, format: "der", type: "spki" });
  const dh = c.diffieHellman({ privateKey: privateKey(ephemeral), publicKey });
  const kem = Buffer.from("KEM\x00\x20", "latin1"), suite = Buffer.from("HPKE\x00\x20\x00\x01\x00\x01", "latin1");
  const extract = (id, salt, label, input) => hmac(salt, "HPKE-v1", id, label, input);
  const expand = (id, key, label, data, size) =>
    hmac(key, Buffer.from([0, size]), "HPKE-v1", id, label, data, Buffer.from([1])).subarray(0, size);
  const shared = expand(kem, extract(kem, "", "eae_prk", dh), "shared_secret", Buffer.concat([enc, receiver]), 32);
  const context = Buffer.concat([Buffer.from([0]), extract(suite, "", "psk_id_hash", ""), extract(suite, "", "info_hash", info)]);
  const secret = extract(suite, shared, "secret", "");
  const aes = c.createCipheriv("aes-128-gcm", expand(suite, secret, "key", context, 16), expand(suite, secret, "base_nonce", context, 12));
  return Buffer.concat([enc, aes.update(plain), aes.final(), aes.getAuthTag()]);
}

const at = 1798156800; // 2026-12-25 00:00 UTC
const grant = { t: count(0x40, 32).toString("hex"), e: "prod", n: count(0x10, 16).toString("hex"), s: b64(count(0, 32)), x: at + 7 * 86400 };
const g = b64(seal(publicRaw(relayPrivate), "sukrara-push-grant-1", JSON.stringify(grant)));

const payloadKey = count(0x20, 32), nonce = count(0x60, 12);
// The shape of what is inside, not real events: their ids and signatures are PROTOCOL-v2's matter.
const event = (kind) => ({ id: "00".repeat(32), pubkey: "11".repeat(32), created_at: at, kind, tags: [["gk", "0123abcd"]], content: "…", sig: "22".repeat(64) });
const plain = JSON.stringify([event(21078), event(21079)]);
const chacha = c.createCipheriv("chacha20-poly1305", payloadKey, nonce, { authTagLength: 16 });
chacha.setAAD(Buffer.from("sukrara-push-1"), { plaintextLength: Buffer.byteLength(plain) });
const d = b64(Buffer.concat([nonce, chacha.update(plain, "utf8"), chacha.final(), chacha.getAuthTag()]));

const ids = { ring: "00000000-0000-4000-8000-000000000001", read: "00000000-0000-4000-8000-000000000002", stop: "00000000-0000-4000-8000-000000000003" };
const how = { ring: '"sound":"push.caf","interruption-level":"time-sensitive",', read: '"interruption-level":"passive",' };
const messages = Object.entries(ids).map(([kind, i]) => {
  const m = { g, c: kind, i, at, ttl: kind === "stop" ? 0 : kind === "ring" ? 600 : 300, d: kind === "stop" ? "" : d };
  const signed = ["sukrara-push-1", m.c, m.i, m.at, m.ttl, m.d].join("\n");
  const message = { ...m, h: b64(hmac(count(0, 32), signed)) };
  if (kind === "stop") return { signed, message };
  const payload = `{"aps":{"alert":{"title-loc-key":"push_${kind}_title","loc-key":"push_${kind}_body"},${how[kind]}"mutable-content":1},"d":"${d}"}`;
  const headers = {
    "apns-topic": "app.mauri.sukrara", "apns-push-type": "alert", "apns-priority": "10",
    "apns-expiration": String(at + m.ttl), "apns-id": i, "apns-collapse-id": `${grant.n}.${kind}`,
  };
  return { signed, message, apns: { path: `/3/device/${grant.t}`, headers, payload } };
});

const vectors = {
  about: "PROTOCOL-push.md, held to the byte: Android (seals d, signs messages), the iPhone (makes grants, gets payloads, opens d) and the relay. Written by generate.mjs. All keys are public test values. `payload` is the exact text the iPhone gets, `signed` the exact text under the message's h; the relay's clock is `now`.",
  now: at,
  relay: { private: b64(relayPrivate), public: b64(publicRaw(relayPrivate)) },
  grant: { plain: JSON.stringify(grant), info: "sukrara-push-grant-1", ephemeral: b64(ephemeral), sealed: g },
  sealed: { key: b64(payloadKey), nonce: b64(nonce), aad: "sukrara-push-1", plain, d },
  messages,
};
const text = JSON.stringify(vectors, null, 2) + "\n";
if (process.argv.includes("--check")) {
  if (readFileSync(file, "utf8") !== text) throw new Error("vectors.json isn't what generate.mjs writes");
} else writeFileSync(file, text);

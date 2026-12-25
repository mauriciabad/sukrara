// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// HPKE (RFC 9180), base mode, one message: X25519, HKDF-SHA256, AES-128-GCM. The suite of the RFC's own first test
// vector (A.1), which test/hpke_test.ts runs. On the iPhone it is CryptoKit's `HPKE`.

export type Bytes = Uint8Array<ArrayBuffer>;

export const utf8 = (text: string): Bytes => new TextEncoder().encode(text);

export function concat(...parts: Uint8Array[]): Bytes {
  const all = new Uint8Array(parts.reduce((sum, part) => sum + part.length, 0));
  let at = 0;
  for (const part of parts) {
    all.set(part, at);
    at += part.length;
  }
  return all;
}

const KEM = concat(utf8("KEM"), new Uint8Array([0, 0x20]));
const SUITE = concat(utf8("HPKE"), new Uint8Array([0, 0x20, 0, 1, 0, 1]));
const NONE = new Uint8Array(0);
const PKCS8 = new Uint8Array([0x30, 0x2e, 2, 1, 0, 0x30, 5, 6, 3, 0x2b, 0x65, 0x6e, 4, 0x22, 4, 0x20]);
const BASE_POINT = new Uint8Array(32).fill(9, 0, 1);

async function hmac(key: Bytes, data: Bytes): Promise<Bytes> {
  // An empty key and 32 zeros are the same HMAC key; WebCrypto refuses the empty one.
  const raw = key.length ? key : new Uint8Array(32);
  const k = await crypto.subtle.importKey("raw", raw, { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  return new Uint8Array(await crypto.subtle.sign("HMAC", k, data));
}

const extract = (suite: Bytes, salt: Bytes, label: string, input: Bytes) =>
  hmac(salt, concat(utf8("HPKE-v1"), suite, utf8(label), input));

/** One block of HKDF is enough: nothing here is longer than 32 bytes. */
const expand = async (suite: Bytes, secret: Bytes, label: string, info: Bytes, size: number) =>
  (await hmac(
    secret,
    concat(new Uint8Array([0, size]), utf8("HPKE-v1"), suite, utf8(label), info, new Uint8Array([1])),
  )).slice(0, size);

async function x25519(privateKey: Bytes, publicKey: Bytes): Promise<Bytes> {
  const own = await crypto.subtle.importKey("pkcs8", concat(PKCS8, privateKey), "X25519", false, ["deriveBits"]);
  const other = await crypto.subtle.importKey("raw", publicKey, "X25519", false, []);
  return new Uint8Array(await crypto.subtle.deriveBits({ name: "X25519", public: other }, own, 256));
}

export const publicKey = (privateKey: Bytes) => x25519(privateKey, BASE_POINT);

async function aes(shared: Bytes, enc: Bytes, receiver: Bytes, info: Bytes, use: "encrypt" | "decrypt") {
  const prk = await extract(KEM, NONE, "eae_prk", shared);
  const secret0 = await expand(KEM, prk, "shared_secret", concat(enc, receiver), 32);
  const context = concat(
    new Uint8Array([0]),
    await extract(SUITE, NONE, "psk_id_hash", NONE),
    await extract(SUITE, NONE, "info_hash", info),
  );
  const secret = await extract(SUITE, secret0, "secret", NONE);
  const key = await expand(SUITE, secret, "key", context, 16);
  const iv = await expand(SUITE, secret, "base_nonce", context, 12);
  return { key: await crypto.subtle.importKey("raw", key, "AES-GCM", false, [use]), iv };
}

/** Opens `enc (32 bytes) | ciphertext | tag`. Throws when it wasn't sealed to this key with this info. */
export async function open(privateKey: Bytes, info: Bytes, sealed: Bytes, aad: Bytes = NONE): Promise<Bytes> {
  const enc = sealed.slice(0, 32);
  const receiver = await publicKey(privateKey);
  const { key, iv } = await aes(await x25519(privateKey, enc), enc, receiver, info, "decrypt");
  return new Uint8Array(
    await crypto.subtle.decrypt({ name: "AES-GCM", iv, additionalData: aad }, key, sealed.slice(32)),
  );
}

/** What the iPhone does; here for `try.ts` and the tests. `ephemeral` is fixed only in test vectors. */
export async function seal(
  receiver: Bytes,
  info: Bytes,
  plain: Bytes,
  ephemeral: Bytes = crypto.getRandomValues(new Uint8Array(32)),
  aad: Bytes = NONE,
): Promise<Bytes> {
  const enc = await publicKey(ephemeral);
  const { key, iv } = await aes(await x25519(ephemeral, receiver), enc, receiver, info, "encrypt");
  const sealed = await crypto.subtle.encrypt({ name: "AES-GCM", iv, additionalData: aad }, key, plain);
  return concat(enc, new Uint8Array(sealed));
}

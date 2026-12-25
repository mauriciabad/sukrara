// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The phones' side, as short as it gets: the grant an iPhone makes and the message a wearer's phone sends.
// For `try.ts` and the tests; Android and the iPhone have their own, held to the same vectors.

import { type Bytes, seal, utf8 } from "./hpke.ts";
import { decode, encode, GRANT_INFO, signed } from "./relay.ts";

export interface Grant {
  t: string;
  e: "prod" | "dev";
  n: string;
  s: string;
  x: number;
}

export const random = (size: number) => crypto.getRandomValues(new Uint8Array(size));
export const hex = (bytes: Uint8Array) => Array.from(bytes, (byte) => byte.toString(16).padStart(2, "0")).join("");

export function newGrant(device: string, more: Partial<Grant> = {}): Grant {
  const x = Math.floor(Date.now() / 1000) + 30 * 86400;
  return { t: device, e: "prod", n: hex(random(16)), s: encode(random(32)), x, ...more };
}

export const sealGrant = async (relayKey: string, grant: Grant, ephemeral?: Bytes) =>
  encode(await seal(decode(relayKey), GRANT_INFO, utf8(JSON.stringify(grant)), ephemeral));

export async function message(g: string, s: string, more: Record<string, unknown> = {}) {
  const at = Math.floor(Date.now() / 1000);
  const m = { g, c: "ring", i: crypto.randomUUID() as string, at, ttl: 600, d: "", ...more };
  const key = await crypto.subtle.importKey("raw", decode(s), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  return { ...m, h: encode(new Uint8Array(await crypto.subtle.sign("HMAC", key, signed(m)))) };
}

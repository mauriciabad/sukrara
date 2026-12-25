// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// What the tests share: made-up keys (new ones each run) and a stand-in for Apple.

import { type Env, Gate, handle, type Post, type State } from "../relay.ts";
import { encode } from "../relay.ts";
import { type Grant, message, newGrant, random, sealGrant } from "../client.ts";

export function equal(got: unknown, want: unknown, what = "") {
  const [a, b] = [JSON.stringify(got), JSON.stringify(want)];
  if (a !== b) throw new Error(`${what}\n got ${a}\nwant ${b}`);
}

export async function p8(): Promise<string> {
  const pair = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign", "verify"]);
  const raw = new Uint8Array(await crypto.subtle.exportKey("pkcs8", pair.privateKey));
  const [begin, end] = ["BEGIN", "END"].map((word) => `-----${word} PRIVATE KEY-----`);
  return `${begin}\n${btoa(String.fromCharCode(...raw)).replace(/.{64}/g, "$&\n")}\n${end}\n`;
}

export const newEnv = async (more: Partial<Env> = {}): Promise<Env> => ({
  APP: "app.mauri.sukrara",
  TEAM_ID: "TEAM000000",
  APNS_KEY_ID: "KEY0000000",
  APNS_KEY: await p8(),
  RELAY_KEY: encode(random(32)),
  DAILY_LIMIT: "100000",
  ...more,
});

export interface Push {
  url: string;
  headers: Record<string, string>;
  body: string;
}
/** Answers in order; the last one stays. A number is a status, "close" a lost connection, "silent" no answer at all. */
export type Reply = number | "close" | "silent" | [number, string];

export function apple(...replies: Reply[]) {
  const pushes: Push[] = [];
  const post: Post = (url, init) => {
    pushes.push({ url, headers: init.headers as Record<string, string>, body: init.body as string });
    const reply = replies.length > 1 ? replies.shift()! : replies[0] ?? 200;
    if (reply === "close") return Promise.reject(new TypeError("connection closed"));
    if (reply === "silent") {
      return new Promise((_, reject) => init.signal!.addEventListener("abort", () => reject(init.signal!.reason)));
    }
    const [status, reason] = typeof reply === "number" ? [reply, ""] : reply;
    return Promise.resolve(new Response(reason ? JSON.stringify({ reason }) : null, { status }));
  };
  return { pushes, post };
}

/** A relay with its Apple, and a follower whose grant the wearer holds. */
export async function setUp(replies: Reply[] = [], more: Partial<Env> = {}, state?: State) {
  const env = await newEnv(more);
  const gate = new Gate(env, state);
  const { pushes, post } = apple(...replies);
  const request = (init?: RequestInit, path = "/v1") =>
    handle(new Request(`https://relay.test${path}`, init), env, gate.take, post);
  const about = async () => await (await request()).json();
  const { key } = await about();
  const grant = async (more: Partial<Grant> = {}) => {
    const made = newGrant("ab".repeat(32), more);
    const sealed = await sealGrant(key, made);
    return { made, message: (m: Record<string, unknown> = {}) => message(sealed, made.s, m) };
  };
  const send = async (...m: unknown[]) => {
    const response = await request({ method: "POST", body: JSON.stringify({ v: 1, m }) });
    return (await response.json()).r;
  };
  return { env, gate, pushes, request, about, grant, send, key };
}

/** Runs with the clock moved by `seconds()`. */
export async function withClock(work: (move: (seconds: number) => void) => Promise<void>) {
  const real = Date.now;
  let offset = 0;
  Date.now = () => real() + offset * 1000;
  try {
    await work((by) => offset += by);
  } finally {
    Date.now = real;
  }
}

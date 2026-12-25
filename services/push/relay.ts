// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The push relay: takes sealed messages from a wearer's phone and hands them to Apple's push service (APNs), which
// alone can wake a locked iPhone. The protocol is contracts/protocol/PROTOCOL-push.md; README.md says how to run it.
//
// Nothing in this folder logs, and no address of a sender is ever read. Keep it so: test/relay_test.ts checks it.

import { type Bytes, open, publicKey, utf8 } from "./hpke.ts";

export interface Env {
  /** The app's bundle id: the one APNs topic this relay pushes to. */
  APP: string;
  TEAM_ID: string;
  /** Apple's keys (.p8). One key works for one environment: the store's apps, or builds from Xcode (DEV). */
  APNS_KEY_ID: string;
  APNS_KEY: string;
  APNS_DEV_KEY_ID?: string;
  APNS_DEV_KEY?: string;
  /** 32 random bytes in base64: the key that grants are sealed to. */
  RELAY_KEY: string;
  /** Requests a day the host allows, for the warning at half. None: no limit. */
  DAILY_LIMIT?: string;
}

const VERSION = 1;
/** Six messages at once: a Worker may wait for six answers at a time, so no alert queues behind another. */
export const MAX_MESSAGES = 6;
export const MAX_BODY = 32 * 1024;
/** With Apple's part (under 200 bytes) this stays below APNs' 4,096. */
export const MAX_SEALED = 3800;
const MAX_TTL = 3600;
/** A grant is good for 30 days; the rest is for clocks and time zones gone wrong. A stop is kept as long as its grant. */
const MAX_GRANT = 60 * 86400;
/** How far a sender's clock may be off, in seconds. */
export const CLOCK = 120;

/** Milliseconds. A try that gets no answer is given up; all tries together end within `total`. */
export const times = { waits: [0, 300, 1000, 2500], oneTry: 4000, total: 10_000, gate: 1500 };

/** What became of one message. PROTOCOL-push.md says what the sender does with each. */
export type Answer = "sent" | "later" | "limit" | "clock" | "used" | "gone" | "grant" | "bad" | "broken" | "stopped";
type Place = "prod" | "dev";
type Kind = "ring" | "read" | "stop";

/** The part of APNs we need, so that tests can stand in for it. */
export type Post = (url: string, init: RequestInit) => Promise<Response>;

// --- The gate: the only memory. Limits, used message ids, Apple's token, today's numbers.

/** Messages at once, and per second after that. Per wearer and follower: one wearer can't use up another's. */
const LIMITS = { ring: { burst: 10, rate: 6 / 60 }, read: { burst: 10, rate: 4 / 60 } };
/** After this many seconds untouched, both limits are full again and every used id is too old to come back. */
const FORGET = 2 * CLOCK;
const MAX_SLOTS = 5000;

export interface Ask {
  slot: string;
  c: Kind;
  i: string;
  at: number;
  /** Until when the grant is good. */
  x: number;
}
interface Slot {
  t: number;
  ring: number;
  read: number;
  used: Record<string, number>;
}
export interface State {
  day: string;
  requests: number;
  failed: number;
  refused: number;
  slots: Record<string, Slot>;
  tokens: { [place in Place]?: { from: string; iat: number; jwt: string } };
}
export interface Pass {
  answers: ("go" | Answer)[];
  tokens: { [place in Place]?: string };
  requests: number;
  failed: number;
  refused: boolean;
  /** The Worker's own memory answered, not the gate. */
  alone?: boolean;
}
export interface Trouble {
  later: number;
  broken: boolean;
}
export type Take = (asks: Ask[], trouble?: Trouble) => Promise<Pass>;

/** Wearers that somebody no longer wants pushes from: slot and until when. */
export interface Stops {
  has(slot: string, now: number): boolean;
  add(slot: string, until: number): void;
  forget(now: number): void;
}

/** In memory, for a server of one's own and for the stand-in. Cloudflare's are rows of their own (worker.ts). */
class StopsInMemory implements Stops {
  private all = new Map<string, number>();
  has = (slot: string, now: number) => (this.all.get(slot) ?? 0) >= now;
  add = (slot: string, until: number) => void this.all.set(slot, Math.max(until, this.all.get(slot) ?? 0));
  forget(now: number) {
    for (const [slot, until] of this.all) if (until < now) this.all.delete(slot);
  }
}

export class Gate {
  constructor(
    private env: Env,
    private state: State = { day: "", requests: 0, failed: 0, refused: 0, slots: {}, tokens: {} },
    private save: (state: State) => Promise<void> = () => Promise.resolve(),
    private stops: Stops = new StopsInMemory(),
  ) {}

  /** One at a time, or two requests would each make a new token for Apple, which refuses that. */
  private turn: Promise<unknown> = Promise.resolve();

  /** Called once for every request, junk too, so that `requests` is what the host counts. */
  take: Take = (asks, trouble) => {
    const mine = this.turn.then(() => this.work(asks, trouble));
    this.turn = mine.catch(() => {});
    return mine;
  };

  private async work(asks: Ask[], trouble?: Trouble): Promise<Pass> {
    const now = seconds();
    const state = this.state;
    const day = new Date(now * 1000).toISOString().slice(0, 10);
    if (state.day !== day) {
      Object.assign(state, { day, requests: 0, failed: 0 });
      this.stops.forget(now);
    }
    if (trouble) {
      state.failed += trouble.later;
      if (trouble.broken) state.refused = now;
    } else state.requests++;
    this.forget(now);
    const answers = asks.map((ask) => this.admit(ask, now));
    const prod = await this.token("prod", now);
    const dev = await this.token("dev", now);
    await this.save(state);
    const refused = now - state.refused < 3600;
    return { answers, tokens: { prod, dev }, requests: state.requests, failed: state.failed, refused };
  }

  private admit({ slot: name, c, i, at, x }: Ask, now: number): "go" | Answer {
    if (c === "stop") {
      this.stops.add(name, x);
      return "stopped";
    }
    if (this.stops.has(name, now)) return "grant";
    const slots = this.state.slots;
    const old = Object.hasOwn(slots, name) ? slots[name] : undefined;
    const slot: Slot = old ?? { t: now, ring: LIMITS.ring.burst, read: LIMITS.read.burst, used: {} };
    if (Object.hasOwn(slot.used, i)) return "used";
    const passed = Math.max(0, now - slot.t);
    for (const kind of ["ring", "read"] as const) {
      slot[kind] = Math.min(LIMITS[kind].burst, slot[kind] + passed * LIMITS[kind].rate);
    }
    slot.t = now;
    slots[name] = slot;
    if (slot[c] < 1) return "limit";
    slot[c]--;
    slot.used[i] = at + CLOCK;
    return "go";
  }

  private forget(now: number) {
    const slots = this.state.slots;
    for (const [name, slot] of Object.entries(slots)) {
      for (const [i, until] of Object.entries(slot.used)) if (until < now) delete slot.used[i];
      if (now - slot.t > FORGET) delete slots[name];
    }
    // Only somebody flooding the relay gets here. Limits start afresh; no alert is refused for it.
    if (Object.keys(slots).length > MAX_SLOTS) this.state.slots = {};
  }

  /** Apple wants its token renewed after 20 minutes at the earliest and 60 at the latest. */
  private async token(place: Place, now: number): Promise<string | undefined> {
    const { TEAM_ID, APNS_KEY_ID, APNS_KEY, APNS_DEV_KEY_ID, APNS_DEV_KEY } = this.env;
    const [id, pem] = place === "prod" ? [APNS_KEY_ID, APNS_KEY] : [APNS_DEV_KEY_ID, APNS_DEV_KEY];
    if (!id || !pem) return undefined;
    // Made from exactly these settings: a corrected one must work at once.
    const from = encode(
      new Uint8Array(await crypto.subtle.digest("SHA-256", utf8([TEAM_ID, id, pem].join("\n")))),
    );
    const kept = this.state.tokens[place];
    if (kept?.from === from && Math.abs(now - kept.iat) < 40 * 60) return kept.jwt;
    try {
      const der = decode(pem.replace(/-----[^-]+-----|\s/g, ""));
      const curve = { name: "ECDSA", namedCurve: "P-256" };
      const key = await crypto.subtle.importKey("pkcs8", der, curve, false, ["sign"]);
      const part = (value: unknown) => encode(utf8(JSON.stringify(value)));
      const text = `${part({ alg: "ES256", kid: id })}.${part({ iss: TEAM_ID, iat: now })}`;
      const signature = await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, key, utf8(text));
      const jwt = `${text}.${encode(new Uint8Array(signature))}`;
      this.state.tokens[place] = { from, iat: now, jwt };
      return jwt;
    } catch {
      return undefined; // Not a key: every push answers "broken", and GET says so.
    }
  }
}

// --- One message

interface Message {
  ask: Ask;
  device: string;
  place: Place;
  ttl: number;
  d: string;
}

const isText = (value: unknown, pattern: RegExp): value is string => typeof value === "string" && pattern.test(value);
const isWhole = (value: unknown): value is number => Number.isSafeInteger(value) && (value as number) >= 0;

/** What the sender signs with the grant's secret. */
export const signed = (m: { c: string; i: string; at: number; ttl: number; d: string }) =>
  utf8(["sukrara-push-1", m.c, m.i, m.at, m.ttl, m.d].join("\n"));

export const GRANT_INFO = utf8("sukrara-push-grant-1");

async function read(relayKey: Bytes, raw: unknown, now: number): Promise<Message | Answer> {
  const m = (raw ?? {}) as Record<string, unknown>;
  const { g, c, i, at, ttl, d, h } = m;
  if (
    !isText(g, /^[\w-]{80,800}$/) || !isText(h, /^[\w-]{43}$/) || !isText(c, /^(ring|read|stop)$/) ||
    !isText(i, /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/) || !isWhole(at) || !isWhole(ttl) || ttl > MAX_TTL ||
    !isText(d, /^[\w-]*$/) || d.length > MAX_SEALED
  ) return "bad";
  try {
    const grant = JSON.parse(new TextDecoder().decode(await open(relayKey, GRANT_INFO, decode(g))));
    const { t, e, n, s, x } = grant;
    if (
      !isText(t, /^([0-9a-f]{2}){16,100}$/) || !isText(e, /^(prod|dev)$/) || !isText(n, /^[0-9a-f]{32}$/) ||
      !isText(s, /^[\w-]{43}$/) || !isWhole(x) || x < now || x > now + MAX_GRANT
    ) return "grant";
    const hmac = { name: "HMAC", hash: "SHA-256" };
    const key = await crypto.subtle.importKey("raw", decode(s), hmac, false, ["verify"]);
    if (!await crypto.subtle.verify("HMAC", key, decode(h), signed({ c, i, at, ttl, d }))) return "grant";
    if (Math.abs(now - at) > CLOCK) return "clock";
    return { ask: { slot: n, c: c as Kind, i, at, x }, device: t, place: e as Place, ttl, d };
  } catch {
    return "grant";
  }
}

/** What the iPhone gets, to the byte (contracts/protocol/push/vectors.json). The words are the app's own. */
export function payload(c: "ring" | "read", d: string): string {
  const alert = { "title-loc-key": `push_${c}_title`, "loc-key": `push_${c}_body` };
  const how = c === "ring"
    ? { sound: "push.caf", "interruption-level": "time-sensitive" }
    : { "interruption-level": "passive" };
  return JSON.stringify({ aps: { alert, ...how, "mutable-content": 1 }, d });
}

export const HOSTS = { prod: "https://api.push.apple.com", dev: "https://api.sandbox.push.apple.com" };

async function push(env: Env, m: Message, jwt: string | undefined, post: Post): Promise<Answer> {
  if (!jwt) return m.place === "dev" && !env.APNS_DEV_KEY ? "grant" : "broken";
  const c = m.ask.c as "ring" | "read";
  const headers = {
    authorization: `bearer ${jwt}`,
    "apns-topic": env.APP,
    "apns-push-type": "alert",
    "apns-priority": "10",
    "apns-expiration": String(m.ttl && seconds() + m.ttl),
    "apns-id": m.ask.i,
    "apns-collapse-id": `${m.ask.slot}.${c}`,
  };
  const end = Date.now() + times.total;
  for (const wait of times.waits) {
    const left = end - Date.now() - wait;
    if (left <= 0) break;
    await new Promise((done) => setTimeout(done, wait));
    try {
      const signal = AbortSignal.timeout(Math.min(times.oneTry, left));
      const url = `${HOSTS[m.place]}/3/device/${m.device}`;
      const answer = await post(url, { method: "POST", headers, body: payload(c, m.d), signal });
      if (answer.status === 200) {
        answer.body?.cancel().catch(() => {});
        return "sent";
      }
      const { reason } = await answer.json().catch(() => ({})) as { reason?: string };
      if (answer.status === 410 || reason === "BadDeviceToken" || reason === "DeviceTokenNotForTopic") return "gone";
      if (answer.status === 413) return "bad";
      if (answer.status !== 429 && answer.status < 500 && reason !== "IdleTimeout") return "broken"; // Our key or our request: no use trying again.
    } catch {
      // No answer, or a closed connection: try again.
    }
  }
  return "later";
}

// --- The request

export async function handle(request: Request, env: Env, take: Take, post: Post): Promise<Response> {
  const say = (status: number, value: Record<string, unknown>) =>
    Response.json({ v: VERSION, now: seconds(), ...value }, { status, headers: { "cache-control": "no-store" } });

  // First of all, and outside any `try`: with a relay key that isn't one, every phone would be told its grant is bad.
  const relayKey = decode(env.RELAY_KEY);
  const key = encode(await publicKey(relayKey));

  const known = new URL(request.url).pathname === "/v1";
  if (!known || request.method !== "POST") {
    const { requests, failed, refused, alone = false } = await take([]);
    if (!known) return say(404, { error: "path" });
    if (request.method !== "GET") return say(405, { error: "method" });
    const limit = Number(env.DAILY_LIMIT);
    const used = limit ? Math.round(100 * requests / limit) : null;
    return say(200, { app: env.APP, key, used, failed, refused, alone });
  }

  const body = await readBody(request);
  const wrong = body === null
    ? "size"
    : body === undefined
    ? "bad"
    : body.v !== VERSION
    ? "version"
    : !isBatch(body.m)
    ? "bad"
    : null;
  const batch = wrong ? [] : body!.m as unknown[];
  const now = seconds();
  const messages = await Promise.all(batch.map((raw) => read(relayKey, raw, now)));
  const asks = messages.filter((m) => typeof m !== "string").map((m) => m.ask);
  const pass = await take(asks);
  if (wrong) return say(wrong === "size" ? 413 : 400, { error: wrong });

  const passed = pass.answers[Symbol.iterator]();
  const r = await Promise.all(messages.map((m): Answer | Promise<Answer> => {
    if (typeof m === "string") return m;
    const answer = passed.next().value as "go" | Answer;
    return answer === "go" ? push(env, m, pass.tokens[m.place], post) : answer;
  }));
  const later = r.filter((answer) => answer === "later").length;
  const broken = r.includes("broken");
  if (later || broken) await take([], { later, broken });
  return say(200, { r });
}

const isBatch = (m: unknown) => Array.isArray(m) && m.length > 0 && m.length <= MAX_MESSAGES;

/** The body as JSON; `null` when it is too big, `undefined` when it isn't an object. */
async function readBody(request: Request): Promise<Record<string, unknown> | null | undefined> {
  let text = "";
  const decoder = new TextDecoder();
  let size = 0;
  try {
    for await (const chunk of request.body ?? []) {
      size += chunk.length;
      if (size > MAX_BODY) return null;
      text += decoder.decode(chunk, { stream: true });
    }
    const value = JSON.parse(text);
    return typeof value === "object" && value ? value : undefined;
  } catch {
    return undefined;
  }
}

const seconds = () => Math.floor(Date.now() / 1000);

/** Base64, plain or URL-safe, with or without padding. */
export function decode(text: string): Bytes {
  const plain = text.trim().replaceAll("-", "+").replaceAll("_", "/");
  return Uint8Array.from(atob(plain), (letter) => letter.charCodeAt(0));
}

/** URL-safe base64 without padding. */
export function encode(bytes: Uint8Array): string {
  return btoa(String.fromCharCode(...bytes)).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
}

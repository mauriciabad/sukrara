// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The relay on Cloudflare. Workers share no memory, so the gate lives in one Durable Object that all of them ask.

import {
  type Ask,
  type Env,
  Gate,
  handle,
  type Pass,
  type Post,
  type State,
  type Stops,
  type Take,
  times,
  type Trouble,
} from "./relay.ts";

// The few of Cloudflare's types we use, so that nothing has to be installed.
interface Storage {
  get(key: string): Promise<State | undefined>;
  put(key: string, value: State): Promise<void>;
  sql: { exec(query: string, ...values: (string | number)[]): { toArray(): unknown[] } };
}
interface Context {
  storage: Storage;
  blockConcurrencyWhile(work: () => Promise<void>): Promise<void>;
}
interface CloudflareEnv extends Env {
  GATE: { idFromName(name: string): unknown; get(id: unknown): { fetch: Post } };
}

/** A row for each, so that no flood of made-up stops can push out or refuse a real one. */
function stops({ sql }: Storage): Stops {
  sql.exec("CREATE TABLE IF NOT EXISTS stops (slot TEXT PRIMARY KEY, until INTEGER) WITHOUT ROWID");
  return {
    has: (slot, now) => sql.exec("SELECT 1 FROM stops WHERE slot = ? AND until >= ?", slot, now).toArray().length > 0,
    add: (slot, until) =>
      void sql.exec(
        "INSERT INTO stops VALUES (?, ?) ON CONFLICT DO UPDATE SET until = max(until, excluded.until)",
        slot,
        until,
      ),
    forget: (now) => void sql.exec("DELETE FROM stops WHERE until < ?", now),
  };
}

export class GateObject {
  private gate!: Gate;

  constructor(context: Context, env: Env) {
    context.blockConcurrencyWhile(async () => {
      const kept = await context.storage.get("state");
      this.gate = new Gate(env, kept, (state) => context.storage.put("state", state), stops(context.storage));
    });
  }

  async fetch(request: Request): Promise<Response> {
    const [asks, trouble] = await request.json() as [Ask[], Trouble?];
    return Response.json(await this.gate.take(asks, trouble));
  }
}

/** Without the gate (Cloudflare trouble, its own daily limit) this Worker's own memory stands in: limits are looser, alerts go on. */
let standIn: Gate | undefined;
/** The gate's last tokens for Apple, good for 5 more minutes at least: Apple may refuse a new one from every Worker. */
let last: { tokens: Pass["tokens"]; at: number } | undefined;

const taker = (env: CloudflareEnv): Take => async (asks, trouble) => {
  try {
    const answer = await env.GATE.get(env.GATE.idFromName("gate")).fetch("https://gate/", {
      method: "POST",
      body: JSON.stringify([asks, trouble ?? undefined]),
      signal: AbortSignal.timeout(times.gate),
    });
    if (!answer.ok) throw new Error();
    const pass = await answer.json() as Pass;
    last = { tokens: pass.tokens, at: Date.now() };
    return pass;
  } catch {
    const pass = await (standIn ??= new Gate(env)).take(asks, trouble);
    if (last && Date.now() - last.at < 15 * 60_000) pass.tokens = last.tokens;
    // A stop that only this Worker remembers isn't one.
    const answers = pass.answers.map((answer) => answer === "stopped" ? "later" : answer);
    return { ...pass, answers, alone: true };
  }
};

export const relay = (post: Post) => ({
  fetch: (request: Request, env: CloudflareEnv) => handle(request, env, taker(env), post),
});

export default relay((url, init) => fetch(url, init));

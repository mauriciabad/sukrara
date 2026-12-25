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
  type Take,
  times,
  type Trouble,
} from "./relay.ts";

// The few of Cloudflare's types we use, so that nothing has to be installed.
interface Storage {
  get(key: string): Promise<State | undefined>;
  put(key: string, value: State): Promise<void>;
}
interface Context {
  storage: Storage;
  blockConcurrencyWhile(work: () => Promise<void>): Promise<void>;
}
interface CloudflareEnv extends Env {
  GATE: { idFromName(name: string): unknown; get(id: unknown): { fetch: Post } };
}

export class GateObject {
  private gate!: Gate;

  constructor(context: Context, env: Env) {
    context.blockConcurrencyWhile(async () => {
      const kept = await context.storage.get("state");
      this.gate = new Gate(env, kept, (state) => context.storage.put("state", state));
    });
  }

  async fetch(request: Request): Promise<Response> {
    const [asks, trouble] = await request.json() as [Ask[], Trouble?];
    return Response.json(await this.gate.take(asks, trouble));
  }
}

/** Without the gate (Cloudflare trouble, its own daily limit) this Worker's own memory stands in: limits are looser, alerts go on. */
let standIn: Gate | undefined;

const taker = (env: CloudflareEnv): Take => async (asks, trouble) => {
  try {
    const answer = await env.GATE.get(env.GATE.idFromName("gate")).fetch("https://gate/", {
      method: "POST",
      body: JSON.stringify([asks, trouble ?? undefined]),
      signal: AbortSignal.timeout(times.gate),
    });
    if (!answer.ok) throw new Error();
    return await answer.json() as Pass;
  } catch {
    return { ...await (standIn ??= new Gate(env)).take(asks, trouble), alone: true };
  }
};

export const relay = (post: Post) => ({
  fetch: (request: Request, env: CloudflareEnv) => handle(request, env, taker(env), post),
});

export default relay((url, init) => fetch(url, init));

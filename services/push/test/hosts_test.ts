// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The two hosts as they really run: server.ts as a process of its own, worker.ts with Cloudflare's gate, and (only when
// WORKER_URL says where) the same Worker inside Cloudflare's own runtime, `wrangler dev`. No network beyond this machine.

import { DatabaseSync } from "node:sqlite";
import { hex, message, newGrant, random, sealGrant } from "../client.ts";
import { type Post, type State } from "../relay.ts";
import { GateObject, relay } from "../worker.ts";
import { apple, equal, newEnv } from "./fake.ts";

const post = async (address: string, ...m: unknown[]) =>
  await (await fetch(address, { method: "POST", body: JSON.stringify({ v: 1, m }) })).json();

async function serve(port: number, env: Record<string, string>) {
  const child = new Deno.Command(Deno.execPath(), {
    args: ["run", "--no-prompt", "--allow-env", "--allow-net=127.0.0.1,0.0.0.0", "server.ts"],
    cwd: new URL("..", import.meta.url),
    env: { ...env, PORT: String(port), NO_COLOR: "1" },
    stdout: "piped",
    stderr: "piped",
  }).spawn();
  const address = `http://127.0.0.1:${port}/v1`;
  for (let i = 0; i < 100; i++) {
    try {
      await (await fetch(address)).body?.cancel();
      break;
    } catch {
      await new Promise((done) => setTimeout(done, 100));
    }
  }
  return {
    address,
    stop: async () => {
      child.kill();
      const { stdout, stderr } = await child.output();
      return new TextDecoder().decode(stdout) + new TextDecoder().decode(stderr);
    },
  };
}

Deno.test("the server: about itself, a message, one in front of another, and not a word printed", async () => {
  const own = await serve(18473, await newEnv() as unknown as Record<string, string>);
  const front = await serve(18474, { UPSTREAM: own.address });
  const dead = await serve(18475, { UPSTREAM: "http://127.0.0.1:9/v1" });
  try {
    const about = await (await fetch(front.address)).json();
    equal(about.app, "app.mauri.sukrara");
    const grant = newGrant(hex(random(32)));
    const m = await message(await sealGrant(about.key, grant), grant.s);
    const forged = { ...m, h: "A".repeat(43) };
    equal((await post(front.address, forged, {})).r, ["grant", "bad"], "in front");
    // Apple is out of reach here (no permission for that host): the truth is "later".
    equal((await post(own.address, m)).r, ["later"], "itself");
    const big = await fetch(front.address, { method: "POST", body: "x".repeat(40_000) });
    equal(big.status, 413);
    await big.body?.cancel();
    const unreachable = await fetch(dead.address);
    equal(unreachable.status, 502);
    await unreachable.body?.cancel();
  } finally {
    const printed = [await front.stop(), await own.stop(), await dead.stop()];
    equal(printed, ["", "", ""], "printed");
  }
});

Deno.test("the Worker: limits survive the gate's sleep; without the gate alerts go on", async () => {
  const env = await newEnv();
  let kept: State | undefined;
  const db = new DatabaseSync(":memory:");
  const context = {
    storage: {
      sql: {
        exec: (query: string, ...values: (string | number)[]) => {
          const rows = db.prepare(query).all(...values);
          return { toArray: () => rows };
        },
      },
      get: () => Promise.resolve(structuredClone(kept)),
      put: (_: string, state: State) => {
        kept = structuredClone(state);
        return Promise.resolve();
      },
    },
    blockConcurrencyWhile: (work: () => Promise<void>) => void (ready = work()),
  };
  let ready: Promise<void> | undefined;
  let down = false;
  // A new object for every call: as if the gate had slept in between.
  const gate: Post = async (url, init) => {
    if (down) throw new Error("gate down");
    // deno-lint-ignore no-explicit-any
    const object = new GateObject(context as any, env);
    await ready;
    return object.fetch(new Request(url, init));
  };
  const { pushes, post } = apple();
  const worker = relay(post);
  const bound = { ...env, GATE: { idFromName: (name: string) => name, get: () => ({ fetch: gate }) } };
  const ask = async (init?: RequestInit) =>
    await (await worker.fetch(new Request("https://relay.test/v1", init), bound)).json();
  const send = (m: unknown) => ask({ method: "POST", body: JSON.stringify({ v: 1, m: [m] }) });

  const { key, alone } = await ask();
  equal(alone, false);
  const grant = newGrant(hex(random(32)));
  const g = await sealGrant(key, grant);
  const m = await message(g, grant.s);
  equal([(await send(m)).r, (await send(m)).r], [["sent"], ["used"]]);
  equal(new Set(pushes.map((push) => push.headers.authorization)).size, 1);
  down = true;
  equal((await send(await message(g, grant.s))).r, ["sent"]);
  equal((await ask()).alone, true);
  equal(new Set(pushes.map((push) => push.headers.authorization)).size, 1, "Apple sees one token all along");
  equal((await send(await message(g, grant.s, { c: "stop" }))).r, ["later"], "a stop nobody would remember");
  down = false;
  equal((await send(await message(g, grant.s, { c: "stop" }))).r, ["stopped"]);
  equal((await send(await message(g, grant.s))).r, ["grant"]);
  db.close();
});

const address = Deno.env.get("WORKER_URL");
Deno.test({ name: "the Worker inside Cloudflare's runtime", ignore: !address }, async () => {
  const { key, app, alone, refused } = await (await fetch(address!)).json();
  equal([app, alone, refused], ["app.mauri.sukrara", false, false]);
  const make = async (token: string) => {
    const grant = newGrant(token);
    const g = await sealGrant(key, grant);
    return (more = {}) => message(g, grant.s, more);
  };
  const [good, dead] = [await make("aa".repeat(32)), await make("00".repeat(32))];
  const m = await good();
  equal((await post(address!, m, await dead(), {})).r, ["sent", "gone", "bad"]);
  equal((await post(address!, m)).r, ["used"], "the gate remembers");
  equal((await post(address!, await good({ c: "stop" }))).r, ["stopped"]);
  equal((await post(address!, await good())).r, ["grant"]);
});

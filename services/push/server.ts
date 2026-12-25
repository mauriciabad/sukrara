// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The relay as an ordinary server (Deno). Two ways, README.md "Your own relay":
// - with your own Apple key, for a Sukrara you build yourself;
// - with UPSTREAM, in front of another relay: it hands the requests on as they are and can open none of them.

import { type Env, Gate, handle, MAX_BODY } from "./relay.ts";

const env = Deno.env.toObject() as unknown as Env & { UPSTREAM?: string; PORT?: string };

const nothing = () => new Response(null, { status: 502 });

function relay(): (request: Request) => Promise<Response> {
  for (const name of ["APP", "TEAM_ID", "APNS_KEY_ID", "APNS_KEY", "RELAY_KEY"] as const) {
    if (!env[name]) throw new Error(`${name} is missing (README.md, "Your own relay")`);
  }
  const gate = new Gate(env);
  const client = Deno.createHttpClient({ http1: false, http2: true }); // APNs speaks nothing but HTTP/2.
  return (request) => handle(request, env, gate.take, (url, init) => fetch(url, { ...init, client }));
}

function front(upstream: string): (request: Request) => Promise<Response> {
  return async (request) => {
    if (new URL(request.url).pathname !== "/v1") return new Response(null, { status: 404 });
    const post = request.method === "POST";
    if (post && !(Number(request.headers.get("content-length") ?? NaN) <= MAX_BODY)) {
      return new Response(null, { status: 413 });
    }
    // None of the caller's headers go along: the next relay sees this server and nothing of the phone.
    const answer = await fetch(upstream, {
      method: post ? "POST" : "GET",
      body: post ? await request.arrayBuffer() : undefined,
      signal: AbortSignal.timeout(14_000),
    });
    return new Response(answer.body, { status: answer.status, headers: { "content-type": "application/json" } });
  };
}

// Deno would print an error with its details; here it only becomes an answer.
Deno.serve(
  { port: Number(env.PORT ?? 8080), onListen: () => {}, onError: nothing },
  env.UPSTREAM ? front(env.UPSTREAM) : relay(),
);

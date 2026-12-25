// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// Tries a running relay, with Apple at the other end:
//   deno run --allow-net try.ts https://push.example.org/v1                     no iPhone needed
//   deno run --allow-net try.ts https://push.example.org/v1 <device token> dev  rings that iPhone

import { hex, message, newGrant, random, sealGrant } from "./client.ts";

const [address, device, place = "prod"] = Deno.args;
if (!address) throw new Error("Which relay? e.g. https://push.example.org/v1");

const about = await (await fetch(address)).json();
console.log(about);

const grant = newGrant(device ?? hex(random(32)), { e: place === "dev" ? "dev" : "prod" });
const m = [await message(await sealGrant(about.key, grant), grant.s)];
const began = Date.now();
const answer = await (await fetch(address, { method: "POST", body: JSON.stringify({ v: 1, m }) })).json();
console.log(answer, `${Date.now() - began} ms`);

const means: Record<string, string> = {
  sent: "Apple took the push. The iPhone should ring now.",
  gone: device
    ? "Apple doesn't know this token here: another app id, or the other of prod / dev."
    : "Right: Apple was reached, took the key, and doesn't know the made-up iPhone. The relay works.",
  later: "Apple can't be reached from the relay.",
  broken: "Apple refused the key: look at TEAM_ID, APNS_KEY_ID, APNS_KEY and APP.",
};
console.log(means[answer.r?.[0]] ?? "Not expected: see PROTOCOL-push.md.");

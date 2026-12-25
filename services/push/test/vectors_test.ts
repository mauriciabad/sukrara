// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The shared vectors (contracts/protocol/push) and RFC 9180's own.

import { open, publicKey, seal, utf8 } from "../hpke.ts";
import { decode, encode, GRANT_INFO, handle, payload, signed } from "../relay.ts";
import { Gate } from "../relay.ts";
import { message, sealGrant } from "../client.ts";
import { apple, equal, newEnv } from "./fake.ts";

const vectors = JSON.parse(
  await Deno.readTextFile(new URL("../../../contracts/protocol/push/vectors.json", import.meta.url)),
);
const bytes = (hex: string) => Uint8Array.from(hex.match(/../g)!, (byte) => parseInt(byte, 16));

Deno.test("RFC 9180 A.1.1, sequence number 0", async () => {
  const receiver = bytes("4612c550263fc8ad58375df3f557aac531d26850903e55a9f23f21d8534e8ac8");
  const ephemeral = bytes("52c4a758a802cd8b936eceea314432798d5baf2d7e9235dc084ab1b9cfa2f736");
  const info = bytes("4f6465206f6e2061204772656369616e2055726e");
  const text = bytes("4265617574792069732074727574682c20747275746820626561757479");
  const sealed = bytes(
    "37fda3567bdbd628e88668c3c8d7e97d1d1253b6d4ea6d44c150f741f1bf4431" +
      "f938558b5d72f1a23810b4be2ab4f84331acc02fc97babc53a52ae8218a355a96d8770ac83d07bea87e13c512a",
  );
  const aad = utf8("Count-0");
  equal(encode(await seal(await publicKey(receiver), info, text, ephemeral, aad)), encode(sealed));
  equal(encode(await open(receiver, info, sealed, aad)), encode(text));
});

Deno.test("vectors: the grant", async () => {
  const { relay, grant } = vectors;
  equal(encode(await publicKey(decode(relay.private))), relay.public);
  equal(await sealGrant(relay.public, JSON.parse(grant.plain), decode(grant.ephemeral)), grant.sealed);
  equal(
    new TextDecoder().decode(await open(decode(relay.private), GRANT_INFO, decode(grant.sealed))),
    grant.plain,
  );
});

Deno.test("vectors: messages in, pushes out, to the byte", async () => {
  const real = Date.now;
  Date.now = () => vectors.now * 1000;
  try {
    const env = await newEnv({ RELAY_KEY: vectors.relay.private });
    for (const { signed: text, message: m, apns } of vectors.messages) {
      equal(new TextDecoder().decode(signed(m)), text);
      equal(await message(m.g, JSON.parse(vectors.grant.plain).s, m), m);
      const { pushes, post } = apple();
      const body = JSON.stringify({ v: 1, m: [m] });
      const request = new Request("https://relay.test/v1", { method: "POST", body });
      const answer = await (await handle(request, env, new Gate(env).take, post)).json();
      equal(answer, { v: 1, now: vectors.now, r: [apns ? "sent" : "stopped"] });
      if (!apns) {
        equal(pushes, []);
        continue;
      }
      const [{ url, headers, body: got }] = pushes;
      const { authorization: _, ...rest } = headers;
      equal(url, `https://api.push.apple.com${apns.path}`);
      equal(rest, apns.headers);
      equal(got, apns.payload);
    }
  } finally {
    Date.now = real;
  }
});

Deno.test("the largest payload fits in APNs' 4,096 bytes", () => {
  for (const c of ["ring", "read"] as const) {
    const size = utf8(payload(c, "a".repeat(3800))).length;
    if (size > 4096) throw new Error(`${c}: ${size}`);
  }
});

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import { decode, Gate, type State, times } from "../relay.ts";
import { apple, equal, newEnv, type Reply, setUp, withClock } from "./fake.ts";

// The waits of real life, a hundred times shorter.
Object.assign(times, { waits: [0, 3, 10, 25], oneTry: 40, total: 100 });

Deno.test("Apple's answers, and what the sender is told", async () => {
  const cases: [Reply[], string, number][] = [
    [[200], "sent", 1],
    // Passing: tried again at once.
    [[[500, "InternalServerError"], 200], "sent", 2],
    [[[503, "ServiceUnavailable"], [503, "Shutdown"], 200], "sent", 3],
    [[[429, "TooManyRequests"], 200], "sent", 2],
    [[[429, "TooManyProviderTokenUpdates"], 200], "sent", 2],
    [["close", 200], "sent", 2],
    [["silent", 200], "sent", 2],
    [[[400, "IdleTimeout"], 200], "sent", 2],
    // … and told truthfully when it doesn't pass.
    [[[503, "ServiceUnavailable"]], "later", 4],
    [["close"], "later", 4],
    // The iPhone's token is over.
    [[[410, "Unregistered"]], "gone", 1],
    [[[410, "ExpiredToken"]], "gone", 1],
    [[[400, "BadDeviceToken"]], "gone", 1],
    [[[400, "DeviceTokenNotForTopic"]], "gone", 1],
    [[[503, "Shutdown"], [410, "Unregistered"]], "gone", 2],
    // Our own fault: trying again changes nothing.
    [[[403, "InvalidProviderToken"]], "broken", 1],
    [[[403, "ExpiredProviderToken"]], "broken", 1],
    [[[403, "BadEnvironmentKeyIdInToken"]], "broken", 1],
    [[[400, "TopicDisallowed"]], "broken", 1],
    [[404], "broken", 1],
    [[[413, "PayloadTooLarge"]], "bad", 1],
  ];
  for (const [replies, want, tries] of cases) {
    const what = JSON.stringify(replies);
    const relay = await setUp([...replies]);
    equal(await relay.send(await (await relay.grant()).message()), [want], what);
    equal(relay.pushes.length, tries, what);
    const { failed, refused } = await relay.about();
    equal([failed, refused], [want === "later" ? 1 : 0, want === "broken"], what);
  }
});

Deno.test("an Apple that never answers is given up within the time", async () => {
  const relay = await setUp(["silent"]);
  const began = performance.now();
  equal(await relay.send(await (await relay.grant()).message()), ["later"]);
  if (performance.now() - began > 1000) throw new Error("too slow");
});

Deno.test("one follower's trouble isn't another's, and answers keep their order", async () => {
  const relay = await setUp([[410, "Unregistered"], 200]);
  const [a, b] = [await relay.grant(), await relay.grant({ e: "dev" })];
  equal(await relay.send(await a.message(), { junk: 1 }, await b.message(), await b.message({ c: "read" })), [
    "gone",
    "bad",
    "grant", // no key for builds from Xcode here
    "grant",
  ]);
});

Deno.test("Xcode's builds go to Apple's sandbox, with their own key", async () => {
  const relay = await setUp([], { APNS_DEV_KEY_ID: "DEV0000000", APNS_DEV_KEY: (await newEnv()).APNS_KEY });
  equal(await relay.send(await (await relay.grant({ e: "dev" })).message()), ["sent"]);
  equal(new URL(relay.pushes[0].url).host, "api.sandbox.push.apple.com");
  equal(jwt(relay.pushes[0].headers.authorization)[0].kid, "DEV0000000");
});

const jwt = (header: string) =>
  header.slice("bearer ".length).split(".").slice(0, 2).map((part) =>
    JSON.parse(new TextDecoder().decode(decode(part)))
  );

Deno.test("Apple's token: ES256, one for everybody, renewed after 40 minutes", () =>
  withClock(async (move) => {
    const relay = await setUp();
    const { message } = await relay.grant();
    await Promise.all([relay.send(await message()), relay.send(await message())]);
    move(39 * 60);
    await relay.send(await message());
    move(2 * 60);
    await relay.send(await message());
    const [a, b, c, d] = relay.pushes.map((push) => push.headers.authorization);
    equal([a === b, b === c, c === d], [true, true, false]);
    const [head, body] = jwt(d);
    equal(head, { alg: "ES256", kid: "KEY0000000" });
    equal([body.iss, body.iat], ["TEAM000000", Math.floor(Date.now() / 1000)]);
  }));

Deno.test("a push key that isn't one says broken, never that the grant is bad", async () => {
  const relay = await setUp([], { APNS_KEY: "nonsense" });
  equal(await relay.send(await (await relay.grant()).message()), ["broken"]);
  equal((await relay.about()).refused, true);
});

Deno.test("only who holds the grant can push, and only what they signed", async () => {
  const relay = await setUp();
  const { message, made } = await relay.grant();
  const good = await message({ d: "abc" });
  const other = await (await relay.grant()).message();
  for (
    const forged of [
      { ...good, d: "abd" },
      { ...good, c: "read" },
      { ...good, i: crypto.randomUUID() },
      { ...good, at: good.at - 1 },
      { ...good, ttl: 3600 },
      { ...good, h: other.h },
      { ...good, g: other.g },
      { ...good, g: good.g.slice(0, -4) + "AAAA" },
    ]
  ) equal(await relay.send(forged), ["grant"], JSON.stringify(forged));
  const old = await relay.grant({ ...made, x: Math.floor(Date.now() / 1000) - 1 });
  equal(await relay.send(await old.message()), ["grant"]);
  const endless = await relay.grant({ x: made.x + 40 * 86400 });
  equal(await relay.send(await endless.message()), ["grant"]);
  const strange = await relay.grant({ t: "../../x" });
  equal(await relay.send(await strange.message()), ["grant"]);
  const elsewhere = await (await setUp()).grant();
  equal(await relay.send(await elsewhere.message()), ["grant"]);
  equal(relay.pushes.length, 0);
  equal(await relay.send(good), ["sent"]);
});

Deno.test("the same message twice rings once, also at the same moment", async () => {
  const relay = await setUp();
  const m = await (await relay.grant()).message();
  equal((await relay.send(m, m)).sort(), ["sent", "used"]);
  equal(await relay.send(m), ["used"]);
  equal(relay.pushes.length, 1);
});

Deno.test("replayed later it is too old, long after its id is forgotten", () =>
  withClock(async (move) => {
    const relay = await setUp();
    const m = await (await relay.grant()).message();
    await relay.send(m);
    for (const by of [60, 59, 2, 600]) {
      move(by);
      equal(await relay.send(m), [by === 60 || by === 59 ? "used" : "clock"]);
    }
    equal(relay.pushes.length, 1);
  }));

Deno.test("a wrong clock is told the time, and the alert goes on the next try", async () => {
  const relay = await setUp();
  const { message } = await relay.grant();
  const now = Math.floor(Date.now() / 1000);
  for (const off of [-3600, 3600]) {
    const m = await message({ at: now + off });
    const response = await relay.request({ method: "POST", body: JSON.stringify({ v: 1, m: [m] }) });
    const answer = await response.json();
    equal(answer.r, ["clock"]);
    equal(await relay.send(await message({ at: answer.now })), ["sent"]);
  }
});

Deno.test("limits: ten rings at once, then six a minute; readings and other wearers have their own", () =>
  withClock(async (move) => {
    const relay = await setUp();
    const [a, b] = [await relay.grant(), await relay.grant()];
    const ring = async () => (await relay.send(await a.message()))[0];
    for (let i = 0; i < 10; i++) equal(await ring(), "sent");
    equal(await ring(), "limit");
    equal(await relay.send(await a.message({ c: "read" }), await b.message()), ["sent", "sent"]);
    move(11);
    equal([await ring(), await ring()], ["sent", "limit"]);
    // A renewed grant is the same wearer and follower.
    equal(await relay.send(await (await relay.grant({ n: a.made.n })).message()), ["limit"]);
  }));

Deno.test("the alert's own rhythm never meets the limit: a ring every ten seconds for ten minutes", () =>
  withClock(async (move) => {
    const relay = await setUp();
    const { message } = await relay.grant();
    for (let i = 0; i < 60; i++) {
      equal(await relay.send(await message()), ["sent"]);
      move(10);
    }
  }));

Deno.test("stop: that wearer can't push any more, renewed grants included; others can", () =>
  withClock(async (move) => {
    const relay = await setUp();
    const [a, b] = [await relay.grant(), await relay.grant()];
    equal(await relay.send(await a.message({ c: "stop" })), ["stopped"]);
    move(6 * 86400);
    equal(await relay.send(await a.message(), await (await relay.grant({ n: a.made.n })).message()), [
      "grant",
      "grant",
    ]);
    equal(await relay.send(await b.message()), ["sent"]);
  }));

Deno.test("malformed or oversized: refused whole, or only the message that is", async () => {
  const relay = await setUp();
  const { message } = await relay.grant();
  const good = await message();
  const post = async (body: BodyInit) => {
    const response = await relay.request({ method: "POST", body });
    return [response.status, (await response.json()).error];
  };
  equal(await post("{"), [400, "bad"]);
  equal(await post("null"), [400, "bad"]);
  equal(await post("[]"), [400, "version"]);
  equal(await post('{"v":2,"m":[]}'), [400, "version"]);
  equal(await post('{"v":1,"m":[]}'), [400, "bad"]);
  equal(await post(JSON.stringify({ v: 1, m: Array(7).fill(good) })), [400, "bad"]);
  equal(await post("x".repeat(32 * 1024 + 1)), [413, "size"]);
  equal((await relay.request({ method: "PUT", body: "" })).status, 405);
  equal((await relay.request({}, "/")).status, 404);
  for (
    const bad of [
      null,
      7,
      {},
      { ...good, d: "a".repeat(3801) },
      { ...good, d: '","x":"' },
      { ...good, ttl: 3601 },
      { ...good, ttl: -1 },
      { ...good, at: "now" },
      { ...good, c: "toString" },
      { ...good, i: "__proto__" },
    ]
  ) equal(await relay.send(bad), ["bad"], JSON.stringify(bad)?.slice(0, 80));
  equal(relay.pushes.length, 0);
  // Six of the largest fit in one request.
  const six = await Promise.all(Array.from({ length: 6 }, () => message({ d: "a".repeat(3800) })));
  equal(await relay.send(...six), Array(6).fill("sent"));
});

Deno.test("how long Apple keeps it: the sender's ttl, from now; 0 is once and never again", async () => {
  const relay = await setUp();
  const { message } = await relay.grant();
  await relay.send(await message({ ttl: 0 }), await message({ ttl: 600 }));
  const [never, ten] = relay.pushes.map((push) => Number(push.headers["apns-expiration"]));
  equal(never, 0);
  if (Math.abs(ten - Date.now() / 1000 - 600) > 5) throw new Error(String(ten));
});

Deno.test("half of the daily limit used: seen from outside, junk counts, midnight UTC starts again", () =>
  withClock(async (move) => {
    const relay = await setUp([], { DAILY_LIMIT: "20" });
    move(86400 - (Date.now() / 1000) % 86400 + 1); // just after midnight
    for (let i = 0; i < 4; i++) await relay.request({ method: "POST", body: "junk" });
    equal((await relay.about()).used, 25);
    for (let i = 0; i < 4; i++) await relay.request({}, "/favicon.ico");
    equal((await relay.about()).used, 50);
    move(86400);
    equal((await relay.about()).used, 5);
  }));

Deno.test("what is kept: no device token, secret or content; gone at the first request after four minutes", () =>
  withClock(async (move) => {
    const kept: string[] = [];
    const env = await newEnv();
    const relay = await setUp();
    const gate = new Gate(env, undefined, (state: State) => {
      kept.push(JSON.stringify(state));
      return Promise.resolve();
    });
    const now = Math.floor(Date.now() / 1000);
    await gate.take([{ slot: "5".repeat(32), c: "ring", i: crypto.randomUUID(), at: now, x: now + 9 }]);
    const { slots, tokens, ...rest } = JSON.parse(kept[0]);
    equal(Object.keys(rest), ["day", "requests", "failed", "refused"]);
    equal(Object.keys(tokens.prod), ["from", "iat", "jwt"]);
    equal(Object.keys(slots["5".repeat(32)]), ["t", "ring", "read", "used"]);
    move(241);
    await gate.take([]);
    equal(JSON.parse(kept[1]).slots, {});
    // … and the relay hands the gate nothing else.
    const { message, made } = await relay.grant();
    let asked = "";
    const spy = relay.gate.take;
    relay.gate.take = (asks, trouble) => {
      asked += JSON.stringify([asks, trouble]);
      return spy(asks, trouble);
    };
    await relay.send(await message({ d: "content" }));
    for (const secret of [made.t, made.s, "content"]) if (asked.includes(secret)) throw new Error(secret);
  }));

Deno.test("nothing is ever logged, whatever goes wrong", async () => {
  const lines: unknown[] = [];
  const real = { ...console };
  for (const name of ["log", "info", "warn", "error", "debug", "trace"] as const) {
    console[name] = (...line: unknown[]) => void lines.push(line);
  }
  try {
    for (const reply of [200, "close", "silent", [410, "Unregistered"], [403, "Forbidden"]] as Reply[]) {
      const relay = await setUp([reply]);
      await relay.send(await (await relay.grant()).message(), "junk");
      await relay.request({ method: "POST", body: "{" });
    }
  } finally {
    Object.assign(console, real);
  }
  equal(lines, []);
  // Nor could it: no logging call, and no look at who is asking, in the code that runs.
  for (const file of ["hpke.ts", "relay.ts", "worker.ts", "server.ts"]) {
    const code = await Deno.readTextFile(new URL(`../${file}`, import.meta.url));
    const found = code.match(/console|Deno\.std|connecting-ip|forwarded|remoteAddr|user-agent|\.cf\b/i);
    if (found) throw new Error(`${file}: ${found[0]}`);
  }
});

Deno.test("a corrected team or key works at once, not when the old token runs out", async () => {
  let kept: State | undefined;
  const save = (state: State) => Promise.resolve(void (kept = structuredClone(state)));
  const wrong = await newEnv({ TEAM_ID: "WRONG00000" });
  const first = (await new Gate(wrong, undefined, save).take([])).tokens.prod!;
  const same = (await new Gate(wrong, kept, save).take([])).tokens.prod!;
  const right = (await new Gate({ ...wrong, TEAM_ID: "RIGHT00000" }, kept, save).take([])).tokens.prod!;
  equal([first === same, jwt(`bearer ${right}`)[1].iss], [true, "RIGHT00000"]);
});

Deno.test("a flood of made-up grants and stops refuses neither a real alert nor a real stop", async () => {
  const relay = await setUp();
  const now = Math.floor(Date.now() / 1000);
  for (let round = 0; round < 6; round++) {
    await relay.gate.take(Array.from({ length: 1000 }, (_, n) => ({
      slot: `${round}-${n}`,
      c: n % 2 ? "ring" as const : "stop" as const,
      i: "x",
      at: now,
      x: now + 60,
    })));
  }
  const { message } = await relay.grant();
  equal(await relay.send(await message()), ["sent"]);
  equal(await relay.send(await message({ c: "stop" })), ["stopped"]);
  equal(await relay.send(await message()), ["grant"]);
});

Deno.test("the stand-in for Apple counts", () => equal(apple().pushes, []));

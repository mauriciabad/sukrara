// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The Worker as it is, with a stand-in for Apple: `wrangler dev` runs this one in the tests.
export { GateObject } from "../worker.ts";
import { relay } from "../worker.ts";

export default relay((url) =>
  Promise.resolve(
    url.endsWith("/" + "00".repeat(32))
      ? Response.json({ reason: "BadDeviceToken" }, { status: 400 })
      : new Response(null, { status: 200 }),
  )
);

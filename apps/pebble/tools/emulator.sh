#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# One round of a built app in Pebble's emulator, without a window, a sound or an open port (qemu-quiet.sh): a payload of the
# contract's cases arrives, turns old, one of another version comes, and the kept one after a restart. Synthetic values only.
#   apps/pebble/tools/emulator.sh app | hills | tilt <watch> <folder for the pictures>
# <watch>: aplite basalt chalk diorite emery flint gabbro. One at a time; it stops the emulator it started.
set -euo pipefail
here="$(cd "$(dirname "$0")/.." && pwd)"
app="$1" watch="$2" out="$3"
export PEBBLE_QEMU_PATH="$here/tools/qemu-quiet.sh" PYTHONUNBUFFERED=1
mkdir -p "$out"
# two emulators of one watch share its storage, so never beside another one
if pgrep -x qemu-pebble >/dev/null; then
  echo "emulator.sh: another Pebble emulator is running: wait until it has ended" >&2
  exit 3
fi
# the tool's list of emulators is in the temporary folder: with one of its own, `pebble kill` stops only what was started here
export TMPDIR="$(mktemp -d)"
trap 'pebble kill >/dev/null 2>&1 || true; rm -rf "$TMPDIR" "$out/message.bin"' EXIT
id="$(python3 -c "import json,sys; print(next(a['id'] for a in json.load(open(sys.argv[1]))['apps'] if a['app'] == sys.argv[2]))" \
  "$here/../../contracts/watchface/payload/pebble.json" "$app")"
file="$here/dist/sukrara-$app.pbw"
put() { pebble install --emulator "$watch" "$file" </dev/null >/dev/null; sleep 2; }
shot() { pebble screenshot --no-open --no-correction --emulator "$watch" "$out/$app-$watch-$1.png" >/dev/null; echo "$out/$app-$watch-$1.png"; }
# the payload number $1 of packed-cases.json, sent $2 s ago, in the packed version $3: every time in it counts from its head's
send() {
  python3 - "$here/../../contracts/watchface/payload/packed-cases.json" "$out/message.bin" "$@" <<'PY'
import json, sys, time
cases, out, i, ago, version = sys.argv[1], sys.argv[2], int(sys.argv[3]), int(sys.argv[4]), sys.argv[5:]
b = bytearray.fromhex(json.load(open(cases))["payloads"][i]["bytes"])
at = lambda k: int.from_bytes(b[k:k + 4], "little")
sent = int(time.time()) - ago
b[20:24] = (at(20) - at(2) + sent).to_bytes(4, "little")
b[2:6] = sent.to_bytes(4, "little")
if version:
    b[0] = int(version[0])
open(out, "wb").write(b)
PY
  pebble send-app-message --emulator "$watch" --app-uuid "$id" --bytes-file "1=$out/message.bin" >/dev/null
  sleep 1
}
# the first full day for the app, three hours for the face and for the first Pebble
case="$(python3 -c "import json,sys; print(next(i for i, p in enumerate(json.load(open(sys.argv[1]))['payloads']) if p['list'] == sys.argv[2]))" \
  "$here/../../contracts/watchface/payload/packed-cases.json" "$([ "$app" = app ] && [ "$watch" != aplite ] && echo app || echo cases)")"
put
shot waiting
send "$case" 0
shot fresh
put
shot kept
send "$case" 480
shot older-ignored
send "$case" 0 2
shot other-version

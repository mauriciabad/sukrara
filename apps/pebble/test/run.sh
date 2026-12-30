#!/bin/sh
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# The Pebble apps' rules without a Pebble: what the generator writes is what the contracts say, then the contracts' cases
# and damaged messages over the C, with the address and undefined-behaviour checks on; then the same for the plugin (Node).
set -e
here="$(cd "$(dirname "$0")/.." && pwd)"
python3 "$here/tools/gen.py" --check
python3 "$here/tools/verify_pbw.py" --icons
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
${CC:-cc} -std=gnu11 -O1 -g -Wall -Wextra -Werror -Wno-deprecated-declarations -fsanitize=address,undefined -fno-sanitize-recover=all \
  -I"$here/gen" -I"$here/shared" "$here/gen/sk_payload.c" "$here/gen/sk_cases.c" "$here"/shared/sk_*.c "$here/test/check.c" -lm -o "$out/check"
"$out/check"
"$here/test/watch.sh" "$out/link" "$here"/gen/sk_cases.c "$here/test/link.c"
"$out/link"
"$here/test/watch.sh" "$out/screens" -DWATCH_DRAWS "$here/gen/sk_cases.c" "$here/app/src/c/state.c" "$here/app/src/c/one.c" "$here/app/src/c/view.c" "$here/app/src/c/acts.c" "$here/app/src/c/pages.c" "$here/test/watch/draws.c" "$here/test/screens.c"
"$out/screens"
"$here/test/watch.sh" "$out/app" -DWATCH_DRAWS -DPBL_TOUCH "$here/gen/sk_cases.c" "$here/app/src/c/state.c" "$here/app/src/c/one.c" "$here/app/src/c/view.c" "$here/app/src/c/acts.c" "$here/app/src/c/pages.c" "$here/test/watch/draws.c" "$here/test/app.c"
"$out/app"
"$here/test/watch.sh" "$out/say" "$here/test/say.c"
"$out/say"
"$here/test/watch.sh" "$out/line" "$here/test/line.c"
"$out/line"
# the watch that Android's PebbleMeetsWatchTest talks to: here only that it builds and asks for its payload
"$here/test/watch.sh" "$out/watch" "$here/test/phone.c"
[ "$(printf 'open 0\nasks\n' | "$out/watch" | tail -1)" = 010000 ] || { echo "test/phone.c doesn't answer"; exit 1; }
if [ -f "$here/test/plugin.mjs" ]; then node "$here/test/plugin.mjs"; fi

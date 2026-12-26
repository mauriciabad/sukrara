#!/bin/sh
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# The Pebble apps' rules without a Pebble: what the generator writes is what the contracts say, then the contracts' cases
# and damaged messages over the C, with the address and undefined-behaviour checks on; then the same for the plugin (Node).
set -e
here="$(cd "$(dirname "$0")/.." && pwd)"
python3 "$here/tools/gen.py" --check
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
${CC:-cc} -std=gnu11 -O1 -g -Wall -Wextra -Werror -Wno-deprecated-declarations -fsanitize=address,undefined -fno-sanitize-recover=all \
  -I"$here/gen" -I"$here/shared" "$here"/gen/*.c "$here"/shared/sk_*.c "$here/test/check.c" -lm -o "$out/check"
"$out/check"
${CC:-cc} -std=gnu11 -O1 -g -Wall -Wextra -Werror -Wno-unused-parameter -fsanitize=address,undefined -fno-sanitize-recover=all \
  -I"$here/test/watch" -I"$here/gen" -I"$here/shared" "$here"/gen/*.c "$here"/shared/sk_*.c "$here"/shared/pb_link.c "$here/shared/pb_store.c" \
  "$here/test/link.c" -o "$out/link"
"$out/link"
if [ -f "$here/test/plugin.mjs" ]; then node "$here/test/plugin.mjs"; fi

#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Builds a Pebble app for every watch and checks what came out (tools/verify_pbw.py: id, watches, permissions, memory).
#   apps/pebble/build.sh app | hills | tilt | plugin [--test [<number>] | --screens]
# --test: under the test UUID (contracts/watchface/payload/pebble.json), a file to hand out beside the store's; the number is the
# test build's (tools/release/pebble_test.py), the last of its version. The .pbw goes to
# apps/pebble/dist/. Needs the pebble tool and its SDK (docs/DEVELOPMENT.md "Pebble"). It is built in a copy, where the shared
# C, the fonts and the generated files stand beside the app's own, and a watch face gets what all faces share (faces/); the tests'
# files never come along, except with --screens: the build that test/screens draws its pictures with, build/<app>-screens.pbw.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
app="${1:-}"
[[ "$app" =~ ^(app|hills|tilt|plugin)$ ]] || { sed -n '6,7p' "$0"; exit 2; }
test="${2:-}"
number="${3:-}"
python3 "$here/tools/gen.py" --check
at="$here/build/$app"
rm -rf "$at"
mkdir -p "$at" "$here/dist"
cp "$here/$app/package.json" "$at/"
face="$here/faces"
[[ "$app" =~ ^(hills|tilt)$ ]] || face=""
cp "${face:-$here/$app}/wscript" "$at/"
if [ "$app" = plugin ]; then
  mkdir -p "$at/src/plugin"
  (cd "$here/plugin" && cat gen/contract.js src/reading.js src/arrow.js src/sign.js src/glue.js) > "$at/src/plugin/index.js"
  cp "$here/plugin/src/config.html" "$at/"
else
  mkdir -p "$at/src/c/shared" "$at/src/c/gen"
  [ ! -d "$here/$app/src/c" ] || cp "$here/$app"/src/c/*.[ch] "$at/src/c/"
  [ ! -d "$here/$app/resources" ] || cp -R "$here/$app/resources" "$at/"
  mkdir -p "$at/resources/fonts"
  cp "$here"/fonts/*.ttf "$at/resources/fonts/"
  [ -z "$face" ] || cp "$face"/*.[ch] "$at/src/c/"
  cp "$here"/shared/*.[ch] "$at/src/c/shared/"
  cp "$here"/gen/sk_payload.[ch] "$here"/gen/sk_words.[ch] "$here/gen/sk_contract.h" "$at/src/c/gen/"
  if [ "$test" = --screens ]; then
    cp "$here"/test/screens/screens.[ch] "$at/src/c/"
    # written into each file and not as a flag (-include): waf follows only what it reads there to pebble.h, which waits for the
    # generated resource header, and compiled a file before that was written (GitHub, 26 December 2026)
    python3 - "$at/src/c" <<'PY'
import pathlib, sys
for f in pathlib.Path(sys.argv[1]).rglob('*.c'):
    if f.name != 'screens.c':
        f.write_text('#include "screens.h"\n#line 1\n' + f.read_text(encoding='utf-8'), encoding='utf-8')
PY
  fi
fi
[ "$test" != --test ] || python3 "$here/tools/verify_pbw.py" --use-test-id "$app" "$at/package.json" $number
if [ "$test" = --screens ]; then
  (cd "$at" && SK_SCREENS=1 pebble build)
  cp "$at/build/$app.pbw" "$here/build/$app-screens.pbw"
  rm -rf "$at"
  exit
fi
(cd "$at" && pebble build)
out="$here/dist/sukrara-$app${test:+-test}${number:+-$number}.pbw"
cp "$at/build/$app.pbw" "$out"
python3 "$here/tools/verify_pbw.py" "$app" "$out" $test
rm -rf "$at"

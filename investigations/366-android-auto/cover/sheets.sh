#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# The sheets as pictures, after render.sh with the same folders: sheets.sh <work folder> <output folder>.
# The true-size ones are PNG at 254 dpi (10 px a mm), the others WebP at twice their size.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
work=${1:?work folder}
out=${2:?output folder}
chrome="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
mkdir -p "$work/html"
rm -f "$work"/html/*
node "$here/sheets.mjs" "$work/png" "$work/html"
run() { "$chrome" --headless=new --disable-gpu --hide-scrollbars --allow-file-access-from-files --user-data-dir="$work/chrome" "$@" 2>/dev/null; }
for f in "$work"/html/*.html; do
  name=$(basename "$f" .html)
  w=$(grep -o 'body style="width:[0-9]*' "$f" | grep -o '[0-9]*$')
  h=$(run --window-size="$w,1000" --dump-dom "file://$f" | grep -o '<title>[0-9]*' | grep -o '[0-9]*$')
  case $name in *true-size*) scale=1 ;; *) scale=2 ;; esac
  run --window-size="$w,$h" --force-device-scale-factor=$scale --screenshot="$work/html/$name.png" "file://$f" >/dev/null
  if [ $scale = 1 ]; then
    sips -s dpiWidth 254 -s dpiHeight 254 "$work/html/$name.png" --out "$out/$name.png" >/dev/null
  else
    cwebp -quiet -q 86 "$work/html/$name.png" -o "$out/$name.webp"
  fi
  echo "$name ${w}x$h"
done

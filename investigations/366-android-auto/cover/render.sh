#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Draws the covers and the sheets: render.sh <work folder> <output folder>. Nothing is written in the repo.
# The renderer is a copy of the Mac's SukraraCore + SukraraGraph as they are; the one change is the rounded face, which
# becomes the one Android draws with (Google Sans Flex, from :core:graph's assets), since the covers are Android's.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$here/../../.." && pwd)
work=${1:?work folder}
out=${2:?output folder}
mkdir -p "$work/pkg/Sources" "$work/png" "$out"
rsync -a --delete "$here/Sources/cover" "$repo/apps/macos/Sources/SukraraCore" "$repo/apps/macos/Sources/SukraraGraph" \
  "$work/pkg/Sources/"
cp "$here/Package.swift" "$work/pkg/"
python3 - "$work/pkg/Sources/SukraraGraph/Ink.swift" <<'PY'
import re, sys
p = sys.argv[1]
s = open(p).read()
old = "    static func font(_ size: CGFloat, _ weight: NSFont.Weight, rounded: Bool = false) -> CTFont {\n"
assert old in s
s = s.replace(old, old + """        if rounded, let dir = ProcessInfo.processInfo.environment["COVER_FONTS"] {
            let w = weight == .heavy ? 800 : weight == .bold ? 700 : 600
            let url = URL(fileURLWithPath: "\\(dir)/GoogleSansFlexRounded-\\(w).ttf") as CFURL
            if let d = (CTFontManagerCreateFontDescriptorsFromURL(url) as? [CTFontDescriptor])?.first {
                return CTFontCreateWithFontDescriptor(d, size, nil)
            }
        }
""")
open(p, "w").write(s)
PY
export COVER_FONTS="$repo/apps/android/core/graph/src/main/assets/fonts"
swift build --package-path "$work/pkg" --scratch-path "$work/build" 2>&1 | grep -E "error|warning: unre|Compiling|Build" | tail -30
"$work/build/debug/cover" "$work/png"

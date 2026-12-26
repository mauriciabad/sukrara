#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# prepare.sh: what answers and pictures need beside Xcode, once per Mac: GitHub's upload of artifacts, Pillow. (The simulator is started by the
# first pictures, after the first build: both at once are too much for these Macs' 7 GB, everything stood still for minutes.)
mkdir -p "$RUNNER_TEMP/up" && cd "$RUNNER_TEMP/up" || exit 1
cat > up.mjs <<'J'
import artifact from "@actions/artifact";
const [name, root, ...files] = process.argv.slice(2);
await new artifact.DefaultArtifactClient().uploadArtifact(name, files, root, { retentionDays: 1 });
J
[ -d node_modules ] || npm install --silent --no-audit --no-fund @actions/artifact@2.3.2
[ -d "$RUNNER_TEMP/venv" ] || { python3 -m venv "$RUNNER_TEMP/venv" && "$RUNNER_TEMP/venv/bin/pip" install -q pillow; }

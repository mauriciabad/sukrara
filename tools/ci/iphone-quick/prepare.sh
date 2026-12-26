#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# prepare.sh: what pictures and answers need, once per Mac, beside the first build: the simulator started, Pillow, GitHub's upload of
# artifacts. Ends with the file $RUNNER_TEMP/ready.
here=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$RUNNER_TEMP/up" && cd "$RUNNER_TEMP/up" || exit 1
[ -d node_modules ] || npm install --silent --no-audit --no-fund @actions/artifact@2.3.2
cat > up.mjs <<'J'
import artifact from "@actions/artifact";
const [name, root, ...files] = process.argv.slice(2);
await new artifact.DefaultArtifactClient().uploadArtifact(name, files, root, { retentionDays: 1 });
J
[[ $TAKES = *pictures* || $1 = pictures ]] || exit 0
touch "$RUNNER_TEMP/preparing"
id=$(python3 "$here/shots.py" simulator)
xcrun simctl boot "$id"
python3 -m venv "$RUNNER_TEMP/venv" && "$RUNNER_TEMP/venv/bin/pip" install -q pillow
xcrun simctl bootstatus "$id" -b > /dev/null
echo "$id" > "$RUNNER_TEMP/ready"; echo "ready to take pictures"

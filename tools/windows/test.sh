#!/usr/bin/env bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Every C# test of the Windows app, its suites at once: about as long as the longest. A test that takes more than two minutes is
# named while it runs, and a suite that doesn't end is ended: `dotnet test` says nothing of one that hangs.
#   tools/windows/test.sh [--no-build]        in Git Bash; NET = the dotnet to use (default: the one in PATH)
set -u
cd "$(dirname "$0")/../../apps/windows" || exit 1
if [ "${1:-}" != --no-build ]; then "${NET:-dotnet}" build -v q --nologo || exit 1; fi
out=$(mktemp -d)
suite() {
  local name=$1 exe="artifacts/bin/Sukrara.${1%%-*}.Tests/debug/Sukrara.${1%%-*}.Tests.exe"; shift
  timeout "${LIMIT_S:-600}" "$exe" "$@" -longRunning 120 > "$out/$name.txt" 2>&1; echo $? > "$out/$name.end"
}
suite App-alerts -class "*AlertRuntimeTests" &
suite App-logic -class "*.Logic*" &
suite App-rest -class- "*AlertRuntimeTests" -class- "*.Logic*" &
wait
for one in Core Share Graph Alerts; do suite "$one" & done
wait
failed=0
for name in App-alerts App-logic App-rest Core Share Graph Alerts; do
  end=$(cat "$out/$name.end")
  echo "$name: $(grep -h 'Total:' "$out/$name.txt" | tr -s ' ' || true)$([ "$end" = 0 ] || echo " (exit $end$([ "$end" = 124 ] && echo ", it didn't end"))")"
  [ "$end" = 0 ] && continue
  failed=1
  text=$(grep -A14 '\[FAIL\]' "$out/$name.txt" | cut -c1-600 | head -c 5000; grep -i 'long running' "$out/$name.txt" | tail -12 | cut -c1-300)
  [ -n "$text" ] || text=$(tail -c 2500 "$out/$name.txt")
  echo "$text"
  if [ -n "${GITHUB_ACTIONS:-}" ]; then
    text="${text//'%'/%25}"; text="${text//$'\r'/}"; echo "::error title=$name::${text//$'\n'/%0A}"
  fi
done
rm -rf "$out"
exit $failed

#!/usr/bin/env bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# TEMPORARY, on windows-logic and its branches only. What failed, as annotations: anyone sees those, a log only who is signed in.
set -u
py=$(command -v python3 || command -v python)
logic=apps/windows/logic
{
  cat $logic/compile.log $logic/test.log $logic/release.log 2>/dev/null | grep -E '^e: |went wrong|Unresolved|Execution failed' | sort -u
  PYTHONUTF8=1 "$py" .github/probe/summary.py $logic/build/test-results 1500 2>/dev/null | grep -A6 -E '^FAILED'
  cat apps/android/check.log apps/android/lint.log 2>/dev/null | grep -E '^e: |went wrong|FAILED|Execution failed|^ +[+-]|error:|Error:' | sort -u | head -60
  [ -f apps/android/check.log ] && PYTHONUTF8=1 "$py" .github/probe/summary.py apps/android 1500 2>/dev/null | grep -A6 -E '^FAILED'
} | sed "s|file://${GITHUB_WORKSPACE:-}/||g" | head -c 24000 > said.txt
[ -s said.txt ] || tail -c 3000 $logic/compile.log > said.txt 2>/dev/null
split -C 3900 -d said.txt said-part.
for f in said-part.*; do
  [ -s "$f" ] || continue
  text=$(cat "$f"); text="${text//'%'/%25}"; text="${text//$'\r'/}"; text="${text//$'\n'/%0A}"
  echo "::error title=${RUNNER_OS:-} ${f##*.}::$text"
done

#!/usr/bin/env bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# TEMPORARY. PhoneTraceTest in the rules of before (old/) and of now: the two texts must be equal, byte by byte. Then the new rules are
# broken on purpose, one way after the other, and each time the texts must differ: else the comparison would prove nothing.
set -uo pipefail
root="$PWD"
test=monitor/src/test/kotlin/app/mauri/sukrara/monitor/alerts/PhoneTraceTest.kt
rules=apps/android/core/alerts/src/main/kotlin/app/mauri/sukrara/alerts
mkdir -p same
# the runtime keeps its alerts by group in hash tables, whose order hangs on where Java put the enum: the same for every run here
cat > "$RUNNER_TEMP/order.gradle" <<'G'
allprojects { tasks.withType(Test).configureEach { jvmArgs('-XX:+UnlockExperimentalVMOptions', '-XX:hashCode=2') } }
G
trace() { # <checkout> <name>
  (cd "$1/apps/android" && SUKRARA_TRACE="$RUNNER_TEMP/$2.txt" ./gradlew --no-daemon -I "$RUNNER_TEMP/order.gradle" :monitor:testDebugUnitTest --tests '*PhoneTraceTest' --rerun) \
    > "same/$2.log" 2>&1 || { echo "::error::$2 didn't run"; grep -E '^e:|went wrong|FAILED|Exception' -A3 "same/$2.log" | head -40; return 1; }
  test -s "$RUNNER_TEMP/$2.txt" || { echo "::error::$2 wrote nothing"; return 1; }
  echo "$2: $(wc -l < "$RUNNER_TEMP/$2.txt") lines, $(tail -1 "$RUNNER_TEMP/$2.txt")"
}
differ() { # <name>: how many lines, and the first of them
  diff "$RUNNER_TEMP/old.txt" "$RUNNER_TEMP/$1.txt" > "$RUNNER_TEMP/diff.txt"
  head -c 200000 "$RUNNER_TEMP/diff.txt" > "same/$1-differs.txt"
  grep -c '^>' "$RUNNER_TEMP/diff.txt"
}
cp "apps/android/$test" "old/apps/android/$test"
trace old old || exit 1
trace old old-again || exit 1
echo "old against old: $(differ old-again) lines differ"
trace . new || exit 1
n="$(differ new)"
echo "old against new: $n lines differ"
bad=0
[ "$n" = 0 ] || { echo "::error::a phone's rules changed"; head -c 3000 same/new-differs.txt; bad=1; }
broken() { # <name> <file> <from> <to>
  cp "$2" "$RUNNER_TEMP/kept"
  python3 - "$2" "$3" "$4" <<'PY' || exit 1
import sys
p, a, b = sys.argv[1:]
s = open(p).read()
assert s.count(a) == 1, f"{a!r} is there {s.count(a)} times"
open(p, "w").write(s.replace(a, b))
PY
  trace . "$1" || bad=1
  cp "$RUNNER_TEMP/kept" "$2"
  m="$(differ "$1")"
  echo "old against new, broken on purpose ($1): $m lines differ"
  [ "$m" != 0 ] || { echo "::error::the comparison doesn't see $1"; bad=1; }
}
# the computer's rule on a phone: time the app was off counts as time slept
broken asks-on-a-phone "$rules/AlertMachine.kt" 'private val asks: Boolean = false,' 'private val asks: Boolean = true,'
# no data a moment late
broken late-by-a-second "$rules/AlertEngine.kt" 'now - since >= noDataRule.threshold * 60' 'now - since > noDataRule.threshold * 60'
# Android's own check that follows is of the branch without this
rm "apps/android/$test"
exit $bad

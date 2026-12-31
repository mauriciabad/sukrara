#!/bin/sh
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# The checks' own tests: stage throwaway files in a TEMPORARY index (the real index and work tree are never touched)
# and assert what tools/check/check.py --staged says about them; the coupling rules (parity, features, trailers,
# merges) run over throwaway commits made with commit-tree (objects only: no branch, ref or HEAD moves).
# Run: tools/check/run.sh --selftest (CI rules job).
# A static check reads the whole tree, so a case runs only the check it is about (check.py --only <its name>); a case
# that must raise nothing at all runs them all. The cases run on every core: each worker walks this whole file and
# does the cases it is the first to reach (mine), each worker with its own index. SELFTEST_JOBS=1 runs them one by one.
set -u
root="$(git rev-parse --show-toplevel)"
# commit-tree needs an identity; CI's checkout has none
export GIT_AUTHOR_NAME=selftest GIT_AUTHOR_EMAIL=selftest@invalid GIT_COMMITTER_NAME=selftest GIT_COMMITTER_EMAIL=selftest@invalid
# Each case starts from a copy of the real index (what you are about to commit; in CI the checkout), and only the
# FAIL lines the case adds over that baseline count.
real_index="$(git -C "$root" rev-parse --path-format=absolute --git-path index)"

if [ -z "${SELFTEST_TMP:-}" ]; then  # the first call: the baseline, the workers, then every result in the file's order
  tmp="$(mktemp -d)"
  trap 'rm -rf "$tmp"' EXIT
  trap 'exit 1' INT TERM
  cp "$real_index" "$tmp/index"
  GIT_INDEX_FILE="$tmp/index" python3 -I -X utf8 "$root/tools/check/check.py" --staged --only static 2>&1 | grep '^FAIL' > "$tmp/baseline"
  jobs="${SELFTEST_JOBS:-$(getconf _NPROCESSORS_ONLN)}" workers="" cases=0
  while [ "$jobs" -gt 0 ]; do
    SELFTEST_TMP="$tmp" SELFTEST_WORKER="$jobs" sh "$0" &
    workers="$workers $!" jobs=$((jobs - 1))
  done
  for worker in $workers; do
    wait "$worker" || echo "FAIL a worker stopped before the last case (its error is above)" >> "$tmp/results"
  done
  while [ -d "$tmp/case.$((cases + 1))" ]; do
    cases=$((cases + 1))
    cat "$tmp/case.$cases/result" 2>/dev/null || echo "FAIL case $cases has no result: its worker stopped in it"
  done >> "$tmp/results"
  [ "$cases" -gt 0 ] || echo "FAIL no case ran" >> "$tmp/results"
  cat "$tmp/results"
  failed="$(grep -c '^FAIL' "$tmp/results")"
  if [ "$failed" -gt 0 ]; then echo "$failed self-test case(s) failed:"; grep '^FAIL' "$tmp/results"; exit 1; fi
  echo "all $(grep -c '^ok' "$tmp/results") check self-tests passed"
  exit 0
fi
tmp="$SELFTEST_TMP" n=0
export GIT_INDEX_FILE="$tmp/index.$SELFTEST_WORKER"

# mine: the next case is this worker's (the first to make its folder has it); its verdicts go to $result
mine() {
  n=$((n + 1)) result="$tmp/case.$n/result"
  mkdir "$tmp/case.$n" 2>/dev/null
}

ok() { echo "ok   $1" >> "$result"; }

# bad <name and why> <the check's output>
bad() {
  echo "FAIL $1" >> "$result"
  printf '%s\n' "$2" | sed 's/^/     /' >> "$result"
}

# judge <name> <expect: fail|pass> <pattern> <output>: fail = a line "FAIL [<pattern>]"; pass = no such line (no FAIL
# at all when the pattern is empty); a check that stopped without a verdict (found) is neither
judge() {
  if printf '%s' "$4" | grep -q '^STOPPED'; then bad "$1 (the check didn't finish)" "$4"
  elif printf '%s' "$4" | grep -q "^FAIL${3:+ \[$3\]}"; then
    if [ "$2" = fail ]; then ok "$1"; else bad "$1 (expected no failure)" "$4"; fi
  elif [ "$2" = fail ]; then bad "$1 (expected FAIL [$3])" "$4"
  else ok "$1"; fi
}

# found <check.py args…>: its FAIL lines, or all it printed after STOPPED when it ended without a verdict (a crash, an
# argument it doesn't take)
found() {
  if out="$(python3 -I -X utf8 "$root/tools/check/check.py" "$@" 2>&1)" || printf '%s' "$out" | grep -q '^Checks failed (tools/check/run.sh)'; then
    printf '%s\n' "$out" | grep '^FAIL'
  else
    printf 'STOPPED\n%s\n' "$out"
  fi
}

# staged <the check's name, or empty for every static check>: over the temporary index, the FAIL lines the case adds
# over the baseline
staged() { found --staged --only "${1:-static}" | grep -vxF -f "$tmp/baseline"; }

# case <name> <expect: fail|pass> <the check it is about; empty with pass: no check fails> <path> <content>
case_() {
  mine || return 0
  cp "$real_index" "$GIT_INDEX_FILE"
  blob="$(printf '%s\n' "$5" | git -C "$root" hash-object -w --stdin)"
  git -C "$root" update-index --add --cacheinfo 100644 "$blob" "$4"
  judge "$1" "$2" "$3" "$(staged "$3")"
}

# gone <name> <expect> <check> <path>...: the index without these files
gone() {
  mine || return 0
  name="$1" expect="$2" pattern="$3"
  shift 3
  cp "$real_index" "$GIT_INDEX_FILE"
  git -C "$root" update-index --force-remove "$@"
  judge "$name" "$expect" "$pattern" "$(staged "$pattern")"
}

# commit <parent> <message> <path> <content>: a commit object on <parent> that adds one file (nothing points at it)
commit() {
  git -C "$root" read-tree "$1"
  blob="$(printf '%s\n' "$4" | git -C "$root" hash-object -w --stdin)"
  git -C "$root" update-index --add --cacheinfo 100644 "$blob" "$3"
  git -C "$root" commit-tree "$(git -C "$root" write-tree)" -p "$1" -m "$2"
}

# merge <first parent> <second parent> <message>: a merge commit object with the second parent's tree
merge() {
  git -C "$root" read-tree "$2"
  git -C "$root" commit-tree "$(git -C "$root" write-tree)" -p "$1" -p "$2" -m "$3"
}

# coupling <name> <expect> <pattern> <check.py mode args…>: the coupling rules (parity, features) as a range / merge
coupling() {
  mine || return 0
  name="$1" expect="$2" pattern="$3"
  shift 3
  judge "$name" "$expect" "$pattern" "$(found --only coupling "$@")"
}

HDR='// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later'

case_ "Kotlin without header fails" fail header apps/android/x/src/main/kotlin/A.kt 'fun a() = 1'
case_ "an XML resource without header fails" fail header apps/android/x/src/main/res/drawable/x.xml '<vector/>'
case_ "a workflow without header fails" fail header .github/workflows/x.yml 'name: x'
case_ "a lint baseline (lint writes it) passes" pass "" apps/android/x/lint-baseline.xml '<issues/>'
case_ "vendored code with upstream's Apache header passes" pass "" apps/android/settingslib-spa/src/com/android/settingslib/spa/X.kt '/*
 * Copyright (C) 2022 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 */
package com.android.settingslib.spa'
case_ "vendored code without upstream's header fails" fail header apps/android/settingslib-spa/src/com/android/settingslib/spa/X.kt 'package com.android.settingslib.spa'
case_ "vendored code with only the GPL header fails" fail header apps/android/settingslib-spa/res/values/x.xml '<!-- Sukrara — https://github.com/mauriciabad/sukrara
     SPDX-License-Identifier: GPL-3.0-or-later -->
<resources/>'
case_ "Apache header outside a vendored path fails" fail header apps/android/x/src/main/kotlin/A.kt '/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 */
fun a() = 1'
case_ "hardcoded UI text fails" fail strings apps/android/x/src/main/kotlin/A.kt "$HDR
@Composable fun A() { Text(\"hi there\") }"
case_ "same under poc/ passes" pass "" poc/x/src/main/kotlin/A.kt '@Composable fun A() { Text("hi there") }'
case_ "a debug fake in src/main fails" fail debug apps/android/app/src/main/kotlin/app/mauri/sukrara/DebugFakes.kt "$HDR
object DebugFakes"
case_ "a change file for two apps passes" pass "" changes/selftest.md '---
apps: [android, mac]
kind: fix
---
- **A fix**: what the person notices.'
case_ "a change file naming no app of the registry fails" fail changes changes/selftest.md '---
apps: [ios]
kind: fix
---
- **A fix**: what the person notices.'
case_ "a change file without a kind fails" fail changes changes/selftest.md '---
apps: [android]
---
- **A fix**: what the person notices.'
case_ "a debug fake in src/debug passes" pass "" apps/android/app/src/debug/kotlin/app/mauri/sukrara/DebugFakes.kt "$HDR
object DebugFakes"
case_ "src/main naming DebugReceiver fails" fail debug apps/android/app/src/main/kotlin/app/mauri/sukrara/App.kt "$HDR
val r = DebugReceiver()"
case_ "Mac debugsend outside #if DEBUG fails" fail debug apps/macos/Sources/SukraraApp/Launch.swift "$HDR
let flag = \"-debugsend\"
func debugsend() {}"
# about its own check only: a new Mac file without its Windows twin is one more finding (twins)
case_ "Mac debugsend inside #if DEBUG passes" pass debug apps/macos/Sources/SukraraApp/Launch.swift "$HDR
#if DEBUG
    func debugsend() {}
#else
    let x = 1
#endif"
ALL_DEBUG='`SYNTHETIC --ez on true --ei cycle 135`, `ALERTS --es kinds high`, `PEN_READ …`, `PEN_TAGS --ez blocked
true`, `PEN_JUGGLUCO --ez installed true`, `RELAYS --es urls off`, `FAULT --es at none`, `UPDATES --es server off`, `GARMIN_SIM --ez on false`, `GARMIN_FAKE --es apps off`, `LIBRELINKUP --es server off`, `MINIMED --es package off`, `CARELINK --es server off`, `CARELINK_REPORT --es from 2026-12-10 --es to 2026-12-12`, `LIBREVIEW_WEB --es page off`, `HISTORY_BENCH`, `PUMP --es state pause --es kind loop`, `TANDEM --es server off`, `DEXCOMSHARE --es server off`, `MEDTRUM --es server off`, `OMNIPOD --ez reader true`, `CAR --es way apart`, `AAPS …`; Mac `sukrara-snap card|windows-es <dir>`,
`SUKRARA_DEV=1 SUKRARA_FIXTURE=1`.'
case_ "the debug commands the code has pass" pass "" docs/DEVELOPMENT.md "Debug commands: $ALL_DEBUG"
case_ "a debug command the code doesn't have fails" fail debug-docs docs/DEVELOPMENT.md "Debug commands: $ALL_DEBUG
Also \`SENSOR_END …\`."
case_ "a debug extra the code doesn't read fails" fail debug-docs docs/DEVELOPMENT.md "Debug commands: $ALL_DEBUG
Also \`DebugReceiver --es cmd sensorEnd\`."
case_ "a debug extra of the wrong type fails" fail debug-docs docs/QA.md "Debug commands: $ALL_DEBUG
Also \`SYNTHETIC --es cycle 135\`."
case_ "a doc without every debug command fails" fail debug-docs docs/FEATURES.md "Debug commands: \`SYNTHETIC --ez on true\`."
case_ "a sukrara-snap surface it doesn't have fails" fail debug-docs docs/DEVELOPMENT.md "Debug commands: $ALL_DEBUG
Also \`sukrara-snap widgets <dir>\`."
case_ "a hand-written DataStore key fails" fail settings apps/android/core/data/src/main/kotlin/app/mauri/sukrara/Store.kt "$HDR
val k = booleanPreferencesKey(\"graphHours\")"
case_ "a hand-written defaults key fails" fail settings apps/macos/Sources/SukraraCore/Store.swift "$HDR
let v = UserDefaults.standard.integer(forKey: \"graphHours\")"
case_ "a sensor drawing edited by hand fails" fail looks apps/android/core/designsystem/src/main/res/drawable/ds_look_sensor_other.xml "<vector/>"
case_ "an insulin pen drawing edited by hand fails" fail looks apps/android/core/designsystem/src/main/res/drawable/ds_look_pen_other.xml "<vector/>"
case_ "an infusion set drawing edited by hand fails" fail looks apps/android/core/graph/src/main/res/drawable/pump_look_round.xml "<vector/>"
case_ "a file of the Pebble apps edited by hand, which their generator writes, fails" fail pebble apps/pebble/gen/sk_contract.h "#define SK_OLD_S 360"
case_ "JavaScript in the Pebble face fails" fail pebble apps/pebble/hills/src/pkjs/index.js "Pebble.addEventListener();"
case_ "a log line in the Pebble app fails" fail pebble apps/pebble/app/src/c/value.c "APP_LOG(APP_LOG_LEVEL_INFO, \"%d\", v);"
case_ "the tests' readings in the Pebble app fail" fail pebble apps/pebble/app/src/c/demo.c "#include <sk_cases.h>"
case_ "the log in the Pebble apps' tests is fine" pass pebble apps/pebble/test/more.c "printf(1);"
case_ "a spoken command edited by hand in the code fails" fail assistants apps/macos/Sources/SukraraCore/Assistants/SentenceRules.swift "enum SentenceRules {}"
case_ "a Stepper in a Mac settings pane fails" fail settings apps/macos/Sources/SukraraApp/Windows/Settings/X.swift "$HDR
let s = Stepper(\"x\", value: \$v, in: 1...9)"
case_ "a Mac setting's label in a second settings file fails" fail reused apps/macos/Sources/SukraraApp/Windows/Settings/X.swift "$HDR
let t = Toggle(L10n.t(\"Vertical lines\"), isOn: \$on)"
case_ "a Mac setting's own label in one file passes" pass reused apps/macos/Sources/SukraraApp/Windows/Settings/X.swift "$HDR
let t = Toggle(L10n.t(\"A label nobody else writes\"), isOn: \$on)"
case_ "the sensor's own rate read by a surface fails" fail trend apps/android/x/src/main/kotlin/app/mauri/sukrara/T.kt "$HDR
fun arrow(r: Reading) = TrendAngle.text(r.sensorRate)"
case_ "the sensor's own rate in storage is allowed" pass trend apps/android/core/data/src/main/kotlin/app/mauri/sukrara/core/data/db/Repositories.kt "$HDR
internal fun Reading.toEntity() = ReadingEntity(t.toEpochMilli(), source.id, mgdl, sensorRate)"
case_ "a reading's trend written outside TrendRate fails" fail trend apps/android/x/src/main/kotlin/app/mauri/sukrara/T.kt "$HDR
fun flat(r: Reading) = r.copy(trend = null)"
case_ "a reading's trend written on its own line (as ktlint wraps it) fails" fail trend apps/android/x/src/main/kotlin/app/mauri/sukrara/T.kt "$HDR
fun flat(r: Reading) =
    r.copy(
        mgdl = 100,
        trend = null,
    )"
case_ "a reading built with a trend by position fails" fail trend apps/android/x/src/main/kotlin/app/mauri/sukrara/T.kt "$HDR
fun made(r: Reading) = Reading(r.t, r.mgdl, null, r.source, r.trend)"
case_ "another class's trend argument passes" pass trend apps/android/x/src/main/kotlin/app/mauri/sukrara/T.kt "$HDR
fun egv(b: ByteArray) =
    Egv(
        mgdl = 100,
        trend = Dexcom.trend(b[15]),
    )"
case_ "a Mac reading built with a trend fails" fail trend apps/macos/Sources/SukraraApp/T.swift "$HDR
let r = Reading(t: .now, mgdl: 100, sensorRate: nil, trend: nil)"
case_ "TrendRate.annotate outside the one place fails" fail trend apps/android/x/src/main/kotlin/app/mauri/sukrara/T.kt "$HDR
fun again(rs: List<Reading>) = TrendRate.annotate(rs, TrendSetting.Quick)"
case_ "a Nightscout direction written by hand fails" fail trend apps/android/x/src/main/kotlin/app/mauri/sukrara/T.kt "$HDR
fun direction(rate: Double) = if (rate > 1) \"FortyFiveUp\" else \"Flat\""
case_ "a trend arrow written by hand fails" fail trend apps/macos/Sources/SukraraApp/T.swift "$HDR
let up = \"↗\""
case_ "minutes written by hand fail" fail durations apps/android/x/src/main/kotlin/app/mauri/sukrara/D.kt "$HDR
fun d(m: Int) = \"\$m min\""
KTUI="$HDR
import androidx.compose.material3.Button"
greykt=apps/android/x/src/main/kotlin/app/mauri/sukrara/G.kt
case_ "a button greyed without a reason fails" fail greyed $greykt "$KTUI
@Composable private fun Save(name: String) {
    Button(
        onClick = { save(name) },
        enabled = name.isNotBlank(),
    ) { Text(stringResource(R.string.save)) }
}"
case_ "a button greyed with its reason passes" pass greyed $greykt "$KTUI
@Composable private fun Save(name: String) {
    Greyable(greyedUnless(name.isNotBlank(), stringResource(R.string.needs_name)), Modifier.weight(1f)) { usable ->
        Button(onClick = { save(name) }, enabled = usable) { Text(stringResource(R.string.save)) }
    }
}"
case_ "a 'usable' that no Greyable gives fails" fail greyed $greykt "$KTUI
@Composable private fun Save(usable: Boolean) = Button(onClick = {}, enabled = usable) {}"
case_ "a composable that takes an enabled flag fails" fail greyed $greykt "$KTUI
@Composable
private fun Field(
    name: String,
    enabled: Boolean = true,
) = Unit"
case_ "a row greyed by hand (alpha) fails" fail greyed $greykt "$KTUI
@Composable private fun Dim() = Box(Modifier.alpha(0.38f))"
case_ "an empty reason fails" fail greyed $greykt "$KTUI
@Composable private fun Row(on: Boolean) = SwitchRow(title, on, {}, greyed = greyedUnless(on, \"\"))"
case_ "minutes in a log line marked as one pass" pass durations apps/macos/Sources/SukraraApp/X.swift 'let line = "worn \(wear) min"  // duration-ok: a log line'
# the iPhone's own Swift is read too, and what it links of the Mac's is there
case_ "the iPhone: a control dimmed without a reason fails" fail greyed apps/ios/App/Settings/X.swift 'struct X: View { var body: some View { Button("A") {}.disabled(off) } }'
case_ "the iPhone: a stepper with a range of its own fails" fail settings apps/ios/App/Settings/X.swift 'let row = Stepper(value: $hours, in: 1...24) {}'
case_ "the iPhone: ... with the schema's passes" pass settings apps/ios/App/Settings/X.swift 'let row = Stepper(value: $hours, in: 1...Int(SettingsSpec.reminderHours.max)) {}'
case_ "the iPhone: a short list marked as one passes" pass settings apps/ios/App/Settings/X.swift 'let rows = ForEach(0...3, id: \.self) { _ in }  // settings-ok: an enum'"'"'s four values'
case_ "the iPhone: a launch argument of a debug build is no setting" pass settings apps/ios/App/Debug/X.swift '#if DEBUG
let scene = UserDefaults.standard.string(forKey: "scene")
#endif'
case_ "the iPhone: ... nor of one only for the simulator" pass settings apps/ios/App/Debug/X.swift '#if DEBUG && targetEnvironment(simulator)
let words = UserDefaults.standard.string(forKey: "outside")
#endif'
case_ "the iPhone: ... but one that a release build can have fails" fail settings apps/ios/App/Debug/X.swift '#if DEBUG || targetEnvironment(simulator)
let words = UserDefaults.standard.string(forKey: "outside")
#endif'
case_ "the iPhone: a key written by hand fails" fail settings apps/ios/App/Live/X.swift 'let on = UserDefaults.standard.bool(forKey: "alerts")'
case_ "the iPhone: a link to a Mac file that is gone fails" fail paths apps/ios/App/Mac/X.swift '../../../macos/Sources/SukraraApp/Alerts/Gone.swift'
case_ "the iPhone: ... to one parity.json doesn't share fails" fail paths apps/ios/App/Mac/X.swift '../../../macos/Sources/SukraraApp/AppModel.swift'
case_ "a back handler's enabled passes" pass greyed $greykt "$KTUI
@Composable private fun Back(on: Boolean) = PageBackHandler(enabled = on) {}"
backkt=apps/android/x/src/main/kotlin/app/mauri/sukrara/B.kt
case_ "a page with a back handler of its own fails" fail back $backkt "$HDR
@Composable private fun Page() = BackHandler { close() }"
case_ "a page with a predictive back of its own fails" fail back $backkt "$HDR
@Composable private fun Page() = NavigationBackHandler(state, onBackCompleted = {})"
case_ "a second back stack fails" fail back $backkt "$HDR
@Composable private fun Pages() { val stack = rememberNavBackStack(HomeRoute) }"
case_ "pages in a host of their own fail" fail back $backkt "$HDR
@Composable private fun Pages() = ScreenHost(stack, key, motion, onBack) {}"
case_ "a back arrow that isn't the page's Back fails" fail back $backkt "$HDR
@Composable private fun Bar() = IconButton(onClick = close) { Icon(painterResource(DsR.drawable.ds_ic_arrow_back), text) }"
case_ "a page's own Back through the host passes" pass back $backkt "$HDR
@Composable private fun Page(on: Boolean) = PageBackHandler(enabled = on, closes = true) {}"
case_ "a manifest that turns the back preview off fails" fail back apps/android/x/src/main/AndroidManifest.xml "<manifest><application android:enableOnBackInvokedCallback=\"false\" /></manifest>"
case_ "a Mac control dimmed without a reason fails" fail greyed apps/macos/Sources/SukraraApp/G.swift "$HDR
struct G: View { var body: some View { Toggle(title, isOn: value).disabled(!on) } }"
case_ "a Mac control greyed with its reason passes" pass greyed apps/macos/Sources/SukraraApp/G.swift "$HDR
struct G: View { var body: some View { Toggle(title, isOn: value).greyed(.unless(on, L10n.t(\"Needs alerts on\"))) } }"
case_ "a cleartext URL in app Kotlin fails" fail cleartext apps/android/integrations/src/main/kotlin/app/mauri/sukrara/N.kt "$HDR
val u = \"http://example.org\""
case_ "a cleartext URL in Mac Swift fails" fail cleartext apps/macos/Sources/SukraraShare/N.swift "$HDR
let u = URL(string: \"http://example.org\")"
case_ "a new URLSession in Mac Swift fails" fail cleartext apps/macos/Sources/SukraraApp/N.swift "$HDR
let s = URLSession(configuration: .ephemeral)"
case_ "a cleartext URL in Windows C# fails" fail cleartext apps/windows/src/Sukrara.Share/N.cs "$HDR
static class N { public const string U = \"http://example.org\"; }"
case_ "a new HttpClient in Windows C# fails" fail cleartext apps/windows/src/Sukrara.App/N.cs "$HDR
static class N { static readonly HttpClient c = new(); }"
case_ "a certificate judged by our own code fails" fail cleartext apps/windows/src/Sukrara.Share/N.cs "$HDR
static class N { static void M(SocketsHttpHandler h) => h.SslOptions.RemoteCertificateValidationCallback = (_, _, _, _) => true; }"
case_ "made-up data in Windows C# outside #if DEBUG fails" fail debug apps/windows/src/Sukrara.App/N.cs "$HDR
static class N { static object R => RealisticSynthetic.Readings(0, 1); }"
case_ "made-up data in Windows C# inside #if DEBUG passes" pass debug apps/windows/src/Sukrara.App/N.cs "$HDR
#if DEBUG
static class N { static object R => RealisticSynthetic.Readings(0, 1); }
#endif"
case_ "a clock time written by hand in Windows C# fails" fail clock apps/windows/src/Sukrara.App/N.cs "$HDR
static class N { static string M(DateTimeOffset d) => d.ToString(\"HH:mm\"); }"
case_ "Windows C# that takes the clock formatter passes" pass clock apps/windows/src/Sukrara.App/N.cs "$HDR
static class N { static string M(DateTimeOffset d) => Clock.Time(d); }"
case_ "minutes written by hand in Windows C# fail" fail durations apps/windows/src/Sukrara.App/N.cs "$HDR
static class N { static string M(int m) => \$\"{m} min\"; }"
case_ "a Windows control dimmed without a reason fails" fail greyed apps/windows/src/Sukrara/N.cs "$HDR
static class N { static void M(Button b) => b.IsEnabled = false; }"
case_ "a Windows control dimmed in XAML fails" fail greyed apps/windows/src/Sukrara/N.xaml "<Button IsEnabled=\"False\" />"
case_ "an empty reason in Windows C# fails" fail greyed apps/windows/src/Sukrara.App/N.cs "$HDR
static class N { static Greyed? M(bool on) => Greyed.Unless(on, \"\"); }"
case_ "a hand-written settings key in Windows C# fails" fail settings apps/windows/src/Sukrara.App/N.cs "$HDR
static class N { static readonly SettingSpec<string> S = new(\"glucosePlace\", \"\"); }"
case_ "a number format made by hand in Windows C# fails" fail settings apps/windows/src/Sukrara.App/N.cs "$HDR
static class N { static readonly NumberSpec S = new(0, 1, 1, 0); }"
case_ "a Slider in a Windows settings page fails" fail settings apps/windows/src/Sukrara/Settings/N.cs "$HDR
static class N { static object M() => new Slider(); }"
case_ "the sensor's own rate read by a Windows surface fails" fail trend apps/windows/src/Sukrara.App/N.cs "$HDR
static class N { static double? M(Reading r) => r.SensorRate; }"
case_ "a trend arrow written by hand in Windows C# fails" fail trend apps/windows/src/Sukrara.App/N.cs "$HDR
static class N { const string Up = \"↗\"; }"
case_ "a Mac file without a word about its Windows twin fails" fail twins apps/macos/Sources/SukraraCore/Selftest.swift "$HDR"
gone "a listed Windows twin that is gone fails" fail twins apps/windows/src/Sukrara.Graph/Ink.cs
case_ "an image outside the allowed folders fails" fail images apps/android/x/shot.png 'not really a png'
case_ "an image in the frozen PoC passes" pass "" poc/spikes/brand/assets/x/icon.png 'not really a png'
case_ "a PNG docs picture fails (WebP)" fail images docs/img/x/shot.png 'not really a png'
case_ "a WebP docs picture passes" pass images docs/img/x/shot.webp 'not really a webp'
case_ "a Connect IQ store PNG passes (img_webp_ok)" pass images docs/img/app/store/ciq/x.png 'not really a png'
case_ "a PNG website asset fails (WebP)" fail images website/src/assets/mac/en/x.png 'not really a png'
# big <bytes>: that many bytes of picture-like filler, for the budget cases
big() { head -c "$1" /dev/zero | tr '\0' 'x'; }
case_ "a docs picture over the budget fails" fail images docs/img/x/big.webp "$(big 400000)"
case_ "a Connect IQ hero over the budget passes (img_budget_ok)" pass images docs/img/app/store/ciq/hero-en.png "$(big 400000)"
case_ "a brand picture over the budget fails" fail images assets/brand/sukrara/x.png "$(big 400000)"
case_ "a day on a Pebble for its store passes over the budget (img_budget_ok)" pass images assets/brand/sukrara/pebble/x/emery_day.gif "$(big 400000)"
case_ "a Pebble banner over the budget fails" fail images assets/brand/sukrara/pebble/x/emery_banner.png "$(big 400000)"
case_ "a res picture over the budget passes (outside img_budget)" pass images apps/android/app/src/main/res/drawable/x.png "$(big 400000)"
case_ "an nsec in app code fails" fail secrets apps/android/x/src/main/kotlin/K.kt "$HDR
val k = \"nsec1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq\""

schema="$(GIT_INDEX_FILE="$real_index" git -C "$root" ls-files 'apps/android/core/data/schemas/*.json' | tail -1)"
case_ "a Compose test on the old rule fails" fail compose-rule apps/android/x/src/test/kotlin/app/mauri/sukrara/RuleTest.kt "$HDR
import androidx.compose.ui.test.junit4.createComposeRule"
case_ "a Compose test on the v2 rule passes" pass compose-rule apps/android/x/src/test/kotlin/app/mauri/sukrara/RuleTest.kt "$HDR
import androidx.compose.ui.test.junit4.v2.createComposeRule"
case_ "a changed committed Room schema fails" fail room-schema "$schema" '{"formatVersion": 1}'
case_ "a new Room schema version passes" pass "" \
  apps/android/core/data/schemas/app.mauri.sukrara.core.data.db.SukraraDatabase/99.json '{"formatVersion": 1}'
gone "the current Room schema deleted without a newer one fails" fail room-schema "$schema"
case_ "a Room migration fails" fail room-schema apps/android/core/data/src/main/kotlin/M.kt "$HDR
val m = Room.databaseBuilder(c, D::class.java, \"d\").addMigrations(m12)"
case_ "the destructive fallback passes" pass "" apps/android/core/data/src/main/kotlin/M.kt "$HDR
val m = Room.databaseBuilder(c, D::class.java, \"d\").fallbackToDestructiveMigration(dropAllTables = true)"

case_ "an unlisted beta library fails" fail prerelease apps/android/gradle/libs.versions.toml '[versions]
foo = "2.0.0-beta03"'
case_ "a listed pre-release that is stable now fails" fail prerelease apps/android/gradle/libs.versions.toml '[versions]
material3 = "1.5.0"'
if command -v swift >/dev/null 2>&1; then  # the format check needs a Swift toolchain (NOTE without one)
  case_ "unformatted Mac Swift fails" fail format apps/macos/Sources/SukraraCore/F.swift "$HDR
let  x=1"
  case_ "formatted Mac Swift passes" pass format apps/macos/Sources/SukraraCore/F.swift "$HDR
let x = 1"
fi

# A file a registry or a check names that doesn't exist: a NOTE while tools/check/strict is absent, then a failure.
durations=apps/android/core/model/src/main/kotlin/app/mauri/sukrara/core/model/Durations.kt
gone "a file the checks name, gone, fails (strict)" fail paths "$durations"
gone "a file allow.json names, gone, fails (strict)" fail cleartext \
  apps/android/sensor/src/main/kotlin/app/mauri/sukrara/sensor/juggluco/JugglucoSource.kt
gone "a surface's file, gone, fails (strict)" fail card-surface \
  apps/android/feature/treatments/src/main/kotlin/app/mauri/sukrara/feature/treatments/TreatmentTileService.kt
if mine; then
  cp "$real_index" "$GIT_INDEX_FILE"
  git -C "$root" update-index --force-remove tools/check/strict "$durations"
  lax="$(python3 -I -X utf8 "$root/tools/check/check.py" --staged --only static 2>&1)"
  judge "the same without tools/check/strict passes" pass paths "$lax"
  if printf '%s' "$lax" | grep -q '^NOTE \[pending\] 1 file'; then ok "... and is counted as pending"
  else bad "a missing named file without tools/check/strict isn't counted as pending" "$lax"; fi
fi

# Coupling: a one-sided change of a 'fail' parity group (graph: the Android renderer without the Mac one), as a branch
# range and as a merge, with and without trailers. All of it is commit objects on HEAD; no ref moves.
base="$(git -C "$root" rev-parse HEAD)"
graph=apps/android/core/graph/src/main/kotlin/app/mauri/sukrara/graph/Selftest.kt
one="$(commit "$base" "Android renderer only

Features-skip: self-test" "$graph" "$HDR")"
skip="$(commit "$base" "Android renderer only

Parity-skip: graph: the Mac port is its own round
Features-skip: self-test" "$graph" "$HDR")"
other="$(commit "$base" "Android renderer only

Parity-skip: alerts: a different group
Features-skip: self-test" "$graph" "$HDR")"
nofeat="$(commit "$base" "Android renderer only

Parity-skip: graph: the Mac port is its own round" "$graph" "$HDR")"
coupling "a one-sided branch fails parity" fail parity:graph --range "$base..$one"
coupling "Parity-skip naming the group passes" pass parity:graph --range "$base..$skip"
coupling "Parity-skip naming another group still fails" fail parity:graph --range "$base..$other"
coupling "app code without FEATURES.md or Features-skip fails" fail features --range "$base..$nofeat"
coupling "a Features-skip trailer passes features" pass features --range "$base..$one"
coupling "a merge bringing a one-sided change fails" fail parity:graph --merge-of "$(merge "$base" "$one" "Merge one-sided")"
coupling "a merge whose branch says Parity-skip passes" pass parity:graph --merge-of "$(merge "$base" "$skip" "Merge skipped")"
coupling "a Parity-skip on the merge commit itself passes" pass parity:graph --merge-of "$(merge "$base" "$one" "Merge one-sided

Parity-skip: graph: said once for the whole branch")"

# a Mac file that has a Windows twin changes with it (apps/windows/twins.json)
twin=apps/macos/Sources/SukraraGraph/Ink.swift
maconly="$(commit "$base" "Mac only

Features-skip: self-test" "$twin" "$HDR")"
macsaid="$(commit "$base" "Mac only

Parity-skip: windows: a font of the Mac's own
Features-skip: self-test" "$twin" "$HDR")"
both="$(commit "$maconly" "and Windows

Features-skip: self-test" apps/windows/src/Sukrara.Graph/Ink.cs "$HDR")"
coupling "a Mac change without its Windows twin fails" fail twins --range "$base..$maconly"
coupling "Parity-skip: windows passes" pass twins --range "$base..$macsaid"
coupling "a Mac change with its Windows twin passes" pass twins --range "$base..$both"

# words: GLOSSARY.md over the texts a commit adds or edits, in their language, with its switch (words-strict) on
on="$(commit "$base" "the words check on" tools/check/words-strict "$base")"
es=apps/android/x/src/main/res/values-es/strings.xml
en=apps/android/x/src/main/res/values/strings.xml
# words <name> <expect> <path> <text> [message] [parent]: a commit that adds this text
words() {
  mine || return 0
  judge "$1" "$2" words "$(found --only coupling --range "${6:-$on}..$(commit "${6:-$on}" "${5:-text}" "$3" "$4")")"
}
str() { printf '<resources>\n    <string name="%s">%s</string>\n</resources>' "$1" "$2"; }
words "a word the glossary rules out fails (Spanish)" fail "$es" "$(str a 'Toca el gráfico')"
words "the same in the plural and without its accent fails" fail "$es" "$(str a 'Los graficos del día')"
words "a Spanish verb in another form fails" fail "$es" "$(str a 'Anótalo en tu pluma')"
words "a word the glossary rules out fails (English)" fail "$en" "$(str a 'Show the chart')"
words "the glossary's own word passes (Spanish)" pass "$es" "$(str a 'Toca la gráfica')"
words "the glossary's own word passes (English)" pass "$en" "$(str a 'Show the graph')"
words "a Spanish word to avoid passes in an English text" pass "$en" "$(str a 'Origen, in Spanish')"
words "another word that starts the same passes" pass "$es" "$(str a 'Tus anotaciones')"
words "a word to avoid for one thing only passes" pass "$es" "$(str a 'Sin datos de la bomba')"
words "a phrase on words_ok passes" pass "$es" "$(str a 'Tu glucosa, de un vistazo')"
words "the same word outside the phrase fails" fail "$es" "$(str a 'Vistazo y complicaciones')"
words "search words keep the old names" pass "$es" "$(str st_x_keywords 'gráfico, umbral')"
words "Words-skip naming the word passes" pass "$es" "$(str a 'Toca el gráfico')" "text

Words-skip: gráfico: another app's own menu"
words "Words-skip naming another word still fails" fail "$es" "$(str a 'Toca el gráfico')" "text

Words-skip: umbral: another app's own menu"
was="$(commit "$on" "old text" "$es" "$(str a 'Toca el gráfico')")"
words "a text that was already there isn't judged" pass "$es" "$(str a 'Toca el gráfico')
$(str b 'Hecho')" "more" "$was"
words "that text edited is judged" fail "$es" "$(str a 'Toca dos veces el gráfico')" "edit" "$was"
words "a Garmin text fails" fail apps/garmin/aura/resources-spa/strings/strings.xml '<strings><string id="a">El minigráfico nuevo</string></strings>'
words "a Mac catalog's Spanish fails" fail apps/macos/Sources/SukraraApp/Windows/Localizable.xcstrings \
  '{"strings": {"Source": {"localizations": {"es": {"stringUnit": {"value": "Tu origen nuevo"}}}}}}'
words "a website page fails, in its language" fail website/src/content/docs/es/x.mdx '<Tile title="El gráfico" icon="bar">Hecho</Tile>'
words "a page's links, icons and code aren't text" pass website/src/content/docs/x.mdx '<Tile icon="chart">[Graph](/chart/) `chart`</Tile>'
words "a store text fails" fail apps/macos/AppStore/whats-new/en-US/x.txt 'A new chart.'
words "a doc isn't judged" pass docs/x.md 'The chart.'
words "a word in bold that is also a name fails" fail GLOSSARY.md '**Graph** · Gráfica:
Glucose over the last hours.
_Avoid_: **graph** · gráfico'
words "a glossary without a word in bold fails" fail GLOSSARY.md '**Graph** · Gráfica:
Glucose over the last hours.
_Avoid_: chart · gráfico'
off="$(commit "$base" "text" "$es" "$(str a 'Toca el gráfico')")"
git -C "$root" read-tree "$off"
git -C "$root" update-index --force-remove tools/check/words-strict
off="$(git -C "$root" commit-tree "$(git -C "$root" write-tree)" -p "$base" -m "text, without the switch")"
coupling "without tools/check/words-strict a word the glossary rules out passes" pass words --range "$base..$off"
if mine; then
  noted="$(python3 -I -X utf8 "$root/tools/check/check.py" --only coupling --range "$base..$off" 2>&1)"
  if printf '%s' "$noted" | grep -q '^NOTE \[words\] "gráfico"'; then ok "... and is a NOTE"
  else bad "a word the glossary rules out isn't noted without tools/check/words-strict" "$noted"; fi
fi

# #451: a platform missing here used to pass even if the remaining links all worked.
case_ "a missing public page fails" fail platforms contracts/apps/pages.json \
  "$(sed '/"windows":/d' "$root/contracts/apps/pages.json")"
case_ "a private beta is not a public platform" fail platforms contracts/apps/pages.json \
  "$(sed '/"android":/a\
  "iphone": "iPhone",
' "$root/contracts/apps/pages.json")"
case_ "a beta going public needs a page" fail platforms contracts/apps/apps.json \
  "$(sed 's/"unreleased":/"priorStatus":/' "$root/contracts/apps/apps.json")"
case_ "a Play draft cannot advertise a private beta" fail platforms docs/20-publishing.md \
  "$(sed '/Full description, en-US/,/^```$/s/family/iPhone/g' "$root/docs/20-publishing.md")"
case_ "a Play draft cannot drop a watch in one language" fail platforms docs/20-publishing.md \
  "$(sed '/Full description, es-ES/,/^```$/s/Pebble/xxxxxx/g' "$root/docs/20-publishing.md")"

# parity-features: a small registry of its own for what changes together (docs/64), and the real one for the whole tree
feats=contracts/features/features.json
registry() {  # registry <the Mac's word on log.pens> <the iPhone's on alerts.mute>
  printf '%s' '{"platforms": [{"id": "android", "name": "Android", "family": "app", "stage": "out", "apps": ["android"]},
{"id": "mac", "name": "Mac", "family": "app", "stage": "out", "apps": ["mac"]},
{"id": "iphone", "name": "iPhone", "family": "app", "stage": "building", "like": "android", "apps": []},
{"id": "garmin", "name": "Garmin", "family": "wrist", "stage": "out", "apps": ["garmin-app"]}], "not_features": [], "features": [
{"id": "log.pens", "name": "Pens", "who": "wearer", "android": "yes", "mac": "'"$1"'", "wrist": "no"},
{"id": "alerts.mute", "name": "Mute", "who": "both", "android": "yes", "mac": "yes", "iphone": "'"$2"'", "wrist": "wrist.mute"},
{"id": "glance.live", "name": "In view", "who": "both", "android": "yes", "mac": "as: the menu bar", "wrist": "no"},
{"id": "wrist.mute", "name": "Mute", "who": "both", "garmin": "yes"}]}'
}
change() { printf -- '---\napps: [%s]\nkind: %s\n%s---\n- **X**: y.' "$1" "$2" "${3:+$3
}"; }  # change <apps> <kind> <more front matter>
said="$(commit "$(commit "$base" "a registry" "$feats" "$(registry 'no: a Mac has no NFC' 'todo')")" "the switch" tools/check/features-strict on)"
# feature <name> <expect> <path> <content> [message]
feature() {
  mine || return 0
  judge "$1" "$2" parity-features "$(found --only coupling --range "$said..$(commit "$said" "${5:-change}" "$3" "$4")")"
}
if mine; then
  silent="$(commit "$said" "an app changes" apps/android/app/src/main/kotlin/X.kt "val x = 1")"
  judge "with the switch on, an app that changes without a change file fails" fail changes "$(found --only coupling --range "$said..$silent")"
fi
if mine; then
  why="$(commit "$said" "an app changes

Changes-skip: a refactor" apps/android/app/src/main/kotlin/X.kt "val x = 1")"
  judge "... with the reason why nobody notices passes" pass changes "$(found --only coupling --range "$said..$why")"
fi
feature "a change file without its features fails" fail changes/x.md "$(change android fix)"
feature "a feature the registry doesn't have fails" fail changes/x.md "$(change android fix 'features: [log.nothing]')"
feature "a change that is about no feature passes" pass changes/x.md "$(change android fix 'features: []')"
feature "a fix to what the Mac has too, without a word about the Mac, fails" fail changes/x.md "$(change android fix 'features: [alerts.mute]')"
feature "... with the reason passes" pass changes/x.md "$(change android fix 'features: [alerts.mute]
not-mac: its mute never had this, checked in Mute.swift
not-garmin: the phone ends the mute')"
feature "... on every app that has it passes" pass changes/x.md "$(change 'android, mac, garmin-app' fix 'features: [alerts.mute]')"
feature "... whose rule a watch keeps too, without the watch, fails" fail changes/x.md "$(change 'android, mac' fix 'features: [alerts.mute]')"
feature "a fix on the Mac to a form of its own passes" pass changes/x.md "$(change mac fix 'features: [glance.live]')"
feature "a change to what the Mac lacks on purpose passes" pass changes/x.md "$(change android feature 'features: [log.pens]')"
feature "a fix to what has another form on the Mac passes" pass changes/x.md "$(change android fix 'features: [glance.live]')"
feature "... something new in it asks" fail changes/x.md "$(change android feature 'features: [glance.live]')"
feature "a change file naming an app that hasn't got the feature fails" fail changes/x.md "$(change mac feature 'features: [log.pens]')"
feature "a platform that gains a feature without its files fails" fail "$feats" "$(registry 'yes' 'todo')"
feature "... correcting the registry passes" pass "$feats" "$(registry 'yes' 'todo')" "Registry

Registry-fix: seen in the code"
feature "a platform that goes from yes to part passes" pass "$feats" "$(registry 'no: a Mac has no NFC, it shows them' 'todo')"
if mine; then  # later: an honest 'part' with its issue, in the same change, is an answer
  later="$(commit "$(commit "$said" "one" "$feats" "$(registry 'no: a Mac has no NFC' 'todo' | sed 's/"mac": "yes"/"mac": "part: the new length #12"/')")" "two" changes/x.md "$(change 'android, garmin-app' fix 'features: [alerts.mute]')")"
  judge "... put off with its issue passes" pass parity-features "$(found --only coupling --range "$said..$later")"
fi
real() { python3 -I - "$root/$feats" "$1" "$2" <<'PY'
import sys
text = open(sys.argv[1], encoding="utf-8").read()
assert sys.argv[2] in text, sys.argv[2]
print(text.replace(sys.argv[2], sys.argv[3], 1), end="")
PY
}
# the whole-tree half only notes while tools/check/features-strict is absent
if [ -n "$(GIT_INDEX_FILE="$real_index" git -C "$root" ls-files tools/check/features-strict)" ]; then
  case_ "an app people use that a feature says nothing about fails" fail parity-features "$feats" "$(real '"android": "yes", "mac": "yes", ' '"android": "yes", ')"
  case_ "something missing in an app people use, without its issue, fails" fail parity-features "$feats" "$(real '"todo #335"' '"todo"')"
  case_ "a setting no feature has fails" fail parity-features "$feats" "$(real '"pens.*"' '"pens.reading"')"
  case_ "a section no feature has fails" fail parity-features docs/FEATURES.md "$(cat "$root/docs/FEATURES.md")

## Telepathy (Android)

**States and exits**: none."
  case_ "a tile no feature has fails" fail parity-features website/src/content/docs/features.mdx "$(cat "$root/website/src/content/docs/features.mdx")
<FeatureTile icon=\"x\" title=\"Telepathy\">Knows.</FeatureTile>"
  case_ "a claim on nothing fails" fail parity-features "$feats" "$(real '"pens.*"' '"pens.*", "pencils.*"')"
  case_ "'not there' about a platform whose setting is there fails" fail parity-features "$feats" "$(real '"settings": ["pens.*"]' '"settings": ["pens.*", "alerts.night.*"]' | sed 's/, "settings": \["alerts.night.\*"\]//')"
  case_ "a platform being built that says nothing passes" pass parity-features "$feats" "$(real '"iphone": "todo: as Apple Health", ' '')"
fi

# rewritten: a commit of the old history (listed through SUKRARA_REWRITTEN_OLD) must never be an ancestor again
# rewritten <name> <expect> <old-history commit> <check.py args…>
rewritten() {
  mine || return 0
  name="$1" expect="$2" old_history="$3"
  shift 3
  judge "$name" "$expect" rewritten "$(SUKRARA_REWRITTEN_OLD="$old_history" found "$@")"
}
old="$(commit "$base" "an old-history commit" docs/x.txt 'old')"
merged="$(merge "$base" "$old" "Merge a stale branch")"
other="$(commit "$base" "new work" docs/y.txt 'new')"
rewritten "a merge bringing back an old-history commit fails" fail "$old" --only rewritten --range "$base..$merged"
rewritten "new work beside the old history passes" pass "$old" --only rewritten --range "$base..$other"
rewritten "an old commit this clone lacks passes" pass 0123456789abcdef0123456789abcdef01234567 --only rewritten --range "$base..$merged"
# the real case: the old history shares no commit with the new one (its root was rewritten), so there's no merge base
oldroot="$(git -C "$root" commit-tree "$(git -C "$root" rev-parse "$base^{tree}")" -m "the old history's root")"
stale="$(commit "$oldroot" "a stale branch's work" docs/z.txt 'stale')"
rewritten "a stale old-history branch pushed as a range fails" fail "$oldroot" --only rewritten --range "$base..$stale"
rewritten "merging an unrelated old-history branch fails" fail "$oldroot" --only coupling --merge-of "$(merge "$base" "$stale" "Merge unrelated")"
exit 0

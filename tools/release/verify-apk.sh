#!/bin/sh
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Checks a release APK before it reaches a phone or a GitHub release:
#   tools/release/verify-apk.sh [--release] [--play] [--unsigned] <apk> <mapping.txt>
# --release: a release build (android-release.sh, play-bundle.sh): the manifest's app.mauri.sukrara.build says
#   "release". Without it (tools/install.sh, CI) it must say "development <commits> <commit> <date>": a build that
#   isn't a published release never shows the release wording (tools/release/build-info.sh,
#   docs/DEVELOPMENT.md › Development and release builds).
# --play: the Google Play build (play flavor; tools/release/play-bundle.sh passes the bundle's universal APK): the
#   permissions are allow.json's with `play_permissions` applied (no install permissions), and no updater is
#   inside (#188: no app.mauri.sukrara.update class in the R8 mapping, no UpdateReceiver in the manifest, no
#   api.github.com in the dex). The GitHub build has the updater's receiver. Both builds: the System UI module
#   (META-INF/xposed, its manifest entries, every LSPosed hook class keeps `intercept`).
# --unsigned: CI only (no release key, no Juggluco checkout): skips the signer and the Libre 3 core, checks the rest.
# - signature verifies and the signer certificate is THE release key (tools/release/android-cert.sha256)
# - package app.mauri.sukrara, versionName / versionCode = tools/release/version.sh android, not debuggable
# - the Libre 3 native core lib/arm64-v8a/libsukrara_libre3.so is inside
# - no debug code: the merged manifest names no DebugReceiver, and (R8 renames classes, so the dex names prove
#   nothing) the build's R8 mapping lists no DebugReceiver / DebugFakes / DebugRelays / Synthetic* class
# - cleartext only to loopback: the network security config is src/main's, not the debug one (+ 10.0.2.2, a test relay)
# - no exported component without a permission except the launcher activity, the alert sound provider and widgets
#   (the home widgets' and the lock-screen widget's receivers), AAPS's pump broadcast receiver, and two doors to Help and
#   feedback that Android itself opens
# - every alert sound of contracts/alerts/sounds/android survived resource shrinking (verify-sounds.sh)
# - the uses-permission list and the <queries> entries are exactly tools/check/allow.json `permissions` / `queries`
#   (#36: a new library or module permission fails until the list says why)
set -eu
here="$(cd "$(dirname "$0")" && pwd)"
. "$here/lib.sh"
play=0 unsigned=0 release=0
while [ $# -gt 0 ]; do
  case "$1" in
    --release) release=1; shift ;;
    --play) play=1; shift ;;
    --unsigned) unsigned=1; shift ;;
    *) break ;;
  esac
done
apk="${1:?usage: verify-apk.sh [--release] [--play] [--unsigned] <apk> <mapping.txt>}"
mapping="${2:?usage: verify-apk.sh [--release] [--play] [--unsigned] <apk> <mapping.txt> (R8 renames classes: only the mapping shows them)}"
fail=0
bad() { echo "FAIL $*"; fail=1; }
ok() { echo "ok   $*"; }

[ -f "$apk" ] || { echo "FAIL no APK at $apk"; exit 1; }
JAVA_HOME="$(dirname "$(dirname "$(jdk_tool java)")")"  # apksigner is a Java tool; macOS's stub has no JRE
export JAVA_HOME
apksigner="$(sdk_tool apksigner)"
aapt2="$(sdk_tool aapt2)"
want_cert="$(cat "$here/android-cert.sha256")"
VI=$(version_info android) || exit 1
set -- $VI
want_name="$1" want_code="$2"

if [ $unsigned = 1 ]; then echo "skip signer (--unsigned)"
else
  certs="$("$apksigner" verify --print-certs "$apk" 2>&1)" || { bad "signature doesn't verify: $certs"; certs=""; }
  signers="$(printf '%s\n' "$certs" | grep -v 'Stamp' | sed -n 's/^.*[Ss]igner.* certificate SHA-256 digest: //p' | tr 'a-f' 'A-F' | sort -u)"
  if [ "$signers" = "$want_cert" ]; then ok "signed by the release key"; else bad "signer '$signers' is not the release key $want_cert"; fi
fi

badging="$("$aapt2" dump badging "$apk")"
pkg="$(printf '%s\n' "$badging" | sed -n "s/^package: name='\([^']*\)'.*/\1/p")"
code="$(printf '%s\n' "$badging" | sed -n "s/^package: .*versionCode='\([^']*\)'.*/\1/p")"
name="$(printf '%s\n' "$badging" | sed -n "s/^package: .*versionName='\([^']*\)'.*/\1/p")"
[ "$pkg" = app.mauri.sukrara ] && ok "package $pkg" || bad "package '$pkg' (want app.mauri.sukrara)"
[ "$code" = "$want_code" ] && ok "versionCode $code" || bad "versionCode '$code' (want $want_code from apps/android/VERSION)"
[ "$name" = "$want_name" ] && ok "versionName $name" || bad "versionName '$name' (want $want_name)"
if printf '%s\n' "$badging" | grep -q "application-debuggable"; then bad "the APK is debuggable"; else ok "not debuggable"; fi

# Looked up by name, kept only by keep_alert_sounds.xml: a stripped sound would be a silent alarm.
AAPT2="$aapt2" "$here/verify-sounds.sh" "$apk" || fail=1

if [ $unsigned = 1 ]; then echo "skip Libre 3 native core (--unsigned: CI has no Juggluco checkout)"
elif unzip -l "$apk" | grep -q 'lib/arm64-v8a/libsukrara_libre3.so$'; then ok "Libre 3 native core present"
else bad "lib/arm64-v8a/libsukrara_libre3.so missing (third_party/Juggluco not built in)"; fi

manifest="$("$aapt2" dump xmltree --file AndroidManifest.xml "$apk")"
if printf '%s\n' "$manifest" | grep -Eq 'DebugReceiver|DebugFakes|DebugRelays|Synthetic'; then bad "the manifest registers debug components"
else ok "manifest has no debug components"; fi

# What the build is (About shows it): a release only from the release scripts, every other build a development build.
build="$(printf '%s\n' "$manifest" | awk '
  /^ *E: / { inmeta = ($2 == "meta-data") }
  inmeta && /android:name\(/ && /"app\.mauri\.sukrara\.build"/ { found = 1 }
  inmeta && found && /android:value\(/ { sub(/^[^"]*"/, ""); sub(/".*$/, ""); print; exit }')"
if [ $release = 1 ]; then
  [ "$build" = release ] && ok "a release build (About: $want_name · GitHub / Google Play version)" \
    || bad "app.mauri.sukrara.build is '$build', want 'release' (built without SUKRARA_RELEASE_BUILD=1 at the release commit?)"
else
  case "$build" in
    "development "*) ok "a development build: $build (About: Development build · …)" ;;
    *) bad "app.mauri.sukrara.build is '$build', want 'development …': only a release script builds a release" ;;
  esac
fi

# The System UI module is in both builds (the Play build too: the owner's decision of 2026-11-11, #142). LSPosed finds
# it by META-INF/xposed; the manifest has its provider, the hello receiver and the permission that feeds it.
if unzip -l "$apk" | grep -q 'META-INF/xposed/java_init.list$'; then ok "META-INF/xposed inside (the LSPosed module)"
else bad "no META-INF/xposed/java_init.list: LSPosed wouldn't find the System UI module"; fi
lacks=""
for c in io.github.libxposed.service.XposedProvider app.mauri.sukrara.monitor.systemui.HookHelloReceiver app.mauri.sukrara.permission.SYSTEMUI_STATE; do
  printf '%s\n' "$manifest" | grep -q "\"$c\"" || lacks="$lacks $c"
done
if [ -z "$lacks" ]; then ok "manifest has the System UI module's provider, hello receiver and permission"
else bad "the manifest lacks the System UI module's$lacks"; fi
# The module's hooks are classes implementing libxposed's XposedInterface$Hooker; LSPosed calls their intercept. R8
# removes it unless it sees the API (app/build.gradle.kts compileOnly): 0.12.0 shipped them empty and every hook
# failed with AbstractMethodError on the owner's phone.
dexdir="$(mktemp -d)"
unzip -q -o "$apk" 'classes*.dex' -d "$dexdir"
hookers="$(for d in "$dexdir"/classes*.dex; do "$(sdk_tool dexdump)" -l plain "$d"; done | python3 -I -c '
import re, sys
# DEX strings use modified UTF-8. Match the ASCII descriptors as bytes, including after a surrogate pair.
for c in sys.stdin.buffer.read().split(b"Class descriptor  : ")[1:]:
    head = c.split(b"Static fields")[0]
    if b"Lio/github/libxposed/api/XposedInterface$Hooker;" in head:
        methods = re.findall(rb"name\s+: .([^\x27]+).", c.split(b"Virtual methods   -")[1].split(b"source_file_idx")[0])
        print(c.split(b"\x27")[1].decode("ascii", "backslashreplace"), "ok" if b"intercept" in methods else "empty")
')"
rm -rf "$dexdir"
if [ -z "$hookers" ]; then bad "no LSPosed hook class in the dex (XposedInterface\$Hooker)"
elif printf '%s\n' "$hookers" | grep -q ' empty$'; then bad "LSPosed hooks without intercept (R8 removed it): $(printf '%s\n' "$hookers" | grep ' empty$' | tr '\n' ' ')"
else ok "every LSPosed hook keeps intercept ($(printf '%s\n' "$hookers" | grep -c ' ok$') hook classes)"; fi

# The Google Play build: no updater, Play brings the updates and its policy forbids an app updating itself
# (docs/20-publishing.md › Flavors, #188). The GitHub build updates itself (:update).
if [ $play = 1 ]; then
  gone='^app\.mauri\.sukrara\.update\.[^ ]*'
  if [ -f "$mapping" ] && grep -Eq "$gone ->" "$mapping"; then
    bad "R8 mapping lists the updater: $(grep -Eo "$gone" "$mapping" | head -3 | tr '\n' ' ')"
  else ok "no updater class (R8 mapping)"; fi
  if printf '%s\n' "$manifest" | grep -Eq '"app\.mauri\.sukrara\.update\.|"android\.permission\.(REQUEST_INSTALL_PACKAGES|UPDATE_PACKAGES_WITHOUT_USER_ACTION)"'; then
    bad "the manifest has the updater or its install permissions"
  else ok "no updater and no install permission (manifest)"; fi
  if unzip -p "$apk" 'classes*.dex' | LC_ALL=C grep -aq 'api.github.com'; then bad "dex contains the GitHub update check's URL"
  else ok "no GitHub update check URL (dex)"; fi
  if unzip -p "$apk" 'classes*.dex' | LC_ALL=C grep -aqF 'docs/android-auto-setup.md'; then bad "Play includes the file-install setup link"
  else ok "no file-install setup link (dex)"; fi
elif printf '%s\n' "$manifest" | grep -q '"app.mauri.sukrara.update.UpdateReceiver"'; then ok "the updater's receiver is in (GitHub build)"
else bad "no app.mauri.sukrara.update.UpdateReceiver: the GitHub build couldn't finish its own update"; fi

# Require the Android Auto capability precisely in the editions that advertise it.
car_flags="$(python3 -I -c '
import json, sys
features = json.load(open(sys.argv[1]))
channel = "play" if sys.argv[2] == "1" else "github"
print(int(features["launcher"][channel]), int(features["fullArea"][channel]))
' "$here/../../contracts/apps/android/editions.json" "$play")"
launcher="${car_flags% *}"
full_area="${car_flags#* }"
for declaration in androidx.car.app.ACCESS_SURFACE androidx.car.app.NAVIGATION_TEMPLATES; do
  found=0
  if printf '%s\n' "$manifest" | grep -qF "\"$declaration\""; then found=1; fi
  [ "$found" = "$full_area" ] || bad "Android Auto permission differs from editions.json: $declaration"
done
for declaration in app.mauri.sukrara.auto.GlucoseCarService com.google.android.gms.car.application androidx.car.app.category.IOT; do
  found=0
  if printf '%s\n' "$manifest" | grep -qF "\"$declaration\""; then found=1; fi
  [ "$found" = "$launcher" ] || bad "Android Auto declaration differs from editions.json: $declaration"
done

# Strings looked up by name (alert and mute texts: MuteText.get, getIdentifier) are invisible to resource shrinking:
# every string a module defines must be in the APK (app/src/main/res/raw/keep_strings.xml), or real alerts can't post.
# The Play build has no :update module (fullImplementation only, #188), so its strings aren't expected there.
apk_strings="$("$aapt2" dump resources "$apk" | sed -n 's/^ *resource 0x[0-9a-f]* string\/\([A-Za-z0-9_.]*\)$/\1/p' | sort -u)"
src_strings="$(find "$here/../../apps/android" -path '*/build' -prune -o -path '*/src/main/res/values/strings.xml' -print |
  { if [ $play = 1 ]; then grep -v '/apps/android/update/'; else cat; fi; } |
  { if [ "$launcher" = 0 ]; then grep -v '/apps/android/auto/'; else cat; fi; } |
  xargs sed -n 's/.*<string name="\([A-Za-z0-9_.]*\)".*/\1/p' | sort -u)"
strings_tmp="$(mktemp -d)"
printf '%s\n' "$apk_strings" > "$strings_tmp/apk"
printf '%s\n' "$src_strings" > "$strings_tmp/src"
missing_strings="$(comm -13 "$strings_tmp/apk" "$strings_tmp/src")"
rm -rf "$strings_tmp"
if [ -z "$src_strings" ]; then bad "no module strings found under apps/android"
elif [ -z "$missing_strings" ]; then ok "every module string is in the APK ($(printf '%s\n' "$src_strings" | wc -l | tr -d ' ') strings)"
else bad "strings missing from the APK (resource shrinking): $(printf '%s\n' "$missing_strings" | head -8 | tr '\n' ' ')…"; fi

# Cleartext only to this phone's loopback: the debug build's config also allows 10.0.2.2 (a local test relay).
nsc_file="$("$aapt2" dump resources "$apk" | grep -A1 ' xml/network_security_config$' | sed -n 's/.*(file) \([^ ]*\) type=XML.*/\1/p' | head -1)"
nsc="$([ -n "$nsc_file" ] && "$aapt2" dump xmltree --file "$nsc_file" "$apk")"
nsc_hosts="$(printf '%s\n' "$nsc" | sed -n "s/.*T: '\([^']*\)'.*/\1/p" | sort | tr '\n' ' ')"
nsc_base="$(printf '%s\n' "$nsc" | grep -A1 'E: base-config' | sed -n 's/.*cleartextTrafficPermitted=\([a-z]*\).*/\1/p')"
if [ "$nsc_base" = false ] && [ "$nsc_hosts" = "127.0.0.1 localhost " ]; then ok "cleartext only to loopback (network security config)"
else bad "network security config: base cleartext '${nsc_base:-?}', cleartext hosts '${nsc_hosts:-none}' (want false; 127.0.0.1 localhost only)"; fi

# Exported components without a permission (the merged manifest: libraries' components too). Allowed, by exact name:
# the launcher / App Link activity, and the alert sound provider (System UI reads channel sounds from it and can hold
# no permission; it serves only bundled sounds), and the home-screen widgets' receivers + configure activity (any home
# app sends the widget broadcasts and opens the configure screen, so they can't require a permission; they only redraw
# or edit that placement), the lock-screen widget's receiver (the system's widget broadcasts for the widget System UI's
# module hosts; it only redraws it and keeps only ids the system bound to it), and libxposed's XposedProvider (LSPosed
# hands the app its service there and can hold no permission; what it reports is advisory, as ManifestTest says), and
# the widgets' size probe (WidgetProbe's ProbeProvider: the launcher loads its images and can hold no permission; it
# answers only a probe in progress with a 1×1 transparent PNG and takes no writes), and AAPS's pump broadcast receiver
# (AAPS sends it by package and holds no permission Sukrara could ask; it takes it only while AAPS is installed, reads
# only typed pump extras, range-checked, and only draws the pump: docs/54 I3).
# .car.CarCoverProvider hands Android Auto the covers with the glucose (docs/58): a media session can't grant an address, and Android
# Auto holds no permission Sukrara could ask. It is read-only, answers no other caller, and is empty while no car is connected.
# .help.SharePicture is Sukrara in Android's share sheet for a picture, .help.AppInfoSettings is App info's "Additional
# settings in the app" (#312): whoever opens them holds no permission Sukrara could ask. They open a page the person sees:
# the first takes one picture by its content:// address, shows it to be covered, and nothing is sent without the person.
# .integrations.pebble.PebbleListener is where the Pebble app brings what a watch sends (docs/68): it holds no permission Sukrara could
# ask. Off until the person turns Pebble on; every call is taken only from a known Pebble app, by the uid Android gives, its package and
# its signing certificate, before any of it is read. Another app, or one of that name with another certificate, gets no answer and changes
# nothing, also with a dose signed right (PebbleLinkTest aFalseCallerIsNeverHeardNorAWatchAppThatIsntOurs).
# Anything else exported needs a permission.
allowed_open='app.mauri.sukrara.MainActivity
app.mauri.sukrara.monitor.AlertSoundProvider
app.mauri.sukrara.widgets.ValueWidgetReceiver
app.mauri.sukrara.widgets.GraphWidgetReceiver
app.mauri.sukrara.widgets.CombinedWidgetReceiver
app.mauri.sukrara.widgets.LockWidgetReceiver
app.mauri.sukrara.widgets.WidgetConfigActivity
app.mauri.sukrara.widgets.ProbeProvider
app.mauri.sukrara.integrations.aaps.AapsReceiver
app.mauri.sukrara.integrations.pebble.PebbleListener
app.mauri.sukrara.car.CarCoverProvider
app.mauri.sukrara.auto.GlucoseCarService
app.mauri.sukrara.help.AppInfoSettings
app.mauri.sukrara.help.SharePicture
io.github.libxposed.service.XposedProvider'
open_components="$(printf '%s\n' "$manifest" | awk '
  function flush() { if (comp != "" && exported && !perm) print comp; comp = "" }
  /E: (activity|activity-alias|service|receiver|provider) / { flush(); depth = index($0, "E:"); exported = perm = 0; comp = "?"; next }
  /E: / && comp != "" && index($0, "E:") <= depth { flush() }
  comp == "?" && /android:name\(/ { match($0, /="[^"]*"/); comp = substr($0, RSTART + 2, RLENGTH - 3) }
  comp != "" && /android:exported\(/ { exported = ($0 ~ /=(true|0xffffffff)/) }
  comp != "" && /android:permission\(/ { perm = 1 }
  END { flush() }' | grep -vxF "$allowed_open" || true)"
if [ -z "$open_components" ]; then ok "no exported component without a permission beyond the allowed ones"
else bad "exported without a permission: $(printf '%s' "$open_components" | tr '\n' ' ')"; fi

# The Live Update chip (P0): the promoted glucose notification needs this install-time permission.
if printf '%s\n' "$manifest" | grep -q '"android.permission.POST_PROMOTED_NOTIFICATIONS"'; then ok "POST_PROMOTED_NOTIFICATIONS declared (Live Update chip)"
else bad "POST_PROMOTED_NOTIFICATIONS missing: no Live Update chip"; fi

# #36: exactly the permissions and package-visibility queries the shipped features use (allow.json, each with why).
allow="$here/../check/allow.json"
declared="$(printf '%s\n' "$manifest" | python3 -I -c '
import re, sys
stack, items, name = [], [], re.compile(r":name\([^)]*\)=\"([^\"]*)\"")
for line in sys.stdin:
    m = re.match(r"( *)(E|A): (\S+)", line)
    if not m:
        continue
    depth, kind, what = len(m.group(1)), m.group(2), m.group(3)
    if kind == "E":
        while stack and stack[-1][0] >= depth:
            stack.pop()
        stack.append([depth, what, None])
    elif [tag for _, tag, _ in stack][-2:] == ["queries", "provider"] and ":authorities(" in line:
        items.append("query provider:" + line.split(chr(34))[1])
    elif stack and name.search(line):
        stack[-1][2] = name.search(line).group(1)
        tags = [t for _, t, _ in stack]
        if tags[-1] == "uses-permission" and len(tags) == 2:
            items.append("permission " + stack[-1][2])
        elif tags[-2:] == ["queries", "package"]:
            items.append("query package:" + stack[-1][2])
        elif tags[-3:] == ["queries", "intent", "action"]:
            items.append("query intent:" + stack[-1][2])
print("\n".join(sorted(set(items))))
')"
wanted="$(python3 -I -c '
import json, sys
d = json.load(open(sys.argv[1]))
perms = set(d["permissions"])
if sys.argv[3] == "0":
    d["queries"].pop("provider:androidx.car.app.connection")
if sys.argv[2] == "1":  # the Google Play build
    perms = (perms - set(d["play_permissions"]["remove"])) | set(d["play_permissions"]["add"])
print("\n".join(sorted(["permission " + k for k in perms] + ["query " + k for k in d["queries"]])))
' "$allow" "$play" "$launcher")"
if [ "$declared" = "$wanted" ]; then ok "permissions and queries are allow.json's$([ $play = 1 ] && echo ' with play_permissions') ($(printf '%s\n' "$declared" | grep -c '^permission') permissions, $(printf '%s\n' "$declared" | grep -c '^query') queries)"
else
  extra="$(printf '%s\n' "$declared" | grep -vxF "$wanted" | tr '\n' ' ')"
  missing="$(printf '%s\n' "$wanted" | grep -vxF "$declared" | tr '\n' ' ')"
  bad "permissions / queries differ from tools/check/allow.json: in the APK only: ${extra:-none}; in allow.json only: ${missing:-none}"
fi

# R8 full mode, release compilation, and the mapping belongs to THIS APK (a stale mapping would hide debug classes).
marker="$(unzip -p "$apk" 'classes*.dex' | LC_ALL=C grep -ao '~~R8{[^}]*}' | head -1)"
case "$marker" in
  *'"compilation-mode":"release"'*'"r8-mode":"full"'*) ok "R8 full mode, release compilation" ;;
  *) bad "not an R8 full-mode release dex (marker: ${marker:-none})" ;;
esac
dex_map_id="$(printf '%s' "$marker" | sed -n 's/.*"pg-map-id":"\([0-9a-f]*\)".*/\1/p')"

if [ ! -f "$mapping" ]; then bad "no R8 mapping at $mapping (a minified release build writes one)"
else
  map_id="$(sed -n 's/^# pg_map_id: //p' "$mapping" | head -1)"
  if [ -n "$map_id" ] && [ "$map_id" = "$dex_map_id" ]; then ok "mapping matches the APK (pg_map_id $map_id)"
  else bad "mapping pg_map_id '$map_id' isn't the APK's '$dex_map_id' (stale mapping)"; fi
  if grep -Eq '^[^ ].*\.(DebugReceiver|DebugFakes|DebugRelays|Synthetic[A-Za-z]*)(\$[^ ]*)? ->' "$mapping"; then bad "R8 mapping lists debug classes"
  else ok "R8 mapping lists no debug classes"; fi
fi
# A second net that survives renaming: the debug tools' log tag and registry name are string constants.
if unzip -p "$apk" 'classes*.dex' | LC_ALL=C grep -aq -e 'SukraraDebug' -e 'DebugFakes'; then bad "dex contains debug-tool strings"
else ok "dex has no debug-tool strings"; fi
exit $fail

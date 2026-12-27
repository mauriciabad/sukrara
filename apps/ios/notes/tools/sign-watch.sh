#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# sign-watch.sh <commit> <profile app> <profile widget>: the owner's iPhone app WITH the Apple Watch app in it, Release, signed, made as build-signed.sh makes the iPhone's
# (pens on, HealthKit off). Leaves builds/Sukrara-<commit>-watch.app and installs nothing.
# The profiles: iOS App Development, for app.mauri.sukrara.watchkitapp and app.mauri.sukrara.watchkitapp.widget (both ids with the App Group group.app.mauri.sukrara),
# this Mac's "Apple Development" certificate and the owner's watch in them. They are looked at first and put where Xcode looks, on this Mac only.
# The iPhone's app and its widget are signed with the profiles Xcode has already. Never -allowProvisioningUpdates: nothing changes at Apple.
# sign-watch.sh <commit> --without: the same as far as it goes without profiles: all is compiled for real devices, put together and looked at, not signed; nothing is kept.
# WATCH_ID=<the watch's id>: also refuses profiles without that watch. WATCH_TREE=<worktree>: another one than ios-watch-all; it must stand clean at <commit>.
# Exit: 0 made · 2 asked wrongly or a profile that can't do it · 3 what was built isn't right · 6 too little disk · else xcodebuild's.
set -u; N=~/sukrara-backups/ios-foundation/ios-app; W=${WATCH_TREE:-$HOME/Projects/sukrara/.claude/worktrees/ios-watch-all}
TEAM=QWUV9H4A3G; GROUP=group.app.mauri.sukrara; ID=app.mauri.sukrara.watchkitapp
[ $# = 3 ] || { [ $# = 2 ] && [ "$2" = --without ]; } || { sed -n '2,10s/^# //p' "$0"; exit 2; }
C=$(git -C "$W" rev-parse --short=9 "$1^{commit}") || exit 2
[ "$(git -C "$W" rev-parse --short=9 HEAD)" = "$C" ] && [ -z "$(git -C "$W" status --porcelain)" ] || { echo "$W is not clean at $C"; exit 2; }
F=$(df -g /System/Volumes/Data | awk 'NR==2{print $4}'); [ "$F" -ge 6 ] || { echo "only $F GB free"; exit 6; }
D=$(mktemp -d "${TMPDIR:-/tmp}/sign-watch.XXXXXX"); trap 'rm -rf "$D"' EXIT

look() { # <profile> <id> → its UUID; says what is missing
  security cms -D -i "$1" > "$D/p.plist" 2>/dev/null || { echo "$1 is no profile" >&2; return 1; }
  security find-identity -v -p codesigning | awk '/Apple Development/{print $2}' > "$D/mine"
  python3 - "$D/p.plist" "$2" "$TEAM" "$GROUP" "${WATCH_ID:-}" "$D/mine" <<'P'
import datetime, hashlib, plistlib, sys
f, bundle, team, group, watch, mine = sys.argv[1:]
p = plistlib.load(open(f, "rb")); e = p["Entitlements"]; devices = p.get("ProvisionedDevices", []); mine = open(mine).read().split(); bad = []
if e.get("application-identifier") != f"{team}.{bundle}": bad.append(f"it is for {e.get('application-identifier')}, not {team}.{bundle}")
if group not in e.get("com.apple.security.application-groups", []): bad.append(f"no App Group {group}")
if not e.get("get-task-allow"): bad.append("not a development profile")
if p["ExpirationDate"] < datetime.datetime.now(datetime.timezone.utc).replace(tzinfo=None): bad.append("it is over")
if not {hashlib.sha1(c).hexdigest().upper() for c in p["DeveloperCertificates"]} & set(mine): bad.append("this Mac's Apple Development certificate isn't in it")
if not devices: bad.append("no device in it")
if watch and watch not in devices: bad.append(f"the watch {watch} isn't in it")
print(f"{p['Name']}: {len(devices)} devices, until {p['ExpirationDate']:%d %b %Y}" + "".join("\n  WRONG: " + b for b in bad), file=sys.stderr)
print(p["UUID"]); sys.exit(1 if bad else 0)
P
}
if [ "$2" = --without ]; then
  # nothing at all: Xcode refuses an iPhone app that is signed around a watch app that isn't
  APP="" WIDGET="" SIGN='CODE_SIGNING_ALLOWED = NO'
else
  APP=$(look "$2" $ID) && WIDGET=$(look "$3" $ID.widget) || exit 2
  P=~/Library/Developer/Xcode/UserData/Provisioning\ Profiles; mkdir -p "$P"
  cp "$2" "$P/$APP.mobileprovision" && cp "$3" "$P/$WIDGET.mobileprovision" || exit 2
  # by the target's name: a setting on the command line would hold for the iPhone's app too
  SIGN="CODE_SIGN_STYLE = \$(STYLE_\$(TARGET_NAME):default=Automatic)
STYLE_SukraraWatch = Manual
STYLE_SukraraWatchWidget = Manual
PROVISIONING_PROFILE_SPECIFIER = \$(PROFILE_\$(TARGET_NAME))
PROFILE_SukraraWatch = $APP
PROFILE_SukraraWatchWidget = $WIDGET
CODE_SIGN_IDENTITY = Apple Development
DEVELOPMENT_TEAM = $TEAM"
fi
echo "$SIGN" > "$D/sign.xcconfig"

echo "commit $(git -C "$W" log --format='%h %s' -1 "$C")"; date '+start %I:%M:%S %p'; LOG=$N/builds/$C-watch.log
cd "$W/apps/ios" && "$N/mac-build.sh" xcodebuild -project Sukrara.xcodeproj -scheme iPhone -configuration Release -destination 'generic/platform=iOS' -derivedDataPath "$D/dd" \
  -xcconfig "$D/sign.xcconfig" COMPILER_INDEX_STORE_ENABLE=NO SUKRARA_WATCH=YES SUKRARA_PENS=YES SUKRARA_HEALTHKIT=NO CURRENT_PROJECT_VERSION="$(date '+%m%d%H%M')" build > "$LOG" 2>&1; R=$?
echo "build exit $R, $(date '+%I:%M:%S %p')"; grep -E "error:|\*\* BUILD" "$LOG" | sort -u | head -12; [ $R = 0 ] || exit $R

A=$D/dd/Build/Products/Release-iphoneos/Sukrara.app; H=$A/Watch/SukraraWatch.app; G=$H/PlugIns/SukraraWatchWidget.appex; bad=0
no() { echo "NOT RIGHT: $*"; bad=1; }
of() { plutil -extract "$2" raw "$1/Info.plist" 2>/dev/null; }
[ -d "$H" ] && [ -d "$G" ] || { no "the watch's app or its widget isn't in the iPhone's"; exit 3; }
for one in "$H $ID" "$G $ID.widget"; do
  set -- "$1" $one; B=$2
  [ "$(of "$B" CFBundleIdentifier)" = "$3" ] || no "$B is $(of "$B" CFBundleIdentifier)"
  # iOS installs no watch app of another version than its iPhone's
  for k in CFBundleVersion CFBundleShortVersionString; do [ "$(of "$B" $k)" = "$(of "$A" $k)" ] || no "$k of $3 isn't the iPhone's"; done
  echo "$3 $(of "$B" CFBundleShortVersionString) ($(of "$B" CFBundleVersion)), watchOS $(of "$B" MinimumOSVersion), $(lipo -archs "$B/$(of "$B" CFBundleExecutable)")"
done
[ "$(of "$H" WKCompanionAppBundleIdentifier)" = app.mauri.sukrara ] || no "the watch's app names another iPhone app"
# a release build holds nothing made up
for b in "$A/Sukrara" "$H/SukraraWatch" "$G/SukraraWatchWidget"; do for w in ScriptedLogic DebugScene DebugLook WatchScene fakeServers "Example data"; do
  strings -a "$b" | grep -q "$w" && no "in ${b##*/} of a release: $w"; done; done
[ -n "$APP" ] || { [ $bad = 0 ] && echo "as far as it goes without profiles: compiled for devices, put together, not signed"; [ $bad = 0 ] && rm -f "$LOG"; exit $((bad * 3)); }
codesign --verify --deep --strict "$A" && echo "signature ok" || no "the signature"
for b in "$A" "$H" "$G"; do
  codesign -d --entitlements - --xml "$b" 2>/dev/null > "$D/e.plist"; plutil -p "$D/e.plist" | grep -q "\"$GROUP\"" || no "no App Group in ${b##*/}"
  codesign -dvv "$b" 2>&1 | grep -q "Authority=Apple Development" || no "${b##*/} isn't signed with Apple Development"
  [ -f "$b/embedded.mobileprovision" ] || no "no profile in ${b##*/}"
done
[ $bad = 0 ] || exit 3
TO=$N/builds/Sukrara-$C-watch.app; rm -rf "$TO"; cp -cR "$A" "$TO" && rm -f "$LOG" && echo "$TO, $(du -sm "$TO" | cut -f1) MB"

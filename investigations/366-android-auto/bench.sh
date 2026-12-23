#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
#
# The Android Auto bench: an emulator (auto_bench) with the lab apps, and Google's Desktop Head Unit as the car.
#
#   ./bench.sh start [wide|small|ultrawide|portrait]   emulator, apps, Android Auto, head unit
#   ./bench.sh phone-only                              emulator and apps, no car
#   ./bench.sh set <LabService extras>                 e.g. set --es on media_mirror --ei v 62 --es trend down
#   ./bench.sh music [--ez play false|--ez next true]  the test player
#   ./bench.sh car <console command>                   the head unit's console: tap 100 200, night, keycode home…
#   ./bench.sh shot <name>                             a picture of the car's screen (phone <name>: of the phone's)
#   ./bench.sh stop                                    ends the head unit and the emulator it started
#
# Android Auto in Google's image is a stub without a head unit server. Put the real app's APK files (base and splits) in
# a folder and name it in AA_APKS on the first start; nothing here downloads it. The parts marked "not run yet" were
# written from other people's notes (README) before there was an APK to try them with.
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
port=${BENCH_PORT:-5640}
serial=emulator-$port
run=${BENCH_DIR:-${TMPDIR:-/tmp}/auto-bench}
shots=${BENCH_SHOTS:-$run/shots}
gearhead=com.google.android.projection.gearhead
mkdir -p "$run" "$shots"

# always our own emulator: a phone may be connected too
phone() { "$sdk/platform-tools/adb" -s "$serial" "$@"; }
alive() { [ -f "$run/$1.pid" ] && kill -0 "$(cat "$run/$1.pid")" 2>/dev/null; }
free_mb() { df -m / | tail -1 | awk '{print $4}'; }
die() { echo "$*" >&2; exit 1; }

emulator() {
  phone get-state >/dev/null 2>&1 && return
  [ "$(free_mb)" -gt 7000 ] || die "Only $(free_mb) MB free: the emulator needs about 2 GB and stops itself under 6 GB."
  [ -f "$HOME/.android/avd/auto_bench.ini" ] || die "No emulator auto_bench: README, \"The bench\"."
  nohup "$sdk/emulator/emulator" -avd auto_bench -port "$port" -no-window -no-audio -no-boot-anim -no-snapshot \
    -memory 2048 -gpu host >"$run/emulator.log" 2>&1 &
  echo $! >"$run/emulator.pid"
  # it ends itself when the disk gets full
  nohup "$here/bench.sh" guard >/dev/null 2>&1 &
  for _ in $(seq 100); do
    [ "$(phone shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
    sleep 3
  done
  phone shell locksettings set-disabled true >/dev/null
  phone shell svc power stayon true
  phone shell input keyevent WAKEUP
}

guard() {
  while alive emulator; do
    if [ "$(free_mb)" -lt 6144 ]; then stop; fi
    sleep 5
  done
}

apps() {
  local lab=$here/app/build/outputs/apk/lab/debug/app-lab-debug.apk
  local player=$here/player/build/outputs/apk/debug/player-debug.apk
  [ -f "$lab" ] && [ -f "$player" ] || die "Build the apps first (README)."
  phone install -r "$lab" >/dev/null
  phone install -r "$player" >/dev/null
  phone shell pm grant dev.spike.auto android.permission.POST_NOTIFICATIONS
  phone shell pm grant dev.spike.auto.player android.permission.POST_NOTIFICATIONS
  phone shell cmd notification allow_listener dev.spike.auto/dev.spike.auto.Mirror
}

# not run yet: with the real Android Auto
android_auto() {
  if phone shell dumpsys package $gearhead | grep -q 'versionName=.*-stub'; then
    [ -n "${AA_APKS:-}" ] || die "Android Auto is only Google's stub here. Set AA_APKS to a folder with its real APK files."
    phone install-multiple -r "$AA_APKS"/*.apk
  fi
  phone shell "cmd notification allow_listener '$gearhead/com.google.android.gearhead.notifications.SharedNotificationListenerManager\$ListenerService'"
  if ! phone shell netstat -ltn | grep -q ':5277'; then
    phone shell am start -a com.android.settings.action.IA_SETTINGS -p $gearhead >/dev/null
    die "Android Auto's settings are open on the emulator. Once per emulator: Version, 10 taps, OK. After every start: menu,
Start head unit server. Then run this again. (Unknown sources is in the menu's Developer settings: the first check wants it off.)"
  fi
  phone emu redir add tcp:5277:5277 >/dev/null || true
}

# not run yet: with the real Android Auto
head_unit() {
  alive car && return
  rm -f "$run/console"
  mkfifo "$run/console"
  (cd "$shots" && exec "$sdk/extras/google/auto/desktop-head-unit" -c "$here/dhu/$1.ini" <>"$run/console" >"$run/car.log" 2>&1) &
  echo $! >"$run/car.pid"
  sleep 5
  alive car || die "The head unit ended: $(tail -3 "$run/car.log")"
}

car() {
  alive car || die "No head unit running."
  echo "$*" >"$run/console"
}

stop() {
  if alive car; then kill "$(cat "$run/car.pid")"; fi
  if alive emulator; then
    phone emu kill >/dev/null || true
    for _ in $(seq 25); do alive emulator || break; sleep 1; done
    if alive emulator; then kill "$(cat "$run/emulator.pid")"; fi
  fi
  rm -f "$run/car.pid" "$run/emulator.pid" "$run/console"
}

what=${1:-}
[ $# -gt 0 ] && shift
case "$what" in
  start) emulator; apps; android_auto; head_unit "${1:-wide}" ;;
  phone-only) emulator; apps ;;
  guard) guard ;;
  set) phone shell am start-foreground-service -n dev.spike.auto/.LabService "$@" ;;
  music) phone shell am start -n dev.spike.auto.player/.PlayerActivity "$@" ;;
  car) car "$@" ;;
  shot) car "screenshot ${1:?a name}.png"; sleep 2; ls -la "$shots/$1.png" ;;
  phone) phone exec-out screencap -p >"$shots/${1:?a name}.png"; ls -la "$shots/$1.png" ;;
  stop) stop ;;
  *) sed -n '6,20p' "$here/bench.sh"; exit 2 ;;
esac

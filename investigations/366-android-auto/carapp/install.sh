#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Installs the car app on a rooted phone so that Android keeps Google Play as the one that started the install: what a real car's
# Android Auto goes by. "adb install -i com.android.vending" doesn't do it, because the shell stays the one that started it.
#   carapp/install.sh <adb serial> <apk>
# The shell needs root for a minute: KernelSU's app, Superuser, "Shell". Nothing else on the phone is touched.
# The session is created with Google Play's own number, written and committed by root (as UnknownAuto does, MIT:
# https://github.com/GitMag/UnknownAuto; Android 17: PackageInstallerService.createSessionInternal, isCallingUidOwner).
# Never run yet.
set -euo pipefail
[ $# -eq 2 ] || { sed -n '6,13p' "$0"; exit 2; }
S=$1 APK=$2 APP=dev.spike.auto.carapp TMP=/data/local/tmp/sukrara-carapp
[ "$(adb -s "$S" shell "su -c 'id -u'" 2>/dev/null | tr -d '\r')" = 0 ] || { echo "The shell has no root: KernelSU, Superuser, Shell"; exit 1; }

HERE=$(mktemp -d)
trap 'rm -rf "$HERE"; adb -s "$S" shell rm -f $TMP.apk $TMP.sh' EXIT
cat > "$HERE/on-the-phone.sh" <<'EOS'
apk=/data/local/tmp/sukrara-carapp.apk
play=$(pm list packages -U com.android.vending | sed -n 's/^package:com.android.vending uid:\([0-9]*\).*/\1/p')
[ -n "$play" ] && [ "$(su "$play" -c 'id -u')" = "$play" ] || { echo "Google Play's number can't be used"; exit 1; }
sid=$(su "$play" -c 'pm install-create --user 0 -i com.android.vending -r --install-reason 1' | sed -n 's/.*\[\([0-9]*\)\].*/\1/p')
[ -n "$sid" ] || { echo "Android gave no session"; exit 1; }
if ! pm install-write -S "$(stat -c %s $apk)" "$sid" base.apk - < $apk || ! pm install-commit "$sid"; then
    pm install-abandon "$sid"
    exit 1
fi
EOS
adb -s "$S" push "$APK" $TMP.apk >/dev/null
adb -s "$S" push "$HERE/on-the-phone.sh" $TMP.sh >/dev/null
adb -s "$S" shell "su -c 'sh $TMP.sh'"
echo "Both have to say com.android.vending:"
adb -s "$S" shell dumpsys package $APP | grep -oE "(installer|initiating)PackageName=[^ ]*" | sort -u

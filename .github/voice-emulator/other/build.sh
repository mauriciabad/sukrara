#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Temporary (assist-voice-android). build.sh <kotlinc> <out dir>: the other app's APK, without Gradle.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; kotlinc="$1"; out="$2"; mkdir -p "$out"
tools="$(ls -d "$ANDROID_HOME"/build-tools/3[6-9]* | sort -V | tail -1)"
jar="$(ls -d "$ANDROID_HOME"/platforms/android-3[6-9]*/android.jar | sort -V | tail -1)"
"$kotlinc" "$here/Other.kt" -cp "$jar" -jvm-target 17 -d "$out/other.jar" 2>&1 | grep -v "^warning" || true
stdlib="$(find -L "$(dirname "$(readlink -f "$(command -v "$kotlinc")")")/.." -name 'kotlin-stdlib.jar' | head -1)"
"$tools/d8" --lib "$jar" --min-api 33 --output "$out" "$out/other.jar" "$stdlib" 2>&1 | grep -v -i warning | head -5 || true
"$tools/aapt2" link -o "$out/u.apk" --manifest "$here/AndroidManifest.xml" -I "$jar"
(cd "$out" && zip -q u.apk classes.dex)
"$tools/zipalign" -f 4 "$out/u.apk" "$out/a.apk"
[ -f "$out/k.jks" ] || keytool -genkeypair -keystore "$out/k.jks" -storepass other1 -keypass other1 -alias o -keyalg RSA -dname CN=other -validity 30 2>/dev/null
"$tools/apksigner" sign --ks "$out/k.jks" --ks-pass pass:other1 --out "$out/other.apk" "$out/a.apk"
ls -la "$out/other.apk"

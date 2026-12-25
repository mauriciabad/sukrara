#!/bin/sh
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# build.sh <Gradle tasks…>: Android's Kotlin for Apple, with Android's own Gradle wrapper.
cd "$(dirname "$0")" || exit 1
[ -n "$JAVA_HOME" ] || export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
exec ../../android/gradlew -p . "$@"

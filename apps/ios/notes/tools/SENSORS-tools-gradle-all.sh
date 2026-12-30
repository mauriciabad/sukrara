#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Kotlin for Apple (tests, both links), then Android's own sensor tests
W=$HOME/Projects/sukrara/.claude/worktrees/sensors-next; S=$(cd "$(dirname "$0")"; pwd)
[ "$1" = android ] || bash $S/gradle-kotlin.sh :core:macosArm64Test --tests '*sensor*' :sharing:linkDebugFrameworkMacosArm64 :sharing:linkDebugFrameworkIosSimulatorArm64 > $S/kt.txt 2>&1; echo "kotlin for apple exit $?" | tee -a $S/kt.txt
[ "$1" = apple ] && exit
export ANDROID_HOME=$HOME/Library/Android/sdk; cd $W/apps/android; [ -n "$JAVA_HOME" ] || export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
./gradlew -q :sensor:testDebugUnitTest > $S/android.txt 2>&1; echo "android sensor exit $?" | tee -a $S/android.txt

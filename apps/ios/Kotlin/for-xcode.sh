#!/bin/sh
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# for-xcode.sh: the app's build phase before its Swift is compiled. Android's Kotlin as a static framework for what is being built (an
# iPhone or the simulator, Debug or Release), beside the app's other products; nothing of it is in the repository.
# Without a JDK a Debug build goes on without sharing (its row in Settings is greyed) and says so; a Release build fails.
[ "$ACTION" = clean ] && exit 0
to="$BUILT_PRODUCTS_DIR/SukraraKotlin.framework"
java="$JAVA_HOME"
for home in /opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home "$JAVA_HOME_21_arm64" \
    "/Applications/Android Studio.app/Contents/jbr/Contents/Home"; do
    [ -x "$java/bin/java" ] || java="$home"
done
# the compiler doesn't ask `canImport` again by itself once the framework is there, or is gone
again() { touch "$PROJECT_DIR/App/Live/Live.swift" "$PROJECT_DIR"/App/Sharing/{KotlinSharing,SharingPorts}.swift \
    "$PROJECT_DIR"/App/Live/{LiveLogic+Pens,Pens/KotlinPens}.swift "$PROJECT_DIR"/App/Live/LiveLogic+{Sending,History}.swift \
    "$PROJECT_DIR"/App/Sending/{KotlinLibreView,KotlinUploads,KotlinHistory}.swift \
    "$PROJECT_DIR"/App/Sources/{OtherSensorSource,SensorCentral}.swift "$PROJECT_DIR/App/Model/OtherSensor.swift"; }
if [ ! -x "$java/bin/java" ]; then
    [ -d "$to" ] && rm -rf "$to" && again
    say="Sukrara without sharing: Android's Kotlin needs a JDK 21 (brew install openjdk@21; docs/DEVELOPMENT.md)"
    [ "$CONFIGURATION" = Release ] && { echo "error: $say"; exit 1; }
    echo "warning: $say"
    exit 0
fi
case "$PLATFORM_NAME" in
iphoneos) target=IosArm64 folder=iosArm64 ;;
iphonesimulator) target=IosSimulatorArm64 folder=iosSimulatorArm64 ;;
*) echo "error: no Kotlin for $PLATFORM_NAME"; exit 1 ;;
esac
kind=$([ "$CONFIGURATION" = Release ] && echo release || echo debug)
Kind=$([ "$CONFIGURATION" = Release ] && echo Release || echo Debug)
cd "$PROJECT_DIR/Kotlin" || exit 1
# Xcode's own settings (SDKROOT, the deployment target …) are for its compiler, not for this one
env -i HOME="$HOME" PATH=/usr/bin:/bin:/usr/sbin:/sbin LANG=en_US.UTF-8 JAVA_HOME="$java" DEVELOPER_DIR="$DEVELOPER_DIR" ${CI:+CI="$CI"} \
    ./build.sh -q --console=plain "-Psukrara.pens=$SUKRARA_PENS" ":sharing:link${Kind}Framework$target" || { echo "error: Android's Kotlin didn't build"; exit 1; }
made="sharing/build/bin/$folder/${kind}Framework/SukraraKotlin.framework"
# in what is given away nothing may be of the pens' reader, a port of xDrip+'s: asked of what was built, whatever the lists above it say
if [ "$SUKRARA_PENS" != YES ] && grep -aq 'sukrara\.pen\.opennov' "$made/SukraraKotlin"; then
    echo "error: the insulin pens' reader is in a build without SUKRARA_PENS (Config/Shared.xcconfig)"
    exit 1
fi
[ -d "$to" ] || again
mkdir -p "$BUILT_PRODUCTS_DIR"
exec rsync -a --delete "$made" "$BUILT_PRODUCTS_DIR/"

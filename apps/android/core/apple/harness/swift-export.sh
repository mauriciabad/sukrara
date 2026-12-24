#!/bin/bash
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
# Probe (never lands): the same three modules through Swift export (Beta, Kotlin 2.5.0). Changes the checkout: CI only.
set -uo pipefail
[ -n "${CI:-}" ] || { echo "CI only: it edits the build files"; exit 1; }
H=$(cd "$(dirname "$0")" && pwd); A=$(cd "$H/../../.." && pwd); cd "$A"
sed -i '' 's/^kotlin = ".*"/kotlin = "2.5.0"/' gradle/libs.versions.toml
sed -i '' '/^include(/d' settings.gradle.kts
echo 'include(":core:apple", ":core:model", ":core:testing", ":core:alerts", ":core:protocol")' >> settings.gradle.kts
python3 - <<'P'
f = "core/apple/build.gradle.kts"
t = open(f).read()
a = t.index("    val xcf"); b = t.index("    sourceSets.commonMain")
t = t[:a] + '''    export {
        @OptIn(org.jetbrains.kotlin.gradle.swiftexport.ExperimentalSwiftExportDsl::class)
        swift {
            moduleName = "SukraraExport"
            rootPackage = "app.mauri.sukrara.apple"
            swiftPackageIntegration {
                configure(project(":core:alerts")) { moduleName = "KtAlerts"; rootPackage = "app.mauri.sukrara.alerts" }
                configure(project(":core:model")) { moduleName = "KtModel"; rootPackage = "app.mauri.sukrara.core.model" }
                configure(project(":core:protocol")) { moduleName = "KtProtocol"; rootPackage = "app.mauri.sukrara.protocol" }
            }
        }
    }
''' + t[b:]
open(f, "w").write(t)
P
# the build's own plugins read this newer Kotlin's classes
sed -i '' 's/^kotlin { jvmToolchain(21) }/kotlin { jvmToolchain(21); compilerOptions { freeCompilerArgs.add("-Xskip-metadata-version-check") } }/' build-logic/convention/build.gradle.kts
mkdir -p "$H/out"
SECONDS=0
./gradlew :core:apple:exportReleaseSwiftPackage > "$H/out/export.gradle.log" 2>&1
r=$?
grep -vE 'C/C\+\+|suppressAgp' "$H/out/export.gradle.log" | grep -E '^e: |went wrong|BUILD|rror:|xport' | sort -u | cut -c1-300 | head -40
echo "export: $SECONDS s, ended with $r"
[ "$r" = 0 ] || { grep -A30 'went wrong' "$H/out/export.gradle.log" | head -60; exit 1; }
P=core/apple/SwiftPackage/Release
ls "$P" "$P/Sources"
find "$P" -name '*.swift' -print0 | xargs -0 wc -l | sort -rn | head -12
grep -rn 'func sealedType' "$P" --include='*.swift' | head -5
cd "$H" || exit 1
ln -sfn "$A/$P" SwiftExport
export PROBE_PARTS=export PROBE_FIXTURE=$A/../../contracts/protocol/sync/join-readings.json
swift build -c release --scratch-path out/export-build --product ExportJudge > out/export-ExportJudge.build.log 2>&1
r=$?
grep -E 'error' out/export-ExportJudge.build.log | sort -u | cut -c1-300 | head -40
echo "swift build ended with $r"
[ "$r" = 0 ] && out/export-build/release/ExportJudge

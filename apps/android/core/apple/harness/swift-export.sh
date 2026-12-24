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
start=$(date +%s)
./gradlew :core:apple:exportReleaseSwiftPackage 2>&1 | grep -vE 'C/C\+\+|suppressAgp' | grep -E '^e: |^w: .*[Ss]wift|went wrong|BUILD|rror|xport' | cut -c1-300 | head -60
echo "export: $(( $(date +%s) - start )) s"
P=core/apple/SwiftPackage/Release; ls $P $P/Sources 2>/dev/null; find $P -name '*.swift' | xargs wc -l | sort -rn | head -12
grep -rn 'sealedType' $P --include='*.swift' | head -5
cd "$H"; ln -sfn "$A/$P" SwiftExport
swift build -c release --scratch-path out/export --product ExportJudge 2>&1 | grep -E 'error|warning: .*(Sendable|isolat)|Build|Compiling Export' | sort -u | head -40
export PROBE_FIXTURE=$A/../../contracts/protocol/sync/join-readings.json
out/export/release/ExportJudge

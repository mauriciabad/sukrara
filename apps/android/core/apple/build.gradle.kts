// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

// Probe (never lands): what the Apple apps would link, one framework with the model, the alert engine and the protocol.
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    id("sukrara.shared.library")
}

val exported = providers.gradleProperty("probe.export").getOrElse("true") == "true"
val static = providers.gradleProperty("probe.static").getOrElse("false") == "true"

kotlin {
    val xcf = XCFramework("SukraraKt")
    targets.withType<KotlinNativeTarget>().configureEach {
        binaries.framework {
            baseName = "SukraraKt"
            isStatic = static
            binaryOption("bundleId", "app.mauri.sukrara.kt")
            // the settings that make a runtime smaller: docs/native-memory-manager, docs/native-binary-options
            providers.gradlePropertiesPrefixedBy("probe.bin.").get().forEach { (k, v) -> binaryOption(k.removePrefix("probe.bin."), v) }
            if (exported) {
                export(project(":core:model"))
                export(project(":core:alerts"))
                export(project(":core:protocol"))
            }
            xcf.add(this)
        }
    }
    sourceSets.commonMain.dependencies {
        api(project(":core:model"))
        api(project(":core:alerts"))
        api(project(":core:protocol"))
    }
}

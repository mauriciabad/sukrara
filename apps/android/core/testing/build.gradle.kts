// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

// Test doubles, the contracts reader and the shared fixtures' drivers (alert timelines, follower sequences), for every
// platform the logic runs on; test source sets only.
plugins {
    id("sukrara.shared.library")
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
            api(project(":core:alerts"))
            api(project(":core:protocol"))
            api(libs.kotlinx.coroutines.test)
            api(libs.kotlinx.serialization.json)
        }
        jvmMain.dependencies {
            api(libs.junit)
            // RobolectricOnMac: only the hook's interface; the modules that run Robolectric bring the rest
            compileOnly(libs.robolectric.pluginapi)
        }
    }
}

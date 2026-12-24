// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

// Pure Kotlin types and ports every module shares (additive only), for Android and Apple.
plugins {
    id("sukrara.shared.library")
    // TrendRateTest runs contracts/trend
    id("sukrara.contracts")
}

kotlin {
    sourceSets {
        commonMain.dependencies { api(libs.kotlinx.coroutines.core) }
        appleMain.dependencies { implementation(libs.kotlinx.datetime) }
        jvmTest.dependencies {
            implementation(project(":core:testing"))
            implementation(libs.kotlinx.serialization.json)
        }
    }
}

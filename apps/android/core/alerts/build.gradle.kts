// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

// The pure alert engine: no Android, no clock (the runtime maps its Reading, with THE trend from :core:model, to AlertReading).
// The scenario driver is in :core:testing: `:monitor` runs the same timelines through the Android runtime.
plugins {
    id("sukrara.shared.library")
    id("sukrara.contracts")
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            // SensorTiming: the warm-up numbers the card uses too
            api(project(":core:model"))
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies { implementation(project(":core:testing")) }
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

// Android Auto (#366, docs/58): the glucose on the cover of whatever music plays, on the car's screen only. A module of its own so
// that it can go without touching anything: Android Auto may stop showing undeclared media sessions any day. It knows no other
// feature: `:app` hands it the glucose, the settings and Sukrara's one notification access.
plugins {
    id("sukrara.android.library")
    id("org.jetbrains.kotlin.plugin.serialization")
}

dependencies {
    api(project(":core:model"))
    implementation(project(":core:graph"))
    implementation(libs.kotlinx.coroutines.android)
    // the state file: that a car was connected once
    implementation(libs.kotlinx.serialization.json)
    testImplementation(project(":core:testing"))
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}

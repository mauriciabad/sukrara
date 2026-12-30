// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

import app.mauri.sukrara.buildlogic.repoRoot

// GlucoseHub implementation, MonitoringService, alert runtime, notifications.
plugins {
    id("sukrara.android.library")
    id("sukrara.contracts")
    alias(libs.plugins.kotlin.serialization)
    // goldens of the glucose notification's card (NotificationCardShotsTest, goldens/)
    id("sukrara.screenshots.goldens")
}

android {
    // The alert sounds come straight from the contract (contracts/alerts/sounds/android/raw), never copied.
    // Inside the block: from AGP 9.2 on, `sourceSets["main"]` in a library fails with a ClassCastException.
    sourceSets { getByName("main").res.directories.add(repoRoot.dir("contracts/alerts/sounds/android").asFile.path) }
    // the slot daemon's main and the LSPosed entry are reached by name
    defaultConfig.consumerProguardFiles("consumer-rules.pro")
}

dependencies {
    api(project(":core:model"))
    implementation(project(":core:data"))
    implementation(project(":core:alerts"))
    // THE mute lines (MuteText) and their strings
    implementation(project(":core:designsystem"))
    // THE clock-time formatter, the duration_* strings and Freshness (the face rule) for the glucose notification
    implementation(project(":core:graph"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    // the System UI module: the API is LSPosed's at run time; the service tells the app the module's scope
    compileOnly(libs.libxposed.api)
    implementation(libs.libxposed.service)
    testImplementation(project(":core:testing"))
    testImplementation(testFixtures(project(":core:alerts")))
    // AlertsOverThePebbleLinkTest: the notifier and the link to a Pebble as the app joins them
    testImplementation(project(":integrations"))
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}

tasks.withType<Test>().configureEach {
    // AlertCopyTest reads :core:designsystem's and :core:graph's strings; HookCodeTest reads :core:graph's, :core:data's
    // and :core:model's main Kotlin (the System UI module keeps its own copies in step)
    inputs
        .files(
            fileTree(rootDir) {
                include("core/designsystem/src/main/res/**", "core/graph/src/main/res/**")
                include("core/graph/src/main/**/*.kt", "core/data/src/main/**/*.kt", "core/model/src/main/**/*.kt")
            },
        ).withPropertyName("coreSources")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

// Theme, motion, haptics and the shared settings rows (drawn by AOSP SettingsLib SPA, :settingslib-spa).
plugins {
    id("sukrara.android.library")
    id("sukrara.android.compose")
    // the form parts' goldens (form/FormPartsGoldenTest, #315)
    id("sukrara.screenshots.goldens")
    id("sukrara.contracts")
    // FlowGallery: every map of how the glucose arrives, for the review (build/outputs/roborazzi)
    id("sukrara.screenshots.gallery")
}

dependencies {
    // NumberDialog takes the generated NumberSpec (the one number input, CLAUDE.md "Settings never diverge")
    api(project(":core:model"))
    // THE mute lines (MuteText) word the alert engine's MuteCopy
    api(project(":core:alerts"))
    // the generated pictures (AvatarImage) draw the protocol's Avatar numbers
    api(project(":core:protocol"))
    // ScreenHost: the back gesture (predictive back) and each screen's lifecycle
    implementation(libs.androidx.navigationevent.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    // a blocked feature's Allow asks the system's permission dialog (rememberAllowFeature, docs/40)
    implementation(libs.androidx.activity.compose)
    // the settings pages, rows and dialogs are the stock Settings app's Compose components (rows/, #168); features
    // place SPA's own pieces (paddings, theme) beside the rows
    api(project(":settingslib-spa"))
    testImplementation(libs.junit)
    testImplementation(project(":core:testing"))
    testImplementation(libs.kotlinx.serialization.json)
    // UserErrorsTest reads the worded errors back in English and Spanish
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    // ScreenHostTest composes the host, moves between pages frame by frame and sends the back gesture (the app's
    // activity version)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.activity.compose)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

tasks.withType<Test>().configureEach {
    // AppIconsTest reads every module's main Kotlin (only the shared loader may load app / service icons)
    inputs
        .files(
            fileTree(rootDir) {
                include("**/src/main/**/*.kt")
                exclude("**/build/**", ".gradle/**", "settingslib-spa/**")
            },
        ).withPropertyName("moduleKotlin")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

// FlowGallery draws every map on a few large sheets, in two languages: more than a test process has by default (512 MB)
tasks.withType<Test>().configureEach { maxHeapSize = "1536m" }

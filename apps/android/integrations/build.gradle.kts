// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

// Uploads (Nightscout, Tidepool, LibreView), Health Connect, broadcasts, local servers, CSV export, and their pages.
plugins {
    id("sukrara.android.library")
    id("sukrara.android.compose")
    id("sukrara.screenshots.gallery")
    id("sukrara.contracts")
    id("org.jetbrains.kotlin.plugin.serialization")
}

dependencies {
    api(project(":core:model"))
    implementation(project(":core:data"))
    implementation(project(":core:designsystem"))
    // THE duration words (CardWords.durations) for *Upload every*
    implementation(project(":core:graph"))
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    // the notification readers' looper (notifications/AppNotifications)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    // CareLink's sign-in in the browser's Auth Tab (minimed/CareLinkSignInActivity, docs/51 D5)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    testImplementation(project(":core:testing"))
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.json.schema.validator)
    testImplementation(libs.androidx.test.core)
}

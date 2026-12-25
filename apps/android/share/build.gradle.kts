// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

// Sharing: relay transport, owner and follower engines, BLE share. nostr-sdk (all crypto) lives here, not in
// :core:protocol.
plugins {
    id("sukrara.android.library")
    id("sukrara.contracts")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
}

dependencies {
    api(project(":core:model"))
    api(project(":core:protocol"))
    implementation(project(":core:data"))
    implementation(libs.nostr.sdk)
    // nostr-sdk declares JNA as an optional runtime dependency: add the Android AAR flavour explicitly
    implementation(libs.jna) { artifact { type = "aar" } }
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    // the follower's `leave` once a network is up, also with the app closed (LeaveWorker)
    implementation(libs.androidx.work.runtime)
    testImplementation(project(":core:testing"))
    // what a follower's alerts make of the order the hours come in
    testImplementation(project(":core:alerts"))
    // the Android network watch on ConnectivityManager
    testImplementation(libs.robolectric)
    testImplementation(testFixtures(project(":core:protocol")))
    // Host unit tests can't load the AAR's Android .so: the JVM build of the same bindings (same classes, desktop
    // natives in its resources) runs the adapter there. Test classpath only, never in an APK.
    testImplementation(libs.nostr.sdk.jvm)
    testRuntimeOnly(libs.jna)
}

// `./gradlew :share:testDebugUnitTest --tests '*FirstHoursTest*' -Psukrara.regen=true` rewrites contracts/protocol/sync/first-hours.json
tasks.withType<Test>().configureEach {
    systemProperty("sukrara.regen", providers.gradleProperty("sukrara.regen").getOrElse("false"))
}

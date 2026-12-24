// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "dev.spike.auto.root"
    compileSdk = 37
    defaultConfig {
        applicationId = "dev.spike.auto.root"
        minSdk = 36
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Sukrara's rounded number font, read from the app instead of copied
    sourceSets["main"].assets.directories.add(rootDir.resolve("../../../apps/android/core/graph/src/main/assets").path)
    testOptions.unitTests.isIncludeAndroidResources = true
}

androidComponents {
    beforeVariants(selector().withBuildType("release")) { it.enable = false }
}

dependencies {
    // LSPosed provides the API inside Android Auto; the service is the app's side of it
    compileOnly(libs.libxposed.api)
    implementation(libs.libxposed.service)
    // reads Android Auto's dex files on the phone, in this app, to find one class by a text in it (Finder)
    implementation(libs.dexlib2)
    testImplementation(libs.libxposed.api)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}

tasks.withType<Test>().configureEach {
    // the pictures the tests draw, to look at
    systemProperty("pictures", layout.buildDirectory.dir("pictures").get().asFile.path)
    maxHeapSize = "2g"
    // Robolectric with Android 17, as in apps/android/build-logic
    jvmArgs("--add-opens=java.base/java.io=ALL-UNNAMED", "--add-exports=java.base/jdk.internal.access=ALL-UNNAMED")
}

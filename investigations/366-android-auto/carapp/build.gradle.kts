// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.compose.compiler) apply false
    // Sukrara's Kotlin instead of the one that comes with the Android plugin
    alias(libs.plugins.kotlin.jvm) apply false
}

android {
    namespace = "dev.spike.auto.carapp"
    compileSdk = 37
    defaultConfig {
        applicationId = "dev.spike.auto.carapp"
        minSdk = 36
        targetSdk = 37
        versionCode = 2
        versionName = "2.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    testOptions.unitTests.isIncludeAndroidResources = true
}

androidComponents {
    beforeVariants(selector().withBuildType("release")) { it.enable = false }
}

dependencies {
    implementation(project(":graph"))
    implementation("androidx.car.app:app:$carApp")
    implementation("androidx.car.app:app-projected:$carApp")
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}

val carApp get() = "1.9.0-alpha04"

tasks.withType<Test>().configureEach {
    maxHeapSize = "1500m"
    // where `-Dpictures=…` wants every layout as a picture (CarPaneTest)
    System.getProperty("pictures")?.let { systemProperty("pictures", it) }
    // Robolectric with Android 17, as in apps/android/build-logic
    jvmArgs("--add-opens=java.base/java.io=ALL-UNNAMED", "--add-exports=java.base/jdk.internal.access=ALL-UNNAMED")
}

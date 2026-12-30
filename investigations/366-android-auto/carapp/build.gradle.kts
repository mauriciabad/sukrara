// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.spotless)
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
        versionCode = 3
        versionName = "3.0"
    }
    buildFeatures.buildConfig = true
    buildTypes {
        // Private local upgrade for the existing car lab. No production key or published release.
        create("live") {
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
        }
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
    implementation(carLibs.androidx.car.app.asProvider())
    implementation(carLibs.androidx.car.app.projected)
    add("liveImplementation", libs.okhttp)
    add("liveImplementation", libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
    testImplementation(libs.androidx.core.ktx)
    testImplementation(libs.robolectric)
}

tasks.withType<Test>().configureEach {
    maxHeapSize = "1500m"
    // where `-Dpictures=…` wants every layout as a picture (CarPaneTest)
    System.getProperty("pictures")?.let { systemProperty("pictures", it) }
    // Robolectric with Android 17, as in apps/android/build-logic
    jvmArgs("--add-opens=java.base/java.io=ALL-UNNAMED", "--add-exports=java.base/jdk.internal.access=ALL-UNNAMED")
}

spotless {
    kotlin {
        target("src/**/*.kt", "graph/src/**/*.kt")
        ktlint(libs.versions.ktlint.get())
            .customRuleSets(listOf(libs.compose.rules.ktlint.get().toString()))
            .setEditorConfigPath(file("../../../apps/android/.editorconfig"))
    }
}

// Exercise the real loopback server and serializer with synthetic readings, without shipping either.
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    if (name == "compileLiveUnitTestKotlin") {
        source(fileTree("../../../apps/android/integrations/src/main/kotlin/app/mauri/sukrara/integrations") {
            include("CurrentSensor.kt", "localserver/LocalHttpServer.kt", "localserver/XdripEndpoint.kt")
        })
    }
}

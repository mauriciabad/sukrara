// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

// Sukrara's own card renderer (apps/android/core/graph and its model), compiled from its sources as they are, with one file more:
// where the card's parts stand on a car's screen (CarPane.kt).
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose.compiler)
}

val sukrara = "../../../../apps/android/core"

android {
    namespace = "app.mauri.sukrara.core.graph"
    compileSdk = 37
    defaultConfig.minSdk = 36
    buildFeatures.compose = true
    buildTypes.create("live")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

androidComponents {
    beforeVariants(selector().withBuildType("release")) { it.enable = false }
    onVariants { v ->
        for (from in listOf("graph", "model")) v.sources.kotlin?.addStaticSourceDirectory("$sukrara/$from/src/main/kotlin")
        v.sources.res?.addStaticSourceDirectory("$sukrara/graph/src/main/res")
        v.sources.assets?.addStaticSourceDirectory("$sukrara/graph/src/main/assets")
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    // the one file that needs :core:data (Room, the network): it reads Sukrara's settings, which this app doesn't have
    exclude("**/graph/GraphSettings.kt")
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.serialization.json)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
}

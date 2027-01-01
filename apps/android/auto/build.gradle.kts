// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

// Only the Android Auto launcher uses the car library. The music cover stays independent.
plugins {
    id("sukrara.android.library")
}

extensions.configure<com.android.build.api.dsl.LibraryExtension> {
    // The app chooses the renderer independently of its update channel.
    flavorDimensions += "carDisplay"
    productFlavors.create("full") { dimension = "carDisplay" }
    productFlavors.create("compact") { dimension = "carDisplay" }
}

dependencies {
    implementation(project(":car"))
    implementation(project(":core:graph"))
    implementation(libs.androidx.car.app)
    implementation(libs.androidx.car.app.projected)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.robolectric)
    testImplementation(project(":core:testing"))
}

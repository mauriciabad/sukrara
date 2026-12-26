// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

// The part of the JDK that Android's shared files name (java.time, java.util, …), written for Apple's systems under the same
// names. On Android they are the JDK's own, so those files stay as they are. Only what is used: add a member when the compiler
// asks for it, with the JDK's answer in its test.
plugins { id("org.jetbrains.kotlin.multiplatform") }

kotlin {
    iosArm64()
    iosSimulatorArm64()
    macosArm64()
    sourceSets {
        all { languageSettings.optIn("kotlinx.cinterop.ExperimentalForeignApi") }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.core)
        }
    }
}

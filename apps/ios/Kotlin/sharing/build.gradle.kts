// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

// What Swift sees of Android's Kotlin: the wearer's sharing and an insulin pen's reading, each through one small entry. Everything else stays inside the
// framework, so it adds 3 MB instead of 10 and its names meet none of the app's (docs/63).
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.kotlin.plugin.serialization")
}

/** `:core` has an insulin pen's reading, or this is a build that is given away. */
val pens = providers.gradleProperty("sukrara.pens").orNull != "NO"

kotlin {
    val whole = XCFramework("SukraraKotlin")
    listOf(iosArm64(), iosSimulatorArm64(), macosArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "SukraraKotlin"
            isStatic = true
            binaryOption("bundleId", "app.mauri.sukrara.kotlin")
            binaryOption("smallBinary", "true")
            whole.add(this)
        }
    }
    sourceSets {
        commonMain {
            if (!pens) kotlin.exclude("**/apple/PenBook.kt", "**/apple/PenFacts.kt")
            dependencies {
                implementation(project(":core"))
                implementation(libs.kotlinx.serialization.json)
            }
        }
        commonTest {
            // the recorded exchanges with a pen, and the pen of Android's tests that plays them
            if (pens) {
                kotlin.srcDirs("../../../android/pen/src/test/kotlin/app/mauri/sukrara/pen/opennov", "../testing")
            } else {
                kotlin.exclude("**/apple/PenBookTest.kt")
            }
            kotlin.exclude("**/MessageTest.kt", "**/LinkLayerTest.kt", "**/XdripPrimingTest.kt")
            dependencies { implementation(kotlin("test")) }
        }
    }
}

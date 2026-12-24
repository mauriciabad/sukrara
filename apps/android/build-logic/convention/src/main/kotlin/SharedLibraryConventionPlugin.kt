// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import app.mauri.sukrara.buildlogic.configureKotlin
import app.mauri.sukrara.buildlogic.lib
import app.mauri.sukrara.buildlogic.libs
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

/**
 * The pure logic for every app: the JVM (Android) and Apple. `src/main` is the common code and `src/test` the JVM's
 * tests, as before; what each platform writes itself is in `src/jvmMain` and `src/appleMain`.
 */
class SharedLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project): Unit = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.multiplatform")
        pluginManager.apply("sukrara.quality")
        extensions.configure<KotlinMultiplatformExtension> {
            compilerOptions { freeCompilerArgs.addAll("-Xexpect-actual-classes", "-opt-in=kotlin.uuid.ExperimentalUuidApi") }
            jvm()
            macosArm64()
            iosArm64()
            iosSimulatorArm64()
            // arm64_32 (Series 4 to 8, Ultra 1), arm64 (Series 9 on, Ultra 2 on, with watchOS 26) and the simulator
            watchosArm64()
            watchosDeviceArm64()
            watchosSimulatorArm64()
            applyDefaultHierarchyTemplate()
            sourceSets.commonMain.configure { kotlin.srcDir("src/main/kotlin") }
            sourceSets.commonTest.configure { dependencies { implementation(kotlin("test")) } }
            sourceSets.getByName("jvmTest").apply {
                kotlin.srcDir("src/test/kotlin")
                dependencies {
                    implementation(libs.lib("junit").get())
                    implementation(libs.lib("kotlinx-coroutines-test").get())
                }
            }
        }
        configureKotlin()
        // the name every script and CI job calls
        if (tasks.findByName("test") == null) tasks.register("test") { dependsOn("jvmTest") }
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.buildlogic

import com.android.build.api.dsl.CommonExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.jvm.toolchain.JavaToolchainService
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.KotlinBaseExtension

/** SDK levels of every Android module: built against the newest, installable from Android 13 (#371). */
object Sdk {
    const val COMPILE = 37
    const val TARGET = 37
    const val MIN = 33
}

/** Every module compiles and tests on JDK 21 (Robolectric needs it); no auto-download (gradle.properties). */
const val JDK = 21

val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

fun VersionCatalog.lib(alias: String) = findLibrary(alias).orElseThrow { IllegalArgumentException("libs.$alias missing") }

/** `:app` → `app.mauri.sukrara`; `:core:model` → `app.mauri.sukrara.core.model`. */
fun Project.sukraraNamespace(): String =
    if (path == ":app") "app.mauri.sukrara" else "app.mauri.sukrara" + path.replace(':', '.').replace('-', '_')

/** The repo root (apps/android/../..): contracts/, VERSION, third_party/. */
val Project.repoRoot get() = rootProject.layout.projectDirectory.dir("../..")

/** `preFullReleaseBuild`, `prePlayReleaseBuild`: the first task of every release output (assemble, bundle, install). */
val RELEASE_ROOT = Regex("pre[A-Z][A-Za-z]*ReleaseBuild")

/**
 * What Robolectric (SDK 36: resources, SQLite, Compose) reaches into on JDK 21: FileDescriptor internals. Every
 * Android module's unit tests run with it.
 */
val ROBOLECTRIC_JVM_ARGS = listOf("--add-opens=java.base/java.io=ALL-UNNAMED", "--add-exports=java.base/jdk.internal.access=ALL-UNNAMED")

/**
 * A test process whose threads can't be stopped for a minute ends itself with a report (`build/hs_err_<pid>.log`)
 * instead of staying at 100 % CPU until someone kills it. On a Mac that is robolectric/robolectric#11966: :core:testing's
 * RobolectricOnMac closes its usual way in, not the rarer one (a picture decoded beside a query). The path is relative,
 * so every worktree shares the build cache.
 */
val FROZEN_TEST_JVM_ARGS =
    listOf(
        "-XX:+UnlockDiagnosticVMOptions",
        "-XX:+SafepointTimeout",
        "-XX:SafepointTimeoutDelay=60000",
        "-XX:+AbortVMOnSafepointTimeout",
        "-XX:ErrorFile=build/hs_err_%p.log",
    )

/** Shared Android settings for the application and library plugins. */
fun Project.configureAndroid(android: CommonExtension) {
    android.apply {
        namespace = sukraraNamespace()
        compileSdk = Sdk.COMPILE
        defaultConfig.minSdk = Sdk.MIN
        compileOptions.sourceCompatibility = JavaVersion.VERSION_21
        compileOptions.targetCompatibility = JavaVersion.VERSION_21
        testOptions.unitTests.isIncludeAndroidResources = true
    }
    configureKotlin()
    tasks.withType<Test>().configureEach { jvmArgs(ROBOLECTRIC_JVM_ARGS + FROZEN_TEST_JVM_ARGS) }
}

/** JDK 21 toolchain for compilation and for every test task (the build fails loudly when JDK 21 is missing). */
fun Project.configureKotlin() {
    extensions.getByType<KotlinBaseExtension>().jvmToolchain(JDK)
    val launcher = extensions.getByType<JavaToolchainService>().launcherFor {
        languageVersion.set(JavaLanguageVersion.of(JDK))
    }
    tasks.withType<Test>().configureEach {
        javaLauncher.set(launcher)
        // a test that fails once on CI can't be asked again: its message and stack go into the log
        testLogging.exceptionFormat = TestExceptionFormat.FULL
    }
}

fun Project.testDependencies() {
    dependencies.add("testImplementation", libs.lib("junit"))
    dependencies.add("testImplementation", libs.lib("kotlinx-coroutines-test"))
}

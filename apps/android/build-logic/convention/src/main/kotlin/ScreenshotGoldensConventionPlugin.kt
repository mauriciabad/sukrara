// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import app.mauri.sukrara.buildlogic.RecordGoldens
import app.mauri.sukrara.buildlogic.VerifyGoldens
import app.mauri.sukrara.buildlogic.repoRoot
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.withType

/**
 * Screenshot goldens without their pictures in git: the module's golden tests capture with
 * `RoborazziOptions(taskType = RoborazziTaskType.Record)` into `build/goldens/<name>.png` on every test run, and
 * `goldens/<name>.txt` keeps a small fingerprint of each (app.mauri.sukrara.buildlogic.GoldenFingerprint).
 * `verifyGoldens` (part of `check`) compares them and, when one differs, writes the picture, the reference as the
 * fingerprint keeps it and a diff into `build/goldens-report`; `recordGoldens` writes goldens/ (CI's goldens.yml, or
 * locally: docs/DEVELOPMENT.md "Screenshot goldens"). A module's own Compose test dependencies stay in its build file.
 */
class ScreenshotGoldensConventionPlugin : Plugin<Project> {
    override fun apply(target: Project): Unit = with(target) {
        screenshotDependencies()
        val pictures = layout.buildDirectory.dir("goldens")
        tasks.withType<Test>().configureEach {
            // a build cache hit brings the pictures back with the verdict; a new run starts without old ones
            outputs.dir(pictures).withPropertyName("goldens")
            val dir = pictures.get().asFile
            doFirst {
                dir.deleteRecursively()
                dir.mkdirs()
            }
        }
        val filtered = gradle.startParameter.taskRequests.any { "--tests" in it.args }
        val website = repoRoot.dir("website/src/assets/android")
        val fingerprints = layout.projectDirectory.dir("goldens")
        val verify =
            tasks.register<VerifyGoldens>("verifyGoldens") {
                group = "verification"
                description = "Compares the pictures the golden tests drew with goldens/"
                dependsOn("testDebugUnitTest")
                this.pictures.set(pictures)
                this.website.set(website)
                this.filtered.set(filtered)
                this.module.set(path)
                this.fingerprints.set(fingerprints)
                report.set(layout.buildDirectory.dir("goldens-report"))
            }
        tasks.register<RecordGoldens>("recordGoldens") {
            group = "verification"
            description = "Writes goldens/ from the pictures the golden tests drew"
            dependsOn("testDebugUnitTest")
            this.pictures.set(pictures)
            this.website.set(website)
            this.filtered.set(filtered)
            this.module.set(path)
            this.fingerprints.set(fingerprints)
        }
        tasks.named("check") { dependsOn(verify) }
    }
}

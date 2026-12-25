// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

// Android's Kotlin for the iPhone (docs/63): a build of its own that compiles the very files of apps/android, so that
// Android's build knows nothing of it. Runs with Android's wrapper and versions: `apps/ios/Kotlin/build.sh`.
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories { mavenCentral() }
    versionCatalogs { create("libs") { from(files("../../android/gradle/libs.versions.toml")) } }
}

rootProject.name = "SukraraForApple"

include(":jdk", ":core", ":sharing")

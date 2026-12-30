// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

// Keep the updater and the Android Auto launcher separate so distribution can include each independently.
// The music cover lives in :car and requires neither (docs/ARCHITECTURE.md).
pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("androidx.*")
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("androidx.*")
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "Sukrara"

include(":app")
include(":core:model", ":core:testing", ":core:alerts", ":core:protocol", ":core:data", ":core:designsystem", ":core:graph")
include(":monitor", ":sensor", ":share", ":integrations", ":pen", ":widgets", ":update", ":car", ":auto")
include(":feature:home", ":feature:settings", ":feature:sharing", ":feature:sensor", ":feature:treatments")
// AOSP SettingsLib SPA (frameworks/base/packages/SettingsLib/Spa/spa), vendored: settingslib-spa/NOTICE
include(":settingslib-spa")

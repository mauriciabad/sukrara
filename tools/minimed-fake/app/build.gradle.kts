// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "app.mauri.sukrara.fake.minimed"
    compileSdk = 37
    defaultConfig {
        applicationId = "app.mauri.sukrara.fake.minimed"
        minSdk = 33
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }
    buildTypes {
        // The fake "updated": its system_status_notification has sg_value renamed (src/renamed/res), version 2.
        // Installed over the debug build it looks like a MiniMed update that broke the layout.
        create("renamed") {
            initWith(getByName("debug"))
            versionNameSuffix = "-renamed"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

androidComponents {
    onVariants(selector().withBuildType("renamed")) { variant ->
        variant.outputs.forEach { it.versionCode.set(2) }
    }
}

kotlin {
    jvmToolchain(17)
}

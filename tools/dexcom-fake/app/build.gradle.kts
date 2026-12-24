// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "app.mauri.sukrara.fake.dexcom"
    compileSdk = 37
    defaultConfig {
        applicationId = "app.mauri.sukrara.fake.dexcom"
        minSdk = 33
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }
    buildTypes {
        // The fake "updated": its quick glance layout has the glucose's view under another name, version 2. Installed over
        // the debug build it looks like a Dexcom update that broke the layout: the self-check must fail.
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

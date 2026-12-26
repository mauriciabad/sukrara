// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

// Android's own files: :core:model, :core:protocol, share's owner side and the uploads. Nothing is copied. What stays out is what only
// Android has: OkHttp's sockets, its Bluetooth server and notifications, the readers of other apps' screens, its sleep.
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val android = "../../../android"

/** Of these modules only these files: the uploads and what they stand on (the rest is Android's screens, database and System UI). */
val picked =
    mapOf(
        "core/data" to listOf("libreview/LibreViewLogin", "secure/SecretName").map { "app/mauri/sukrara/core/data/$it" },
        "core/designsystem" to listOf("app/mauri/sukrara/designsystem/errors/UserErrors"),
        "core/graph" to listOf("app/mauri/sukrara/graph/TrendAngle"),
        "integrations" to
            listOf(
                "net/Http", "upload/Uploads", "CurrentSensor", "librelinkup/LluUploader", "libreview/LibreViewClient", "libreview/LibreViewIdentity",
                "libreview/LibreViewPayload", "libreview/LibreViewQueue", "libreview/LibreViewUploader", "libreview/LibreViewWatchdog",
                "nightscout/NsClient", "nightscout/NsConfig", "nightscout/NsDocs", "nightscout/NightscoutQueue", "nightscout/NightscoutUploader",
                "nightscout/site/NightscoutSite", "tidepool/TidepoolClient", "tidepool/TidepoolData", "tidepool/TidepoolQueue", "tidepool/TidepoolUploader",
            ).map { "app/mauri/sukrara/integrations/$it" },
    ).map { (module, files) -> file("$android/$module/src/main/kotlin") to files.map { "$it.kt" } }.toMap()

kotlin {
    iosArm64()
    iosSimulatorArm64()
    macosArm64()
    sourceSets {
        commonMain {
            kotlin.srcDirs(
                "$android/core/model/src/main/kotlin",
                "$android/core/protocol/src/main/kotlin",
                "$android/share/src/main/kotlin",
            )
            kotlin.srcDirs(picked.keys)
            // a value of its own: what Gradle keeps between builds may not hold the script
            val only = picked
            kotlin.exclude { f ->
                !f.isDirectory && only.any { (dir, files) -> f.file.startsWith(dir) && files.none { it == f.relativePath.pathString } }
            }
            kotlin.exclude(
                "**/core/model/wake/**",
                "**/core/model/minimed/**",
                "**/core/model/omnipod/**",
                "**/core/model/CarPort.kt",
                "**/core/model/DispatcherProvider.kt",
                "**/share/*Module.kt",
                "**/share/ble/Android*.kt",
                "**/share/ble/ScanStartBudget.kt",
                "**/share/ble/NearbyCentralCore.kt",
                "**/share/crypto/**",
                "**/share/follower/**",
                "**/share/owner/requests/**",
                "**/share/transport/AndroidNetworkWatch.kt",
                "**/share/transport/OkHttpWebSockets.kt",
            )
            dependencies {
                api(project(":jdk"))
                api(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
            }
        }
    }
}

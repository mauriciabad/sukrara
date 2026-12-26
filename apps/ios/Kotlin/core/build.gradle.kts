// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

// Android's own files: :core:model, :core:protocol and share's owner side. Nothing is copied. What stays out is what only
// Android has: OkHttp's sockets, its Bluetooth server and notifications, the readers of other apps' screens, its sleep.
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val android = "../../../android"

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
                // of the monitor only when a set's reminders come and what the pump's clock says
                "$android/monitor/src/main/kotlin/app/mauri/sukrara/monitor/pumpcare",
            )
            kotlin.exclude(
                // the iPhone reads a sentence with the Mac's Swift
                "**/core/model/assistants/**",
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
                "AndroidSetCarePresenter.kt",
                "SetCareNotifier.kt",
                "SetCareReceiver.kt",
            )
            dependencies {
                api(project(":jdk"))
                api(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
            }
        }
    }
}

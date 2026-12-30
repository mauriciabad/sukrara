// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

// Android's own files: :core:model, :core:protocol, share's owner side, an insulin pen's reading and the uploads. Nothing is copied.
// What stays out is what only Android has: OkHttp's sockets, its Bluetooth server and notifications, the readers of other apps' screens, its sleep.
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val android = "../../../android"

/**
 * An insulin pen's reading, `:pen`: its protocol is a port of xDrip+'s reader (GPL-3, docs/29), so a build that is given away has nothing of the pens
 * (`-Psukrara.pens=NO`, from SUKRARA_PENS by for-xcode.sh).
 */
val pens = providers.gradleProperty("sukrara.pens").orNull != "NO"

/** Of these modules only these files: the uploads and what they stand on (the rest is Android's screens, database and System UI). */
val picked =
    mapOf(
        "core/data" to
            listOf(
                "carelink/CareLink", "carelink/CareLinkAuth", "carelink/CareLinkParse", "carelink/CareLinkReports", "carelink/CareLinkStamps",
                "history/HistoryFill", "libreview/LibreViewLogin", "secure/SecretName",
            ).map { "app/mauri/sukrara/core/data/$it" },
        "core/designsystem" to listOf("app/mauri/sukrara/designsystem/errors/UserErrors"),
        "core/graph" to listOf("app/mauri/sukrara/graph/TrendAngle"),
        "integrations" to
            listOf(
                "net/Http", "upload/Uploads", "CurrentSensor", "librelinkup/LluUploader", "libreview/LibreViewClient", "libreview/LibreViewIdentity",
                "libreview/LibreViewPayload", "libreview/LibreViewQueue", "libreview/LibreViewUploader", "libreview/LibreViewWatchdog",
                "nightscout/NsClient", "nightscout/NsConfig", "nightscout/NsDocs", "nightscout/NightscoutQueue", "nightscout/NightscoutUploader",
                "nightscout/site/NetworkState", "nightscout/site/NightscoutSite", "tidepool/TidepoolClient", "tidepool/TidepoolData", "tidepool/TidepoolQueue", "tidepool/TidepoolUploader",
                // the import of a history: CareLink's file and its reports, Tidepool, Tandem Source (LibreView's file is Swift's)
                "history/CareLinkCsv", "history/CareLinkOnline", "history/CareLinkProgress", "history/CareLinkPumpRows", "history/FileClock", "history/FileDates", "history/HistoryCsv",
                "history/HistoryImporter", "history/ImportText", "history/TandemHistory", "history/TandemSource", "history/TidepoolHistory",
            ).map { "app/mauri/sukrara/integrations/$it" },
        // when a set's reminders come, and what the pump's clock says
        "monitor" to listOf("PumpClock", "SetCarePlan").map { "app/mauri/sukrara/monitor/pumpcare/$it" },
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
            if (pens) kotlin.srcDir("$android/pen/src/main/kotlin") else kotlin.exclude("Pen*Names.kt", "OpenNovNames.kt", "LinkLayerNames.kt")
            kotlin.srcDirs(picked.keys)
            // a value of its own: what Gradle keeps between builds may not hold the script
            val only = picked
            kotlin.exclude { f ->
                !f.isDirectory && only.any { (dir, files) -> f.file.startsWith(dir) && files.none { it == f.relativePath.pathString } }
            }
            kotlin.exclude(
                // the iPhone reads a sentence with the Mac's Swift
                "**/core/model/assistants/**",
                "**/core/model/wake/**",
                "**/core/model/minimed/**",
                "**/core/model/omnipod/**",
                "**/core/model/CarPort.kt",
                "**/core/model/DispatcherProvider.kt",
                "**/core/model/WristRings.kt",
                "**/share/*Module.kt",
                "**/share/ble/Android*.kt",
                "**/share/ble/ScanStartBudget.kt",
                "**/share/ble/NearbyCentralCore.kt",
                "**/share/crypto/**",
                "**/share/follower/**",
                "**/share/owner/requests/**",
                "**/share/transport/AndroidNetworkWatch.kt",
                "**/share/transport/OkHttpWebSockets.kt",
                // an insulin pen's: its protocol, the rules and its record stay; Android's NFC, words, notices and screens go
                "**/pen/Components.kt",
                "**/pen/PenAlsoTook.kt",
                "**/pen/PenCardText.kt",
                "**/pen/PenDialogRead.kt",
                "**/pen/PenGlucoseChip.kt",
                "**/pen/PenMoment*.kt",
                "**/pen/PenNotices.kt",
                "**/pen/PenPageRead.kt",
                "**/pen/PenReadingHere.kt",
                "**/pen/PenTag*.kt",
                "**/pen/PensModule.kt",
                "**/pen/PensPortImpl.kt",
            )
            dependencies {
                api(project(":jdk"))
                api(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
            }
        }
        // Android's own tests of an insulin pen's reading, over the recorded exchanges and contracts/pens
        commonTest {
            if (pens) kotlin.srcDirs("$android/pen/src/test/kotlin", "../testing") else kotlin.exclude("Pen*Names.kt")
            kotlin.exclude(
                "**/pen/FakePensPort.kt",
                "**/pen/PenAlsoTookTest.kt",
                "**/pen/PenCardTextTest.kt",
                // names a test with a comma, which Kotlin outside the JVM refuses
                "**/pen/PenCatalogTest.kt",
                "**/pen/PenMomentTest.kt",
                "**/pen/PenPageReadTest.kt",
                "**/pen/PenQuestionsTest.kt",
                "**/pen/PenSaveButtonTest.kt",
                "**/pen/PenSecondTryTest.kt",
                "**/pen/PenShotsTest.kt",
                "**/pen/PenTagReadTest.kt",
            )
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
            }
        }
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest>().configureEach {
    val contracts = rootDir.resolve("../../../contracts")
    inputs.dir(contracts.resolve("pens")).withPathSensitivity(PathSensitivity.RELATIVE)
    environment("SUKRARA_CONTRACTS", contracts.canonicalPath)
}

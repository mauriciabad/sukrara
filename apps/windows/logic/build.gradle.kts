// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// Android's logic on a plain JVM: its own source files, compiled here again without the Android SDK. A file that starts to
// import android.* fails this build. Left out: what draws, posts notifications, or talks to Android's Bluetooth and Keystore.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    application
}

/** Skiko's natives for the machine that builds. */
val machine =
    System.getProperty("os.name").lowercase().let { if ("win" in it && "darwin" !in it) "windows" else if ("mac" in it) "macos" else "linux" } +
        "-" + if (System.getProperty("os.arch") in setOf("aarch64", "arm64")) "arm64" else "x64"

val android = file("../../android")

fun module(name: String) = android.resolve("$name/src/main/kotlin/app/mauri/sukrara")
// What needs Android: the system's services, notifications, Bluetooth, Keystore, Compose. A desktop file stands in for each.
val left =
    listOf(
        // :core:data
        "**/nfc/*", "**/AndroidStorage.kt", "**/KeystoreSecretBox.kt", "**/DatabaseSalvage.kt", "**/QuarantiningOpenHelperFactory.kt",
        "**/settings/NotificationStyleSettings.kt", "**/diag/CrashRecord.kt", "**/support/Report*.kt", "**/support/RecentActivity.kt",
        // :share
        "**/ble/Android*.kt", "**/transport/AndroidNetworkWatch.kt", "**/LeaveWorker.kt", "**/FollowerNotifications.kt",
        "**/owner/requests/*", "**/ShareOwnerModule.kt",
        // :core:graph: Android's notification and lock-screen pictures, Compose
        "**/NotificationCard.kt", "**/ChipRoom.kt", "**/ChipFace.kt", "**/PumpParts.kt", "**/TreatmentKindMark.kt", "**/SetLook.kt",
        "**/LockWidgetArt.kt", "**/SetText.kt", "**/SystemColors.kt",
        // :integrations: the source's rows in Settings
        "**/*SourceRows.kt",
    )

// Of these modules only these files are the logic (the rest is Android's screens, notifications and system UI)
val picked =
    mapOf(
        "monitor" to
            (listOf("Copy", "Holds", "LiveValue", "Mirror", "Notes", "Ports", "RingOrder", "Runtime", "StateStore", "sUp", "Wake", "Wakes").map { "monitor/alerts/Alert$it.kt" }) +
            listOf(
                "monitor/alerts/AndroidCalls.kt", "monitor/alerts/Rang.kt", "monitor/hub/*.kt", "monitor/pumpcare/PumpClock.kt", "monitor/pumpcare/SetCareNotifier.kt",
                "monitor/pumpcare/SetCarePlan.kt", "monitor/sensorend/SensorEndNotifier.kt", "monitor/sensorend/SensorEndPlan.kt",
                "monitor/lockedboot/LockedBootPlan.kt",
            ),
        "integrations" to
            listOf(
                "integrations/librelinkup/Llu[a-zA-Z]*.kt", "integrations/librelinkup/LibreLinkUpSource.kt",
                "integrations/nightscout/Ns[a-zA-Z]*.kt", "integrations/nightscout/NightscoutUploader.kt", "integrations/nightscout/NightscoutQueue.kt",
                "integrations/nightscout/site/N(s|ightscoutA|ightscoutS)[a-zA-Z]*.kt", "integrations/nightscout/site/SiteSleep.kt",
                "integrations/dexcomshare/DexcomShareAccount.kt", "integrations/dexcomshare/DexcomShareSource.kt",
                "integrations/minimed/CareLinkAccount.kt", "integrations/minimed/CareLinkChannel.kt", "integrations/minimed/CareLinkTimer.kt",
                "integrations/minimed/CareLinkTreatments.kt", "integrations/upload/Uploads.kt", "integrations/CurrentSensor.kt",
            ),
        "core/designsystem" to listOf("designsystem/alerts/MuteText.kt", "designsystem/errors/UserErrors.kt"),
        "feature/settings" to listOf("feature/settings/follower/SettingsFromPort.kt"),
        "app" to listOf("SourceRecord.kt", "FollowerSettingsBridge.kt"),
    )
val picks = picked.map { (m, files) -> module(m) to files.map { Regex(it.replace(".", "\\.").replace("*", "[^/]*")) } }

/** The ids Android's R classes would have, for the strings, plurals and pictures the logic names. */
val names = tasks.register("names") {
    val modules = mapOf("app.mauri.sukrara.core.graph" to "core/graph", "app.mauri.sukrara.monitor" to "monitor", "app.mauri.sukrara.core.designsystem" to "core/designsystem")
    val dirs = modules.mapValues { android.resolve("${it.value}/src/main/res") }
    inputs.files(dirs.values)
    val out = layout.buildDirectory.dir("names")
    outputs.dir(out)
    doLast {
        val all = mutableListOf<String>()
        for ((pkg, res) in dirs) {
            val xml = res.resolve("values").listFiles()!!.filter { it.extension == "xml" }.joinToString { it.readText() }
            val kinds = listOf("string", "plurals", "color").associateWith { k -> Regex("<$k name=\"(\\w+)\"").findAll(xml).map { it.groupValues[1] }.toSet() } +
                ("drawable" to res.resolve("drawable").listFiles().orEmpty().map { it.nameWithoutExtension }.toSet())
            val r = kinds.entries.joinToString("\n") { (k, n) -> "    object $k {\n" + n.joinToString("") { "        const val $it = ${all.size}\n".also { _ -> all += it } } + "    }" }
            out.get().file("$pkg.kt").asFile.writeText("package $pkg\n\nobject R {\n$r\n}\n")
        }
        out.get().file("Names.kt").asFile.writeText("package app.mauri.sukrara.desktop\n\nobject Names {\n    val of = \"\"\"${all.joinToString(" ")}\"\"\".split(' ')\n}\n")
    }
}

// tests of what stays on Android: uploads, watches, imports, notifications, System UI
val notHere =
    listOf(
        // pictures (Roborazzi) and the notification card
        "**/graph/*ShotsTest.kt", "**/graph/GlucoseCoverTest.kt", "**/graph/CoverScenes.kt", "**/graph/CardScreenshotTest.kt", "**/graph/PillValueSizeTest.kt",
        "**/AlarmPolicyTest.kt", "**/AlertSoundPickerTest.kt", "**/BroadcastPlanTest.kt", "**/CareLinkChannelTest.kt",
        "**/CareLinkCsvTest.kt", "**/CareLinkImportTest.kt", "**/CareLinkOnlineTest.kt", "**/CareLinkRoutesTest.kt",
        "**/ChannelsTest.kt", "**/ClinicSendsTest.kt", "**/ClinicSetTest.kt", "**/EasyViewPumpTest.kt",
        "**/ExporterTest.kt", "**/FileDatesTest.kt", "**/GarminAppsTest.kt", "**/GarminLinkTest.kt",
        "**/GarminStatusTest.kt", "**/GlucoseCsvTest.kt", "**/HealthConnectSyncTest.kt", "**/HistoryCsvTest.kt",
        "**/HistoryImporterTest.kt", "**/HistorySpoolTest.kt", "**/HookCodeTest.kt", "**/IconFitTest.kt",
        "**/LanPolicyTest.kt", "**/LibreViewNotesTest.kt", "**/LibreViewPayloadTest.kt", "**/LibreViewUploaderTest.kt",
        "**/LibreViewWebTest.kt", "**/LiveNotificationContentTest.kt", "**/LocalHttpServerTest.kt", "**/LockedBootTest.kt",
        "**/MetricRoomTest.kt", "**/MiniMedIobTest.kt", "**/MiniMedLanguageTest.kt", "**/MiniMedPumpAlarmsTest.kt",
        "**/MiniMedSourceTest.kt", "**/NightscoutApiTest.kt", "**/NoDataAfterChangeTest.kt", "**/NotificationInputsTest.kt",
        "**/NotificationStyleSettingsTest.kt",
        "**/Omnipod5SourceTest.kt", "**/PhoneLockTest.kt", "**/PostGateTest.kt", "**/PumpWorld.kt",
        "**/RequestNotifierTest.kt", "**/RingJoinedTest.kt", "**/RingProofTest.kt", "**/RootCheckTest.kt",
        "**/SensorCalendarPlanTest.kt", "**/ShadeColorTest.kt", "**/SlowRingTest.kt", "**/SoundGapTest.kt",
        "**/SystemUiTest.kt", "**/TandemHistoryTest.kt", "**/TandemSourceTest.kt", "**/TidepoolPumpTest.kt",
        "**/TidepoolUploaderTest.kt", "**/TintFilterTest.kt", "**/UploadHoldTest.kt", "**/WatchPayloadFixtureTest.kt",
        "**/WatchSettingsTest.kt", "**/WatchWritesTest.kt",
    )

kotlin {
    jvmToolchain(21)
    sourceSets.main {
        kotlin.srcDirs(listOf("core/model", "core/alerts", "core/protocol", "core/data", "core/graph", "share").map(::module))
        kotlin.srcDirs("src/graphics/kotlin", names)
        kotlin.exclude(left)
        kotlin.srcDirs(picks.map { it.first })
        kotlin.exclude { f ->
            !f.isDirectory && picks.any { (dir, files) -> f.file.startsWith(dir) && files.none { it.matches(f.relativePath.pathString) } }
        }
    }
}
// Android's own tests of these files, run here too (those that need Android's framework stay there: `robolectric`)
sourceSets.test {
    kotlin {
        val modules = listOf("core/model", "core/alerts", "core/protocol", "core/data", "core/graph", "share", "monitor", "integrations")
        srcDirs(modules.map { android.resolve("$it/src/test/kotlin") }, android.resolve("core/testing/src/main/kotlin"))
        srcDirs(listOf("core/alerts", "core/protocol").map { android.resolve("$it/src/testFixtures/kotlin") })
        exclude { f ->
            !f.isDirectory && f.file.startsWith(android) &&
                !f.file.startsWith(android.resolve("core/graph/src/test")) &&
                // over the real database (RoomInTests stands in for Android's builder)
                f.name !in setOf("SukraraDatabaseTest.kt", "PumpStoreContractTest.kt", "HistoryImportStoreTest.kt") &&
                f.file.readText().let { s -> Regex("robolectric|^import (android|androidx)\\.(?!room|sqlite|datastore)", RegexOption.MULTILINE).containsMatchIn(s) }
        }
        exclude(notHere)
        // a test's name is a file's name: Windows takes no quotes in it
        if (machine.startsWith("windows")) exclude("**/LibreViewLoginTest.kt")
    }
}
tasks.test {
    systemProperty("sukrara.contracts", file("../../../contracts").path)
    // the process under test (ProcessTimelinesTest) runs from the same classes
    systemProperty("sukrara.logic", sourceSets.main.get().runtimeClasspath.asPath)
    // and as it ships (ProcessTest): the kit, on its own Java
    dependsOn("kit", "runtimeImage")
    systemProperty("sukrara.build", layout.buildDirectory.get().asFile.path)
    maxHeapSize = "1500m"
    // the word's place in a widget of 160 x 40 hangs on the font's exact widths: Roboto of the machine isn't Android's
    filter { excludeTestsMatching("*RangeWordTest.a short value widget puts the word beside the arrow") }
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.SHORT }
    workingDir = android.resolve("monitor")
    System.getenv("CARD_SANS")?.let { systemProperty("card.sans", it) }
}

application { mainClass = "app.mauri.sukrara.desktop.MainKt" }

val slimNostr = tasks.register<Jar>("slimNostr") {
    archiveFileName = "nostr-sdk-slim.jar"
    val natives = mapOf("windows-x64" to "win32-x86-64", "windows-arm64" to "win32-aarch64", "linux-x64" to "linux-x86-64", "macos-arm64" to "darwin-aarch64")
    from(provider { configurations.runtimeClasspath.get().filter { it.name.startsWith("nostr-sdk-jvm-") }.map { zipTree(it) } }) {
        exclude { f -> Regex("^[^/]+/[^/]*nostr_sdk_ffi\\.[a-z]+$").matches(f.path) && !f.path.startsWith(natives.getValue(machine) + "/") }
    }
}

/**
 * How the logic is started, in one place: `<runtime>/bin/java @java.args`, from the folder that has this file and `lib`. A small heap that
 * gives back what it doesn't use, and no optimizing compiler: it is idle nearly all the time.
 */
val javaArgs = tasks.register("javaArgs") {
    val out = layout.buildDirectory.file("args/java.args")
    outputs.file(out)
    val args =
        "-XX:+UseSerialGC -Xms16m -Xmx128m -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=25 -Xss512k -XX:ReservedCodeCacheSize=32m " +
            "-XX:TieredStopAtLevel=1 -XX:+ExitOnOutOfMemoryError -Dfile.encoding=UTF-8 -cp lib/* app.mauri.sukrara.desktop.MainKt"
    inputs.property("args", args)
    doLast { out.get().asFile.writeText(args.replace(' ', '\n') + "\n") }
}

/** What the installer lays out, with [runtimeImage]: the jars (Nostr's without the other systems' natives). No words: facts cross. */
val kit = tasks.register<Sync>("kit") {
    into(layout.buildDirectory.dir("kit"))
    from(javaArgs)
    from(tasks.jar) { into("lib") }
    from(configurations.runtimeClasspath) {
        into("lib")
        exclude("nostr-sdk-jvm-*.jar")
    }
    from(slimNostr) { into("lib") }
}
val runtimeImage = tasks.register<Exec>("runtimeImage") {
    val home = javaToolchains.launcherFor(java.toolchain).map { it.metadata.installationPath.asFile }
    val out = layout.buildDirectory.dir("jre").get().asFile
    doFirst { out.deleteRecursively() }
    commandLine(
        home.get().resolve("bin/jlink").path, "--output", out.path, "--strip-debug", "--no-header-files", "--no-man-pages", "--compress", "zip-6",
        "--add-modules", "java.base,java.desktop,java.logging,java.xml,java.naming,jdk.crypto.ec,jdk.unsupported",
    )
}

dependencies {
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.sqlite:sqlite-bundled:2.6.2")
    implementation("androidx.datastore:datastore-preferences-core:1.3.0")
    implementation("androidx.datastore:datastore-core:1.3.0")
    ksp(libs.androidx.room.compiler)
    implementation(libs.okhttp)
    implementation(libs.nostr.sdk.jvm)
    implementation(libs.jna)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.json.schema.validator)
    implementation("org.jetbrains.skiko:skiko-awt:0.156.1")
    // only the card draws, and only in its tests until it moves here (version 2)
    testRuntimeOnly("org.jetbrains.skiko:skiko-awt-runtime-$machine:0.156.1")
}

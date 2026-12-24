// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

// Nostr protocol v2 wire formats, no nostr-sdk. Crypto is the NostrCrypto interface: `:share` implements it with the
// Android AAR; the tests here use the JVM and the iOS build of the same library (test source sets only), and
// `:core:testing` ships NostrCryptoContractTest for every implementation.
plugins {
    id("sukrara.shared.library")
    id("sukrara.contracts")
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(project(":core:model"))
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies { implementation(project(":core:testing")) }
        jvmTest {
            kotlin.srcDir("src/sdkTest/kotlin")
            dependencies {
                implementation(libs.nostr.sdk.jvm)
                runtimeOnly(libs.jna)
            }
        }
        iosTest {
            kotlin.srcDir("src/sdkTest/kotlin")
            dependencies { implementation(libs.nostr.sdk.kmp) }
        }
    }
}

// `./gradlew :core:protocol:jvmTest -Psukrara.regen=true` rewrites contracts/protocol/sync (expectations must not change).
tasks.withType<Test>().configureEach {
    systemProperty("sukrara.regen", providers.gradleProperty("sukrara.regen").getOrElse("false"))
}

// swift-tools-version: 6.2
// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// Probe (never lands): one pushed event opened and judged, in a process of its own, by the Swift packages and by the
// Kotlin framework, over the same NostrSDK. Each prints its own memory.
import PackageDescription

// Which halves are built: `kotlin`, `swift`, `export` (from the environment: a file that comes later isn't noticed, SwiftPM
// remembers what this file said).
let parts = (Context.environment["PROBE_PARTS"] ?? "").split(separator: " ")
let kotlin = parts.contains("kotlin")
let swift = parts.contains("swift")
let exported = parts.contains("export")

let package = Package(
    name: "Harness",
    defaultLocalization: "en",
    platforms: [.macOS(.v15), .iOS(.v18)],
    dependencies: [.package(url: "https://github.com/rust-nostr/nostr-sdk-swift", exact: "0.45.2")]
        + (exported ? [.package(path: "SwiftExport")] : []),
    targets: [
        .target(name: "Footprint"),
        .executableTarget(
            name: "ThinJudge", dependencies: ["Footprint", .product(name: "NostrSDK", package: "nostr-sdk-swift")]),
    ]
        + (swift
            ? [
                .target(name: "SukraraCore"),
                .target(name: "SukraraAlerts", dependencies: ["SukraraCore"]),
                .target(
                    name: "SukraraShare",
                    dependencies: ["SukraraCore", .product(name: "NostrSDK", package: "nostr-sdk-swift")]),
                .executableTarget(
                    name: "SwiftJudge", dependencies: ["Footprint", "SukraraCore", "SukraraAlerts", "SukraraShare"]),
            ] : [])
        + (kotlin
            ? [
                .binaryTarget(name: "SukraraKt", path: "SukraraKt.xcframework"),
                .executableTarget(
                    name: "KotlinJudge",
                    dependencies: ["Footprint", "SukraraKt", .product(name: "NostrSDK", package: "nostr-sdk-swift")]),
            ] : [])
        + (exported
            ? [
                .executableTarget(
                    name: "ExportJudge",
                    dependencies: [
                        "Footprint", .product(name: "SukraraExportLibrary", package: "SwiftExport"),
                        .product(name: "NostrSDK", package: "nostr-sdk-swift"),
                    ])
            ] : []),
    swiftLanguageModes: [.v6]
)

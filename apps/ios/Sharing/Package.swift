// swift-tools-version: 6.2
// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import PackageDescription

// Sharing your own glucose, by Android's engine: its Swift side, tried on the Mac against a relay of its own and the Mac's
// follower. `test.sh` builds the framework first; no product comes from this package. The app compiles the same files once it
// links the framework.
let mainActorByDefault: [SwiftSetting] = [
    .defaultIsolation(MainActor.self),
    .enableUpcomingFeature("NonisolatedNonsendingByDefault"),
    .enableUpcomingFeature("InferIsolatedConformances"),
]

let package = Package(
    name: "SukraraPhoneSharing",
    platforms: [.macOS(.v15)],
    dependencies: [.package(path: "../../macos")],
    targets: [
        // a link to what Kotlin/ builds
        .binaryTarget(name: "SukraraKotlin", path: "SukraraKotlin.xcframework"),
        // links to App/Model/Sharing.swift and App/Sharing
        .target(
            name: "PhoneSharing",
            dependencies: [
                "SukraraKotlin", .product(name: "SukraraCore", package: "macos"),
                .product(name: "SukraraShare", package: "macos"),
            ],
            path: "Sources", swiftSettings: mainActorByDefault),
        .testTarget(
            name: "PhoneSharingTests",
            dependencies: ["PhoneSharing", .product(name: "SukraraTesting", package: "macos")],
            path: "Tests", swiftSettings: mainActorByDefault),
    ],
    swiftLanguageModes: [.v6]
)

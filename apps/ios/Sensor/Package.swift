// swift-tools-version: 6.2
// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import PackageDescription

// The sensors this iPhone reads itself, without a screen: tested on the Mac with `swift test` here. Core NFC, which a
// Mac doesn't have, stays in the app (App/Sensor).
let mainActorByDefault: [SwiftSetting] = [
    .defaultIsolation(MainActor.self),
    .enableUpcomingFeature("NonisolatedNonsendingByDefault"),
    .enableUpcomingFeature("InferIsolatedConformances"),
]

let package = Package(
    name: "SukraraSensor",
    platforms: [.macOS(.v15), .iOS(.v26)],
    products: [.library(name: "SukraraSensor", targets: ["SukraraSensor"])],
    dependencies: [
        .package(path: "../../macos"),
        // The Libre 3's bytes and cipher (MIT). Read whole at this commit, 2026-12-25: no network, nothing written to the
        // disk by itself, no log unless asked for one. Only its pure parts are used; the link is ours.
        .package(
            url: "https://github.com/airedev326/RoundWhiteDiscKit",
            revision: "7dd6396f04371330d35799c88b9cba105a200180"),
    ],
    targets: [
        .target(
            name: "SukraraSensor",
            dependencies: [
                .product(name: "SukraraCore", package: "macos"), .product(name: "SukraraShare", package: "macos"),
                .product(name: "RoundWhiteDiscKit", package: "RoundWhiteDiscKit"),
            ],
            swiftSettings: mainActorByDefault),
        .testTarget(
            name: "SukraraSensorTests", dependencies: ["SukraraSensor"], swiftSettings: mainActorByDefault),
    ],
    swiftLanguageModes: [.v6]
)

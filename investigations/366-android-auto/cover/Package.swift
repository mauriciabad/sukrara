// swift-tools-version: 6.2
// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import PackageDescription

/// The glucose on a music cover (#366), drawn with the Mac app's renderer: render.sh copies its two modules here.
let package = Package(
    name: "cover",
    platforms: [.macOS(.v15)],
    targets: [
        .target(name: "SukraraCore"),
        .target(name: "SukraraGraph", dependencies: ["SukraraCore"]),
        .executableTarget(
            name: "cover", dependencies: ["SukraraCore", "SukraraGraph"], swiftSettings: [.swiftLanguageMode(.v5)]),
    ],
    swiftLanguageModes: [.v6]
)

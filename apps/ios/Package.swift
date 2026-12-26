// swift-tools-version: 6.2
// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import PackageDescription

// Tests without a simulator (`swift test` here, on the Mac): what the screens show in which state and how it is worded.
// The app itself is built by Sukrara.xcodeproj, which compiles the same files; no product comes from this package.
let mainActorByDefault: [SwiftSetting] = [
    .defaultIsolation(MainActor.self),
    .enableUpcomingFeature("NonisolatedNonsendingByDefault"),
    .enableUpcomingFeature("InferIsolatedConformances"),
]

// `SUKRARA_KOTLIN=1 swift test --filter PhoneSharing` (Tests/sharing.sh builds it first): the hub with Android's engine in it, over a
// relay of its own, against the Mac's follower. Without it nobody needs Kotlin here.
let kotlin = Context.environment["SUKRARA_KOTLIN"] != nil

let package = Package(
    name: "SukraraPhone",
    platforms: [.macOS(.v26), .iOS(.v26)],
    dependencies: [.package(path: "../macos"), .package(path: "Sensor")],
    targets: [
        .target(
            name: "PhoneModel",
            dependencies: [
                .product(name: "SukraraAlerts", package: "macos"), .product(name: "SukraraCore", package: "macos"),
                .product(name: "SukraraGraph", package: "macos"), .product(name: "SukraraShare", package: "macos"),
            ] + (kotlin ? ["SukraraKotlin"] : []),
            path: "App",
            // the app puts the parts together with what only iOS has
            // a folder of a language would make it a package of languages
            exclude: ["Live/Live.swift", "Mac/FlowLine.swift", "Texts/es.lproj"],
            sources: [
                "Model", "Live", "Mac", "Sources", "Outside/PhoneCenter.swift", "Outside/ClosedNotice.swift",
                "Outside/AlertAnswers.swift",
                "Outside/LookNotice.swift", "Outside/LockedStart.swift",
                "Outside/SensorNotices.swift",
                "Nearby/NearbyFacts.swift", "Nearby/NearbyPeripheral.swift", "Sending",
                "Outside/SharingNotices.swift", "Outside/PumpNotices.swift", "Sharing/KotlinSharing.swift",
                "Sharing/SharingPorts.swift",
                "Outside/ActivityCard.swift", "Outside/ActivityLife.swift", "Outside/ActivityPicture.swift",
                "Outside/AtMost.swift", "Outside/Seats.swift",
                "Outside/BackgroundTime.swift",
                "WatchLink/WatchMessage.swift", "WatchLink/WatchBox.swift", "WatchLink/AgeNote.swift",
                "WatchLink/WatchPace.swift", "WatchLink/WatchFeed.swift", "WatchLink/WatchAct.swift",
                "WatchLink/WatchOutbox.swift", "WatchLink/WatchPost.swift", "WatchLink/WatchDesk.swift",
                "WatchLink/WatchOffer.swift", "WatchLink/WatchForm.swift", "WatchLink/DoseWords.swift",
                "WatchLink/WatchBell.swift",
                "WatchLink/WristAlert.swift", "WatchLink/WristAnswers.swift",
                "Debug/DebugScene.swift",
                "Debug/ScriptedLogic.swift", "Debug/ScriptedAccounts.swift", "Debug/ScriptedSharing.swift",
                "Debug/ScriptedLibreView.swift", "Debug/ScriptedPump.swift",
                "Debug/ExampleDesk.swift", "Debug/ScriptedPumps.swift", "Debug/ScriptedNearby.swift",
            ],
            // what `canImport` said is compiled in: another flag has it asked again
            swiftSettings: mainActorByDefault + (kotlin ? [.define("KOTLIN"), .define("PENS_YES")] : [])),
        .testTarget(
            name: "PhoneModelTests",
            dependencies: [
                "PhoneModel", .product(name: "SukraraShare", package: "macos"),
                .product(name: "SukraraTesting", package: "macos"),
            ],
            path: "Tests/PhoneModelTests",
            swiftSettings: mainActorByDefault + [.define("PHONE")]),
        // the sensor's own (Sensor/Package.swift has them too), built here so that one `swift test` runs everything
        .testTarget(
            name: "SukraraSensorTests", dependencies: [.product(name: "SukraraSensor", package: "Sensor")],
            path: "Sensor/Tests/SukraraSensorTests", swiftSettings: mainActorByDefault),
    ]
        + (kotlin
            ? [
                // a link to what Kotlin/ builds
                .binaryTarget(name: "SukraraKotlin", path: "Kotlin/SukraraKotlin.xcframework"),
                .testTarget(
                    name: "PhoneSharingTests",
                    dependencies: [
                        "PhoneModel", .product(name: "SukraraShare", package: "macos"),
                        .product(name: "SukraraTesting", package: "macos"),
                    ],
                    path: "Tests/PhoneSharingTests", swiftSettings: mainActorByDefault),
            ] : []),
    swiftLanguageModes: [.v6]
)

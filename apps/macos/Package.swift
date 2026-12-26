// swift-tools-version: 6.2
// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import PackageDescription

/// Libraries the widget extension links are compiled extension-safe (no API marked unavailable to app extensions).
let extensionSafe: [SwiftSetting] = [.unsafeFlags(["-application-extension"])]

/// UI code: main-actor by default (SE-0466) plus the "approachable concurrency" features that make that ergonomic.
let mainActorByDefault: [SwiftSetting] = [
    .defaultIsolation(MainActor.self),
    .enableUpcomingFeature("NonisolatedNonsendingByDefault"),
    .enableUpcomingFeature("InferIsolatedConformances"),
]

let package = Package(
    name: "Sukrara",
    defaultLocalization: "en",
    platforms: [.macOS(.v15), .iOS(.v18), .watchOS(.v11)],
    products: [
        // The GitHub version (dmg, GitHub releases, the Homebrew cask): updates itself with Sparkle.
        .executable(name: "Sukrara", targets: ["Sukrara"]),
        // The App Store version (#186): the same app without an updater (the store updates it); bundle.sh --app-store.
        .executable(name: "SukraraAppStore", targets: ["SukraraAppStore"]),
        .executable(name: "SukraraWidget", targets: ["SukraraWidget"]),
        .executable(name: "SukraraRestart", targets: ["SukraraRestart"]),
        .executable(name: "SukraraMCP", targets: ["SukraraMCP"]),
        // the actions for Spotlight and Shortcuts; the iPhone app's Siri phrases stand on them
        .library(name: "SukraraIntents", targets: ["SukraraIntents"]),
        .executable(name: "sukrara-snap", targets: ["sukrara-snap"]),
        // What the iPhone and Apple Watch apps (apps/ios) link.
        .library(name: "SukraraCore", targets: ["SukraraCore"]),
        .library(name: "SukraraGraph", targets: ["SukraraGraph"]),
        .library(name: "SukraraAlerts", targets: ["SukraraAlerts"]),
        .library(name: "SukraraShare", targets: ["SukraraShare"]),
        .library(name: "SukraraVoice", targets: ["SukraraVoice"]),
        // for their tests: the fakes and the contracts/ locator
        .library(name: "SukraraTesting", targets: ["SukraraTesting"]),
    ],
    dependencies: [
        // rust-nostr via UniFFI (prebuilt xcframework): keys, NIP-44, event ids and signatures for protocol v2.
        .package(url: "https://github.com/rust-nostr/nostr-sdk-swift", exact: "0.45.2"),
        // In-app updates of the GitHub version (#91): EdDSA-signed appcast, Install and Relaunch. Prebuilt framework;
        // only the Sukrara executable links it, bundle.sh embeds it in the GitHub version only.
        .package(url: "https://github.com/sparkle-project/Sparkle", exact: "2.11.1"),
    ],
    targets: [
        // Models, ids, paths, settings spec, store protocols. Nonisolated, extension-safe.
        .target(name: "SukraraCore", swiftSettings: extensionSafe),
        // The one card renderer (app, widget, snapshots). Extension-safe.
        .target(name: "SukraraGraph", dependencies: ["SukraraCore"], swiftSettings: extensionSafe),
        // The alert engine: pure, driven by contracts/alerts scenarios.
        .target(name: "SukraraAlerts", dependencies: ["SukraraCore"]),
        // Protocol v2, relays, nearby: every transport behind a protocol so tests use fakes.
        .target(
            name: "SukraraShare",
            dependencies: [
                "SukraraCore",
                // its xcframework has no watchOS slice: on the watch `NostrCrypto` needs another implementation
                .product(
                    name: "NostrSDK", package: "nostr-sdk-swift", condition: .when(platforms: [.macOS, .iOS])),
            ]
        ),
        // A treatment said into the form (docs/69): the microphone and Apple's recogniser, on the device. Only the apps link
        // it, not the widgets.
        .target(name: "SukraraVoice", dependencies: ["SukraraCore"], swiftSettings: mainActorByDefault),
        // Writes down what crashed the app, from its signal handler (C: a handler may not allocate or take a lock).
        .target(name: "SukraraCrash"),
        // The helper that starts the app again after a crash (#321): Contents/Helpers/SukraraRestart in both versions.
        .executableTarget(
            name: "SukraraRestart", dependencies: ["SukraraCore"], swiftSettings: mainActorByDefault),
        // What ChatGPT and Claude start to ask Sukrara (docs/69): Contents/Helpers/SukraraMCP in both versions, sandboxed.
        .executableTarget(
            name: "SukraraMCP", dependencies: ["SukraraCore"], swiftSettings: mainActorByDefault,
            linkerSettings: [
                .unsafeFlags([
                    "-Xlinker", "-sectcreate", "-Xlinker", "__TEXT", "-Xlinker", "__info_plist", "-Xlinker",
                    "\(Context.packageDirectory)/Bundle/MCP-Info.plist",
                ])
            ]),
        // The questions of contracts/assistants as App Intents. bundle.sh writes their metadata (Xcode does it for the iPhone).
        .target(name: "SukraraIntents", dependencies: ["SukraraCore"]),
        // The menu bar app: AppDelegate, AppModel, windows, launch plan.
        .target(
            name: "SukraraApp",
            dependencies: [
                "SukraraCore", "SukraraCrash", "SukraraGraph", "SukraraAlerts", "SukraraShare", "SukraraIntents",
                "SukraraVoice",
            ],
            // the String Catalog; other apps' and services' icons (ServiceIcon; docs/10 "Service and app icons"); the
            // infusion sets' and the sensors' drawings (SetTypeLook.picture, SensorLook.image)
            resources: [
                .process("Windows/Localizable.xcstrings"), .copy("Resources/ServiceIcons"),
                .copy("Resources/SetLooks"), .copy("Resources/SensorLooks"), .copy("Resources/PumpLooks"),
                .copy("Resources/PenLooks"),
            ],
            swiftSettings: mainActorByDefault
        ),
        // Sparkle behind SukraraApp's `UpdaterEngine` (only the GitHub executable links it).
        .target(
            name: "SukraraUpdater",
            dependencies: ["SukraraApp", .product(name: "Sparkle", package: "Sparkle")],
            swiftSettings: mainActorByDefault
        ),
        // The GitHub version's executable: SukraraApp with Sparkle. Sparkle.framework sits in Contents/Frameworks.
        .executableTarget(
            name: "Sukrara", dependencies: ["SukraraApp", "SukraraUpdater"], swiftSettings: mainActorByDefault,
            linkerSettings: [.unsafeFlags(["-Xlinker", "-rpath", "-Xlinker", "@executable_path/../Frameworks"])]
        ),
        // The App Store version's executable: SukraraApp alone, nothing of Sparkle (App Review 2.4.5 vii).
        .executableTarget(name: "SukraraAppStore", dependencies: ["SukraraApp"], swiftSettings: mainActorByDefault),
        // WidgetKit extension. Xcode links extensions with Foundation's _NSExtensionMain as the entry point (the Swift
        // main traps in ExtensionFoundation); `-u _main` keeps the @main WidgetBundle that nothing else references
        // from being dead-stripped. Bundle/bundle.sh wraps the binary as SukraraWidget.appex.
        .executableTarget(
            name: "SukraraWidget",
            dependencies: ["SukraraCore", "SukraraGraph"],
            swiftSettings: extensionSafe,
            linkerSettings: [
                .unsafeFlags([
                    "-application-extension", "-Xlinker", "-e", "-Xlinker", "_NSExtensionMain",
                    "-Xlinker", "-u", "-Xlinker", "_main",
                ])
            ]
        ),
        // Offline snapshot renderer for every surface (debug builds only).
        .executableTarget(
            name: "sukrara-snap", dependencies: ["SukraraApp", "SukraraCore", "SukraraGraph", "SukraraTesting"],
            swiftSettings: mainActorByDefault),

        // Test support: fakes for every store / transport protocol, the contracts/ locator and the alert timelines' driver.
        .target(
            name: "SukraraTesting", dependencies: ["SukraraCore", "SukraraAlerts", "SukraraShare"],
            path: "Tests/SukraraTesting"),
        .testTarget(name: "CoreTests", dependencies: ["SukraraCore", "SukraraTesting"]),
        .testTarget(name: "GraphTests", dependencies: ["SukraraGraph", "SukraraTesting"]),
        .testTarget(name: "AlertsTests", dependencies: ["SukraraAlerts", "SukraraTesting"]),
        .testTarget(name: "ShareTests", dependencies: ["SukraraShare", "SukraraTesting"]),
        .testTarget(
            name: "VoiceTests", dependencies: ["SukraraVoice", "SukraraCore"], swiftSettings: mainActorByDefault),
        .testTarget(
            name: "AppTests",
            dependencies: ["SukraraApp", "SukraraTesting"],
            swiftSettings: mainActorByDefault
        ),
    ],
    swiftLanguageModes: [.v6]
)

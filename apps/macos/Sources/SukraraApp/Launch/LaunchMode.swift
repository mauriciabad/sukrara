// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

// The one gate between a launch and the user's real devices and data (CLAUDE.md: test and snapshot runs never
// touch the user's devices). Pure: everything it decides on is passed in, so `LaunchModeTests` covers every case.
// It exists because a stale debug binary once followed the wearer with the real Keychain item (2026-10-19) and a
// snapshot run joined the phone over Bluetooth (2026-10-21).

/// What this process is for.
public enum LaunchMode: Equatable, Sendable {
    /// The menu bar app.
    case normal
    /// An offline render of one surface (`sukrara-snap`, debug builds only).
    case snapshot(SnapshotRequest)
    /// The menu bar app, offline, following a made-up wearer with synthetic readings (`SUKRARA_FIXTURE=1` on a dev
    /// run, debug builds only): for screenshots and the bundle smoke test. Nothing leaves the process.
    case fixture
    /// The unit tests' process (`TestApp`).
    case test

    /// Whether this process may make a sound on the Mac it runs on: only the app. A test or a render that beeps is
    /// taken for an alert by whoever listens for them there (#364). `AlertBeep` follows it.
    public var makesSound: Bool { self == .normal }
}

public struct SnapshotRequest: Equatable, Sendable {
    public var surface: String
    public var outputDirectory: URL

    public init(surface: String, outputDirectory: URL) {
        self.surface = surface
        self.outputDirectory = outputDirectory
    }
}

/// Something that reaches outside the process: the user's sensor or phone, relays, notifications, the widget, the
/// network (the updater), the system's login items, the camera, and a process that outlives this one.
public enum Service: CaseIterable, Sendable {
    /// Starting again after a crash, and the record of it (`StopKeeper`). First: whatever fails after it is mended.
    case restart
    // notifications next: the alert notifier needs the center when `alerts` starts
    case notifications, ble, relays, alerts, widgetFeed, updater, loginItem
    /// Juggluco's web server on the home network (created idle; it connects only while the person's switch is on).
    case lan
    /// A Nightscout site over the internet (created idle; it calls the site only while it is the person's source).
    case nightscout
    /// LibreLinkUp over the internet (created idle; it calls LibreLinkUp only while it is the person's source).
    case libreLinkUp
    /// Dexcom Share over the internet (created idle; it calls Dexcom only while it is the person's source, or when they
    /// sign in).
    case dexcomShare
    /// MiniMed's CareLink over the internet (created idle; it calls CareLink only while MiniMed is the person's source
    /// and someone signed in).
    case careLink
    /// Medtrum EasyView over the internet (created idle; it calls EasyView only while a follower account is signed in
    /// in Settings › Pump).
    case easyView
    /// Answers ChatGPT, Claude and other programs on this Mac (docs/69): the app delegate makes it idle; it listens only while
    /// the person's switch is on.
    case assistants
    /// The Mac's camera for the follow step's QR scanner (nothing opens at launch: the camera runs only while the
    /// scanner is on screen).
    case camera
    /// The microphone, for a treatment said in Add Treatment (nothing opens at launch: it is open only while the person
    /// speaks into the form).
    case microphone
}

/// The services a launch MAY start: an upper limit. The app ANDs it with the user's settings
/// (`limited(by:)`) and starts services only through `ServicesPlan.start(using:)`.
public struct ServicesPlan: Equatable, Sendable {
    public var ble, relays, alerts, widgetFeed, notifications, updater, loginItem, lan, nightscout, libreLinkUp: Bool
    public var dexcomShare, careLink, easyView, camera, microphone, restart, assistants: Bool

    public init(
        ble: Bool, relays: Bool, alerts: Bool, widgetFeed: Bool, notifications: Bool, updater: Bool = false,
        loginItem: Bool = false, lan: Bool = false, nightscout: Bool = false, libreLinkUp: Bool = false,
        dexcomShare: Bool = false, careLink: Bool = false, easyView: Bool = false, camera: Bool = false,
        microphone: Bool = false, restart: Bool = false, assistants: Bool = false
    ) {
        self.ble = ble
        self.relays = relays
        self.alerts = alerts
        self.widgetFeed = widgetFeed
        self.notifications = notifications
        self.updater = updater
        self.loginItem = loginItem
        self.lan = lan
        self.nightscout = nightscout
        self.libreLinkUp = libreLinkUp
        self.dexcomShare = dexcomShare
        self.careLink = careLink
        self.easyView = easyView
        self.camera = camera
        self.microphone = microphone
        self.restart = restart
        self.assistants = assistants
    }

    public static let all = ServicesPlan(
        ble: true, relays: true, alerts: true, widgetFeed: true, notifications: true, updater: true,
        loginItem: true, lan: true, nightscout: true, libreLinkUp: true, dexcomShare: true, careLink: true,
        easyView: true, camera: true, microphone: true, restart: true, assistants: true)
    /// Everything the installed app of `distribution` starts: all, except the updater in the App Store version
    /// (only the store updates it).
    public static func all(for distribution: Distribution) -> ServicesPlan {
        var plan = all
        plan.updater = distribution.hasOwnUpdater
        return plan
    }
    public static let none = ServicesPlan(
        ble: false, relays: false, alerts: false, widgetFeed: false, notifications: false)

    public func allows(_ service: Service) -> Bool {
        switch service {
        case .ble: ble
        case .relays: relays
        case .alerts: alerts
        case .widgetFeed: widgetFeed
        case .notifications: notifications
        case .updater: updater
        case .loginItem: loginItem
        case .lan: lan
        case .nightscout: nightscout
        case .libreLinkUp: libreLinkUp
        case .dexcomShare: dexcomShare
        case .careLink: careLink
        case .easyView: easyView
        case .camera: camera
        case .microphone: microphone
        case .restart: restart
        case .assistants: assistants
        }
    }

    /// The services this plan allows, in a fixed order.
    public var enabled: [Service] { Service.allCases.filter(allows) }

    /// Only what both this plan and `wanted` (e.g. the user's settings) allow.
    public func limited(by wanted: ServicesPlan) -> ServicesPlan {
        ServicesPlan(
            ble: ble && wanted.ble,
            relays: relays && wanted.relays,
            alerts: alerts && wanted.alerts,
            widgetFeed: widgetFeed && wanted.widgetFeed,
            notifications: notifications && wanted.notifications,
            updater: updater && wanted.updater,
            loginItem: loginItem && wanted.loginItem,
            lan: lan && wanted.lan,
            nightscout: nightscout && wanted.nightscout,
            libreLinkUp: libreLinkUp && wanted.libreLinkUp,
            dexcomShare: dexcomShare && wanted.dexcomShare,
            careLink: careLink && wanted.careLink,
            easyView: easyView && wanted.easyView,
            camera: camera && wanted.camera,
            microphone: microphone && wanted.microphone,
            microphone: microphone && wanted.microphone,
            restart: restart && wanted.restart,
            assistants: assistants && wanted.assistants
        )
    }

    /// Starts every allowed service and nothing else. The only place services are started from.
    public func start(using starter: some ServiceStarting) {
        for service in enabled { starter.start(service) }
    }
}

/// Starts one service. The app's implementation is the only code that creates a Bluetooth central, a relay pool,
/// the alert engine, the widget feed or notification requests.
public protocol ServiceStarting {
    func start(_ service: Service)
}

/// Where a launch keeps its data. Dev and snapshot runs never share the installed app's files, Keychain items or
/// defaults.
public struct DataScope: Equatable, Sendable {
    public var paths: SukraraPaths
    public var keychainService: String
    /// The defaults suite; nil = the standard domain (`SukraraIDs.defaultsDomain`).
    public var defaultsSuite: String?

    public var isIsolated: Bool { defaultsSuite != nil }

    /// The installed app's data.
    public static func user(home: URL) -> DataScope {
        DataScope(paths: SukraraPaths(home: home), keychainService: SukraraIDs.keychainService, defaultsSuite: nil)
    }

    /// Separate data under `root` (used as the home directory), Keychain service and defaults suite `….dev`.
    public static func isolated(root: URL) -> DataScope {
        let dev = "\(SukraraIDs.appBundleID).dev"
        return DataScope(paths: SukraraPaths(home: root), keychainService: dev, defaultsSuite: dev)
    }
}

/// Where this copy of Sukrara comes from (`SukraraDistribution` in the Info.plist, which `Bundle/bundle.sh` fills).
/// Like Android's flavors: the same app, only the updater differs (the App Store version has none).
public enum Distribution: String, Equatable, Sendable {
    /// GitHub releases, the dmg and the Homebrew cask (Developer ID, notarized): updates itself with Sparkle from the
    /// website's appcast (the `Sukrara` executable, the only one that links Sparkle).
    case github
    /// The Mac App Store and TestFlight (sandboxed): updates come only from the store (App Review 2.4.5 vii); the
    /// `SukraraAppStore` executable has no updater in it.
    case appStore

    /// The Info.plist value; anything else (a bare `swift build` executable has no Info.plist) is the GitHub version.
    public init(infoValue: Any?) {
        self = (infoValue as? String).flatMap(Distribution.init(rawValue:)) ?? .github
    }

    /// Whether this version looks for updates itself (the store updates the App Store version).
    public var hasOwnUpdater: Bool { self == .github }
}

/// How this build was made and where it runs from.
public struct BuildInfo: Equatable, Sendable {
    public var isDebugBuild: Bool
    public var bundlePath: String
    /// Whether the executable runs from an app bundle (false for a bare `swift build` executable).
    public var isBundle: Bool
    public var distribution: Distribution

    public init(isDebugBuild: Bool, bundlePath: String, isBundle: Bool, distribution: Distribution = .github) {
        self.isDebugBuild = isDebugBuild
        self.bundlePath = bundlePath
        self.isBundle = isBundle
        self.distribution = distribution
    }

    /// A dev build: a debug build, a bare executable, or a bundle inside a git checkout (`build/Sukrara.app`).
    /// Copies outside a repo (`~/Applications`, a release unzipped in Downloads) are the user's app. The search
    /// stops below `home`, so a dotfiles repo in `~/.git` doesn't turn the installed app into a dev build.
    public func isDevBuild(home: URL, exists: (String) -> Bool) -> Bool {
        if isDebugBuild || !isBundle { return true }
        let stop = home.standardizedFileURL.path
        var dir = URL(fileURLWithPath: bundlePath).standardizedFileURL.deletingLastPathComponent()
        while dir.path != "/" && !dir.path.isEmpty && dir.path != stop {
            if exists(dir.appending(path: ".git").path) { return true }
            dir = dir.deletingLastPathComponent()
        }
        return false
    }
}

public enum LaunchError: Error, Equatable {
    /// An argument the app doesn't understand: never "start the app anyway".
    case unknownArgument(String)
    /// A dev build asked to start without `SUKRARA_DEV=1`.
    case devBuildNeedsOptIn(bundlePath: String)
    /// A debug-only mode in a release build.
    case debugOnly
    /// `SUKRARA_DEV_HOME` points at the user's real home: a dev run would use the installed app's files.
    case devHomeIsUserHome

    public var exitCode: Int32 {
        switch self {
        case .unknownArgument, .debugOnly, .devHomeIsUserHome: 2
        case .devBuildNeedsOptIn: 3
        }
    }

    public var message: String {
        switch self {
        case .unknownArgument(let arg):
            "Unexpected argument '\(arg)'. Sukrara takes no arguments; snapshots are rendered by sukrara-snap."
        case .devBuildNeedsOptIn(let path):
            "This is a dev build (\(path)), not the installed Sukrara. Set SUKRARA_DEV=1 to start it offline "
                + "with separate data (no sensor, relays or alerts)."
        case .debugOnly:
            "Snapshots and synthetic data are only available in debug builds."
        case .devHomeIsUserHome:
            "SUKRARA_DEV_HOME is your real home folder: a dev run must use separate data. Choose another folder."
        }
    }
}

/// What a launch does: its mode, the services it may start and where its data lives.
public struct LaunchPlan: Equatable, Sendable {
    public var mode: LaunchMode
    public var services: ServicesPlan
    public var data: DataScope
    /// Which version this is (About says so; the App Store version has no updater).
    public var distribution: Distribution = .github

    /// True when this run must not monitor (dev build or snapshot): the UI says so instead of looking like
    /// "no data".
    public var isOffline: Bool { services == .none }

    /// The plan for the menu bar app.
    /// - Parameters:
    ///   - args: the arguments without the executable path.
    ///   - home: the user's home directory.
    ///   - exists: file check used to find a git checkout around the bundle.
    public static func parse(
        _ args: [String],
        build: BuildInfo,
        env: [String: String],
        home: URL,
        exists: (String) -> Bool = { FileManager.default.fileExists(atPath: $0) }
    ) throws(LaunchError) -> LaunchPlan {
        // Old Finder / LaunchServices launches may add a process serial number; nothing else is accepted, except in a
        // debug build the system's own language and locale overrides (`-AppleLanguages "(es)"`, `-AppleLocale es_ES`,
        // `-NSDoubleLocalizedStrings YES`: the defaults' argument domain), so a dev run can be checked in Spanish (#77).
        let rest = build.isDebugBuild ? Self.withoutLanguageArguments(args) : args
        if let unknown = rest.first(where: { !$0.hasPrefix("-psn_") }) {
            throw .unknownArgument(unknown)
        }
        guard build.isDevBuild(home: home, exists: exists) else {
            return LaunchPlan(
                mode: .normal, services: .all(for: build.distribution), data: .user(home: home),
                distribution: build.distribution)
        }
        guard env["SUKRARA_DEV"] == "1" else {
            throw .devBuildNeedsOptIn(bundlePath: build.bundlePath)
        }
        let devHome =
            env["SUKRARA_DEV_HOME"].map { URL(fileURLWithPath: $0, isDirectory: true) }
            ?? home.appending(
                path: "Library/Application Support/\(SukraraIDs.appBundleID).dev", directoryHint: .isDirectory)
        guard devHome.standardizedFileURL.path != home.standardizedFileURL.path else { throw .devHomeIsUserHome }
        let fixture = env["SUKRARA_FIXTURE"] == "1"
        if fixture && !build.isDebugBuild { throw .debugOnly }
        return LaunchPlan(
            mode: fixture ? .fixture : .normal, services: .none, data: .isolated(root: devHome),
            distribution: build.distribution)
    }

    /// `args` without the `-Apple…` / `-NS…` defaults pairs (a key and its value) the system reads for the language,
    /// the locale and localization checks. A key without a value is left in, so it is refused.
    static func withoutLanguageArguments(_ args: [String]) -> [String] {
        var out: [String] = []
        var i = 0
        while i < args.count {
            if i + 1 < args.count, args[i].wholeMatch(of: /-(Apple|NS)[A-Za-z]+/) != nil {
                i += 2
                continue
            }
            out.append(args[i])
            i += 1
        }
        return out
    }

    /// The plan for an offline render: no services, data under `scratch`. Debug builds only.
    public static func snapshot(
        _ request: SnapshotRequest,
        build: BuildInfo,
        scratch: URL
    ) throws(LaunchError) -> LaunchPlan {
        guard build.isDebugBuild else { throw .debugOnly }
        return LaunchPlan(
            mode: .snapshot(request), services: .none, data: .isolated(root: scratch), distribution: build.distribution)
    }
}

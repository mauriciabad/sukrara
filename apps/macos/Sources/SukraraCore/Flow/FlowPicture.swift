// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

/// What a stop of the map is: a device has its sign in a grey disc, an app its icon, an account its icon with a cloud.
public enum FlowKind: Sendable { case device, app, account }

/// Everything that can stand on the map (contracts/sources/flow.json), in the order the map reads them; Android's
/// `FlowPlace`.
public enum FlowPlace: String, CaseIterable, Sendable {
    case sensor, dexcomApp, juggluco, libreApp, pump, miniMed, omnipod5, aaps, easyPatch
    /// An app Sukrara can't name, or whose name only the site says (Loop, Trio…).
    case app
    case careLink, libreLinkUp, dexcomShare, nightscout, easyView
    /// An account in general (the lists).
    case account
    /// Sukrara on another device.
    case other
    /// This Sukrara: where the ways meet.
    case sukrara
    case libreView, tidepool

    public var kind: FlowKind {
        switch self {
        case .sensor, .pump: .device
        case .careLink, .libreLinkUp, .dexcomShare, .nightscout, .easyView, .account, .libreView, .tidepool: .account
        default: .app
        }
    }

    var order: Int { Self.allCases.firstIndex(of: self)! }
}

/// How a way goes, and so its sign and its line (dashed = it needs the internet).
public enum FlowVia: String, CaseIterable, Sendable {
    case bluetooth
    /// From one app to another on this phone (Android's).
    case phone
    /// The home network.
    case network
    case internet
    /// Bluetooth, the internet or both: it can go either way, or this device can't tell.
    case either

    public var dashed: Bool { self == .internet || self == .either }
}

/// What goes on in a way. Only `works` is drawn whole: nothing else may look as if data came.
public enum FlowNow: String, CaseIterable, Sendable {
    case works
    /// Nothing has come yet, and nothing is wrong: faint.
    case waiting
    /// It stopped: red up to the broken link, faint after it.
    case broken
    /// It comes, and Sukrara doesn't show it (docs/44 "Whose pump"): it ends at the crossed-out eye.
    case held
    /// Not set up; the person could: faint.
    case offered
}

/// A word with what goes in it (a person's name, an app's).
public struct FlowName: Equatable, Sendable {
    public let word: FlowWord
    public let arg: String?

    public init(_ word: FlowWord, _ arg: String? = nil) {
        self.word = word
        self.arg = arg
    }

    /// What `place` is called when nothing says another name.
    public static func usual(_ place: FlowPlace) -> FlowName {
        switch place {
        case .app: FlowName(.itsApp)
        case .account: FlowName(.itsAccount)
        case .other: FlowName(.otherPhone)
        default: FlowName(FlowWord(rawValue: place.rawValue)!)
        }
    }
}

/// One circle of the map. `grey`: not connected, or nothing arrives from it. `offer`: what the person could set up here
/// (the clinic; Android's alone, the Mac sends nothing), the first one drawn.
public struct FlowStop: Equatable, Sendable {
    public let place: FlowPlace
    public let name: FlowName
    public var grey = false
    public var note: FlowWord?
    public var offer: [FlowPlace] = []
}

/// One way between two stops.
public struct FlowWay: Equatable, Sendable {
    public let from: FlowPlace
    public let to: FlowPlace
    public let via: FlowVia
    public var now: FlowNow = .works
}

/// A sentence of what VoiceOver reads (flow.json `sentences`).
public struct FlowSaid: Equatable, Sendable {
    public let say: FlowSay
    public var args: [FlowName] = []
}

/// The map, before any place or size: what `FlowMap` makes and `FlowLayout` puts on the page.
public struct FlowPicture: Equatable, Sendable {
    public let stops: [FlowStop]
    public let ways: [FlowWay]
    public let says: [FlowSaid]
    /// The stops that have nothing to send: no device, and nothing comes to them. Their ways are faint, so what still
    /// arrives is what is still dark.
    public let idle: Set<FlowPlace>

    public init(stops: [FlowStop], ways: [FlowWay], says: [FlowSaid]) {
        self.stops = stops
        self.ways = ways
        self.says = says
        var idle: Set<FlowPlace> = []
        for _ in stops {
            for s in stops where s.place.kind != .device {
                let into = ways.filter { $0.to == s.place }
                if !into.isEmpty, into.allSatisfy({ $0.now != .works || idle.contains($0.from) }) {
                    idle.insert(s.place)
                }
            }
        }
        self.idle = idle
    }

    /// `w` is drawn faint: nothing goes through it.
    public func faint(_ w: FlowWay) -> Bool { idle.contains(w.from) || w.now == .waiting || w.now == .offered }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// contracts/sources/flow.json: the maps of how the glucose arrives, for the tests and `sukrara-snap flow`.
public enum FlowCases {
    public struct State: Decodable, Sendable {
        struct Clinic: Decodable {
            struct Send: Decodable {
                let place: String
                let glucose: Bool?
                let now: String?
            }
            let sends: [Send]?
            let suggest: Bool?
        }
        private let device: String?
        private let whose: String?
        private let name: String?
        private let source: String?
        private let sensor: String?
        private let pump: String?
        private let pumpHeld: Bool?
        private let pumpSaid: Bool?
        private let links: [String: String]?
        private let notification: Bool?
        private let careLink: Bool?
        private let looper: String?
        private let otherSource: String?
        private let clinic: Clinic?

        var state: FlowState {
            var s = FlowState(
                device: device.map { FlowDevice(rawValue: $0)! } ?? .phone,
                whose: whose.map { FlowWhose(rawValue: $0)! } ?? .yours,
                source: source.map { FlowSource(rawValue: $0)! }, pump: pump.map { FlowPump(rawValue: $0)! })
            s.name = name
            s.sensor = sensor.map { FlowSensor(rawValue: $0)! }
            s.pumpHeld = pumpHeld ?? false
            s.pumpSaid = pumpSaid ?? false
            for (k, v) in links ?? [:] { s.links[FlowLink(rawValue: k)!] = FlowNow(rawValue: v)! }
            s.notification = notification ?? true
            s.careLink = careLink ?? true
            s.looper = looper
            s.otherSource = otherSource.map { FlowSource(rawValue: $0)! }
            s.sends = (clinic?.sends ?? []).map {
                FlowSend(
                    FlowPlace(rawValue: $0.place)!, glucose: $0.glucose ?? true,
                    now: $0.now.map { FlowNow(rawValue: $0)! } ?? .works)
            }
            s.suggest = clinic?.suggest ?? false
            return s
        }
    }

    public struct Case: Decodable, Sendable {
        public let name: String
        public let stops: [String]
        public let ways: [String]
        public let says: [[String]]
        private let list: String?
        private let state: State?

        /// What `FlowMap` makes of the case's state.
        public var picture: FlowPicture {
            let s = state?.state ?? FlowState(device: .phone, whose: .yours)
            return list.map { FlowMap.list(FlowList(rawValue: $0)!, s) } ?? FlowMap.of(s)
        }

        /// The same on a Mac; nil = a Mac can't have it (a sensor or a pump app on the phone).
        public var onAMac: FlowPicture? {
            var s = state?.state ?? FlowState()
            s.device = .mac
            s.whose = .unsaid
            if let list { return list == "sensor" ? nil : FlowMap.list(FlowList(rawValue: list)!, s) }
            let onPhone: [FlowSource?] = [.sensor, .phoneApp, .dexcomApp]
            if onPhone.contains(s.source) || s.pump == .omnipod5 || s.pump == .aaps { return nil }
            return FlowMap.of(s)
        }
    }

    public struct File: Decodable, Sendable {
        public let words: [String: [String: String]]
        public let sentences: [String: [String: String]]
        public let beat: [String: Double]
        public let pace: [String: Double]
        public let cases: [Case]
    }

    public static let file = try! JSONDecoder().decode(
        File.self, from: Data(contentsOf: Contracts.url("sources/flow.json")))

    /// Every map a Mac can show, each once.
    public static var mac: [(String, FlowPicture)] {
        var out: [(String, FlowPicture)] = []
        for c in file.cases {
            if let p = c.onAMac, !out.contains(where: { $0.1 == p }) { out.append((c.name, p)) }
        }
        return out
    }

    public static func picture(_ name: String) -> FlowPicture { file.cases.first { $0.name == name }!.picture }

    /// `n` as the contract writes it.
    public static func word(_ n: FlowName, _ lang: String) -> String {
        file.words[n.word.rawValue]![lang]!.replacingOccurrences(of: "%1$s", with: n.arg ?? "")
    }
}

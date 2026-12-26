// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph

/// What the watch app opens on (contracts/settings `watch.opensOn`), chosen on the iPhone.
nonisolated enum WatchOpensOn: String, Codable, CaseIterable, Sendable {
    /// Value, metric and hours: *am I all right, and why*.
    case overview
    /// The number, its range in words, and three hours.
    case number
}

/// What the iPhone sends its Apple Watch (contracts/apps/formats.json `apple-watch`): the card's whole input for the last day and
/// the report's numbers. The iPhone reads, counts and decides; the watch draws. Each one is whole, so only the newest matters.
nonisolated struct WatchMessage: Codable, Equatable, Sendable {
    static let version = 1

    enum Reader: String, Codable, Sendable { case iPhone = "iphone", watch }

    /// The iPhone's running number: the higher one is the newer one.
    var count: Int
    /// By the iPhone's clock, epoch s.
    var sent: TimeInterval
    /// Which of the two reads the sensor, and its turn at it. A watch that reads by itself comes later (docs/60 §4).
    var readBy = Reader.iPhone
    var epoch = 0
    /// nil = nobody's glucose: no source is chosen, or none has said anything yet.
    var card: WidgetSnapshot?
    /// The report's periods, in days, counted over all that is kept on the iPhone.
    var report: [GlucoseReport.Counted] = []
    /// What can be logged from the watch, and whose log it is; nil = nobody's.
    var log: WatchLogging?
    /// How the alerts stand, for the bell.
    var bell: WatchBell?

    /// nil = nobody has chosen on this iPhone yet: the watch goes on as it was (`WatchBox.opensOn`), and says what that is when it
    /// asks (`opensOnKey`).
    var opensOn: WatchOpensOn?

    /// The report's periods on the wrist.
    static let periods = [1, 7, 14, 90]
    /// How WatchConnectivity carries it: one key, and these bytes.
    static let key = "watch"
    /// In the watch's question: what it opens on, if it was ever told. An iPhone set up anew takes it over.
    static let opensOnKey = "opensOn"
    /// WatchConnectivity refuses more than 64 KB; a day at a reading each 5 minutes takes about 5.
    static let most = 48_000

    enum Failure: Error { case tooLarge }

    /// Sent before `other`? A lower number that was sent later is of an iPhone set up anew.
    func isOlder(than other: WatchMessage) -> Bool {
        count <= other.count && sent < other.sent + 60
    }

    /// The version's byte, which never moves, and the rest compressed. The readings are thinned to one each 5 minutes, or fewer
    /// until it fits; the newest always stays.
    func packed() throws -> Data {
        for every: TimeInterval in [300, 600, 1200] {
            var m = self
            if let card {
                let from = card.data.now - TimeInterval(max(card.config.hours, 24) + 1) * 3600
                m.card?.data.readings = card.data.readings.thinned(from: from, every: every)
            }
            let bytes = try JSONEncoder().encode(m)
            let small = try (bytes as NSData).compressed(using: .lzfse) as Data
            if small.count < Self.most { return Data([UInt8(Self.version)]) + small }
        }
        throw Failure.tooLarge
    }

    /// The card with what was pressed on the watch and isn't in it yet.
    func shown(_ box: WatchOutbox) -> WidgetSnapshot? {
        guard var shown = card else { return nil }
        let marks = box.shown(on: shown.data.marks, whose: log?.whose)
        shown.data.marks = marks
        return shown
    }

    enum Read: Equatable, Sendable {
        case message(WatchMessage)
        /// Another version of Sukrara sent it: the older side has to be updated.
        case other(version: Int)
        case unreadable
    }

    static func read(_ data: Data) -> Read {
        guard let first = data.first else { return .unreadable }
        guard first == UInt8(version) else { return .other(version: Int(first)) }
        guard let bytes = try? (data.dropFirst() as NSData).decompressed(using: .lzfse) as Data,
            let m = try? JSONDecoder().decode(WatchMessage.self, from: bytes),
            m.card.map({ $0.v == WidgetSnapshot.version }) ?? true
        else { return .unreadable }
        return .message(m)
    }
}

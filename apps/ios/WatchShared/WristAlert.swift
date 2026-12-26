// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph

/// What an alert's notification carries for its look on the watch: the card's last three hours, so that nothing has to be asked
/// or waited for there. Without it, or with one of another version, the watch shows the notification's words.
nonisolated struct WristAlert: Codable, Equatable, Sendable {
    /// In the notification's `userInfo`: these bytes, and the alert's kind, which is each one's own.
    static let key = "wrist"
    static let kindKey = "wristKind"
    static let hours = 3

    var card: WidgetSnapshot
    /// Whose log it is (`WatchLogging.whose`).
    var whose: String?
    /// Carbs can be logged in one tap: only in one's own log.
    var inOneTap = false

    /// The version's byte, then the rest compressed.
    func packed() throws -> Data {
        var small = self
        let from = card.data.now - TimeInterval(Self.hours) * 3600 - 300
        small.card = card.atAGlance()
        small.card.data.readings = card.data.readings.thinned(from: from, every: 300)
        small.card.config.metricsShown = 0
        small.card.config.hours = Self.hours
        let bytes = try JSONEncoder().encode(small)
        return try Data([UInt8(WatchMessage.version)]) + ((bytes as NSData).compressed(using: .lzfse) as Data)
    }

    static func read(_ data: Data) -> WristAlert? {
        guard data.first == UInt8(WatchMessage.version),
            let bytes = try? (data.dropFirst() as NSData).decompressed(using: .lzfse) as Data,
            let it = try? JSONDecoder().decode(WristAlert.self, from: bytes), it.card.v == WidgetSnapshot.version
        else { return nil }
        return it
    }
}

/// An alert's notification as the watch has it.
nonisolated struct WristNote: Equatable, Sendable {
    /// The iPhone's names (`AlertNotificationIDs`, `Notifier`, `QuickLog`): a test holds them together.
    enum Name {
        static let side = "side"
        static let category = "app.mauri.sukrara.alert"
        static let treatment = "app.mauri.sukrara.alert.treatment"
        static let typed = "app.mauri.sukrara.quick.typed"
        static let less = "app.mauri.sukrara.alert.remindLess"
        static let usual = "app.mauri.sukrara.alert.remindAsUsual"
        static let mute = "app.mauri.sukrara.alert.mute"

        /// The wrist's own, which the iPhone doesn't know: should watchOS bring one there after all, it mutes nothing.
        static let wristLess = "app.mauri.sukrara.wrist.repeatLess"
        static let wristUsual = "app.mauri.sukrara.wrist.repeatAsUsual"
        static let wristMute = "app.mauri.sukrara.wrist.mute"
    }

    /// Every category an alert comes with: an alert's own three, each with what is added for the treatment, for its field, for
    /// *Update* and for *Forget This Sensor*.
    static let categories: [String] = ["", ".relaxed", ".muteOnly"].flatMap { base in
        ["", ".treatment", ".treatment.carbs", ".treatment.rapid", ".update", ".forget"].map {
            Name.category + base + $0
        }
    }

    var title: String
    var body: String
    var side: WatchAct.Side?
    /// `AlertKind`'s name.
    var kind: String?
    var alert: WristAlert?
    /// When it came.
    var at: Date

    init(title: String, body: String, info: [AnyHashable: Any], at: Date) {
        (self.title, self.body, self.at) = (title, body, at)
        side = (info[Name.side] as? String).flatMap(WatchAct.Side.init(rawValue:))
        kind = info[WristAlert.kindKey] as? String
        alert = (info[WristAlert.key] as? Data).flatMap(WristAlert.read)
    }

    /// Whose alert it is: what is pressed under it is for them, whoever the iPhone shows by now. Without the card, whoever the bell is about.
    func whose(_ bell: WatchBell?) -> String? { alert?.whose ?? bell?.whose }

    var isVeryLow: Bool { kind == "very_low" }
    /// 15g and 20g: at one's own low.
    var offersCarbs: Bool { side == .low && alert?.inOneTap == true }
    /// The value and the graph: for want of readings there is nothing to draw, and the words say since when.
    var card: WidgetSnapshot? { side == .noData ? nil : alert?.card }

    /// What the wrist offers under the look, of what the iPhone's notification has.
    enum Answer: Equatable, Sendable, CaseIterable {
        case treatment, less, usual, mute

        /// Its action's.
        var id: String {
            switch self {
            case .treatment: Name.treatment
            case .less: Name.wristLess
            case .usual: Name.wristUsual
            case .mute: Name.wristMute
            }
        }
    }

    /// In the order of the wrist: a double tap takes the first. What opens a page on the iPhone isn't here.
    static func answers(_ given: [String]) -> [Answer] {
        let offered: [(Answer, [String])] = [
            (.treatment, [Name.treatment, Name.typed]), (.less, [Name.less]), (.usual, [Name.usual]),
            (.mute, [Name.mute]),
        ]
        return offered.filter { $0.1.contains(where: given.contains) }.map(\.0)
    }
}

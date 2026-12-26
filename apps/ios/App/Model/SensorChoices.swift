// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph

/// What the person says of a sensor whose source doesn't say all of it: how long one lasts, and when it started. The rule is
/// the Mac's and Android's (`SensorLives`, contracts/sources/sensor-life.json); this keeps the answers, and what the source said.
nonisolated struct SensorChoices: Codable, Equatable, Sendable {
    /// How long one lasts, in minutes, by its source; nil = nobody chose it.
    private var libreLinkUpWear: Double?
    private var dexcomWear: Double?
    private var nightscoutWear: Double?
    private var miniMedWear: Double?
    private var jugglucoWear: Double?
    /// Set by hand (epoch s); nil = never.
    private(set) var manualStart: Int?
    /// Whose sensor `manualStart` and `said` are about (`KeptHistory.id`): another source or person has another one.
    private(set) var of: String?
    /// What that source last said, before any of this changed it.
    private(set) var said: SensorInfo?

    /// The source of `history` says it.
    mutating func hear(_ now: SensorInfo?, of history: String?) {
        if of != history { (of, manualStart) = (history, nil) }
        said = now
    }

    private static func place(_ kind: SourceKind) -> WritableKeyPath<Self, Double?>? {
        switch kind.shared {
        case .libreLinkUp: \.libreLinkUpWear
        case .dexcomShare: \.dexcomWear
        case .nightscout: \.nightscoutWear
        case .miniMed: \.miniMedWear
        case .lanJuggluco: \.jugglucoWear
        case .sukrara, nil: nil
        }
    }

    /// Minutes one of `kind` lasts; nil = the source says it itself.
    func wear(_ kind: SourceKind) -> Double? {
        guard let place = Self.place(kind), let format = kind.shared?.wear?.format else { return nil }
        return self[keyPath: place] ?? format.default
    }

    mutating func set(wear minutes: Double, for kind: SourceKind) {
        guard let place = Self.place(kind), let format = kind.shared?.wear?.format else { return }
        self[keyPath: place] = format.coerce(minutes)
    }

    mutating func set(start: Date?) { manualStart = start.map { Int($0.timeIntervalSince1970.rounded(.down)) } }

    /// The sensor that runs, as the card and the alerts take it; nil = nobody knows of one.
    func sensor(_ source: SourceFacts, at now: Date) -> SensorInfo? {
        guard let kind = source.kind, let life = life(source, at: now) else { return said }
        // nothing was chosen: as the source said it, whatever it takes for the length
        if life.from == .source, let said, Self.place(kind).flatMap({ self[keyPath: $0] }) == nil { return said }
        return SensorInfo(
            start: TimeInterval(life.start), end: TimeInterval(life.end), warmupEnd: TimeInterval(life.warmupEnd),
            renew: said?.renew ?? kind.renew, endedAt: life.from == .source ? said?.endedAt : nil,
            sourceStart: life.from == .source ? said?.sourceStart : nil)
    }

    /// The same with where its start came from; nil = the source says all of it, or nothing is known.
    func life(_ source: SourceFacts, at now: Date) -> SensorLives.Sensor? {
        guard let kind = source.kind?.shared, kind.life != .full, let minutes = source.kind.flatMap(wear) else {
            return nil
        }
        let word = said.map {
            kind.life == .maybeEnd
                ? SensorLives.Said(id: "said", end: Int($0.end)) : SensorLives.Said(id: "said", start: Int($0.start))
        }
        return SensorLives.life(
            kind.life, person: source.person == .theirs ? .theirs : .yours, said: word, wearMin: minutes,
            manualStart: manualStart, now: now.timeIntervalSince1970)
    }

    /// It can be told when its sensor started: one's own, of a source that may not say it.
    static func takesStart(_ source: SourceFacts) -> Bool {
        source.person == .yours && source.kind?.shared?.life.takesManualStart == true
    }
}

nonisolated extension SensorChoices: Joinable {
    /// Each length that was chosen since, else the one before. The start and what the source said are of one sensor: the newer one's,
    /// with what is known of the same person's besides.
    static func joined(_ kept: Self, _ newer: Self) -> Self {
        var all = newer
        for wear in [\Self.libreLinkUpWear, \.dexcomWear, \.nightscoutWear, \.miniMedWear, \.jugglucoWear] {
            all[keyPath: wear] = newer[keyPath: wear] ?? kept[keyPath: wear]
        }
        guard newer.of == nil || newer.of == kept.of else { return all }
        all.of = kept.of
        (all.manualStart, all.said) = (newer.manualStart ?? kept.manualStart, newer.said ?? kept.said)
        return all
    }
}

nonisolated extension SourceKind {
    /// The same source of the Mac's list, which knows what each says of a sensor; nil = this iPhone reads the sensor itself.
    /// Not by `contract`: followers know Juggluco by another name.
    var shared: SukraraCore.SourceKind? {
        SukraraCore.SourceKind(rawValue: self == .lanJuggluco ? rawValue : contract)
    }

    /// Where a new sensor is started that the source doesn't speak of.
    fileprivate var renew: SensorRenew? { self == .dexcomShare ? .dexcomApp : .itsApp }
}

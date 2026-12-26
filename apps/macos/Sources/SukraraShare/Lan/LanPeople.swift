// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// Whose Juggluco this Mac reads on the network (#323). Juggluco says neither whose phone it is on nor a name of its own:
/// it only names its sensors. So a person is the sensors this Mac read as theirs, and one that has none of them is asked
/// about (`JugglucoLanSource.answer`). A new sensor of theirs is in the same Juggluco as the one before.
public struct LanPeople: Codable, Equatable, Sendable {
    /// The first person read. The others get a key of their own.
    public static let first = "network"

    /// Whose history is read (`KeptHistory.id` with `lanJuggluco`).
    public var read = LanPeople.first
    /// Every person's sensors, by their key.
    public var sensors: [String: Set<String>] = [:]
    /// The sensors of a phone the person didn't want to answer about: it isn't asked by itself again.
    public var declined: Set<String> = []
    /// Whose readings counted while Juggluco read two sensors at once (#374), by the person's key (nil = saved before that).
    public var turns: [String: JugglucoTurns]?
    /// Keys for whom it read while this file couldn't be read and nothing else said who that is.
    public var unnamed: Set<String>?
    /// Whose history the one of such a key is, until it is in theirs (`JugglucoLanSource.bringAll`).
    public var moved: [String: String]?

    public init() {}

    /// The one other person who has any of `names`, when there is only one.
    func other(with names: Set<String>) -> String? {
        let those = sensors.filter { $0.key != read && !$0.value.isDisjoint(with: names) }.keys
        return those.count == 1 ? those.first : nil
    }
}

/// The answer to *Is it the same person?* about another Juggluco.
public enum LanAnswer: Sendable, Equatable {
    /// The same person, with another phone: their history goes on.
    case samePerson
    /// Someone else: their own history opens, the earlier person's stays as it is.
    case someoneElse
    /// Not answered: nothing of it is read.
    case cancel
}

/// One person's history from Juggluco: the readings, this Mac's treatments, and how far back Juggluco's history was read.
public struct LanHistory: Sendable {
    public let readings: any ReadingsStoring
    /// nil = kept in memory only.
    let log: JSONFileStore<TreatmentLog>?
    let fill: JSONFileStore<FillMemory>?

    public init(
        readings: any ReadingsStoring, log: JSONFileStore<TreatmentLog>? = nil, fill: JSONFileStore<FillMemory>? = nil
    ) {
        self.readings = readings
        self.log = log
        self.fill = fill
    }

    static let fillFile = "history.json"

    /// The one in the person's own folder (`KeptHistory`).
    static func files(_ who: String, in kept: URL, clock: any TimeSource) -> LanHistory {
        let folder = KeptHistory.folder(KeptHistory.id(.lanJuggluco, who), in: kept)
        return LanHistory(
            readings: ReadingsFileStore(directory: folder, clock: clock),
            log: JSONFileStore(
                url: folder.appending(path: TreatmentFileStore.fileName, directoryHint: .notDirectory), clock: clock),
            fill: JSONFileStore(url: folder.appending(path: fillFile, directoryHint: .notDirectory), clock: clock))
    }

    func empty() async {
        try? await readings.removeAll()
        await log?.remove()
        await fill?.remove()
    }
}

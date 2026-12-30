// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// When Sukrara was awake, for a source that can't wake it (an account, a site, another phone): iOS alone decides when it may look, and
/// says to nobody how often that is. So it is written down, and Alert Reliability tells the person how it is on this iPhone.
nonisolated struct Looks: Codable, Equatable, Sendable {
    struct Awake: Codable, Equatable, Sendable {
        var from: Date
        var to: Date
        /// iOS opened it, not the person.
        var isByItself: Bool
    }

    /// The last day as the page says it.
    struct Day: Equatable, Sendable {
        /// How often iOS let it look.
        var times = 0
        /// The longest it was asleep in between; nil = it wasn't awake twice.
        var longest: TimeInterval?
    }

    static let span: TimeInterval = 86_400
    private(set) var list: [Awake] = []

    /// The person opened it.
    mutating func opened(at now: Date) { add(Awake(from: now, to: now, isByItself: false), now) }

    /// It left the screen, or iOS puts it to sleep again.
    mutating func left(at now: Date) {
        guard let last = list.indices.last, now >= list[last].from else { return }
        list[last].to = now
    }

    /// iOS let it look, and it did.
    mutating func looked(at now: Date) { add(Awake(from: now, to: now, isByItself: true), now) }

    private mutating func add(_ one: Awake, _ now: Date) {
        // of two days, so that the first stretch of the last one has its beginning; and none of a clock that was set back since
        list.removeAll { now.timeIntervalSince($0.to) > 2 * Self.span || $0.from > now }
        list.append(one)
        if list.count > 500 { list.removeFirst(list.count - 500) }
    }

    func day(until now: Date) -> Day {
        let from = now.addingTimeInterval(-Self.span)
        let asleep = zip(list, list.dropFirst()).filter { $1.from >= from }.map { $1.from.timeIntervalSince($0.to) }
        return Day(times: list.count { $0.isByItself && $0.to >= from }, longest: asleep.max().map { max(0, $0) })
    }
}

nonisolated extension Looks: Joinable {
    /// All times it was awake.
    static func joined(_ kept: Looks, _ newer: Looks) -> Looks {
        var all = newer
        let since = Set(newer.list.map(\.from))
        all.list = (kept.list.filter { !since.contains($0.from) } + newer.list).sorted { $0.from < $1.from }.suffix(500)
        return all
    }
}

/// *Say When It Hasn't Looked*: after how long.
nonisolated enum SayUnlooked: String, Codable, CaseIterable, Sendable {
    case off, h1, h2, h4, h8

    var hours: Int? {
        switch self {
        case .off: nil
        case .h1: 1
        case .h2: 2
        case .h4: 4
        case .h8: 8
        }
    }
}

/// What a person sets of how Sukrara runs (schema store `running`).
nonisolated struct RunningSettings: Codable, Equatable, Sendable {
    var sayUnlooked = SayUnlooked.off
}

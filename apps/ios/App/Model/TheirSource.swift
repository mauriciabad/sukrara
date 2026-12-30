// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// What a followed phone reads the glucose from and how that does, for the page about them (docs/FEATURES.md "Their phone and
/// its source").
nonisolated struct TheirSource: Equatable, Sendable {
    var id: String
    /// "LibreLinkUp"; nil = a source this version doesn't know.
    var name: String?
    /// "Working", or why nothing comes from it.
    var line: String
    var isTrouble = false

    /// nil = their phone hasn't said it yet.
    static func of(_ link: LinkFacts, at now: Date, words: StatusWords = StatusWords())
        -> TheirSource?
    {
        guard let status = link.status else { return nil }
        let heard = link.heard.map { Int($0.timeIntervalSince1970) }
        // what it said last says nothing of now while it isn't heard
        guard
            WearerStatus.connected(
                heardAt: heard, every: status.every, now: Int(now.timeIntervalSince1970))
        else {
            return TheirSource(
                id: status.src, name: words.name(status.src),
                line: L10n.t("Not known: their phone isn't heard now"), isTrouble: true)
        }
        return TheirSource(
            id: status.src, name: words.name(status.src),
            line: words.state(status) { Clock.time(Date(timeIntervalSince1970: TimeInterval($0))) }
                ?? L10n.t("Not known"),
            isTrouble: status.problem)
    }

    /// The service it is, for its logo; nil = an app or a service this iPhone has none of.
    var kind: SourceKind? { SourceKind.allCases.first { $0.catalog == id } }
}

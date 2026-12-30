// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What Settings and the first start keep for themselves.
nonisolated struct KeptSettings: Codable, Equatable, Sendable {
    var v = 1
    /// When the alert levels were confirmed; nil = put off, or never asked.
    var levelsConfirmed: Date?
    /// Until then home doesn't ask about them (*Not Now*).
    var asksAgain: Date?
    /// What left *Finish Setting Up*: opened once, or taken off the list.
    var closed: Set<String> = []
    /// The newest searches in Settings that led somewhere, the newest first.
    var searches: [String] = []

    /// The crash whose card on home was closed, by its time.
    var crashSeen: Date?

    static let mostSearches = 5

    /// One of each, whatever its case or accents.
    mutating func searched(_ text: String) {
        let text = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return }
        searches.removeAll { $0.compare(text, options: [.caseInsensitive, .diacriticInsensitive]) == .orderedSame }
        searches = Array(([text] + searches).prefix(Self.mostSearches))
    }
}

/// One thing of *Finish Setting Up*. What the first start asks has no line here once it was answered.
nonisolated enum SetUpItem: String, CaseIterable, Identifiable, Sendable {
    /// The one that matters: home asks for it too.
    case levels
    case night, share, history, widget, pens, set

    var id: Self { self }
    /// It can be taken off the list unseen. The levels can't: a low rings by them.
    var canClose: Bool { self != .levels }
}

/// What the list goes by.
nonisolated struct SetUpFacts: Equatable, Sendable {
    var kept = KeptSettings()
    var phone = PhoneFacts()
    var source = SourceFacts()
    /// *Settings From* is the followed person: levels and night are theirs.
    var settingsFromThem = false
    var nightIsOn = false
    var sharing: SharingFacts?
    /// A widget of Sukrara's is on the Home or the Lock Screen; nil = iOS hasn't said.
    var hasWidget: Bool?
    /// Older readings can be brought in here.
    var canImport = false
    var readsPens = false
    /// There is a pump, and a page for its infusion set.
    var hasSet = false

    /// What is left, as listed. Nothing before the first start is over: that asks by itself.
    var open: [SetUpItem] {
        guard phone.setUp, source.person != nil else { return [] }
        return SetUpItem.allCases.filter { item in
            if item.canClose, kept.closed.contains(item.rawValue) { return false }
            let isOwn = source.person == .yours && !source.isLinked
            return switch item {
            case .levels: kept.levelsConfirmed == nil && !settingsFromThem
            case .night: !nightIsOn && !settingsFromThem
            case .share: isOwn && sharing.map(Self.nobodyYet) ?? false
            case .history: isOwn && canImport
            case .widget: hasWidget == false
            case .pens: isOwn && readsPens
            case .set: isOwn && hasSet
            }
        }
    }

    private static func nobodyYet(_ sharing: SharingFacts) -> Bool {
        switch sharing.state {
        case .never: true
        case .sharing: sharing.followers.isEmpty && sharing.invites.isEmpty && sharing.requests.isEmpty
        case .starting, .notYours, .unreadable, .older, .elsewhere: false
        }
    }

    /// Home's card: the levels were never confirmed, and nobody said *Not Now* today.
    func asksOnHome(at now: Date) -> Bool { open.contains(.levels) && kept.asksAgain.map { $0 <= now } ?? true }
}

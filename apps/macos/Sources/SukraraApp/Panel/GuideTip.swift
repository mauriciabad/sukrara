// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// THE rule of the panel's card guide tip (#303, *Learn what the card shows*; Android's `BannerKind.LearnTheCard`):
/// one day after Sukrara was first used on this Mac (`after`; its data folder's creation date, which an update keeps),
/// while the card shows, setup is done, no alert is under way and no other notice is in the panel (a fix always comes
/// first: notices never stack between the person and their glucose). *Open Guide* or *Not Now* closes it for good
/// (`general.guideTipClosed`); the guide stays in the Help menu, the right-click menu and Settings › General.
enum GuideTip {
    /// How long after the first use: a day of the card seen, setup's own steps first.
    static let after: TimeInterval = 24 * 3600

    struct Facts: Equatable {
        /// When Sukrara was first used here; nil = not known (never shown).
        var firstUse: Date?
        var closed = false
        /// An alert episode is under way.
        var alerting = false
        /// Another notice is in the panel (notifications, the alert sources tip, a blocked feature, an alert not shown, an
        /// update).
        var otherNotice = false
        var setupDone = true
        /// The card shows (monitoring, a value or its reason not in its place).
        var cardShown = true
    }

    static func shows(_ f: Facts, now: Date) -> Bool {
        guard !f.closed, let first = f.firstUse, now.timeIntervalSince(first) >= after else { return false }
        return f.setupDone && f.cardShown && !f.alerting && !f.otherNotice
    }

    /// When Sukrara was first used on this Mac: its data folder's creation date (`SukraraPaths.appSupport`, made on the
    /// first launch and kept by every update); nil when it doesn't exist yet.
    static func firstUse(_ paths: SukraraPaths) -> Date? {
        (try? FileManager.default.attributesOfItem(atPath: paths.appSupport.path))?[.creationDate] as? Date
    }
}

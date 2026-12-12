// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph

/// When an alert's notification shows the newest reading again, without sound (#195, SPEC §1 "Showing an alert"): a
/// value left up for minutes is wrong (glucose always moves), and one that differs from the menu bar reads as wrong (the
/// owner's choice: it always matches). So it is updated whenever what it says changes: the value moved `minMoveMgdl`
/// (any change), the arrow changed, it became or left LO / HI, or the card's freshness step changed (the reading's time
/// once late, the ring once stale: `AlertText.look`). Never in the
/// `afterRing` after the alert rang. The same rule as Android's `AlertLiveValue.kt`.
enum AlertLiveValue {
    /// The smallest move of the value (mg/dL) that updates the notification: any change, so it matches the menu bar.
    static let minMoveMgdl = 1
    /// No update this soon after the alert rang (Android stops a sound still playing on a silent update; the Mac keeps
    /// the same rule).
    static let afterRing: TimeInterval = 10

    /// What the notification says about a reading: its value, its arrow (or the ring), its time shown, stale, and
    /// whether it is the sensor's LO (-1) or HI (1), said in words whatever the number.
    struct Look: Equatable {
        var mgdl: Int
        var arrow: String?
        var late: Bool
        var stale: Bool
        var bound = 0
    }

    /// `r`'s look at `now`, old from `stale` (the newest reading's, nil = 5 min), the card's.
    static func look(_ r: GlucoseSample, now: Date, stale: TimeInterval? = nil) -> Look {
        let face = AlertText.look(r, now: now, stale: stale)
        return Look(
            mgdl: Int(r.mgdl.rounded()), arrow: face.arrowText, late: face.fresh != .fresh, stale: face.strike,
            bound: r.isLo ? -1 : r.isHi ? 1 : 0)
    }

    /// Whether the notification showing `shown` is updated to `next`.
    static func changed(_ shown: Look, _ next: Look) -> Bool {
        abs(next.mgdl - shown.mgdl) >= minMoveMgdl || next.arrow != shown.arrow || next.late != shown.late
            || next.stale != shown.stale || next.bound != shown.bound
    }

    /// Whether to update now: something changed and the alert didn't ring in the last `afterRing` (`rangAt` nil = it
    /// didn't ring since this notification was shown; one after `now`, the clock set back, is long past).
    static func due(_ shown: Look, _ next: Look, rangAt: Date?, now: Date) -> Bool {
        (rangAt.map { !(0..<afterRing).contains(now.timeIntervalSince($0)) } ?? true) && changed(shown, next)
    }

    /// When `r`'s look (old from `stale`) changes by itself next (the card's next freshness step after `now`), or nil.
    static func nextStep(_ r: GlucoseSample, now: Date, stale: TimeInterval? = nil) -> Date? {
        Freshness.nextChangeAt(r.at.timeIntervalSince1970, now: now.timeIntervalSince1970, stale: stale)
            .map { Date(timeIntervalSince1970: $0) }
    }
}

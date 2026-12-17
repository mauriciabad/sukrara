// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// Whether an answer to *Where should your alarms ring?* still counts (contracts/alerts/SPEC.md §2 "Alert sources"; Android's
/// the same). It was about one pump: with another one, none, or one whose data stopped, nobody knows that the pump rings, so
/// Sukrara rings as set.
public enum PumpRings {
    /// `answeredFor` = the pump it was given about (a `PumpSystem` id), `pump` = the one in use now for her own glucose,
    /// `read` = what the hub reads at `now`. A pump Sukrara can't read (`PumpSystem.unread`) never had data to stop.
    public static func holds(answeredFor: String, pump: PumpSystem?, read: PumpState, now: Int64) -> Bool {
        guard let pump, answeredFor == pump.rawValue else { return false }
        if pump.unread { return true }
        return read.source.flatMap { PumpSystem.of(pump: $0.id) } == pump && read.link(now) == .fresh
    }
}

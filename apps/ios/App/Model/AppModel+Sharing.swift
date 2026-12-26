// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

extension AppModel {
    /// Followers may only come here once they get something from here: a reading of one's own that is new. The phone that shares
    /// until then stops reaching them.
    func hasNewReading(at now: Date) -> Bool {
        source.person == .yours && !source.isLinked
            && readings.last.map { now.timeIntervalSince1970 - $0.t <= 15 * 60 } ?? false
    }
}

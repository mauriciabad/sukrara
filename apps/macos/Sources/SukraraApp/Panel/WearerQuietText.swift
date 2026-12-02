// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph

extension StatusWords {
    /// The follower's reason for `quiet` (#265, contracts/sources/status.json `reasons`): "last heard" as the card
    /// writes a time, LibreView maintenance's end as the clock writes it.
    static func reason(_ quiet: WearerQuiet, now: TimeInterval, language: AppLanguage = .current)
        -> (title: String, body: String)
    {
        StatusWords(language).reason(
            quiet, time: { Freshness.timeText($0, now: now) }, until: { StatusWords.clock($0) })
    }

    /// An epoch-s time as the clock writes it (LibreView maintenance's end).
    static func clock(_ t: Int) -> String { SukraraCore.Clock.time(Date(timeIntervalSince1970: TimeInterval(t))) }

    /// Settings' rows for the wearer's source (Following and Source): *Their source* with how it is doing, and *Sensor*
    /// when the wearer's phone reads it itself; nil before the first status.
    static func rows(_ status: WearerStatus?, language: AppLanguage = .current)
        -> (source: String, state: String?, sensor: String?)?
    {
        guard let status else { return nil }
        let words = StatusWords(language)
        return (
            words.name(status.src) ?? status.src, words.state(status, until: { clock($0) }),
            StatusWords.sensor(status.sensor)
        )
    }
}

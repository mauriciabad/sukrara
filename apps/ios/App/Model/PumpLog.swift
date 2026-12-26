// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// A row of the log for pump users: an entry, a bolus the pump can't confirm, or a stretch of its automatic doses (never
/// treatments; `PumpList`).
enum PumpLogRow: Identifiable, Equatable {
    case entry(Treatment)
    case pile(PumpPile)
    case run(PumpRun)

    var id: String {
        switch self {
        case .entry(let entry): entry.id
        case .pile(let pile): "pile-" + pile.id
        case .run(let run): run.id
        }
    }

    /// Where it stands in the log: a stretch at its newest dose.
    var t: Int64 {
        switch self {
        case .entry(let entry): entry.t
        case .pile(let pile): pile.t
        case .run(let run): run.to
        }
    }

    /// `entries` (newest first) with what the pump adds between them.
    static func rows(_ entries: [Treatment], _ pump: PumpState, zone: TimeZone = .current) -> [PumpLogRow] {
        guard !pump.boluses.isEmpty || !pump.doses.isEmpty else { return entries.map(PumpLogRow.entry) }
        let added = PumpList.rows(
            entries: Dictionary(entries.map { ($0.id, $0.t) }) { first, _ in first }, boluses: pump.boluses,
            doses: pump.doses, zone: zone, from: 0, to: .max)
        return (entries.map(PumpLogRow.entry) + added.piles.map(PumpLogRow.pile) + added.runs.map(PumpLogRow.run))
            .sorted { $0.t > $1.t }
    }

    /// The same by day, newest first.
    static func days(_ rows: [PumpLogRow], calendar: Calendar = .current) -> [(id: Date, rows: [PumpLogRow])] {
        var days: [(id: Date, rows: [PumpLogRow])] = []
        for row in rows {
            let day = calendar.startOfDay(for: Date(timeIntervalSince1970: TimeInterval(row.t)))
            if days.last?.id == day { days[days.count - 1].rows.append(row) } else { days.append((day, [row])) }
        }
        return days
    }
}

extension PumpText {
    /// "2.1 of 4u rapid insulin", "3u now, 2u over 2 h": a bolus as the pump says it; nil = as any other.
    static func bolus(_ entry: Treatment, in pump: PumpState) -> String? {
        guard let bolus = pump.boluses.first(where: { $0.treatment == entry.id }).map(PumpList.bolus) else {
            return nil
        }
        let units = Words.units(bolus.units)
        switch bolus.look {
        case .plain, .unconfirmed: return nil
        case .short: return bolus.of.map { t("\(units) of \(Words.units($0))u rapid insulin") }
        case .extended:
            let slow = Words.units(bolus.ext ?? 0), time = Durations.text(bolus.minutes ?? 0)
            guard let now = bolus.now, now > 0 else { return t("\(slow)u rapid insulin over \(time)") }
            return t("\(Words.units(now))u rapid insulin now, \(slow)u over \(time)")
        }
    }

    /// "Automatic: 9 doses, 2.4u".
    static func run(_ run: PumpRun) -> String {
        let units = Words.units(run.units)
        return run.count == 1 ? t("Automatic: 1 dose, \(units)u") : t("Automatic: \(run.count) doses, \(units)u")
    }

    /// "Set changed · Extended, 7 days".
    static func change(_ entry: Treatment, mine: [MySet]) -> String {
        SetTypeLook.typeAndLength(type: entry.st, days: entry.sd, mine: mine).map { t("Set changed · \($0)") }
            ?? t("Set changed")
    }
}

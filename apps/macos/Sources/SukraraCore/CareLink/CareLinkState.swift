// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What the MiniMed source keeps of one person beside their readings (`state.json` in their folder, `KeptHistory`): their
/// name, the sensor CareLink last said, the pump's manual boluses and meals (read-only, D4), what the pump hub's mapping
/// remembers (`pumpMemory`, `CareLinkPumpMap`), and this Mac's own treatment log beside them (nothing is uploaded).
public struct CareLinkState: Codable, Equatable, Sendable {
    public static let formatVersion = 1

    public var v: Int
    /// Whose it is: `<account username>/<patient username>`.
    public var whose: String
    /// Their name as CareLink says it ("" = not known yet, or the account's own glucose).
    public var name: String
    /// The first name alone, for what is said aloud; nil = not known.
    public var firstName: String?
    public var sensor: CareLinkSensor?
    public var pumpMemory: CareLinkPumpMemory?
    /// The pump's manual boluses and meals by id (a moving 24-hour window: never deleted when it leaves it; one an
    /// answer no longer lists inside its span goes, `CareLink.reconcile`).
    public var fromPump: [String: CareLinkTreatment]
    /// The versions (epoch ms) of those that changed once they were told: a bolus is listed while it runs, and its amount put right after it.
    public var pumpVersions: [String: Int64]?
    /// Those CareLink no longer lists, as deleted entries.
    public var pumpGone: [String: Treatment]?
    /// From when to when (epoch s) CareLink's answers spoke for `fromPump` without a hole; nil = not yet.
    public var spokenFor: ClosedRange<Int>?
    /// Where earlier answers placed each stamp, and their offsets (docs/51 "Clocks": travel, a clock set by hand).
    public var clocks: CareLinkClocks?
    /// This Mac's treatment log, by id, tombstones included.
    public var entries: [String: Treatment]

    public init(
        whose: String = "", name: String = "", sensor: CareLinkSensor? = nil,
        pumpMemory: CareLinkPumpMemory? = nil, fromPump: [String: CareLinkTreatment] = [:],
        clocks: CareLinkClocks? = nil,
        entries: [String: Treatment] = [:]
    ) {
        v = Self.formatVersion
        self.whose = whose
        self.name = name
        self.sensor = sensor
        self.pumpMemory = pumpMemory
        self.fromPump = fromPump
        self.clocks = clocks
        self.entries = entries
    }

    /// Whether it holds anything of the person worth keeping (`KeptHistory`).
    public var holds: Bool { !entries.isEmpty || !fromPump.isEmpty }

    /// This Mac's live entries, oldest first.
    public var live: [Treatment] { entries.values.filter { !$0.del }.sorted { ($0.t, $0.id) < ($1.t, $1.id) } }

    /// This Mac's deleted ones, oldest first.
    public var deleted: [Treatment] { entries.values.filter(\.del).sorted { ($0.t, $0.id) < ($1.t, $1.id) } }

    /// The pump's entries, oldest first.
    public var pumpEntries: [CareLinkTreatment] {
        fromPump.values.sorted { ($0.t, $0.kind.rawValue, $0.id) < ($1.t, $1.kind.rawValue, $1.id) }
    }

    /// The pump's entries as a log that others follow: whoever has one takes only a newer version of it, and hears that it went only from a
    /// deleted one (Android's `CareLinkTreatments`). The first version is the pump's own time, so a log read anew has the same ones.
    public var pumpLog: [Treatment] {
        let listed = pumpEntries.map { entry in
            var one = entry.treatment
            one.u = pumpVersions?[entry.id] ?? one.u
            return one
        }
        return listed + (pumpGone ?? [:]).values.sorted { ($0.t, $0.id) < ($1.t, $1.id) }
    }

    /// The pump's entries mirror the answer `d` where it speaks: a stamp CareLink rewrote never leaves a copy.
    public mutating func mirror(_ d: CareLinkDisplay, at now: Date) {
        let told = Dictionary(pumpLog.map { ($0.id, $0) }) { $1 }
        let next = CareLink.reconcile(fromPump, d, keepFrom: .min)
        let ms = Int64(now.timeIntervalSince1970 * 1000)
        var (versions, gone) = (pumpVersions ?? [:], pumpGone ?? [:])
        for entry in next.fresh {
            guard let was = told[entry.id], was.del || was.a != entry.amount || was.t != Int64(entry.t) else {
                continue
            }
            versions[entry.id] = max(ms, was.u + 1)
            gone[entry.id] = nil
        }
        for id in next.gone {
            guard var was = told[id] else { continue }
            (was.del, was.u) = (true, max(ms, was.u + 1))
            gone[id] = was
            versions[id] = nil
        }
        (fromPump, pumpVersions, pumpGone) = (next.kept, versions, gone)
    }

    /// An answer spoke for `span` (`CareLinkDisplay.covers`; nil = for nothing): it goes on where the ones before end. CareLink
    /// gives only the day before its last `upload`, so after longer without it what was before is no longer joined to now, whatever
    /// the first answer then speaks for.
    public mutating func spoke(for span: ClosedRange<Int>?, upload: Int) {
        if let before = spokenFor, before.upperBound < upload - 86_400 + CareLink.edge { spokenFor = nil }
        guard let span else { return }
        if let before = spokenFor, before.overlaps(span) {
            spokenFor = min(before.lowerBound, span.lowerBound)...max(before.upperBound, span.upperBound)
        } else {
            spokenFor = span
        }
    }

    /// The id the readings and logs are kept under: the account and whose glucose it reads (its own: the account).
    public static func whose(account: String, patient: String?) -> String {
        "\(account)/\(patient.flatMap { $0.isEmpty ? nil : $0 } ?? account)"
    }

    /// The account part of a `whose` ("" = none).
    public static func account(of whose: String) -> String { String(whose.prefix { $0 != "/" }) }
}

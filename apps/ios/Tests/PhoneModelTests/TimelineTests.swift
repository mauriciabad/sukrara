// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
@testable import SukraraTesting
import Testing

@testable import PhoneModel

/// Every alert timeline (`contracts/alerts/scenarios`, SPEC §7) through the iPhone's whole path (`HubDevice`): the one who
/// wears the sensor and the one who follows are each an iPhone of it. Expectations never change without the owner's OK
/// (CLAUDE.md).
@Suite struct TimelineTests {
    @Test(arguments: played) func timeline(_ sc: Scenario) async throws { try await run(sc, restarts: false) }

    /// The same with the app ended by iOS and started again after every moment: the same rings, nothing rings again.
    @Test(arguments: played) func timelineWithARestartAfterEveryMoment(_ sc: Scenario) async throws {
        try await run(sc, restarts: true)
    }

    /// What a timeline needs that an iPhone hasn't; nil = nothing.
    nonisolated static func needs(_ sc: Scenario) -> String? {
        let events = sc.lines.flatMap(\.events)
        if events.contains(where: { ["set day", "set changed", "set unknown"].contains(where: $0.hasPrefix) }) {
            return "the infusion set of one's own pump: an iPhone reads no pump of its own yet (SPEC §9)"
        }
        if events.contains("sensor warming") { return "MiniMed Mobile's message, which only an Android phone reads" }
        return nil
    }

    nonisolated static let played = Scenario.all().filter { needs($0) == nil }

    /// Printed by name: a timeline that isn't played is nobody's secret.
    @Test func theOnesLeftOut() {
        let left = Scenario.all().compactMap { sc in Self.needs(sc).map { "\(sc.description) — \($0)" } }
        print("LEFT OUT \(left.count) of \(Scenario.all().count)\n" + left.joined(separator: "\n"))
        #expect(Set(left.map { $0.prefix { $0 != ":" } }) == ["prompts.txt", "other.txt"])
    }

    private func run(_ sc: Scenario, restarts: Bool) async throws {
        let trends = Self.trends(sc)
        let diffs = try await runScenario(sc) { HubDevice($0, $1, at: $2, trends: trends, restarts: restarts) }
        #expect(diffs == (restarts ? Self.goneSooner[sc.title] : nil) ?? [], "\(sc.description)\n\(diffs.joined(separator: "\n"))")
    }

    /// The *Trend arrow* of a timeline, from each of its moments on.
    private static func trends(_ sc: Scenario) -> [Int: GraphConfig] {
        var config = GraphConfig()
        var out: [Int: GraphConfig] = [:]
        func take(_ words: [String], at second: Int) {
            for word in words {
                if word == "source=pump" { config.pumpArrows = true }
                if word == "source=sensor" { config.pumpArrows = false }
                guard word.hasPrefix("trend="), let set = TrendSetting(rawValue: String(word.dropFirst(6))) else { continue }
                (config.trendSame, config.trend) = set == .pump ? (.on, .ownStandard) : (.off, set)
            }
            if config != GraphConfig() || !out.isEmpty { out[second] = config }
        }
        take(sc.settings, at: 0)
        for line in sc.lines {
            for event in line.events where event.hasPrefix("set ") {
                take(event.split(separator: " ").map(String.init), at: line.second)
            }
        }
        return out
    }

    /// All a restart changes, as on the Mac (`AlertTimelineTests.goneSooner`): these alerts leave the screen one reading
    /// sooner. None of them rings more, or less.
    static let goneSooner: [String: [String]] = [
        "Readings that arrive out of order (an older one after a newer one) never clear or repeat an alert by themselves":
            ["minute 7: expected [nothing], got [clear low]", "minute 8: expected [clear low], got [nothing]"],
        "The newest reading corrected back into range: the alert stays until the next reading, with no new ring":
            [
                "minute 6: expected [nothing], got [clear very_low]",
                "minute 7: expected [clear very_low], got [nothing]",
            ],
        "Mute all ending during a rise: the episode's first very low still alerts, the low after it waits":
            [
                "minute 5: expected [Very low glucose], got [Very low glucose, clear very_low]",
                "minute 6: expected [clear very_low], got [nothing]",
            ],
        "The escalation from low to very low is never held, its repeats are (the wearer's phone)":
            [
                "minute 4: expected [Very low glucose], got [Very low glucose, clear very_low]",
                "minute 5: expected [clear very_low], got [nothing]",
            ],
    ]
}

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

    /// `TIMELINE=<words>` in the environment plays only those that have them in their file or title.
    nonisolated static let played = Scenario.all().filter {
        needs($0) == nil && (only.map($0.description.contains) ?? true)
    }
    nonisolated private static let only = ProcessInfo.processInfo.environment["TIMELINE"]

    /// Printed by name: a timeline that isn't played is nobody's secret.
    @Test func theOnesLeftOut() {
        let left = Scenario.all().compactMap { sc in Self.needs(sc).map { "\(sc.description) — \($0)" } }
        print("LEFT OUT \(left.count) of \(Scenario.all().count)\n" + left.joined(separator: "\n"))
        #expect(Self.only != nil || Self.played.count == Scenario.all().count - left.count)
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

    /// After a start the readings get 15 min to come before *Sensor ended* (SPEC §10). The app started again the minute after
    /// the last reading says it a minute later than the timeline: that one minute is taken out of `diffs`.
    static func withoutLateEnds(_ diffs: [String]) -> [String] {
        var all = diffs.compactMap { diff -> (minute: Int, wanted: [String], got: [String])? in
            guard let m = diff.wholeMatch(of: /minute (\d+): expected \[(.*)\], got \[(.*)\]/), let minute = Int(m.1) else { return nil }
            func words(_ s: Substring) -> [String] { s == "nothing" ? [] : s.components(separatedBy: ", ") }
            return (minute, words(m.2), words(m.3))
        }
        guard all.count == diffs.count else { return diffs }
        for word in ["follower Sensor ended", "follower resume sensor_ended"] {
            for i in all.indices where all[i].wanted.contains(word) && !all[i].got.contains(word) {
                guard let j = all.firstIndex(where: { $0.minute == all[i].minute + 1 && $0.got.contains(word) && !$0.wanted.contains(word) })
                else { continue }
                all[i].wanted.removeAll { $0 == word }
                all[j].got.removeAll { $0 == word }
            }
        }
        func text(_ words: [String]) -> String { words.isEmpty ? "nothing" : words.joined(separator: ", ") }
        return all.filter { $0.wanted != $0.got }.map { "minute \($0.minute): expected [\(text($0.wanted))], got [\(text($0.got))]" }
    }

    /// Timelines of the start itself, or of one moment's order: with the app started again at each of their moments they are
    /// another story. They are played without that.
    nonisolated static let waitsAnew = [
        "The follower's app starts after the readings stopped",
        "A ring that a reading of the same answer takes back at once told nothing",
    ]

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

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import Testing

@testable import PhoneModel
@testable import SukraraTesting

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

    /// `TIMELINE=<words>` in the environment plays only those that have them in their file or title; `TIMELINE_PART=2/4` the
    /// second of four parts, each a process of its own at the same time (they play one after another on the main thread).
    nonisolated static let played = Scenario.all().enumerated().filter { n, sc in
        needs(sc) == nil && (only.map(sc.description.contains) ?? true)
            && (part.map { n % $0.of == $0.this - 1 } ?? true)
    }.map(\.element)
    nonisolated private static let only = ProcessInfo.processInfo.environment["TIMELINE"]
    nonisolated private static let part: (this: Int, of: Int)? = {
        guard let text = ProcessInfo.processInfo.environment["TIMELINE_PART"] else { return nil }
        let n = text.split(separator: "/").compactMap { Int($0) }
        precondition(n.count == 2 && n[1] > 0 && (1...n[1]).contains(n[0]), "TIMELINE_PART is <this>/<of>")
        return (n[0], n[1])
    }()

    /// Printed by name: a timeline that isn't played is nobody's secret.
    @Test func theOnesLeftOut() {
        let left = Scenario.all().compactMap { sc in Self.needs(sc).map { "\(sc.description) — \($0)" } }
        print("LEFT OUT \(left.count) of \(Scenario.all().count)\n" + left.joined(separator: "\n"))
        #expect(Self.only != nil || Self.part != nil || Self.played.count == Scenario.all().count - left.count)
        #expect(Set(left.map { $0.prefix { $0 != ":" } }) == ["prompts.txt", "other.txt"])
    }

    private func run(_ sc: Scenario, restarts: Bool) async throws {
        let trends = Self.trends(sc)
        let diffs = try await runScenario(sc) { HubDevice($0, $1, at: $2, trends: trends, restarts: restarts) }
        let restarted = Self.goneSooner[sc.title] ?? Self.waitsAnew[sc.title]
        let known = (restarts ? restarted : nil) ?? Self.iOSRings[sc.title] ?? []
        #expect(diffs == known, "\(sc.description)\n\(diffs.joined(separator: "\n"))")
    }

    /// What iOS rings of what it was given before (`AlertController.plansAhead`), where the timeline has it otherwise.
    private static let iOSRings: [String: [String]] = [
        // started again, it asks its source before it says that nothing comes (SPEC §1 "A source that must be asked")
        "A No data without repeats, the app gone for over five minutes: it rings once more, as readings may have come and stopped again":
            [
                "minute 40: expected [clear no_data, No glucose data], got [clear no_data]",
                "minute 42: expected [nothing], got [No glucose data]",
            ],
        // Mute all ends with Sukrara gone: iOS rings the low at that minute, not only as Sukrara is back
        "Mute all ended while the app was closed, and again and again it ends: the low it held back rings once, then at its repeat":
            [
                "minute 25: expected [nothing], got [Low glucose]",
                "minute 28: expected [Low glucose], got [resume low]",
                "minute 55: expected [nothing], got [Low glucose]",
                "minute 58: expected [Low glucose], got [nothing]",
            ],
        "Without repeats too: what a Mute all held back rings once after it, and no more":
            [
                "minute 6: expected [nothing], got [Low glucose]",
                "minute 7: expected [Low glucose], got [resume low]",
            ],
        "Mute all ended while the app was closed, the last glucose over 15 minutes old: the low waits for one that says it lasts":
            [
                "minute 15: expected [nothing], got [Low glucose]",
                "minute 30: expected [nothing], got [resume low, clear low]",
                "minute 35: expected [Low glucose], got [nothing]",
            ],
        "Mute all ended while the app was closed, the last glucose over 15 minutes old: a low that is over never rings":
            [
                "minute 15: expected [nothing], got [Low glucose]",
                "minute 30: expected [nothing], got [resume low, clear low]",
            ],
        "A low's own Mute ends while the app is closed: a low that lasts rings as it starts again, once":
            [
                "minute 15: expected [nothing], got [Low glucose]",
                "minute 18: expected [Low glucose], got [resume low]",
                "minute 45: expected [nothing], got [Low glucose]",
                "minute 48: expected [Low glucose], got [nothing]",
            ],
        "Without repeats too: what a low's own Mute held back rings as the app starts again":
            [
                "minute 15: expected [nothing], got [Low glucose]",
                "minute 17: expected [Low glucose], got [resume low]",
            ],
        // and the repeats of an alert that was up
        "The wearer's app was gone in a very low that nobody answered, and it goes on: a new alert for the followers, \"no response\" after the wait":
            [
                "minute 5: expected [nothing], got [Very low glucose]",
                "minute 10: expected [nothing], got [Very low glucose]",
                "minute 15: expected [nothing], got [Very low glucose]",
                "minute 16: expected [clear very_low, follower clear very_low], got [resume very_low, clear very_low, follower clear very_low]",
            ],
        "The same with the follower's Mute all on: only \"no response\" goes through it":
            [
                "minute 5: expected [nothing], got [Very low glucose]",
                "minute 10: expected [nothing], got [Very low glucose]",
                "minute 15: expected [nothing], got [Very low glucose]",
                "minute 16: expected [clear very_low], got [resume very_low, clear very_low]",
            ],
        // iOS counts the ten minutes that passed, whatever the clock says; Sukrara, back, can't know them (SPEC §1 "The clock")
        "The clock is set back while the app is closed: Mute all ends as late as if no time had passed, and the low rings once":
            ["minute 20: expected [nothing], got [Low glucose]"],
        // the reading that ends the alert comes in the very second of its repeat, which iOS has rung by then
        "The wearer's phone was away for 40 min and comes back with a low: it rings at once, for the newest reading alone":
            ["minute 55: expected [clear low], got [Low glucose, clear low]"],
        "An online source every 5 min, each reading 2 min late: a low alerts when the reading that shows it arrives":
            ["minute 25: expected [clear low], got [Low glucose, clear low]"],
        "The same rise with the rising-low quiet off: the low repeats as before":
            ["minute 10: expected [clear low], got [Low glucose, clear low]"],
        "Above what the sensor measures: extremely high until a number below its threshold":
            ["minute 15: expected [clear extremely_high], got [Extremely high glucose, clear extremely_high]"],
        "Below what the sensor measures (a word, no number) for 15 min: very low from the first one until it's back above":
            [
                "minute 20: expected [clear very_low, Low glucose], got [Very low glucose, clear very_low]",
                "minute 25: expected [clear low], got [Low glucose, clear low]",
            ],
        "A reading a minute, each 3 min late: the newest is too old for the rise to hold the low":
            ["minute 10: expected [clear low], got [Low glucose, clear low]"],
        "Mute all ending during a rise: the episode's first very low still alerts, the low after it waits":
            [
                "minute 5: expected [Very low glucose], got [Very low glucose, clear very_low]",
                "minute 6: expected [clear very_low], got [nothing]",
            ],
    ]

    /// Sukrara gone for a while (#406) as only an iPhone can have it: iOS rings on by what it was given, *No data* too, by which the
    /// low has ended. What is over is gone from the Lock Screen as Sukrara is back; what lasts rings no more often than ever.
    @Test(arguments: Scenario.parse("iphone", gone)) func whatIOSRangMeanwhile(_ sc: Scenario) async throws {
        try await run(sc, restarts: false)
    }

    nonisolated private static let gone = """
        scenario A very low that is over by the time Sukrara is back
         0  glucose 50                      => Very low glucose
         2  closed, sensor off
         5                                  => Very low glucose
        10                                  => Very low glucose
        15                                  => Very low glucose
        21                                  => No glucose data
        25  restart                         => resume no_data; clear very_low
        26  glucose 110, sensor on          => clear no_data
        45

        scenario One that lasts
         0  glucose 50                      => Very low glucose
         2  closed, sensor off
         5                                  => Very low glucose
        10                                  => Very low glucose
        15                                  => Very low glucose
        21                                  => No glucose data
        25  restart                         => resume no_data; clear very_low
        26  sensor on                       => Very low glucose; clear no_data
        31                                  => Very low glucose
        32

        scenario Three hours with a low without repeats
        settings low.repeat=0
          0  glucose 65                     => Low glucose
          2  closed, sensor off
         21                                 => No glucose data
         81                                 => No glucose data
        141                                 => No glucose data
        180  restart                        => resume no_data; clear low
        181  glucose 110, sensor on         => clear no_data
        182

        scenario A low's own Mute that ends meanwhile
        settings low.repeat=30
         0  glucose 65                      => Low glucose
         5  mute low 10                     => clear low
        10  closed
        15                                  => Low glucose
        20  restart                         => resume low
        45                                  => Low glucose
        46
        """

    /// The *Trend arrow* of a timeline, from each of its moments on.
    private static func trends(_ sc: Scenario) -> [Int: GraphConfig] {
        var config = GraphConfig()
        var out: [Int: GraphConfig] = [:]
        func take(_ words: [String], at second: Int) {
            for word in words {
                if word == "source=pump" { config.pumpArrows = true }
                if word == "source=sensor" { config.pumpArrows = false }
                guard word.hasPrefix("trend="), let set = TrendSetting(rawValue: String(word.dropFirst(6))) else {
                    continue
                }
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

    /// *Sensor ended* told later than the timeline says: `Late(19)` = that of minute 19 comes a minute later.
    private struct Late {
        var at: Int
        var by = 1
        /// Without its sound, as at night or when readings were back only for a moment.
        var silent = false
        /// What else that minute has.
        var beside: [String] = []

        init(_ at: Int, by: Int = 1, silent: Bool = false, beside: [String] = []) {
            (self.at, self.by, self.silent, self.beside) = (at, by, silent, beside)
        }

        var diffs: [String] {
            let word = silent ? "follower resume sensor_ended" : "follower Sensor ended"
            let left = beside.isEmpty ? "nothing" : beside.joined(separator: ", ")
            return [
                "minute \(at): expected [\((beside + [word]).joined(separator: ", "))], got [\(left)]",
                "minute \(at + by): expected [nothing], got [\(word)]",
            ]
        }
    }

    /// The other thing a restart changes, exactly: when *Sensor ended* comes. SPEC §10: "After a start of the app or the source
    /// the readings get those 15 min to come first". The app is started again the minute after the last reading, so the 15 min
    /// are counted from there. Android waits the same (`AlertRuntime.waitFrom`), and so does the Mac (`AppModel.sourceStart` is
    /// its launch); their restart runs show none of it because their test devices are handed the source's start, while here the
    /// app works it out. It is told as often as without restarts.
    private static let waitsAnew: [String: [String]] = {
        let late: [String: [Late]] = [
            "A sensor goes on 11 min past its end and stops: a follower hears it once, 15 min after the last reading":
                [Late(27)],
            "The wearer's phone says that it ended while the sensor still sends (0.26.0 says it at the planned end): nothing until the readings stop":
                [Late(26)],
            "A sensor that fails before its end, said by the wearer's phone: 15 min after the last reading, never at the planned end":
                [Late(44)],
            "Readings that come back for a moment take it away, and when they stop again it is there without sound":
                [Late(19), Late(45, silent: true)],
            "Readings back for 15 min since the last ring, gaps or not: the next stop rings too, also after a restart":
                [Late(19), Late(45, silent: true), Late(85, silent: true)],
            "Mute all holds the next ring as it does the first": [Late(19)],
            "A reading that comes back takes it away, although the wearer's phone still says that the sensor ended":
                [Late(19)],
            "A new sensor takes it away": [Late(19)],
            "The next sensor rings too": [Late(19), Late(114)],
            "A restart shows it again without sound; swiped away it stays away": [Late(19)],
            "A follower whose own low is up past the sensor's end hears both":
                [Late(19, beside: ["clear low", "follower clear low"])],
            "Readings that have come back for an hour are another sensor's, which nobody logged: when they stop, No data rings as ever":
                [Late(19)],
            "The night after a change nobody logged: readings for 50 min, and the stop rings": [Late(19), Late(95)],
            "The hour goes on when they stop in between": [Late(19), Late(84)],
            "A new sensor that somebody does log starts anew: past its own end No data is quiet and Sensor ended rings":
                [Late(19), Late(184)],
            "A reading less than a day past the end may still be the same sensor's": [Late(1436)],
            "No data off only at night: shown without sound, and it rings when the night ends": [
                Late(19, silent: true)
            ],
            "Swiped away in the night it has told the person: no ring in the morning": [Late(19, silent: true)],
            "Readings that come back in the night take it away, and nothing rings in the morning":
                [Late(19, silent: true)],
            // held for the night it rings at its end, or when the 15 min of a start in the last ones before are over (SPEC §10)
            "A second stop in the night is held too, also over a restart, and the morning rings once":
                [Late(19), Late(94, silent: true), Late(600, by: 13)],
            "Readings that always come 16 min late: they still come, so it rings again only once they have stopped":
                [Late(19)],
            "Missed readings that come right after a start: the next stop rings 15 min after them, not after the start's own 15":
                [Late(19)],
        ]
        return late.mapValues { $0.flatMap(\.diffs) }.merging([
            // its one restart, at 10, is one of many here: the wait began at 5
            "The follower's app starts after the readings stopped: they get 15 min to come first": [
                "minute 20: expected [nothing], got [follower Sensor ended]",
                "minute 25: expected [follower Sensor ended], got [nothing]",
            ],
            // a minute later the reading that took the ring back is there already: the first ring is the one at 60
            "A ring that a reading of the same answer takes back at once told nothing: the next stop rings, and that one counts":
                [
                    "minute 19: expected [follower Sensor ended, follower clear sensor_ended], got [nothing]",
                    "minute 39: expected [follower Sensor ended, follower clear sensor_ended], got [nothing]",
                    "minute 59: expected [follower resume sensor_ended], got [nothing]",
                    "minute 60: expected [nothing], got [follower Sensor ended]",
                ],
        ]) { $1 }
    }()
}

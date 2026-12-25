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

/// The shared alert timelines (contracts/alerts/scenarios) through the hub: a source's news in, what the notifier is
/// asked out. Those about followers, pumps, watches and silent shows need parts this driver doesn't play.
@Suite(.serialized) struct LiveScenarioTests {
    nonisolated private static let events: Set<String> = [
        "glucose", "readings", "sensor", "carbs", "insulin", "delete", "mute", "unmute", "relax", "unrelax", "restart",
        "set", "clock",
    ]

    nonisolated static let played: [Scenario] = Scenario.all().filter { scenario in
        guard !scenario.mirror, !scenario.wrist, !scenario.shows, !scenario.ended, !scenario.own, !scenario.sound
        else { return false }
        let settings = scenario.settings + scenario.lines.flatMap(\.events).filter { $0.hasPrefix("set ") }
        guard !settings.contains(where: { $0.contains("source=") || $0.contains("trend=") }) else { return false }
        return scenario.lines.flatMap(\.events).allSatisfy { event in
            let words = event.split(separator: " ").map(String.init)
            guard events.contains(words[0]) else { return false }
            return switch words[0] {
            case "set": words[1].contains("=")
            case "sensor": words[1] != "said" && words[1] != "warming"
            default: true
            }
        }
    }

    @Test func mostOfThemArePlayed() { #expect(Self.played.count >= 60, "\(Self.played.count) of \(Scenario.all().count)") }

    @Test(arguments: played) func scenario(_ scenario: Scenario) async throws {
        let differences = try await play(scenario)
        #expect(differences.isEmpty, "\(scenario.file): \(scenario.title)\n\(differences.joined(separator: "\n"))")
    }

    private func play(_ scenario: Scenario) async throws -> [String] {
        // the timelines tell the time in UTC
        setenv("TZ", "UTC", 1)
        NSTimeZone.resetSystemTimeZone()
        let base = 1_760_000_040
        let zero = scenario.at.map { base - base % 86_400 + $0 * 60 } ?? base
        let world = LiveWorld(at: Date(timeIntervalSince1970: TimeInterval(zero)))
        var rules = AlertSettings()
        for setting in scenario.settings { try applySetting(&rules, setting) }

        var second = zero
        var got: [Int: [String]] = [:]
        func record(_ line: String) { got[(second - zero) / 60, default: []].append(line) }
        var up: [AlertGroup: AlertKind] = [:]
        var resuming = false
        world.notifier.heard = { firing, sound in
            if sound {
                record(Self.label(firing))
                up[firing.kind.group] = firing.kind
            } else if resuming, up[firing.kind.group] == firing.kind {
                record("resume \(firing.kind.rawValue)")
            }
        }
        world.notifier.gone = { group in if let kind = up.removeValue(forKey: group) { record("clear \(kind.rawValue)") } }
        world.notifier.noted = { line in
            for side in AlertSide.allCases where line == AlertLog.back(side) { record("back \(side.rawValue)") }
        }

        _ = await world.logic.set(alerts: rules)
        await world.start()
        var entries: [Treatment] = []
        var (glucose, moving, rate) = (0.0, Double?.none, Double?.none)
        var (movingFrom, age, every, offset) = (zero, 0, 1, 0)
        var next: Int?
        var sensorOn = true
        let events = Dictionary(uniqueKeysWithValues: scenario.lines.map { (zero + $0.second, $0.events) })
        let stop = zero + (scenario.end + 1) * 60
        func number(_ words: [String], after key: String) -> Double? {
            words.firstIndex(of: key).flatMap { $0 > 0 && $0 + 1 < words.count ? Double(words[$0 + 1]) : nil }
        }
        func side(_ name: String) throws -> AlertSide { try #require(AlertKind(rawValue: name)).side }
        func minutes(_ words: [String]) -> Int? { words.count > 2 ? Durations.parse(words[2...].joined(separator: " ")) : nil }

        while second < stop {
            for event in events[second] ?? [] {
                let words = event.split(separator: " ").map(String.init)
                let now = world.clock.now.timeIntervalSince1970
                switch words[0] {
                case "glucose":
                    glucose = try #require(Double(words[1]))
                    (moving, rate) = (number(words, after: "moving"), number(words, after: "rate"))
                    movingFrom = second
                    age = Int(number(words, after: "age") ?? 0)
                    if next == nil { next = second }
                case "readings": every = Int(words[2]) ?? 1
                case "sensor":
                    sensorOn = words[1] == "on"
                    if sensorOn { next = second }
                    let day = 86_400.0
                    switch words[1] {
                    case "ended":
                        await world.tell(.sensor(SensorInfo(start: now - 15 * day, end: now, warmupEnd: now - 15 * day + 3600)))
                    case "started":
                        await world.tell(.sensor(SensorInfo(start: now, end: now + 15 * day, warmupEnd: now + 3600)))
                    default: break
                    }
                case "carbs", "insulin":
                    let entry = Treatment(
                        k: words[0] == "carbs" ? .carbs : .rapid, a: 5, t: Int64(now), u: Int64(now * 1000), o: .phone)
                    entries.append(entry)
                    #expect(await world.logic.log([entry]).isDone)
                case "delete":
                    let kind: Treatment.Kind = words[1] == "carbs" ? .carbs : .rapid
                    let i = try #require(entries.lastIndex { $0.k == kind && !$0.del })
                    entries[i].del = true
                    entries[i].u += 1
                    #expect(await world.logic.log([entries[i]]).isDone)
                case "mute" where words[1] == "all":
                    let end = minutes(words).map { MuteAll.until(world.clock.now.addingTimeInterval(TimeInterval($0 * 60))) }
                    _ = await world.logic.muteAll(end ?? .untilTurnedOff)
                case "mute":
                    _ = await world.logic.mute(try side(words[1]), minutes: minutes(words) ?? rules.notificationActions.muteMin)
                case "unmute" where words[1] == "all": _ = await world.logic.unmuteAll()
                case "unmute": _ = await world.logic.unmute(try side(words[1]))
                case "relax": _ = await world.logic.repeatLess(try side(words[1]))
                case "unrelax": _ = await world.logic.repeatAsUsual(try side(words[1]))
                case "set":
                    for setting in words.dropFirst() { try applySetting(&rules, setting) }
                    _ = await world.logic.set(alerts: rules)
                case "clock":
                    let by = try #require(minutes(words)) * 60 * (words[1] == "back" ? -1 : 1)
                    offset += by
                    world.clock.set(forward: TimeInterval(by))
                    world.logic.alerts.tick()
                case "restart":
                    resuming = true
                    world.endAndMakeAgain()
                    await world.start()
                    resuming = false
                default: Issue.record("not played: \(event)")
                }
            }
            func timer() -> Int? {
                world.wake.at.map { Int(($0.timeIntervalSince1970 - TimeInterval(offset)).rounded(.up)) }
            }
            if sensorOn, let due = next, due <= second {
                let mgdl = moving.map { (glucose + $0 * Double(second - movingFrom) / 60 + 0.5).rounded(.down) } ?? glucose
                let at = world.clock.now.addingTimeInterval(TimeInterval(-age * 60))
                await world.tell(.answered(world.clock.now))
                await world.tell(.readings([Reading(t: at, mgdl: Int(mgdl), sensorRate: rate)]))
                next = second + every * 60
            } else if let due = timer(), due <= second {
                world.wake.ring()
            }
            let coming = [events.keys.filter { $0 > second }.min(), sensorOn ? next : nil, timer()]
            // a wake asked for at once is a second later
            guard let to = coming.compactMap({ $0 }).map({ max($0, second + 1) }).min() else { break }
            world.clock.advance(by: TimeInterval(to - second))
            second = to
        }
        let expected = Dictionary(uniqueKeysWithValues: scenario.lines.map { ($0.minute, $0.expect) })
        return (0...scenario.end).compactMap { minute in
            let (want, have) = (expected[minute] ?? [], got[minute] ?? [])
            return want == have ? nil : "minute \(minute): expected \(want), got \(have)"
        }
    }

    /// The timelines' own words for an alert (the Mac driver's `label`).
    private static func label(_ firing: AlertFiring) -> String {
        let level = firing.kind.group == .level
        let base = level ? "\(firing.kind.title) glucose" : firing.kind == .noData ? "No glucose data" : firing.kind.title
        guard firing.treated > 0, level else { return base }
        if firing.kind.isLowSide { return base + (firing.treated == 1 ? " · eat more" : " · eat more again") }
        return base + (firing.treated == 1 ? " · still high after insulin" : " · still high after more insulin")
    }
}

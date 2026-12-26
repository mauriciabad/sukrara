// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

/// One timeline of `contracts/alerts/scenarios/*.txt` (format and driver: SPEC §7), the same files Android runs.
public struct Scenario: CustomStringConvertible, Sendable {
    public struct Line: Sendable {
        var minute: Int
        var second: Int
        var events: [String]
        var expect: [String]
    }

    public var file: String
    public var title: String
    var settings: [String]
    var lines: [Line]
    var end: Int
    var mirror: Bool
    /// `shows`: also compare the silent shows (`show <headline>`, SPEC §1 "Showing an alert") and the clears of what
    /// they showed; without it the timeline is the ringing alerts and their clears only.
    var shows = false
    /// `at HH:MM`: the wearer's local time (UTC) at minute 0, in minutes after midnight; nil = 08:54.
    var at: Int? = nil
    /// `wrist`: also compare what each phone's watches say (`wrist <kinds>` / `wrist none`, SPEC §1 "On the wrist").
    var wrist = false
    /// `sound`: also compare how each of the wearer's rings sounds (SPEC §2 "Alert sources"): `<headline> (alarm)` like
    /// an alarm, `<headline> (silent)` shown without sound, the bare headline at notification volume.
    var sound = false
    /// `mirror own`: that follower runs its own rules (the wearer's settings), its no data too (SPEC §7).
    var own = false
    /// `ended`: also a follower's phone's, or any Mac's, own *Sensor ended* (SPEC §10), with or without `mirror`.
    var ended = false

    public var description: String { "\(file): \(title)" }

    /// "22:05" → minutes after midnight.
    static func clockMinutes(_ text: String) -> Int? {
        let p = text.trimmingCharacters(in: .whitespaces).split(separator: ":")
        guard p.count == 2, let h = Int(p[0]), let m = Int(p[1]) else { return nil }
        return h * 60 + m
    }

    public static var directory: URL { Contracts.url("alerts/scenarios") }

    /// Every scenario of every file, in file order.
    public static func all() -> [Scenario] {
        let names = (try? FileManager.default.contentsOfDirectory(atPath: directory.path)) ?? []
        return names.filter { $0.hasSuffix(".txt") }.sorted().flatMap { name in
            parse(name, (try? String(contentsOf: directory.appendingPathComponent(name), encoding: .utf8)) ?? "")
        }
    }

    /// Some sixty of them, always the same, for a test that plays each many times over: every file's first, and all of what an app that was
    /// closed finds again (absence.txt) and of the levels (levels.txt: very low, no readings, repeats). `SUKRARA_ALL_TIMELINES=1` = all.
    public static func some() -> [Scenario] {
        if ProcessInfo.processInfo.environment["SUKRARA_ALL_TIMELINES"] != nil { return all() }
        var files: Set<String> = []
        return all().filter { files.insert($0.file).inserted || ["absence.txt", "levels.txt"].contains($0.file) }
    }

    public static func parse(_ file: String, _ text: String) -> [Scenario] {
        func trim(_ s: some StringProtocol) -> String { s.trimmingCharacters(in: .whitespaces) }
        var out: [Scenario] = []
        var title: String?
        var settings: [String] = []
        var lines: [Line] = []
        var end: Int?
        var mirror = false
        var shows = false
        var at: Int?
        var wrist = false
        var sound = false
        var own = false
        var ended = false
        func flush() {
            guard let t = title else { return }
            out.append(
                Scenario(
                    file: file, title: t, settings: settings, lines: lines, end: end ?? lines.map(\.minute).max() ?? 0,
                    mirror: mirror, shows: shows, at: at, wrist: wrist, sound: sound, own: own,
                    ended: ended))
            title = nil
            settings = []
            lines = []
            end = nil
            mirror = false
            shows = false
            at = nil
            wrist = false
            sound = false
            own = false
            ended = false
        }
        for raw in text.components(separatedBy: "\n") {
            let l = trim(raw.split(separator: "#", maxSplits: 1, omittingEmptySubsequences: false).first ?? "")
            if l.isEmpty { continue }
            if l.hasPrefix("scenario ") {
                flush()
                title = trim(l.dropFirst(9))
            } else if l.hasPrefix("settings ") {
                settings = trim(l.dropFirst(9)).split(whereSeparator: \.isWhitespace).map(String.init)
            } else if l.hasPrefix("end ") {
                end = Int(trim(l.dropFirst(4)))
            } else if l == "mirror" {
                mirror = true
            } else if l == "mirror own" {
                mirror = true
                own = true
            } else if l == "ended" {
                ended = true
            } else if l == "shows" {
                shows = true
            } else if l == "wrist" {
                wrist = true
            } else if l == "sound" {
                sound = true
            } else if l.hasPrefix("at ") {
                at = clockMinutes(String(l.dropFirst(3)))
            } else {
                let (left, right) =
                    l.range(of: "=>").map { (trim(l[..<$0.lowerBound]), String(l[$0.upperBound...])) } ?? (l, "")
                let time = String(left.prefix { $0 != " " })
                let ms = time.split(separator: ":").map { Int($0) ?? 0 }
                let at = ms[0] * 60 + (ms.count > 1 ? ms[1] : 0)
                let events = left.dropFirst(time.count).split(separator: ",").map(trim).filter { !$0.isEmpty }
                let expect = right.split(separator: ";").map(trim).filter { !$0.isEmpty && $0 != "nothing" }
                lines.append(Line(minute: at / 60, second: at, events: events, expect: expect))
            }
        }
        flush()
        return out
    }
}

enum ScenarioError: Error, CustomStringConvertible {
    case bad(String)
    var description: String {
        switch self {
        case .bad(let s): s
        }
    }
}

/// One `key=value` of a `settings` line or `set` event on top of `s`.
func applySetting(_ s: inout AlertSettings, _ kv: String) throws {
    let p = kv.split(separator: "=", maxSplits: 1).map(String.init)
    guard p.count == 2 else { throw ScenarioError.bad("bad setting \(kv)") }
    let (k, v) = (p[0], p[1])
    func int() throws -> Int {
        guard let i = Int(v) else { throw ScenarioError.bad("not a number: \(kv)") }
        return i
    }
    func quiet(_ current: QuietRule) throws -> QuietRule {
        if v == "off" { return QuietRule(on: false, min: current.min) }
        guard let m = Double(v) else { throw ScenarioError.bad("not a number: \(kv)") }
        return QuietRule(on: true, min: m)
    }
    switch k {
    case "alerts": s.on = v == "on"
    case "carbs.mute": s.muteAfterCarbs = try quiet(s.muteAfterCarbs)
    case "insulin.mute": s.muteAfterInsulin = try quiet(s.muteAfterInsulin)
    case "falling.mute": s.muteFallingHigh = try quiet(s.muteFallingHigh)
    case "rising.mute": s.muteRisingLow = try quiet(s.muteRisingLow)
    case "mute.min": s.notificationActions.muteMin = try int()
    case "relax.min": s.notificationActions.relaxMin = try int()
    case "back.mgdl": s.notificationActions.backMgdl = try int()
    case "back.min": s.notificationActions.backMin = try int()
    case "persist.low": s.persistence.lowMin = try int()
    case "persist.high": s.persistence.highMin = try int()
    case "persist.margin": s.persistence.marginMgdl = try int()
    case "escalate":
        if v == "off" { s.escalation.on = false } else { s.escalation.on = true; s.escalation.min = try int() }
    case "follower.escalate": s.escalation.follow = v == "on"
    // as the settings window does it: the first time, a copy of the day (SPEC §1 "The first night")
    case "night": s.turnNight(on: v == "on")
    // a follower's pump alarm kind (SPEC §8): `pump_blocked=off`
    case _ where PumpAlertKind(rawValue: k) != nil:
        let pk = PumpAlertKind(rawValue: k)!
        switch v {
        case "on": s.pump.insert(pk)
        case "off": s.pump.remove(pk)
        default: throw ScenarioError.bad("unknown setting \(kv)")
        }
    case "night.from", "night.to":
        guard let m = Scenario.clockMinutes(v) else { throw ScenarioError.bad("not a time: \(kv)") }
        if k == "night.from" { s.night.from = m } else { s.night.to = m }
    // SPEC §9: the unexplained-high checklist (Settings, or the notification's Turn Off)
    case "highcheck": s.highCheck = v == "on"
    // SPEC §10: *Sensor ended* on a follower's phone and on every Mac
    case "sensor.ended": s.sensorEnded = v == "on"
    // SPEC §2 "Alert sources": where her alarms ring, joined by `+` (`none` = not answered)
    case "rings":
        let words = v == "none" ? [] : v.split(separator: "+").map(String.init)
        let rings = Set(words.compactMap(AlertRinger.init(rawValue:)))
        guard rings.count == words.count else { throw ScenarioError.bad("unknown rings \(kv)") }
        s.rings = rings
    default:
        let night = k.hasPrefix("night.")
        let parts = (night ? String(k.dropFirst(6)) : k).split(separator: ".", maxSplits: 1).map(String.init)
        guard let kind = AlertKind(rawValue: parts[0]) else { throw ScenarioError.bad("unknown setting \(kv)") }
        var r = night ? s.nightOrDay[kind] : s[kind]
        if parts.count == 1 {
            switch v {
            case "on": r.on = true
            case "off": r.on = false
            default:
                guard let x = Double(v) else { throw ScenarioError.bad("not a number: \(kv)") }
                r.threshold = x
            }
        } else if parts[1] == "repeat" {
            r.repeatMin = try int()
        } else if parts[1] == "alarm" {
            r.alarm = v == "on"
        } else {
            throw ScenarioError.bad("unknown setting \(kv)")
        }
        if night { s.changeNight(kind) { $0 = r } } else { s[kind] = r }
    }
}

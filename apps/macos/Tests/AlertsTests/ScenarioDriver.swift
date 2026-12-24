// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraTesting
import Testing

/// One timeline of `contracts/alerts/scenarios/*.txt` (format and driver: SPEC §7), the same files Android runs.
struct Scenario: CustomTestStringConvertible, Sendable {
    struct Line: Sendable {
        var minute: Int
        var second: Int
        var events: [String]
        var expect: [String]
    }

    var file: String
    var title: String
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

    var testDescription: String { "\(file): \(title)" }

    /// "22:05" → minutes after midnight.
    static func clockMinutes(_ text: String) -> Int? {
        let p = text.trimmingCharacters(in: .whitespaces).split(separator: ":")
        guard p.count == 2, let h = Int(p[0]), let m = Int(p[1]) else { return nil }
        return h * 60 + m
    }

    static var directory: URL { Contracts.url("alerts/scenarios") }

    /// Every scenario of every file, in file order.
    static func all() -> [Scenario] {
        let names = (try? FileManager.default.contentsOfDirectory(atPath: directory.path)) ?? []
        return names.filter { $0.hasSuffix(".txt") }.sorted().flatMap { name in
            parse(name, (try? String(contentsOf: directory.appendingPathComponent(name), encoding: .utf8)) ?? "")
        }
    }

    static func parse(_ file: String, _ text: String) -> [Scenario] {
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

/// SPEC §1 "On the wrist", for one phone: the alerts up on it (by group), the ones swiped away until their next ring,
/// the ones whose last ring found it locked with no unlock since, whether it is locked (it starts so: in a pocket) and
/// what its watches were last told. A restart changes none of it (a resume is no ring). The Mac has no watch link of its
/// own; the timelines hold the rule every phone's watches follow.
final class WristShade {
    var up: [AlertGroup: AlertKind] = [:]
    var swiped: Set<AlertGroup> = []
    var onWrist: Set<AlertGroup> = []
    var locked = true
    var said: Set<AlertKind> = []

    func rang(_ k: AlertKind) {
        swiped.remove(k.group)
        up[k.group] = k
        if locked { onWrist.insert(k.group) } else { onWrist.remove(k.group) }
    }
    func shown(_ k: AlertKind) { if !swiped.contains(k.group) { up[k.group] = k } }
    func gone(_ k: AlertKind) { gone(group: k.group) }
    func gone(group g: AlertGroup) {
        up[g] = nil
        onWrist.remove(g)
    }
    func gone(side: AlertSide) { for (g, k) in up where k.side == side { gone(group: g) } }
    func swipe(_ k: AlertKind) {
        swiped.insert(k.group)
        gone(group: k.group)
    }
    func lock(_ on: Bool) {
        locked = on
        if !on { onWrist = [] }  // unlocked: the person saw it
    }
    var now: Set<AlertKind> { Set(up.filter { onWrist.contains($0.key) }.values) }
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
    case "night": s.night.on = v == "on"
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
    // SPEC §1 "The same number"
    case "same.wait": s.waitForSameNumber = v == "on"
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
        var r = night ? s.night[kind] : s[kind]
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
        if night { s.night[kind] = r } else { s[kind] = r }
    }
}

/// Runs `sc` (driver: SPEC §7) and returns one line per minute that differs; empty when everything matches. A `mirror`
/// scenario also runs a follower mirroring the wearer: `AlertMirror` over a second engine that gets everything but the
/// wearer's notification actions (what the wearer publishes, SPEC §2).
func runScenario(_ sc: Scenario) throws -> [String] {
    let base = 1_760_000_040  // a whole minute
    // `at HH:MM`: that time of the same day (UTC)
    let t0 = sc.at.map { base - base % 86400 + $0 * 60 } ?? base
    let utc = TimeZone(identifier: "UTC")!
    var s = AlertSettings()
    // the *Trend arrow* setting (`trend=`, #204) and whether the readings are a pump's (`source=`, #289): not alert
    // settings, they decide the readings' trend
    var trend: TrendSetting?  // nil = nothing chosen
    var pump = false
    func setTrend(_ kv: String) throws -> Bool {
        if kv.hasPrefix("source=") {
            switch kv.dropFirst(7) {
            case "pump": pump = true
            case "sensor": pump = false
            default: throw ScenarioError.bad("bad setting \(kv)")
            }
            return true
        }
        guard kv.hasPrefix("trend=") else { return false }
        guard let v = TrendSetting(rawValue: String(kv.dropFirst(6))) else {
            throw ScenarioError.bad("bad setting \(kv)")
        }
        trend = v
        return true
    }
    // `follower.<key>=<value>`: the follower's own setting where it differs from the wearer's
    let followerSets = sc.settings.filter { $0.hasPrefix("follower.") && !$0.hasPrefix("follower.escalate=") }
    for kv in sc.settings where try !followerSets.contains(kv) && !setTrend(kv) { try applySetting(&s, kv) }
    // the scenario's time (the monotonic clock); the wearer's own clock is `clock`, moved by `clock back|forward`
    var clock = Date(timeIntervalSince1970: TimeInterval(t0))
    var real = clock
    var offset: TimeInterval = 0
    var treatments: [(kind: TreatmentKind, at: Date, deleted: Bool)] = []
    var got: [Int: [String]] = [:]
    var follower = AlertMirror()
    var published: [String: AlertFiring] = [:]

    /// The scenarios' own words for a firing ("Low glucose · eat more", "No glucose data"), as Android's driver writes
    /// them: the timelines name alerts in words of their own, apart from the notification's copy (copy.json).
    func label(_ f: AlertFiring, escalated: Bool = false) -> String {
        let said = words(f) + (escalated ? " · no response" : "")
        return switch f.doubt {
        case .sameNumber: "Same number"
        case .ageUnknown: said + " · age unknown"
        case .stillShown: said + " · old number"
        case nil: said
        }
    }
    func words(_ f: AlertFiring) -> String {
        let base =
            f.kind.group == .level ? "\(f.kind.title) glucose" : (f.kind == .noData ? "No glucose data" : f.kind.title)
        guard f.treated > 0, f.kind.group == .level else { return base }
        if f.kind.isLowSide { return base + (f.treated == 1 ? " · eat more" : " · eat more again") }
        return base + (f.treated == 1 ? " · still high after insulin" : " · still high after more insulin")
    }
    func record(_ what: String) { got[Int(real.timeIntervalSince1970) / 60 - t0 / 60, default: []].append(what) }
    func live() -> [AlertTreatment] {
        treatments.filter { !$0.deleted }.map { AlertTreatment(kind: $0.kind, at: $0.at) }
    }

    // the firings shown without sound (per device): without `shows` neither they nor their clears are compared
    var silent: Set<String> = []
    func shown(_ f: AlertFiring, _ prefix: String) {
        silent.insert(prefix + f.id)
        if sc.shows { record(prefix + "show " + label(f)) }
    }
    func cleared(_ f: AlertFiring, _ prefix: String) {
        if sc.shows || !silent.contains(prefix + f.id) { record(prefix + "clear \(f.kind.rawValue)") }
    }
    let wristOf = ["": WristShade(), "follower ": WristShade()]
    let wearerWrist = wristOf[""]!
    let followerWrist = wristOf["follower "]!
    func tellWrist() {
        guard sc.wrist else { return }
        for prefix in ["", "follower "] where prefix.isEmpty || sc.mirror {
            let w = wristOf[prefix]!
            let now = w.now
            if now == w.said { continue }
            w.said = now
            let kinds = AlertKind.allCases.filter { now.contains($0) }.map(\.rawValue).joined(separator: "+")
            record(prefix + "wrist " + (kinds.isEmpty ? "none" : kinds))
        }
    }
    func wearerEffects(_ effects: [AlertEffect]) {
        for e in effects {
            switch e {
            case .fire(let f):
                // her own device rings as her Alert sources ask (SPEC §2): a quiet one is shown without sound
                let ring = s.at(clock, in: utc).ring(f.kind)
                if ring == .silent { wearerWrist.shown(f.kind) } else { wearerWrist.rang(f.kind) }
                record(label(f) + (!sc.sound ? "" : ring == .silent ? " (silent)" : ring == .alarm ? " (alarm)" : ""))
            case .show(let f):
                wearerWrist.shown(f.kind)
                shown(f, "")
            case .clear(let f):
                wearerWrist.gone(f.kind)
                cleared(f, "")
            case .back(let side): record("back \(side.rawValue)")
            case .resume(let f):
                wearerWrist.shown(f.kind)
                if sc.shows || !silent.contains(f.id) { record("resume \(f.kind.rawValue)") }
            case .schedule: break
            }
        }
    }
    // the wearer's run for the followers, with its escalation of an unanswered very low (#39)
    var watch = EscalationWatch()
    /// The time of the number an alert says it can't date, or still shows (what `AlertController` gives the mirror).
    func doubtedAt(_ f: AlertFiring) -> Date? { f.doubt == nil ? nil : f.reading?.at }
    func publishedEvents(_ events: [EscalationWatch.Event]) {
        for e in events {
            // no data is always the follower's own (SPEC §3), so the app drops the wearer's; here it isn't run (SPEC §7)
            let kind =
                switch e {
                case .fire(let f, _), .show(let f), .clear(let f): f.kind
                case .answered(let k, _): k
                }
            if kind == .noData { continue }
            switch e {
            case .fire(let f, let esc):
                published[f.id] = f
                let escalated = esc != nil && s.escalation.follow
                if follower.fire(f.kind, id: f.id, at: f.at, escalated: escalated, doubtedAt: doubtedAt(f)) {
                    followerWrist.rang(f.kind)
                    record("follower " + label(f, escalated: escalated))
                }
            case .show(let f):
                published[f.id] = f
                if follower.show(f.kind, id: f.id, at: f.at, doubtedAt: doubtedAt(f)) {
                    followerWrist.shown(f.kind)
                    shown(f, "follower ")
                }
            case .clear(let f):
                if follower.clear(f.kind, id: f.id) {
                    followerWrist.gone(f.kind)
                    cleared(f, "follower ")
                }
            case .answered(let kind, _):
                if follower.answered(kind) != nil {
                    followerWrist.shown(kind)
                    record("follower answered \(kind.rawValue)")
                }
            }
        }
    }

    var wearer = AlertEngine(context: AlertContext(settings: s, timeZone: utc, wearersOwn: true))
    // mirror: the wearer's shared engine (no notification actions: what it publishes), feeding `follower`
    var shared = AlertEngine(context: AlertContext(settings: s, timeZone: utc))
    var mono: TimeInterval { real.timeIntervalSince1970 }
    // `mirror own`: a follower with its own rules, on what the wearer's phone shares as it is; of its `alert` events only a
    // number of unknown age (§1, the event `held`)
    func ownSettings() throws -> AlertSettings {
        var f = s
        for kv in followerSets { try applySetting(&f, String(kv.dropFirst("follower.".count))) }
        return f
    }
    var ownRules = AlertEngine(context: AlertContext(settings: try ownSettings(), timeZone: utc))
    func followerOwn(_ input: AlertInput) {
        guard sc.own else { return }
        for e in ownRules.handle(input, at: real, monotonic: mono) {
            switch e {
            case .fire(let f):
                followerWrist.rang(f.kind)
                record("follower \(label(f))")
            case .show(let f), .resume(let f):
                followerWrist.shown(f.kind)
                shown(f, "follower ")
            case .clear(let f):
                followerWrist.gone(f.kind)
                cleared(f, "follower ")
            case .back(let side): record("follower back \(side.rawValue)")
            case .schedule: break
            }
        }
    }
    // SPEC §1 "Imported readings": what Import history brought back on the wearer's phone that it hasn't sent yet, and the
    // time of the source's own newest reading
    let importedHold = 5 * 3600
    var imports: [(t: Int, mgdl: Double)] = []
    var ownNewest = 0
    /// What the followers get after a wearer input: the shared run's `effects`, `answer` = an answer on the wearer's phone.
    func share(_ effects: [AlertEffect], answer: Bool) {
        guard sc.mirror, !sc.own else { return }
        publishedEvents(
            watch.step(
                shared: effects, answer: answer, newest: shared.showing(.level), settings: s.escalation, at: clock))
    }
    /// A wearer's own action (never shared): `answer` = it answers a very low on the wearer's phone.
    func wearerDo(_ input: AlertInput, answer: Bool = false) {
        wearerEffects(wearer.handle(input, at: clock, monotonic: mono))
        share([], answer: answer)
    }
    func both(_ input: AlertInput) {
        wearerEffects(wearer.handle(input, at: clock, monotonic: mono))
        guard sc.mirror else { return }
        if sc.own {
            switch input {
            case .sensor, .treatments: followerOwn(input)
            default: break
            }
            return
        }
        var answer = false
        if case .treatments = input { answer = watch.answeredBy(wearer.doses) }
        share(shared.handle(input, at: clock, monotonic: mono), answer: answer)
    }
    // the follower is another device: its clock is the scenario's
    func followerReading(_ r: GlucoseSample?) {
        guard sc.mirror, !sc.own else { return }
        for side in follower.reading(r, s, at: real) { record("follower back \(side.rawValue)") }
    }
    func followerShow(_ id: String?) {
        if let id, let f = published[id] {
            followerWrist.rang(f.kind)
            record("follower \(label(f))")
        }
    }
    /// The follower's Mute all ran out (its timer, or the input that came first).
    func followerExpire() {
        guard sc.mirror else { return }
        for id in follower.expire(at: real) { followerShow(id) }
    }
    func minutes(_ w: [String], _ from: Int) throws -> Int? {
        guard w.count > from else { return nil }
        let t = w[from...].joined(separator: " ")
        guard let m = Durations.parse(t) else { throw ScenarioError.bad("not a duration: \(t)") }
        return m
    }
    func allEnd(_ w: [String], _ from: Int, from now: Date) throws -> Date {
        if w.count > from && w[from] == "never" { return muteAllForever }
        guard let m = try minutes(w, from) else { throw ScenarioError.bad("mute all needs a length") }
        return now.addingTimeInterval(TimeInterval(m * 60))
    }
    func side(_ name: String) throws -> AlertSide {
        guard let k = AlertKind(rawValue: name) else { throw ScenarioError.bad("unknown kind \(name)") }
        return k.side
    }
    func newestKind(_ g: AlertGroup) -> AlertKind? {
        published.values.filter { $0.kind.group == g }.max { $0.at < $1.at }?.kind
    }

    // SPEC §8: the wearer's pump (its alarms, whether its events flow and how late) and the follower's pump alerts, run
    // in every scenario that has an `alarm` or `pump` line (its own Mute all: `follower mute all`)
    let pumpEveryS: Int64 = 60
    var pumpAlarms: [PumpAlarm] = []
    var pumpFlow = false
    var pumpSaid = false
    var pumpGone = false
    var pumpLate: Int64 = 0
    var nextPumpEvent: Int?
    var pumpMuteAll: Int64 = 0
    var pumpAlerts = PumpAlerts()
    // SPEC §10 (`ended`): the follower's *Sensor ended*, what its source says of the sensor's end and its newest reading
    var sensorEnded = SensorEndedNotice()
    var sensorNow: SensorEndNow?
    var newestRead: Int64?
    var disproved = false
    func endedSaw(_ e: SensorEndedNotice.Effect?) {
        switch e {
        case .ring: record("follower Sensor ended")
        case .show: record("follower resume sensor_ended")
        case .clear: record("follower clear sensor_ended")
        case nil: break
        }
    }
    /// As the app: after every input, and before a word of the source changes what is known.
    func noteSensor(_ t: Int) {
        let phase = sensorNow?.phase(latest: newestRead, now: Int64(t))
        wearer.sensorIs(phase)
        ownRules.sensorIs(phase)
    }
    func pumpHeadline(_ k: PumpAlertKind) -> String {
        switch k {
        case .stopped: "Insulin stopped"
        case .blocked: "Insulin flow blocked"
        case .empty: "No insulin left"
        case .insulinLow: "Insulin low"
        case .batteryLow: "Pump battery low"
        case .automation: "Automation off"
        case .bg: "Fingerstick needed"
        }
    }
    func pumpSaw(_ effects: [PumpAlertEffect]) {
        for e in effects {
            switch e {
            case .ring(let k, _): record("follower \(pumpHeadline(k))")
            case .show(let k, _): if sc.shows { record("follower show \(pumpHeadline(k))") }
            case .clear(let k): record("follower clear \(k.rawValue)")
            }
        }
    }
    func pumpEvaluate(_ t: Int) {
        pumpSaw(pumpAlerts.evaluate(kinds: s.on ? s.pump : [], muteAllUntil: pumpMuteAll, now: Int64(t)))
    }
    /// The wearer's pump event reaching the follower now: the alarms the pump had at its `t`.
    func pumpSend(_ t: Int) {
        let at = Int64(t) - pumpLate * 60
        if pumpGone {
            pumpAlerts.feed(.noPump)
        } else {
            let open = pumpAlarms.filter { $0.t <= at && ($0.cleared ?? Int64.max) > at }.map {
                var a = $0
                a.cleared = nil
                return a
            }
            pumpAlerts.feed(
                PumpAlarmsNow(t: at, staleS: PumpFresh.staleAfterS(everyS: pumpEveryS, delayS: 0), open: open))
        }
        pumpEvaluate(t)
        nextPumpEvent = pumpFlow && !pumpGone ? t + Int(pumpEveryS) : nil
    }
    /// The follower's Mute all end as an epoch s (`muteAllForever` = never ends).
    func epoch(_ d: Date) -> Int64 { d == muteAllForever ? Int64.max : Int64(d.timeIntervalSince1970) }

    // SPEC §9: the unexplained-high checklist on her own device, and her pump's set (`set day N`, `set changed`,
    // `set unknown`)
    var highCheck = HighCheck()
    var pumpSet: PumpSetNow?
    func highSaw(_ effects: [HighCheckEffect]) {
        for e in effects {
            switch e {
            case .ask(let quiet): record("Set check" + (sc.sound && quiet ? " (silent)" : ""))
            case .resume: record("resume set_check")
            case .clear: record("clear set_check")
            }
        }
    }
    func highEvaluate() {
        let boluses = live().filter { $0.kind == .rapidInsulin }.map(\.at)
        highSaw(
            highCheck.evaluate(
                s, pump: pumpSet, boluses: boluses, muteAllUntil: wearer.muteAllEnd(at: clock), now: clock, zone: utc))
    }
    var glucose = 0.0
    /// `moving`: mg/dL a minute from `movingFrom` (scenario s) on.
    var moving: Double?
    var movingFrom = 0
    var rate: Double?
    /// Every reading delivered (the wearer's stamps): the trend is worked out over them as the app does.
    var delivered: [Reading] = []
    var age = 0
    var sensorOn = true
    var every = 1
    var nextReading: Int?
    // when each device asked to be woken, on the scenario's time
    var timer: Int?
    var followerTimer: Int?
    guard Set(sc.lines.map(\.minute)).count == sc.lines.count else {
        throw ScenarioError.bad("\(sc.file): \(sc.title): two lines for the same minute")
    }
    let byTime = Dictionary(uniqueKeysWithValues: sc.lines.map { (t0 + $0.second, $0) })
    let stop = t0 + (sc.end + 1) * 60
    var t = t0
    while t < stop {
        real = Date(timeIntervalSince1970: TimeInterval(t))
        clock = real.addingTimeInterval(offset)
        for ev in byTime[t]?.events ?? [] {
            let w = ev.split(whereSeparator: \.isWhitespace).map(String.init)
            func after(_ key: String) -> String? {
                w.firstIndex(of: key).flatMap { $0 > 0 && $0 + 1 < w.count ? w[$0 + 1] : nil }
            }
            switch w[0] {
            case "glucose":
                glucose = Double(w[1]) ?? 0
                moving = after("moving").flatMap(Double.init)
                movingFrom = t
                rate = after("rate").flatMap(Double.init)
                age = after("age").flatMap(Int.init) ?? 0
                if nextReading == nil { nextReading = t }
            case "readings": every = Int(w[2]) ?? 1
            case "sensor":
                switch w[1] {
                case "ended":
                    sensorOn = false
                    sensorNow = SensorEndNow(end: Int64(t), start: Int64(t) - 15 * 86400)
                    both(
                        .sensor(
                            SensorWindow(start: clock - 15 * 86400, end: clock, warmupEnd: clock - 15 * 86400 + 3600)))
                case "started":
                    sensorOn = false
                    sensorNow = SensorEndNow(end: Int64(t) + 15 * 86400, start: Int64(t))
                    both(.sensor(SensorWindow(start: clock, end: clock + 15 * 86400, warmupEnd: clock + 3600)))
                // SPEC §10: the wearer's phone (or the source) says now that the sensor has ended
                case "said": sensorNow?.endedAt = Int64(t)
                case "warming":
                    // MiniMed Mobile's message, which only the wearer's Android phone reads: a warm-up without its end
                    sensorOn = false
                    sensorNow = nil
                    both(.sensor(SensorWindow(start: clock, end: .distantFuture, warmupEnd: clock + 2 * 3600)))
                default:
                    sensorOn = w[1] == "on"
                    if sensorOn { nextReading = t }
                }
            // `same number <min>|off`: the source still shows the last number, believed for that long (SPEC §1); `still
            // shown`: the same, and it can't be a steady glucose; `held still`: the newest one of unknown age. A follower with
            // its own rules hears it from the wearer's status
            case "same", "still",
                "held" where w.count > 1 && w[1] == "still":
                let which: [String: (String, ShownNumber)] = [
                    "same": ("number", .steady), "still": ("shown", .old), "held": ("still", .held),
                ]
                guard w.count > 2, let (word, shown) = which[w[0]], w[1] == word else {
                    throw ScenarioError.bad("unknown event: \(ev)")
                }
                if sc.ended { noteSensor(t) }
                let length = w[2] == "off" ? nil : try minutes(w, 2).map { TimeInterval($0 * 60) }
                both(.sameNumber(until: length.map { clock.addingTimeInterval($0) }, shown: shown))
                followerOwn(.sameNumber(until: length.map { real.addingTimeInterval($0) }, shown: shown))
            // `held <mg/dL> [age <min>]`: the source shows this number, posted then, of unknown age (SPEC §1)
            case "held":
                guard w.count > 1, let v = Double(w[1]), w.count == 2 || w[2] == "age" else {
                    throw ScenarioError.bad("unknown event: \(ev)")
                }
                let posted = clock.addingTimeInterval(-TimeInterval((after("age").flatMap(Int.init) ?? 0) * 60))
                // the phone tells followers with their own rules of every possible low, whatever its own rules say (SPEC §4)
                if sc.own, v < 120, clock.timeIntervalSince(posted) <= AlertEngine.freshness {
                    followerOwn(.held(GlucoseSample(at: posted.addingTimeInterval(-offset), mgdl: v)))
                }
                both(.held(GlucoseSample(at: posted, mgdl: v)))
            case "source":
                guard w.count > 1, w[1] == "started" else { throw ScenarioError.bad("unknown event: \(ev)") }
                both(.source(since: clock))
            case "import":
                // the Mac imports nothing: the wearer's rules never get it, a follower as the wearer's phone sends it
                guard w.count == 4, let mgdl = Double(w[1]), w[2] == "age", let old = Int(w[3]) else {
                    throw ScenarioError.bad("unknown event: \(ev)")
                }
                imports.append((t - old * 60, mgdl))
            case "clock":
                guard w.count > 2, ["back", "forward"].contains(w[1]), let m = try minutes(w, 2) else {
                    throw ScenarioError.bad("unknown event: \(ev)")
                }
                let back = TimeInterval(w[1] == "back" ? m * 60 : -m * 60)
                offset -= back
                clock = real.addingTimeInterval(offset)
                watch.shiftBack(back)
                both(.tick)  // the system's clock-change notice (the app ticks the alerts)
            case "carbs", "insulin":
                treatments.append((w[0] == "carbs" ? .carbs : .rapidInsulin, clock, false))
                both(.treatments(live()))
            case "pump" where w.count > 1 && ["on", "stops", "late", "none"].contains(w[1]):
                pumpSaid = true
                switch w[1] {
                case "on":
                    pumpFlow = true
                    pumpLate = 0
                case "late":
                    guard w.count > 2, let m = Int64(w[2]) else { throw ScenarioError.bad("unknown event: \(ev)") }
                    pumpFlow = true
                    pumpLate = m
                case "stops":
                    pumpFlow = false
                    nextPumpEvent = nil
                default:
                    pumpFlow = false
                    pumpGone = true
                }
                if pumpFlow || pumpGone { pumpSend(t) }
            // the wearer's pump raises or clears an alarm (SPEC §8): sent at once while its events flow
            case "alarm":
                guard w.count > 1, let kind = AlarmKind(rawValue: w[1]) else {
                    throw ScenarioError.bad("unknown pump alarm: \(ev)")
                }
                if w.count > 2 && w[2] == "cleared" {
                    guard let i = pumpAlarms.lastIndex(where: { $0.kind == kind && $0.cleared == nil }) else {
                        throw ScenarioError.bad("no open alarm to clear: \(ev)")
                    }
                    pumpAlarms[i].cleared = Int64(t)
                } else {
                    let ago = w.count > 3 && w[2] == "started" ? Int64(w[3]) ?? 0 : 0
                    pumpAlarms.append(PumpAlarm(kind: kind, code: kind.rawValue, t: Int64(t) - ago * 60))
                }
                if !pumpSaid {
                    pumpSaid = true
                    pumpFlow = true
                }
                if pumpFlow { pumpSend(t) }
            case "pump":
                // `pump <u> <source> [<field>=<value>…]`: an insulin record from a pump or a loop through the
                // automatic-dose guard: a bolus she gave is logged as rapid insulin, an automatic dose never reaches
                // the treatment log (SPEC §2 "Automatic doses")
                guard w.count > 2 else { throw ScenarioError.bad("unknown event: \(ev)") }
                var fields: [String: String] = [:]
                for f in w.dropFirst(3) {
                    let kv = f.split(separator: "=", maxSplits: 1).map(String.init)
                    fields[kv[0]] = kv.count > 1 ? kv[1].replacingOccurrences(of: "_", with: " ") : ""
                }
                if !AutomaticDose.of(source: w[2], fields: fields) {
                    treatments.append((.rapidInsulin, clock, false))
                    both(.treatments(live()))
                }
            case "delete":
                let k: TreatmentKind = w[1] == "carbs" ? .carbs : .rapidInsulin
                if let i = treatments.lastIndex(where: { $0.kind == k && !$0.deleted }) { treatments[i].deleted = true }
                both(.treatments(live()))
            case "mute":
                if w[1] == "all" {
                    wearerDo(.muteAll(until: try allEnd(w, 2, from: clock)), answer: true)
                } else {
                    let m = try minutes(w, 2) ?? s.notificationActions.muteMin
                    let sd = try side(w[1])
                    wearerDo(.mute(sd, minutes: m), answer: sd == .low)
                }
            case "relax": wearerDo(.remindLess(try side(w[1])), answer: try side(w[1]) == .low)
            case "unmute":
                if w[1] == "all" {
                    wearerDo(.unmuteAll, answer: true)
                } else {
                    wearerDo(.unmute(try side(w[1])), answer: try side(w[1]) == .low)
                }
            case "unrelax": wearerDo(.remindAsUsual(try side(w[1])), answer: try side(w[1]) == .low)
            // the wearer's phone locks or unlocks; the person swipes its alert away (SPEC §1 "On the wrist")
            case "lock", "unlock": wearerWrist.lock(w[0] == "lock")
            case "swipe" where w.count > 1 && w[1] == "check": highCheck.seen()
            case "swipe":
                guard w.count > 1, let k = AlertKind(rawValue: w[1]) else {
                    throw ScenarioError.bad("unknown event: \(ev)")
                }
                wearerWrist.swipe(k)
            // the wearer taps, swipes or opens the alert: an answer on the wearer's phone (#39)
            case "ack": share([], answer: try side(w[1]) == .low)
            case "follower":
                switch (w[1], w.count > 2 ? w[2] : "") {
                // the follower's pump alerts (SPEC §8), also without `mirror`
                case ("restart", _):
                    let data = try JSONEncoder().encode(pumpAlerts.snapshot)
                    pumpAlerts = PumpAlerts(try JSONDecoder().decode(PumpAlerts.State.self, from: data))
                    for e in pumpAlerts.resume() { record("follower resume \(e.kind.rawValue)") }
                    sensorEnded = SensorEndedNotice(sensorEnded.state)
                    sensorNow?.sourceStart = Int64(t)
                    if sc.ended { endedSaw(sensorEnded.resume()) }
                case ("swipe", "sensor_ended"): sensorEnded.seen()
                case ("swipe", let k) where PumpAlertKind(rawValue: k) != nil:
                    pumpAlerts.seen(PumpAlertKind(rawValue: k)!)
                case ("lock", _), ("unlock", _): followerWrist.lock(w[1] == "lock")
                case ("swipe", let k):
                    guard let kind = AlertKind(rawValue: k) else { throw ScenarioError.bad("unknown event: \(ev)") }
                    followerWrist.swipe(kind)
                // a follower with its own rules: the wearer's actions, on its own engine
                case ("mute", "all") where sc.own:
                    followerOwn(.muteAll(until: try allEnd(w, 3, from: real)))
                case ("mute", let k) where sc.own:
                    followerOwn(.mute(try side(k), minutes: try minutes(w, 3) ?? s.notificationActions.muteMin))
                case ("relax", let k) where sc.own: followerOwn(.remindLess(try side(k)))
                case ("unmute", "all") where sc.own: followerOwn(.unmuteAll)
                case ("unmute", let k) where sc.own: followerOwn(.unmute(try side(k)))
                case ("unrelax", let k) where sc.own: followerOwn(.remindAsUsual(try side(k)))
                case ("mute", "all"):
                    pumpMuteAll = epoch(try allEnd(w, 3, from: real))
                    pumpEvaluate(t)
                    for g in follower.muteAll(until: try allEnd(w, 3, from: real)) {
                        followerWrist.gone(group: g)
                        record("follower clear \(newestKind(g)?.rawValue ?? g.rawValue)")
                    }
                case ("mute", let k):
                    let sd = try side(k)
                    let m = try minutes(w, 3) ?? s.notificationActions.muteMin
                    if follower.mute(sd, until: real.addingTimeInterval(TimeInterval(m * 60))) {
                        followerWrist.gone(side: sd)
                        record("follower clear \(k)")
                    }
                case ("relax", let k): follower.remindLess(try side(k), relaxMin: s.notificationActions.relaxMin)
                case ("unmute", "all"):
                    pumpMuteAll = 0
                    pumpEvaluate(t)
                    for id in follower.unmuteAll(at: real) { followerShow(id) }
                case ("unmute", let k): followerShow(follower.unmute(try side(k), at: real))
                case ("unrelax", let k): followerShow(follower.remindAsUsual(try side(k), at: real))
                default: throw ScenarioError.bad("unknown event: \(ev)")
                }
            case "set" where w.count > 2 && w[1] == "day":
                guard let n = Double(w[2]) else { throw ScenarioError.bad("unknown event: \(ev)") }
                pumpSet = PumpSetNow(start: clock.addingTimeInterval(-n * 86400))
            case "set" where w.count > 1 && w[1] == "changed": pumpSet = PumpSetNow(start: clock)
            case "set" where w.count > 1 && w[1] == "unknown": pumpSet = PumpSetNow(start: nil)
            case "set":
                for kv in w.dropFirst() where try !setTrend(kv) { try applySetting(&s, kv) }
                followerOwn(.settings(try ownSettings()))
                both(.settings(s))
                pumpEvaluate(t)
            case "restart":
                let (restarted, resumed) = AlertEngine.restore(
                    AlertEngine.Snapshot.decode(wearer.snapshot.encoded()), context: wearer.context, at: clock)
                wearer = restarted
                wearerEffects(resumed)
                let saved = try JSONDecoder().decode(
                    HighCheck.State.self, from: try JSONEncoder().encode(highCheck.state))
                highCheck = HighCheck(saved)
                highSaw(highCheck.resume())
                // the followers' alerts stay as they are
                shared =
                    AlertEngine.restore(
                        AlertEngine.Snapshot.decode(shared.snapshot.encoded()), context: shared.context, at: clock
                    ).0
            default: throw ScenarioError.bad("unknown event: \(ev)")
            }
        }
        if let p = nextPumpEvent, p <= t {
            pumpSend(t)
        } else if let c = pumpAlerts.nextCheckAt(muteAllUntil: pumpMuteAll, now: Int64(t) - 1), c <= Int64(t) {
            pumpEvaluate(t)
        }
        if sensorOn, let r = nextReading, r <= t {
            // stamped by the wearer's clock; the follower gets it with the wearer's own time
            // ⌊mg/dL + moving × minutes since + 0.5⌋ (SPEC §7)
            let mgdl = moving.map { (glucose + $0 * Double(t - movingFrom) / 60 + 0.5).rounded(.down) } ?? glucose
            let stamp = clock.addingTimeInterval(TimeInterval(-age * 60))
            delivered.append(Reading(t: stamp, mgdl: Int(mgdl), sensorRate: rate))
            // a choice of the person's own is *Same as…* off with it; `trend=pump` and nothing chosen: the pump's arrow
            let same: TrendSame = trend == nil ? .auto : trend == .pump ? .on : .off
            let own = trend.flatMap { $0 == .pump ? nil : $0 } ?? .ownStandard
            let annotated = TrendRate.annotate(delivered, same.use(own, pump: pump)).last { $0.t == stamp }
            let tr = annotated?.trend
            let rd = GlucoseSample(at: stamp, mgdl: mgdl, rate: tr?.rate, band: tr?.band, held: tr?.held)
            both(.reading(rd))
            highCheck.reading(rd)
            var fr = rd
            fr.at = rd.at.addingTimeInterval(-offset)
            followerReading(fr)
            followerOwn(.reading(fr))
            ownNewest = max(ownNewest, t - age * 60)
            newestRead = Int64(ownNewest)
            nextReading = t + every * 60
        } else if let tm = timer, tm <= t {
            both(.tick)
            followerReading(wearer.context.latest)
            followerOwn(.tick)
        } else if sc.mirror, let ft = followerTimer, ft <= t {
            followerReading(wearer.context.latest)
            followerOwn(.tick)
        }
        let due = imports.filter { $0.t <= ownNewest || t - $0.t >= importedHold }.sorted { $0.t < $1.t }
        imports.removeAll { $0.t <= ownNewest || t - $0.t >= importedHold }
        for i in due {
            let r = GlucoseSample(at: Date(timeIntervalSince1970: TimeInterval(i.t)), mgdl: i.mgdl)
            followerReading(r)
            followerOwn(.reading(r))
        }
        followerExpire()
        highEvaluate()
        // until when the device's own rules know that the app still shows the number (SPEC §10)
        let shows = sc.own ? ownRules.shownUntil(at: real) : wearer.shownUntil(at: clock)?.addingTimeInterval(-offset)
        sensorNow?.shownUntil = shows.map { Int64($0.timeIntervalSince1970) }
        if sc.ended {
            noteSensor(t)
            endedSaw(
                sensorEnded.evaluate(
                    sensorNow, latest: newestRead, on: s.on && s.sensorEnded, muteAllUntil: pumpMuteAll, now: Int64(t),
                    quietUntil: s.noDataOffUntil(real, in: utc)))
            // SPEC §1 "A disproved end": the follower's own rules hear of it from its *Sensor ended*, as the apps' do
            let now = sensorEnded.disproves(sensorNow, latest: newestRead)
            if sc.own, now != disproved, var w = wearer.context.sensor {
                w.disproved = now
                followerOwn(.sensor(w))
            }
            disproved = now
        }
        tellWrist()
        func onScenarioTime(_ d: Date?) -> Int? { d.map { Int(($0.timeIntervalSince1970 - offset).rounded(.up)) } }
        timer = onScenarioTime(
            [
                wearer.nextCheck(after: clock), sc.mirror && !sc.own ? shared.nextCheck(after: clock) : nil,
                sc.mirror ? watch.due(s.escalation).flatMap { $0 > clock ? $0 : nil } : nil,
            ]
            .compactMap { $0 }.min())
        let followerNext = sc.own ? ownRules.nextCheck(after: real) : follower.nextCheck(after: real)
        followerTimer = sc.mirror ? followerNext.map { Int($0.timeIntervalSince1970.rounded(.up)) } : nil
        guard
            let next = [
                byTime.keys.filter({ $0 > t }).min(), sensorOn ? nextReading : nil, timer, followerTimer, nextPumpEvent,
                pumpAlerts.nextCheckAt(muteAllUntil: pumpMuteAll, now: Int64(t)).map { Int($0) },
                imports.map { $0.t + importedHold }.min(),
                sc.ended
                    ? sensorEnded.nextCheckAt(
                        sensorNow, latest: newestRead, muteAllUntil: pumpMuteAll, now: Int64(t),
                        quietUntil: s.noDataOffUntil(real, in: utc)
                    )
                    .map { Int($0) } : nil,
            ]
            .compactMap({ $0 }).filter({ $0 > t }).min()
        else {
            break
        }
        t = next
    }
    // the wearer's and the follower's actions are compared apart (their order within a minute is free)
    func split(_ l: [String]) -> [String] {
        l.filter { !$0.hasPrefix("follower ") } + l.filter { $0.hasPrefix("follower ") }
    }
    let expected = Dictionary(sc.lines.map { ($0.minute, $0.expect) }, uniquingKeysWith: { a, _ in a })
    return (0...sc.end).compactMap { m in
        let want = split(expected[m] ?? [])
        let have = split(got[m] ?? [])
        func show(_ l: [String]) -> String { l.isEmpty ? "[nothing]" : "[\(l.joined(separator: ", "))]" }
        return want == have ? nil : "minute \(m): expected \(show(want)), got \(show(have))"
    }
}

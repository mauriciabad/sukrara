// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

/// Runs `sc` over the rules alone (`RulesDevice`).
@MainActor public func runScenario(_ sc: Scenario) async throws -> [String] {
    try await runScenario(sc) { RulesDevice($0, $1, at: $2) }
}

/// Runs `sc` (driver: SPEC §7) on the devices `device` makes (the wearer's, and one that follows her) and returns one line per
/// minute that differs; empty when everything matches. What the wearer's phone publishes to a follower is the same whatever
/// the devices are: the rules a second time, over everything but her notification actions (SPEC §2).
@MainActor public func runScenario(
    _ sc: Scenario, device: @MainActor (ScenarioRole, AlertSettings, Date) throws -> any ScenarioDevice
) async throws -> [String] {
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
    for kv in sc.settings where try !setTrend(kv) { try applySetting(&s, kv) }
    // the scenario's time (the monotonic clock); the wearer's own clock is `clock`, moved by `clock back|forward`, and the
    // follower's `followerClock`, by `follower clock back|forward`
    var clock = Date(timeIntervalSince1970: TimeInterval(t0))
    var real = clock
    var offset: TimeInterval = 0
    var followerOffset: TimeInterval = 0
    var followerClock: Date { real.addingTimeInterval(followerOffset) }
    var mono: TimeInterval { real.timeIntervalSince1970 }
    var treatments: [(kind: TreatmentKind, at: Date, deleted: Bool)] = []
    var got: [Int: [String]] = [:]

    /// The scenarios' own words for a firing ("Low glucose · eat more", "No glucose data"), as Android's driver writes
    /// them: the timelines name alerts in words of their own, apart from the notification's copy (copy.json).
    func label(_ kind: AlertKind, _ treated: Int) -> String {
        let base = kind.group == .level ? "\(kind.title) glucose" : (kind == .noData ? "No glucose data" : kind.title)
        guard treated > 0, kind.group == .level else { return base }
        if kind.isLowSide { return base + (treated == 1 ? " · eat more" : " · eat more again") }
        return base + (treated == 1 ? " · still high after insulin" : " · still high after more insulin")
    }
    func record(_ what: String) { got[Int(real.timeIntervalSince1970) / 60 - t0 / 60, default: []].append(what) }
    func live() -> [AlertTreatment] {
        treatments.filter { !$0.deleted }.map { AlertTreatment(kind: $0.kind, at: $0.at) }
    }

    // the firings shown without sound (per device): without `shows` neither they nor their clears are compared
    var silent: Set<String> = []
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
    /// Notes what a device's person noticed, in the timelines' words.
    func note(_ saw: [ScenarioSaw], _ prefix: String) {
        for e in saw {
            // SPEC §7: a mirroring follower's own no data isn't run
            if !prefix.isEmpty {
                switch e {
                case .rang(.noData, _, _, _, _), .shown(.noData, _, _), .resumed(.noData, _), .gone(.noData, _),
                    .back(.noData):
                    if !sc.own { continue }
                // `mirror own`: a `follower restart` leaves its own rules as they are
                case .resumed: if sc.own { continue }
                default: break
                }
            }
            wristOf[prefix]!.saw(e)
            switch e {
            case .rang(let kind, _, let treated, let escalated, let how):
                let sounds = !sc.sound || !prefix.isEmpty || how == .notification
                record(
                    prefix + label(kind, treated) + (escalated ? " · no response" : "")
                        + (sounds ? "" : how == .silent ? " (silent)" : " (alarm)"))
            case .shown(let kind, let id, let treated):
                silent.insert(prefix + id)
                if sc.shows { record(prefix + "show " + label(kind, treated)) }
            case .resumed(let kind, let id):
                if sc.shows || !silent.contains(prefix + id) { record(prefix + "resume \(kind.rawValue)") }
            case .gone(let kind, let id):
                if sc.shows || !silent.contains(prefix + id) { record(prefix + "clear \(kind.rawValue)") }
            case .back(let side): record(prefix + "back \(side.rawValue)")
            case .answered(let kind): record(prefix + "answered \(kind.rawValue)")
            case .asked(let quiet): record(prefix + "Set check" + (sc.sound && quiet ? " (silent)" : ""))
            case .pumpShown(let words): if sc.shows { record(prefix + "show " + words) }
            case .says(let words): record(prefix + words)
            case .wrong(let what): record(prefix + "WRONG: " + what)
            }
        }
    }

    let wearer = try device(.wearer, s, clock)
    // also without `mirror`: whoever follows her hears of her pump and her sensor's end (SPEC §8, §10)
    let follower = try device(sc.own ? .ownRules : .mirroring, s, real)
    // `closed`: her app has no process until `restart`, so it hears nothing and nobody hears of it
    var closed = false
    func wearerHears(_ input: ScenarioInput) async throws {
        if closed { return }
        note(try await wearer.hear(input, now: clock, monotonic: mono), "")
    }
    // `follower offline|online`: nothing of the wearer's comes; `follower asleep|awake`: nor does it wake for anything
    var offline = false
    var asleep = false
    // `follower alerts off|on`: its own switch, beside the wearer's
    var followerOn = true
    func followerHears(_ input: ScenarioInput) async throws {
        if asleep || (offline && input.isHers) { return }
        note(try await follower.hear(input, now: followerClock, monotonic: mono), "follower ")
    }

    // the wearer's phone as its followers hear it: its run without her notification actions, with its escalation of an
    // unanswered very low (#39)
    var shared = AlertEngine(context: AlertContext(settings: s, timeZone: utc))
    var watch = EscalationWatch()
    func share(_ effects: [AlertEffect], answer: Bool) async throws {
        guard sc.mirror, !sc.own else { return }
        for event in watch.step(
            shared: effects, answer: answer, newest: shared.showing(.level), settings: s.escalation, at: clock)
        {
            try await followerHears(.wearer(event))
        }
    }
    /// An action on the wearer's phone (never shared): `answer` = it answers a very low there.
    func wearerDoes(_ input: ScenarioInput, answer: Bool = false) async throws {
        try await wearerHears(input)
        try await share([], answer: answer)
    }
    /// What the wearer's device and the rules it shares both hear (`rules`); a follower's own rules get the sensor and the
    /// treatments as the wearer's phone sends them.
    func both(_ input: ScenarioInput, _ rules: AlertInput) async throws {
        if closed { return }
        try await wearerHears(input)
        guard sc.mirror else { return }
        switch input {
        case .sensor, .treatments: try await followerHears(input)
        default: break
        }
        let effects = shared.handle(rules, at: clock, monotonic: mono)
        var answer = false
        if case .treatments = rules { answer = watch.answeredBy(shared.doses) }
        try await share(effects, answer: answer)
    }
    // SPEC §1 "Imported readings": what Import history brought back on the wearer's phone that it hasn't sent yet, and the
    // time of the source's own newest reading
    let importedHold = 5 * 3600
    var imports: [(t: Int, mgdl: Int)] = []
    var ownNewest = 0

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
    func kind(_ name: String) throws -> AlertKind {
        guard let k = AlertKind(rawValue: name) else { throw ScenarioError.bad("unknown kind \(name)") }
        return k
    }
    func side(_ name: String) throws -> AlertSide { try kind(name).side }
    func clockChange(_ w: [String], _ from: Int, _ ev: String) throws -> TimeInterval {
        guard w.count > from + 1, ["back", "forward"].contains(w[from]), let m = try minutes(w, from + 1) else {
            throw ScenarioError.bad("unknown event: \(ev)")
        }
        return TimeInterval(w[from] == "back" ? -m * 60 : m * 60)
    }

    /// `s` on the follower's device.
    func mine(_ s: AlertSettings) -> AlertSettings {
        var mine = s
        mine.on = s.on && followerOn
        return mine
    }

    /// "+02:00", "-01:30"
    func zoneOffset(_ text: String) -> TimeZone? {
        guard let sign = text.first, "+-".contains(sign), let m = Scenario.clockMinutes(String(text.dropFirst())) else {
            return nil
        }
        return TimeZone(secondsFromGMT: (sign == "-" ? -m : m) * 60)
    }

    // SPEC §8: the wearer's pump (its alarms, whether its events flow and how late), for every follower
    let pumpEveryS: Int64 = 60
    var pumpAlarms: [PumpAlarm] = []
    var pumpFlow = false
    var pumpSaid = false
    var pumpGone = false
    var pumpLate: Int64 = 0
    var nextPumpEvent: Int?
    /// The wearer's pump event reaching the follower now: the alarms the pump had at its `t`.
    func pumpSend(_ t: Int) async throws {
        let at = Int64(t) - pumpLate * 60
        let open = pumpAlarms.filter { $0.t <= at && ($0.cleared ?? Int64.max) > at }.map {
            var a = $0
            a.cleared = nil
            return a
        }
        try await followerHears(
            .pumpAlarms(
                pumpGone
                    ? .noPump
                    : PumpAlarmsNow(t: at, staleS: PumpFresh.staleAfterS(everyS: pumpEveryS, delayS: 0), open: open)))
        nextPumpEvent = pumpFlow && !pumpGone ? t + Int(pumpEveryS) : nil
    }
    // SPEC §10 (`ended`): what the follower's source says of the sensor's end
    var sensorNow: SensorEndNow?
    var sensorSaid: SensorEndNow?
    if sc.ended { try await followerHears(.sensorEnd(nil)) }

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
                var window: SensorWindow?
                switch w[1] {
                case "ended":
                    sensorNow = SensorEndNow(end: Int64(t), start: Int64(t) - 15 * 86400)
                    window = SensorWindow(start: clock - 15 * 86400, end: clock, warmupEnd: clock - 15 * 86400 + 3600)
                case "started":
                    sensorNow = SensorEndNow(end: Int64(t) + 15 * 86400, start: Int64(t))
                    window = SensorWindow(start: clock, end: clock + 15 * 86400, warmupEnd: clock + 3600)
                // SPEC §10: the wearer's phone (or the source) says now that the sensor has ended
                case "said": sensorNow?.endedAt = Int64(t)
                // SPEC §1 "The same source started anew by hand": the wearer's phone reads the sensor, no follower's does
                case "scanned": try await both(.sensorScanned, .sourceAnew)
                case "warming":
                    // MiniMed Mobile's message, which only the wearer's Android phone reads: a warm-up without its end
                    sensorNow = nil
                    window = SensorWindow(start: clock, end: .distantFuture, warmupEnd: clock + 2 * 3600)
                default:
                    sensorOn = w[1] == "on"
                    if sensorOn { nextReading = t }
                }
                if let window {
                    sensorOn = false
                    try await both(.sensor(window), .sensor(window))
                }
            case "source":
                guard w.count > 1, w[1] == "started" else { throw ScenarioError.bad("unknown event: \(ev)") }
                try await both(.sourceStarted, .source(since: clock))
            case "import":
                // the Mac imports nothing: the wearer's rules never get it, a follower as the wearer's phone sends it
                guard w.count == 4, let mgdl = Int(w[1]), w[2] == "age", let old = Int(w[3]) else {
                    throw ScenarioError.bad("unknown event: \(ev)")
                }
                imports.append((t - old * 60, mgdl))
            case "clock":
                let by = try clockChange(w, 1, ev)
                offset += by
                clock = real.addingTimeInterval(offset)
                watch.shiftBack(-by)
                try await both(.clockChanged, .tick)  // the system's clock-change notice (the app ticks the alerts)
            case "zone":
                guard w.count == 2, let zone = zoneOffset(w[1]) else { throw ScenarioError.bad("unknown event: \(ev)") }
                shared.timeZone = zone
                try await both(.zoneChanged(zone), .tick)
            case "carbs", "insulin":
                treatments.append((w[0] == "carbs" ? .carbs : .rapidInsulin, clock, false))
                try await both(.treatments(live()), .treatments(live()))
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
                if pumpFlow || pumpGone { try await pumpSend(t) }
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
                if pumpFlow { try await pumpSend(t) }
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
                    try await both(.treatments(live()), .treatments(live()))
                }
            case "delete":
                let k: TreatmentKind = w[1] == "carbs" ? .carbs : .rapidInsulin
                if let i = treatments.lastIndex(where: { $0.kind == k && !$0.deleted }) { treatments[i].deleted = true }
                try await both(.treatments(live()), .treatments(live()))
            case "mute":
                if w[1] == "all" {
                    try await wearerDoes(.muteAll(until: try allEnd(w, 2, from: clock)), answer: true)
                } else {
                    let m = try minutes(w, 2) ?? s.notificationActions.muteMin
                    let sd = try side(w[1])
                    try await wearerDoes(.mute(sd, minutes: m), answer: sd == .low)
                }
            case "relax": try await wearerDoes(.remindLess(try side(w[1])), answer: try side(w[1]) == .low)
            case "unmute":
                if w[1] == "all" {
                    try await wearerDoes(.unmuteAll, answer: true)
                } else {
                    try await wearerDoes(.unmute(try side(w[1])), answer: try side(w[1]) == .low)
                }
            case "unrelax": try await wearerDoes(.remindAsUsual(try side(w[1])), answer: try side(w[1]) == .low)
            // the wearer's phone locks or unlocks; the person swipes its alert away (SPEC §1 "On the wrist")
            case "lock", "unlock": wearerWrist.lock(w[0] == "lock")
            case "swipe" where w.count > 1 && w[1] == "check": try await wearerHears(.swiped(.setCheck))
            case "swipe":
                guard w.count > 1 else { throw ScenarioError.bad("unknown event: \(ev)") }
                wearerWrist.swipe(try kind(w[1]))
                try await wearerHears(.swiped(.alert(try kind(w[1]))))
            // the wearer taps, swipes or opens the alert: an answer on the wearer's phone (#39)
            case "ack": try await share([], answer: try side(w[1]) == .low)
            case "follower":
                switch (w[1], w.count > 2 ? w[2] : "") {
                // the follower's pump alerts (SPEC §8) and *Sensor ended* (§10), also without `mirror`
                case ("restart", _):
                    sensorNow?.sourceStart = Int64(t)
                    try await followerHears(.restart)
                case ("offline", _), ("online", _):
                    offline = w[1] == "offline"
                    if sc.mirror { try await followerHears(.treatments(live())) }  // the log comes whole
                case ("asleep", _), ("awake", _):
                    asleep = w[1] == "asleep"
                    try await followerHears(.tick)
                    if sc.mirror { try await followerHears(.treatments(live())) }
                case ("alerts", let on) where ["on", "off"].contains(on):
                    followerOn = on == "on"
                    try await followerHears(.settings(mine(s)))
                case ("clock", _):
                    followerOffset += try clockChange(w, 2, ev)
                    try await followerHears(.clockChanged)
                case ("swipe", "sensor_ended"): try await followerHears(.swiped(.sensorEnded))
                case ("swipe", let k) where PumpAlertKind(rawValue: k) != nil:
                    try await followerHears(.swiped(.pump(PumpAlertKind(rawValue: k)!)))
                case ("lock", _), ("unlock", _): followerWrist.lock(w[1] == "lock")
                case ("swipe", let k):
                    followerWrist.swipe(try kind(k))
                    try await followerHears(.swiped(.alert(try kind(k))))
                case ("mute", "all"): try await followerHears(.muteAll(until: try allEnd(w, 3, from: followerClock)))
                case ("mute", let k):
                    try await followerHears(
                        .mute(try side(k), minutes: try minutes(w, 3) ?? s.notificationActions.muteMin))
                case ("relax", let k): try await followerHears(.remindLess(try side(k)))
                case ("unmute", "all"): try await followerHears(.unmuteAll)
                case ("unmute", let k): try await followerHears(.unmute(try side(k)))
                case ("unrelax", let k): try await followerHears(.remindAsUsual(try side(k)))
                default: throw ScenarioError.bad("unknown event: \(ev)")
                }
            case "set" where w.count > 2 && w[1] == "day":
                guard let n = Double(w[2]) else { throw ScenarioError.bad("unknown event: \(ev)") }
                try await wearerHears(.pumpSet(PumpSetNow(start: clock.addingTimeInterval(-n * 86400))))
            case "set" where w.count > 1 && w[1] == "changed": try await wearerHears(.pumpSet(PumpSetNow(start: clock)))
            case "set" where w.count > 1 && w[1] == "unknown": try await wearerHears(.pumpSet(PumpSetNow(start: nil)))
            case "set":
                for kv in w.dropFirst() where try !setTrend(kv) { try applySetting(&s, kv) }
                try await followerHears(.settings(mine(s)))
                try await both(.settings(s), .settings(s))
            case "closed":
                try await wearerHears(.closed)
                closed = true
            case "restart":
                closed = false
                try await wearerHears(.restart)
                // the followers' alerts stay as they are, but for what is over
                let (restarted, effects) = AlertEngine.restore(
                    AlertEngine.Snapshot.decode(shared.snapshot.encoded()), context: shared.context, at: clock)
                shared = restarted
                try await share(effects, answer: false)
            default: throw ScenarioError.bad("unknown event: \(ev)")
            }
        }
        if let p = nextPumpEvent, p <= t { try await pumpSend(t) }
        if closed, sensorOn, let r = nextReading, r <= t {
            nextReading = t + every * 60  // nobody heard it
        } else if sensorOn, let r = nextReading, r <= t {
            // stamped by the wearer's clock; the follower gets it with the wearer's own time
            // ⌊mg/dL + moving × minutes since + 0.5⌋ (SPEC §7)
            let mgdl = moving.map { (glucose + $0 * Double(t - movingFrom) / 60 + 0.5).rounded(.down) } ?? glucose
            let stamp = clock.addingTimeInterval(TimeInterval(-age * 60))
            delivered.append(Reading(t: stamp, mgdl: Int(mgdl), sensorRate: rate))
            // a trend looks back some minutes: over a whole day of readings, once more for each, a timeline would take seconds
            if delivered.count > 120 { delivered.removeFirst() }
            // a choice of the person's own is *Same as…* off with it; `trend=pump` and nothing chosen: the pump's arrow
            let same: TrendSame = trend == nil ? .auto : trend == .pump ? .on : .off
            let own = trend.flatMap { $0 == .pump ? nil : $0 } ?? .ownStandard
            guard var reading = TrendRate.annotate(delivered, same.use(own, pump: pump)).last(where: { $0.t == stamp })
            else { throw ScenarioError.bad("no reading at \(stamp)") }
            try await both(.reading(reading), .reading(GlucoseSample(reading)))
            if sc.mirror || sc.ended {
                reading.t.addTimeInterval(-offset)
                try await followerHears(.reading(reading))
            }
            ownNewest = max(ownNewest, t - age * 60)
            nextReading = t + every * 60
        } else if let tm = timer, tm <= t {
            try await both(.tick, .tick)
            try await followerHears(.tick)
        } else if let ft = followerTimer, ft <= t {
            try await followerHears(.tick)
        }
        let due = imports.filter { $0.t <= ownNewest || t - $0.t >= importedHold }.sorted { $0.t < $1.t }
        imports.removeAll { $0.t <= ownNewest || t - $0.t >= importedHold }
        if sc.mirror {
            for i in due {
                try await followerHears(
                    .reading(Reading(t: Date(timeIntervalSince1970: TimeInterval(i.t)), mgdl: i.mgdl)))
            }
        }
        if sc.ended, sensorNow != sensorSaid {
            try await followerHears(.sensorEnd(sensorNow))
            sensorSaid = sensorNow
        }
        note(
            closed
                ? wearer.settleClosed(now: clock, monotonic: mono)
                : try await wearer.settle(now: clock, monotonic: mono),
            "")
        if !asleep { note(try await follower.settle(now: followerClock, monotonic: mono), "follower ") }
        tellWrist()
        func onScenarioTime(_ d: Date?, _ offset: TimeInterval) -> Int? {
            d.map { Int(($0.timeIntervalSince1970 - offset).rounded(.up)) }
        }
        timer =
            closed
            ? onScenarioTime(wearer.nextClosed(after: clock), offset)
            : onScenarioTime(
                [
                    wearer.nextCheck(after: clock), sc.mirror && !sc.own ? shared.nextCheck(after: clock) : nil,
                    sc.mirror ? watch.due(s.escalation).flatMap { $0 > clock ? $0 : nil } : nil,
                ]
                .compactMap { $0 }.min(), offset)
        followerTimer = onScenarioTime(follower.nextCheck(after: followerClock), followerOffset)
        guard
            let next = [
                byTime.keys.filter({ $0 > t }).min(), sensorOn ? nextReading : nil, timer, followerTimer, nextPumpEvent,
                imports.map { $0.t + importedHold }.min(),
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

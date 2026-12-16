// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import Foundation
    import SukraraCore

    /// The debug builds' made-up pump (docs/54 A2; contracts/pump/synthetic.json; Android's SyntheticPump the same):
    /// nine days of the made-up day ending at now (auto basal, a hold before a low, a set change at 12:30, sport with a
    /// temp target and a pause, three meals), then the `states` asked for on top. Now is the day's 19:00, so the day's
    /// own events are always in the past. Regenerated every minute. `sukrara-snap pump` lists every state;
    /// `SUKRARA_PUMP=<states>` on a fixture run feeds the app. Never in a release build (`#if DEBUG`).
    public struct SyntheticPump: PumpSource {
        /// `pump`: a pump-run, dose-only system (a 780G-like day); `loop`: a phone-run loop that reports rates.
        public enum Kind: String, CaseIterable, Sendable {
            case pump, loop
        }

        public static let id = "synthetic"
        public static let days: Int64 = 9

        /// Every state it takes (contracts/pump/synthetic.json `states`).
        public static let states = [
            "auto", "holding", "suspend-low", "suspend-controller", "limited", "enter-bg", "manual", "off", "temp",
            "unknown",
            "less", "more", "sleep", "pause", "pause-open", "pause-over", "stopped",
            "bolus-starting", "bolus", "extended", "dual", "bolus-finished", "bolus-cancelled", "bolus-uncertain",
            "old", "lost",
            "set-new", "set-due", "set-late", "refill", "insulin-low", "insulin-floor", "battery-low", "charging",
            "controller-low", "meal-less", "meal-usual", "meal-more", "signal-lost",
        ]

        public let kind: Kind
        public let states: Set<String>
        let clock: @Sendable () -> Int64

        public init(
            kind: Kind = .pump, states: Set<String> = [],
            clock: @escaping @Sendable () -> Int64 = { Int64(Date().timeIntervalSince1970) }
        ) {
            self.kind = kind
            self.states = states
            self.clock = clock
        }

        /// `SUKRARA_PUMP=<state,state…>[@loop]`: the states and the kind; nil when a state or the kind is unknown.
        public init?(env value: String) {
            let parts = value.split(separator: "@", maxSplits: 1).map(String.init)
            let asked = Set(
                (parts.first ?? "").split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }
                    .filter { !$0.isEmpty })
            guard asked.isSubset(of: Self.states), let kind = Kind(rawValue: parts.count > 1 ? parts[1] : "pump")
            else { return nil }
            self.init(kind: kind, states: asked)
        }

        public var info: PumpSourceInfo { Self.info(kind) }

        public var updates: AsyncStream<PumpUpdate> {
            let (kind, states, clock) = (kind, states, clock)
            return AsyncStream { cont in
                let task = Task {
                    while !Task.isCancelled {
                        cont.yield(Self.day(clock(), kind: kind, states: states))
                        try? await Task.sleep(for: .seconds(60))
                    }
                    cont.finish()
                }
                cont.onTermination = { _ in task.cancel() }
            }
        }

        public static func info(_ kind: Kind) -> PumpSourceInfo {
            switch kind {
            case .pump:
                PumpSourceInfo(
                    id: id, model: "minimed_780g", algorithm: .pump,
                    caps: PumpCaps(
                        liveRate: false, separatesAutoBoluses: true, sendsIob: true, sendsMinus: false,
                        sendsMax: false, liveBolus: true),
                    rank: .pump, everyS: 300, delayS: 60)
            case .loop:
                PumpSourceInfo(
                    id: id, model: "omnipod_dash", algorithm: .phone,
                    caps: PumpCaps(
                        liveRate: true, separatesAutoBoluses: true, sendsIob: true, sendsMinus: true, sendsMax: true,
                        liveBolus: true),
                    rank: .pump, everyS: 300, delayS: 60)
            }
        }

        static let minute: Int64 = 60
        static let hour: Int64 = 3600
        static let slot = PumpRate.slotS

        static func hm(_ h: Int64, _ m: Int64 = 0) -> Int64 { h * hour + m * minute }

        /// The made-up day's glucose at `s` seconds after its midnight (the prototype's PumpDay).
        static func gl(_ s: Double) -> Double {
            let t = s / 60
            func b(_ c: Int64, _ w: Double, _ a: Double) -> Double { a * exp(-pow((t - Double(c) / 60) / w, 2)) }
            return 112 + b(hm(9, 5), 40, 82) + b(hm(9, 50), 30, 20) - b(hm(11, 30), 22, 46) + b(hm(14, 55), 45, 92)
                + b(hm(16), 30, 18) - b(hm(18, 10), 35, 14) + 3 * sin(t / 7) + 2 * sin(t / 13)
        }

        /// The share of a dose still active `m` minutes after it (`td`: its duration, `tp`: its peak).
        static func frac(_ m: Double, td: Double, tp: Double) -> Double {
            if m <= 0 { return 1 }
            if m >= td { return 0 }
            let tau = tp * (1 - tp / td) / (1 - 2 * tp / td)
            let a = 2 * tau / td
            let s = 1 / (1 - a + (1 + a) * exp(-td / tau))
            return 1 - s * (1 - a) * ((m * m / (tau * td * (1 - a)) - m / tau - 1) * exp(-m / tau) + 1)
        }

        static let meals: [(Int64, Double)] = [(hm(8, 5), 5.2), (hm(13, 55), 6.5), (hm(18, 52), 6.0)]
        static let site = hm(12, 30)
        static let siteOff = (hm(12, 26), hm(12, 34))
        static let target = (hm(16), hm(17, 45))
        static let pause = (hm(16, 40), hm(17, 15))
        static let nowOfDay = hm(19)

        /// Half up, as Android's `roundToLong`.
        static func round(_ x: Double, _ step: Double) -> Double { (x / step + 0.5).rounded(.down) * step }
        static func floorDiv(_ a: Int64, _ b: Int64) -> Int64 { Int64((Double(a) / Double(b)).rounded(.down)) }

        /// The whole update at `now`: the made-up days, then `states` on the last minutes.
        public static func day(_ now: Int64, kind: Kind, states: Set<String>) -> PumpUpdate {
            let loop = kind == .loop
            let age: Int64 = states.contains("lost") ? 2 * hour : states.contains("old") ? 12 * minute : 0
            let last = now - age
            // the day's midnight of each day k (0 = today, now = 19:00)
            let midnight0 = last - nowOfDay
            let first = PumpRate.slotOf(last - days * 86_400)
            func origin(_ t: Int64) -> Int64 { midnight0 + floorDiv(t - midnight0, 86_400) * 86_400 }
            func glucose(_ t: Int64) -> Double {
                let o = origin(t)
                let k = Double((o - midnight0) / 86_400)
                let g = gl(Double(t - o))
                if k == 0 { return g }
                let m = Double(t - o) / 60
                return 112 + (g - 112) * (1 + 0.38 * sin(k * 1.7)) + 9 * sin(k * 0.9) + 6 * sin(m / 37)
            }
            func within(_ t: Int64, _ span: (Int64, Int64)) -> Bool {
                let s = t - origin(t)
                return s >= span.0 && s < span.1
            }
            let dayStarts = (-days...0).map { midnight0 + $0 * 86_400 }
            let boluses = dayStarts.flatMap { o in meals.map { (o + $0.0, $0.1) } }.filter { $0.0 <= last }
            var doses: [AutoDose] = []
            var intervals: [DeliveryInterval] = []
            var deliveries: [(Int64, Double)] = boluses
            var lastRate = 0.0
            var t = first
            while t <= last {
                let p = glucose(t + 25 * minute)
                let off = within(t, pause) || within(t, siteOff)
                let hold = p < 100
                let inTarget = within(t, target)
                let since = boluses.filter { $0.0 <= t }.map { (t - $0.0) / minute }.min() ?? 999
                if !loop {
                    let r = off || hold ? 0 : min(0.9, max(0.3, 0.45 + (p - 120) * 0.006)) * (inTarget ? 0.6 : 1)
                    let u = round(r / 12, 0.025)
                    if u > 0 { doses.append(AutoDose(t: t, units: u, bolus: false)) }
                    let a = round(
                        since < 30 || off || inTarget ? 0 : min(0.45, max(0, (p - 150) * 0.0065)), 0.025)
                    if a >= 0.05 { doses.append(AutoDose(t: t, units: a, bolus: true)) }
                    deliveries.append((t, u + (a >= 0.05 ? a : 0)))
                } else {
                    let r = off || hold ? 0 : min(3.2, max(0.05, 0.8 + (p - 110) * 0.028)) * (inTarget ? 0.7 : 1)
                    lastRate = round(r, 0.05)
                    intervals.append(
                        DeliveryInterval(
                            kind: off ? .suspended : .automated, start: t, end: t + slot > last ? nil : t + slot,
                            expectedEnd: t + 30 * minute, rate: lastRate, why: off ? .person : nil))
                    let a = round(since < 30 || off || inTarget ? 0 : min(0.8, max(0, (p - 160) * 0.008)), 0.05)
                    if a >= 0.1 { doses.append(AutoDose(t: t, units: a, bolus: true)) }
                    // net of the scheduled 0.8 u/h: a loop's active insulin goes below 0
                    deliveries.append((t, (lastRate - 0.8) / 12 + (a >= 0.1 ? a : 0)))
                }
                t += slot
            }
            var modes: [PumpMode] = []
            for (k, o) in dayStarts.enumerated() {
                if o + target.1 <= last {
                    modes.append(
                        PumpMode(
                            id: "less-\(k)", kind: .less, name: loop ? "Activity" : "Temp Target", target: 150,
                            start: o + target.0, expectedEnd: o + target.1, end: o + target.1))
                }
                if o + pause.1 <= last {
                    modes.append(
                        PumpMode(id: "pause-\(k)", kind: .pause, name: "Pause", start: o + pause.0, end: o + pause.1))
                    if !loop {
                        intervals.append(
                            DeliveryInterval(kind: .suspended, start: o + pause.0, end: o + pause.1, why: .person))
                    }
                }
                if !loop && o + siteOff.1 <= last {
                    intervals.append(
                        DeliveryInterval(kind: .suspended, start: o + siteOff.0, end: o + siteOff.1, why: .person))
                }
            }
            let (td, tp) = loop ? (300.0, 75.0) : (150.0, 45.0)
            let sorted = deliveries.enumerated().sorted { a, b in
                a.element.0 != b.element.0 ? a.element.0 < b.element.0 : a.offset < b.offset
            }.map(\.element)
            func iobAt(_ at: Int64) -> Double {
                sorted.reduce(0) { $0 + ($1.0 <= at ? $1.1 * frac(Double(at - $1.0) / 60, td: td, tp: tp) : 0) }
            }
            var iob: [IobPoint] = []
            var lo = 0
            t = first
            while t <= last {
                while lo < sorted.count && sorted[lo].0 < t - Int64(td) * minute { lo += 1 }
                var sum = 0.0
                var i = lo
                while i < sorted.count {
                    let (dt, u) = sorted[i]
                    if dt > t { break }
                    sum += u * frac(Double(t - dt) / 60, td: td, tp: tp)
                    i += 1
                }
                iob.append(IobPoint(t: t, units: round(loop ? sum : max(0, sum), 0.01)))
                t += slot
            }
            let siteStart = midnight0 + site
            var parts = [
                PumpPart(
                    kind: .site, look: loop ? .pod : .set, type: loop ? "omnipod-dash" : "minimed-extended",
                    lifeDays: loop ? 3 : 7, start: siteStart, by: .pump),
                PumpPart(kind: .insulin, start: siteStart, by: .pump),
            ]
            if !loop { parts.append(PumpPart(kind: .battery, start: last - 5 * 86_400, by: .pump)) }
            let nowIob = iobAt(last)
            var status = PumpStatus(
                t: last, model: info(kind).model, algorithm: info(kind).algorithm,
                automation: PumpAutomation(
                    state: .automatic, name: loop ? "Closed loop" : "SmartGuard", since: first, t: last),
                delivery: PumpDeliveryNow(kind: .automated, rate: loop ? lastRate : nil, t: last),
                iob: PumpIob(units: round(loop ? nowIob : max(0, nowIob), 0.01), counts: loop ? .net : .bolus, t: last),
                insulin: PumpInsulin(units: 112, t: last),
                battery: loop ? nil : PumpBattery(pct: 80, charging: false, t: last),
                controller: PumpBattery(pct: 46, charging: false, t: last))
            var alarms: [PumpAlarm] = []

            /// No automatic insulin after `from`: the doses go, a loop's rates drop to 0 (as `kind` / `why` say).
            func quiet(_ from: Int64, _ kind: DeliveryKind = .automated, _ why: SuspendWhy? = nil) {
                doses.removeAll { $0.t > from }
                intervals = intervals.map {
                    guard loop, $0.start > from else { return $0 }
                    var i = $0
                    i.kind = kind
                    i.rate = 0
                    i.why = why
                    return i
                }
                if !loop && kind == .suspended { intervals.append(DeliveryInterval(kind: kind, start: from, why: why)) }
                status.delivery?.rate = loop ? 0 : nil
            }
            func suspend(_ why: SuspendWhy, _ from: Int64, until: Int64? = nil) {
                quiet(from, .suspended, why)
                status.delivery = PumpDeliveryNow(
                    kind: .suspended, why: why, rate: loop ? 0 : nil, until: until, t: last)
            }
            func auto(_ state: Automation, _ name: String?, _ since: Int64) {
                status.automation = PumpAutomation(state: state, name: name, since: since, t: last)
            }
            for s in Self.states where states.contains(s) {
                switch s {
                case "holding": quiet(last - 20 * minute)
                case "suspend-low": suspend(.low, last - 15 * minute)
                case "suspend-controller": suspend(.controller, last - 15 * minute)
                case "limited":
                    let name = loop ? "Low glucose suspend" : "Safe Basal"
                    auto(.limited, name, last - 40 * minute)
                    modes.append(
                        PumpMode(id: "limited", kind: .limited, name: name, start: last - 40 * minute, by: .pump))
                case "enter-bg":
                    auto(.limited, "Safe Basal", last - 105 * minute)
                    modes.append(
                        PumpMode(
                            id: "limited", kind: .limited, name: "Safe Basal", start: last - 105 * minute,
                            expectedEnd: last + 135 * minute, by: .pump))
                    alarms.append(PumpAlarm(kind: .bgRequired, code: "bg_required", t: last - 5 * minute))
                case "manual":
                    auto(.manual, "Manual", last - 40 * minute)
                    quiet(last - 40 * minute, .scheduled)
                    status.delivery = PumpDeliveryNow(kind: .scheduled, rate: 0.8, t: last)
                    modes.append(PumpMode(id: "manual", kind: .manual, name: "Manual", start: last - 40 * minute))
                case "off":
                    auto(.off, "Off", last - 40 * minute)
                    quiet(last - 40 * minute, .scheduled)
                    status.delivery = PumpDeliveryNow(kind: .scheduled, rate: 0.8, t: last)
                case "temp":
                    auto(.manual, "Manual", last - 40 * minute)
                    quiet(last - 40 * minute, .scheduled)
                    let iv = DeliveryInterval(
                        kind: .temp, start: last - 10 * minute, expectedEnd: last + 20 * minute, rate: 0.4, percent: 50)
                    intervals.removeAll { $0.start >= iv.start }
                    intervals.append(iv)
                    status.delivery = PumpDeliveryNow(kind: .temp, rate: 0.4, until: last + 20 * minute, t: last)
                    modes.append(
                        PumpMode(
                            id: "temp", kind: .manual, name: "Temp Basal", percent: 50, start: last - 10 * minute,
                            expectedEnd: last + 20 * minute))
                case "unknown":
                    status.automation = PumpAutomation(state: .unknown, t: last)
                    status.delivery = PumpDeliveryNow(kind: .unknown, t: last)
                case "less":
                    modes.append(
                        PumpMode(
                            id: "less", kind: .less, name: loop ? "Activity" : "Temp Target", target: 150,
                            start: last - 30 * minute, expectedEnd: last + 90 * minute))
                case "more":
                    modes.append(
                        PumpMode(
                            id: "more", kind: .more, name: "Boost", percent: 135, start: last - 10 * minute,
                            expectedEnd: last + 50 * minute))
                case "sleep":
                    modes.append(
                        PumpMode(
                            id: "sleep", kind: .sleep, name: "Sleep", start: last - 3 * hour,
                            expectedEnd: last + 5 * hour))
                case "pause":
                    suspend(.person, last - 20 * minute, until: last + 40 * minute)
                    modes.append(
                        PumpMode(
                            id: "pause", kind: .pause, name: "Pause", start: last - 20 * minute,
                            expectedEnd: last + 40 * minute))
                case "pause-open":
                    suspend(.person, last - 20 * minute)
                    modes.append(PumpMode(id: "pause", kind: .pause, name: "Pause", start: last - 20 * minute))
                case "pause-over":
                    suspend(.person, last - 70 * minute, until: last - 10 * minute)
                    modes.append(
                        PumpMode(
                            id: "pause", kind: .pause, name: "Pause", start: last - 70 * minute,
                            expectedEnd: last - 10 * minute))
                case "stopped":
                    suspend(.fault, last - 15 * minute)
                    modes.append(PumpMode(id: "stopped", kind: .stopped, start: last - 15 * minute, by: .pump))
                    alarms.append(PumpAlarm(kind: .occlusion, code: "occlusion", t: last - 15 * minute))
                case "bolus-starting":
                    status.bolus = PumpBolus(phase: .starting, delivered: 0, programmed: 4, t: last)
                case "bolus":
                    status.bolus = PumpBolus(
                        phase: .delivering, delivered: 2.1, programmed: 6, estimated: true, t: last)
                case "extended":
                    status.bolus = PumpBolus(
                        phase: .extended, delivered: 1.5, programmed: 4, extUnits: 2.5, extMinutes: 120,
                        end: last + 80 * minute, t: last)
                case "dual":
                    status.bolus = PumpBolus(
                        phase: .delivering, delivered: 1.2, programmed: 3, extUnits: 3, extMinutes: 120,
                        end: last + 121 * minute, t: last)
                case "bolus-finished":
                    status.bolus = PumpBolus(
                        phase: .finished, delivered: 6, programmed: 6, ended: .completed, t: last - 2 * minute)
                case "bolus-cancelled":
                    status.bolus = PumpBolus(
                        phase: .finished, delivered: 2, programmed: 5, ended: .cancelled, t: last - 2 * minute)
                case "bolus-uncertain":
                    status.bolus = PumpBolus(
                        phase: .uncertain, programmed: 1.5, ended: .uncertain, t: last - 50 * minute)
                    status.uncertain = true
                case "meal-less", "meal-usual", "meal-more":
                    status.bolus = PumpBolus(
                        phase: .finished, delivered: 3, programmed: 3, ended: .completed, t: last - 40 * minute,
                        meal: MealSize(rawValue: String(s.dropFirst(5))))
                case "signal-lost":
                    alarms.append(
                        PumpAlarm(
                            kind: .sensorSignal, code: "lost_sensor_signal", t: last - 75 * minute,
                            cleared: last - 55 * minute))
                case "set-new", "set-due", "set-late":
                    let life: Int64 = loop ? 3 : 7
                    let start =
                        s == "set-new"
                        ? last - 30 * minute : s == "set-due" ? last - life * 86_400 : last - (life + 1) * 86_400
                    parts = parts.map {
                        guard $0.kind == .site || $0.kind == .insulin else { return $0 }
                        var p = $0
                        p.start = start
                        return p
                    }
                case "refill":
                    // a new reservoir without a set change: the insulin part only
                    parts = parts.map {
                        guard $0.kind == .insulin else { return $0 }
                        var p = $0
                        p.start = last - 20 * minute
                        return p
                    }
                case "insulin-low":
                    status.insulin = PumpInsulin(units: 8, t: last)
                    alarms.append(PumpAlarm(kind: .insulinLow, code: "insulin_low", t: last - 5 * minute))
                case "insulin-floor":
                    status.insulin = PumpInsulin(units: nil, atLeast: 50, t: last)
                case "battery-low":
                    status.battery = PumpBattery(pct: 12, charging: false, t: last)
                    alarms.append(PumpAlarm(kind: .batteryLow, code: "battery_low", t: last - 5 * minute))
                case "charging":
                    status.battery = PumpBattery(pct: 40, charging: true, t: last)
                case "controller-low":
                    status.controller = PumpBattery(pct: 9, charging: false, t: last)
                default: break
                }
            }
            status.alarm = alarms.max { $0.t < $1.t }
            return PumpUpdate(
                status: status, iob: iob, doses: doses, intervals: stable(intervals, \.start),
                modes: stable(modes, \.start),
                parts: parts, alarms: alarms, maxBasal: loop ? 3 : nil, covers: PumpSpan(from: first, to: now))
        }

        static func stable<T>(_ xs: [T], _ key: (T) -> Int64) -> [T] {
            xs.enumerated().sorted {
                key($0.element) != key($1.element) ? key($0.element) < key($1.element) : $0.offset < $1.offset
            }
            .map(\.element)
        }

        /// The hub's state at `now` in one line: the debug dump (`sukrara-snap pump`, the fixture run's log).
        public static func describe(_ s: PumpState, now: Int64, params: PumpParams = PumpParams()) -> String {
            guard let src = s.source else { return "no pump source" }
            guard let st = s.status, let n = s.now(now, params: params) else { return "\(src.id): nothing heard yet" }
            func num(_ x: Double?) -> String { x.map { PumpAmount.number($0) } ?? "nil" }
            var newest: [PartKind: PumpPart] = [:]
            for p in s.parts where (newest[p.kind]?.start ?? .min) < p.start { newest[p.kind] = p }
            let parts = PartKind.allCases.compactMap { newest[$0] }.map { p in
                p.lifeDays.map {
                    let left = PumpDays.left(
                        start: p.start, lifeDays: $0, now: now, dayStartMin: params.dayStartMin, zone: params.zone)
                    return "\(p.kind.rawValue)=\(PumpDays.text(left))"
                } ?? p.kind.rawValue
            }.joined(separator: " ")
            let b = st.bolus.map { b in
                "\(b.phase.rawValue) \(b.delivered ?? 0)/\(b.programmed.map { "\($0)" } ?? "nil")"
                    + (b.ended.map { " \($0.rawValue)" } ?? "")
            }
            let insulin = st.insulin.flatMap { i in i.units.map { "\($0)" } ?? i.atLeast.map { ">\($0)" } }
            return [
                "source=\(src.id) model=\(src.model ?? "nil") algorithm=\(src.algorithm.rawValue) rank=\(src.rank.rawValue)",
                "link=\(n.link.rawValue) age=\(n.ageS)s",
                "automation=\(st.automation?.state.rawValue ?? "nil")(\(st.automation?.name ?? "nil")) delivery="
                    + "\(st.delivery?.kind.rawValue ?? "nil")" + (st.delivery?.why.map { "/\($0.rawValue)" } ?? ""),
                "flow=\(n.rate.flow.rawValue) rate=\(n.rate.uh.map { PumpAmount.number($0) + "u/h" } ?? "none")",
                "usual=\(num(n.usual)) full=\(num(n.full)) peak=\(PumpAmount.number(n.peak))",
                "iob=\(n.iob.map { PumpAmount.number($0.units) + "/" + $0.counts.rawValue } ?? "nil")",
                "overrides=[\(n.overrides.map(\.kind.rawValue).joined(separator: ","))]",
                "modes=[\(n.modes.map { $0.kind.rawValue + ($0.name.map { "(\($0))" } ?? "") }.joined(separator: ","))]",
                "bolus=\(b ?? "nil")",
                "uncertain=\(st.uncertain) alarm=\(n.alarm?.kind.rawValue ?? "nil")",
                "insulin=\(insulin ?? "nil") battery=\(st.battery.map { "\($0.pct)" } ?? "nil")"
                    + (st.battery?.charging == true ? "+" : "")
                    + " controller=\(st.controller.map { "\($0.pct)" } ?? "nil")",
                "parts=[\(parts)]",
                "series iob=\(s.iob.count) doses=\(s.doses.count) slots=\(s.slots.count) intervals=\(s.intervals.count) "
                    + "modes=\(s.modes.count)",
            ].joined(separator: " | ")
        }
    }
#endif

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import ImageIO
import SukraraCore
import Testing
import UniformTypeIdentifiers

@testable import SukraraGraph

/// The made-up pump day for pictures (synthetic only; the design prototype's `PumpDay`, as the debug builds'
/// SyntheticPump makes it; Android's PumpDayScene the same): a dose-only 780G-like pump, now = the day's 19:00; auto
/// basal held when glucose 25 min ahead is under 100, the set changed at 12:30 (delivery off 12:26-12:34), a Temp
/// Target 150 16:00-17:45 with a pause 16:40-17:15, meals with boluses at 08:05, 13:55 and 18:52.
enum PumpDayScene {
    static let now: Int64 = 1_761_591_600  // 2025-10-27 19:00 UTC
    static let midnight = now - 19 * 3600

    static func hm(_ h: Int64, _ m: Int64 = 0) -> Int64 { h * 3600 + m * 60 }

    static func gl(_ s: Double) -> Double {
        let t = s / 60
        func b(_ c: Int64, _ w: Double, _ a: Double) -> Double { a * exp(-pow((t - Double(c) / 60) / w, 2)) }
        return 112 + b(hm(9, 5), 40, 82) + b(hm(9, 50), 30, 20) - b(hm(11, 30), 22, 46) + b(hm(14, 55), 45, 92)
            + b(hm(16), 30, 18) - b(hm(18, 10), 35, 14) + 3 * sin(t / 7) + 2 * sin(t / 13)
    }

    static func frac(_ m: Double, td: Double, tp: Double) -> Double {
        if m <= 0 { return 1 }
        if m >= td { return 0 }
        let tau = tp * (1 - tp / td) / (1 - 2 * tp / td), a = 2 * tau / td
        let s = 1 / (1 - a + (1 + a) * exp(-td / tau))
        return 1 - s * (1 - a) * ((m * m / (tau * td * (1 - a)) - m / tau - 1) * exp(-m / tau) + 1)
    }

    static func round(_ x: Double, _ step: Double) -> Double { (x / step).rounded() * step }

    static func readings() -> [GraphReading] {
        (0...(19 * 12)).map { i in
            let t = midnight + Int64(i) * 300
            return GraphReading(t: TimeInterval(t), v: gl(Double(t - midnight)).rounded(), rate: t == now ? 0.4 : nil)
        }
    }

    /// The day's meal boluses as she logged them: the ▼ marks.
    static func marks() -> [GraphMark] {
        [(hm(8, 5), 5.2), (hm(13, 55), 6.5), (hm(18, 52), 6.0)].map {
            GraphMark(t: TimeInterval(midnight + $0.0), k: "rapid", a: $0.1, id: "b\($0.0)")
        }
    }

    static func state(_ states: Set<String> = []) -> PumpState {
        let meals = [(hm(8, 5), 5.2), (hm(13, 55), 6.5), (hm(18, 52), 6.0)].map { (midnight + $0.0, $0.1) }
        var doses: [AutoDose] = []
        var deliveries = meals
        let first = midnight - 3 * 3600
        var t = first
        while t <= now {
            let s = t - midnight
            let p = gl(Double(s + 25 * 60))
            let off = (s >= hm(16, 40) && s < hm(17, 15)) || (s >= hm(12, 26) && s < hm(12, 34))
            let target = s >= hm(16) && s < hm(17, 45)
            let since = meals.filter { $0.0 <= t }.map { (t - $0.0) / 60 }.min() ?? 999
            let r = off || p < 100 ? 0 : min(max(0.45 + (p - 120) * 0.006, 0.3), 0.9) * (target ? 0.6 : 1)
            let u = round(r / 12, 0.025)
            if u > 0 { doses.append(AutoDose(t: t, units: u, bolus: false)) }
            let a = round(since < 30 || off || target ? 0 : min(max((p - 150) * 0.0065, 0), 0.45), 0.025)
            if a >= 0.05 { doses.append(AutoDose(t: t, units: a, bolus: true)) }
            deliveries.append((t, u + (a >= 0.05 ? a : 0)))
            t += 300
        }
        var intervals = [
            DeliveryInterval(kind: .suspended, start: midnight + hm(12, 26), end: midnight + hm(12, 34), why: .person),
            DeliveryInterval(kind: .suspended, start: midnight + hm(16, 40), end: midnight + hm(17, 15), why: .person),
        ]
        var modes = [
            PumpMode(
                id: "less", kind: .less, name: "Temp Target", target: 150, start: midnight + hm(16),
                expectedEnd: midnight + hm(17, 45), end: midnight + hm(17, 45)),
            PumpMode(
                id: "pause", kind: .pause, name: "Pause", start: midnight + hm(16, 40), end: midnight + hm(17, 15)),
        ]
        var status = PumpStatus(
            t: now, automation: PumpAutomation(state: .automatic, name: "SmartGuard", since: first, t: now),
            delivery: PumpDeliveryNow(kind: .automated, t: now))
        func quiet(_ from: Int64) { doses.removeAll { $0.t > from } }
        for s in states {
            switch s {
            case "holding": quiet(now - 25 * 60)
            case "pause":
                quiet(now - 20 * 60)
                intervals.append(
                    DeliveryInterval(kind: .suspended, start: now - 20 * 60, expectedEnd: now + 40 * 60, why: .person))
                modes.append(PumpMode(id: "p", kind: .pause, start: now - 20 * 60, expectedEnd: now + 40 * 60))
            case "stopped":
                quiet(now - 15 * 60)
                intervals.append(DeliveryInterval(kind: .suspended, start: now - 15 * 60, why: .fault))
                modes.append(PumpMode(id: "s", kind: .stopped, start: now - 15 * 60, by: .pump))
            case "over":
                quiet(now - 40 * 60)
                intervals.append(
                    DeliveryInterval(kind: .suspended, start: now - 40 * 60, expectedEnd: now - 15 * 60, why: .person))
                modes.append(PumpMode(id: "o", kind: .pause, start: now - 40 * 60, expectedEnd: now - 15 * 60))
            case "less": modes.append(PumpMode(id: "l", kind: .less, start: now - 30 * 60, expectedEnd: now + 90 * 60))
            case "more":
                modes.append(
                    PumpMode(id: "m", kind: .more, percent: 135, start: now - 40 * 60, expectedEnd: now + 50 * 60))
            case "limited":
                status.automation = PumpAutomation(state: .limited, name: "Safe Basal", since: now - 40 * 60, t: now)
                modes.append(PumpMode(id: "lim", kind: .limited, start: now - 40 * 60, by: .pump))
            case "temp":
                quiet(now - 60 * 60)
                status.automation = PumpAutomation(state: .manual, name: "Manual", since: now - 60 * 60, t: now)
                modes.append(
                    PumpMode(id: "t", kind: .manual, percent: 50, start: now - 25 * 60, expectedEnd: now + 20 * 60))
            case "sleep":
                modes.append(PumpMode(id: "z", kind: .sleep, start: now - 3 * 3600, expectedEnd: now + 5 * 3600))
            case "extended":
                status.bolus = PumpBolus(
                    phase: .extended, delivered: 3, programmed: 6, extUnits: 3, extMinutes: 120, end: now + 62 * 60,
                    t: now)
            default: break
            }
        }
        let sorted = deliveries.sorted { $0.0 < $1.0 }
        var iob: [IobPoint] = []
        t = first
        while t <= now {
            var sum = 0.0
            for (dt, u) in sorted where dt <= t { sum += u * frac(Double(t - dt) / 60, td: 150, tp: 45) }
            iob.append(IobPoint(t: t, units: round(sum, 0.01)))
            t += 300
        }
        status.iob = PumpIob(units: iob.last!.units, counts: .bolus, t: now)
        var st = PumpState()
        st.status = status
        st.iob = iob
        st.doses = doses
        st.slots = PumpRate.slots(doses)
        st.intervals = intervals.sorted { $0.start < $1.start }
        st.modes = modes.sorted { $0.start < $1.start }
        return st
    }

    /// The card's pump input for `states`; "marks" adds the treatment row's pump marks (docs/54 G5): a bolus the pump
    /// hasn't confirmed at 18:10 (1.5u), a meal announced as usual at 16:30, the sensor's signal lost at 16:05, the pump
    /// stopped at 17:20 and a fingerstick asked at 18:35 (Android's PumpDayScene the same).
    static func card(_ states: Set<String> = []) -> PumpCard {
        let s = state(states)
        var chart = PumpFloor.chart(s, now: now)
        if states.contains("marks") {
            chart.entries = [
                PumpEntry(id: "u", t: now - 50 * 60, look: .unconfirmed, units: 1.5),
                PumpEntry(id: "m", t: now - 150 * 60, look: .mealUsual),
            ]
            chart.alarms = [
                ChartAlarm(t: now - 175 * 60, icon: .signal), ChartAlarm(t: now - 100 * 60, icon: .stopped),
                ChartAlarm(t: now - 25 * 60, icon: .automation),
            ]
        }
        return PumpCard(t: now, iob: s.status!.iob!.units, rate: 0.57, usual: 0.57, chart: chart)
    }

    /// The 13:55 meal's carbs with its bolus (they ride on its ▼) and a snack alone at 15:20 (its own dot).
    static func carbs() -> [GraphMark] {
        [(hm(13, 55), 60.0), (hm(15, 20), 15.0)].map {
            GraphMark(t: TimeInterval(midnight + $0.0), k: "carbs", a: $0.1, id: "c\($0.0)")
        }
    }
}

/// Pictures of the pump's band for a person to look at (not a test of pixels): with `PUMP_CHART_OUT=<dir>` set, the
/// made-up day on the menu bar card and the widgets, and the floor line's states, light and dark.
@Suite struct PumpChartRenders {
    static let out = ProcessInfo.processInfo.environment["PUMP_CHART_OUT"]

    static func image(
        _ surface: CardSurface, _ size: CGSize, _ states: Set<String>, dark: Bool, hours: Int? = nil,
        bands: Set<FloorKind>? = nil, tinted: Bool = false
    ) -> CGImage? {
        var cfg = GraphConfig()
        if let hours { cfg.hours = hours }
        let pump = PumpDayScene.card(states)
        let marks = PumpDayScene.marks() + (states.contains("marks") ? PumpDayScene.carbs() : [])
        guard let bands else {
            let data = CardData(
                readings: PumpDayScene.readings(), marks: marks, now: TimeInterval(PumpDayScene.now), pump: pump)
            return GlucoseCard.image(
                surface: surface, size: size, config: cfg, data: data, unit: .mgdl, dark: dark, tinted: tinted,
                scale: 3, words: .en)
        }
        // the bands switched on (S1's settings later)
        var st = surface.style(cfg, sensor: nil, pump: pump, words: .en)
        st.graph?.pumpBands = bands
        return GlucoseCard.image(
            size: size, scale: 3, readings: PumpDayScene.readings(), marks: PumpDayScene.marks(),
            now: TimeInterval(PumpDayScene.now), st, GraphPalette.of(dark: dark), surface: surface)
    }

    static func paste(_ imgs: [(CGImage, CGSize, String)], vertical: Bool, dark: Bool, name: String) {
        let pal = GraphPalette.of(dark: dark)
        let gap: CGFloat = 12, label: CGFloat = vertical ? 70 : 0
        let w =
            vertical
            ? label + (imgs.map(\.1.width).max() ?? 0)
            : imgs.map(\.1.width).reduce(0, +) + gap * CGFloat(imgs.count - 1)
        let h = vertical ? imgs.map(\.1.height).reduce(0, +) : imgs.map(\.1.height).max() ?? 0
        let ctx = PumpShapeRenders.canvas(w, h)
        ctx.setFillColor(pal.bg)
        ctx.fill(CGRect(x: 0, y: 0, width: w, height: h))
        var x: CGFloat = 0, y: CGFloat = 0
        for (img, size, text) in imgs {
            ctx.saveGState()
            ctx.translateBy(x: x + label, y: y + size.height)
            ctx.scaleBy(x: 1, y: -1)
            ctx.draw(img, in: CGRect(origin: .zero, size: size))
            ctx.restoreGState()
            if vertical { Ink.draw(ctx, text, x: 6, y: y + size.height / 2, Ink.font(11, .regular), pal.ink) }
            if vertical { y += size.height } else { x += size.width + gap }
        }
        guard let out, let img = ctx.makeImage() else { return }
        let url = URL(fileURLWithPath: out).appending(path: "\(name).png")
        let dest = CGImageDestinationCreateWithURL(url as CFURL, UTType.png.identifier as CFString, 1, nil)!
        CGImageDestinationAddImage(dest, img, nil)
        CGImageDestinationFinalize(dest)
    }

    /// The treatment icon set: each kind's list badge (`treatmentBadge`, 36 pt), its chart marker (r 4.5) and three
    /// times that, in a row (Android's `treatment-icons-<theme>` the same).
    static func icons(dark: Bool, name: String) {
        let kinds = ["rapid", "long", "carbs", "note"] + MarkLook.allCases.map(\.rawValue)
        let cell: CGFloat = 48, pal = GraphPalette.of(dark: dark)
        let ctx = PumpShapeRenders.canvas(cell * CGFloat(kinds.count), cell * 3)
        ctx.setFillColor(pal.bg)
        ctx.fill(CGRect(x: 0, y: 0, width: cell * CGFloat(kinds.count), height: cell * 3))
        for (i, k) in kinds.enumerated() {
            let cx = (CGFloat(i) + 0.5) * cell
            if let b = GlucoseCard.treatmentBadge(kind: k, size: 36, scale: 3, dark: dark) {
                ctx.saveGState()
                ctx.translateBy(x: cx - 18, y: cell / 2 + 18)
                ctx.scaleBy(x: 1, y: -1)
                ctx.draw(b, in: CGRect(x: 0, y: 0, width: 36, height: 36))
                ctx.restoreGState()
            }
            let ink = TreatmentMarks.color(k, dark: dark)
            TreatmentMarks.marker(ctx, k, x: cx, y: cell * 1.5, r: 4.5, color: ink)
            TreatmentMarks.marker(ctx, k, x: cx, y: cell * 2.5, r: 13.5, color: ink)
        }
        guard let out, let img = ctx.makeImage() else { return }
        let url = URL(fileURLWithPath: out).appending(path: "\(name).png")
        let dest = CGImageDestinationCreateWithURL(url as CFURL, UTType.png.identifier as CFString, 1, nil)!
        CGImageDestinationAddImage(dest, img, nil)
        CGImageDestinationFinalize(dest)
    }

    @Test(.enabled(if: out != nil)) func pictures() {
        for dark in [false, true] {
            let theme = dark ? "dark" : "light"
            let menu = CGSize(width: 340, height: 196)
            if let a = Self.image(.menubarCard, menu, ["extended"], dark: dark) {
                Self.paste([(a, menu, "")], vertical: false, dark: dark, name: "mac-day-menubar-\(theme)")
            }
            let big = CGSize(width: 332, height: 350), small = CGSize(width: 332, height: 138)
            if let a = Self.image(.widgetCombined, big, ["holding"], dark: dark),
                let b = Self.image(.widgetCombined, small, ["holding"], dark: dark)
            {
                Self.paste(
                    [(a, big, ""), (b, small, "")], vertical: false, dark: dark, name: "mac-day-widgets-\(theme)")
            }
            let row = CGSize(width: 380, height: 150)
            let states = ["holding", "pause", "stopped", "less", "more", "limited", "temp", "sleep", "extended"]
            let imgs = states.compactMap { s in
                Self.image(.widgetGraph, row, [s], dark: dark, hours: 4).map { ($0, row, s) }
            }
            Self.paste(imgs, vertical: true, dark: dark, name: "mac-floor-states-\(theme)")
            // the mode bands, each alone (sleep and holding switched on), and the day's own (sport with a pause)
            let all = PumpBands.defaults.union([.sleep, .holding])
            let bandStates = ["less", "more", "pause", "stopped", "over", "limited", "temp", "sleep", "holding"]
            let bandImgs = bandStates.compactMap { s in
                Self.image(.widgetGraph, row, [s], dark: dark, hours: 4, bands: all).map { ($0, row, s) }
            }
            Self.paste(bandImgs, vertical: true, dark: dark, name: "mac-bands-\(theme)")
            if let a = Self.image(.menubarCard, menu, [], dark: dark) {
                Self.paste([(a, menu, "")], vertical: false, dark: dark, name: "mac-bands-day-\(theme)")
            }
        }
        // the treatment row's pump marks (G5) on the menu bar card, 4 h, and the treatment icon set
        for dark in [false, true] {
            let theme = dark ? "dark" : "light"
            let menu = CGSize(width: 340, height: 196)
            if let a = Self.image(.menubarCard, menu, ["marks"], dark: dark, hours: 4) {
                Self.paste([(a, menu, "")], vertical: false, dark: dark, name: "mac-marks-\(theme)")
            }
            Self.icons(dark: dark, name: "mac-icons-\(theme)")
        }
        // a tinted widget (a mask): the plain tint
        let row = CGSize(width: 380, height: 150)
        let tinted = ["less", "more", "pause", "limited"].compactMap { s in
            Self.image(.widgetGraph, row, [s], dark: true, hours: 4, tinted: true).map { ($0, row, s) }
        }
        Self.paste(tinted, vertical: true, dark: true, name: "mac-bands-tinted")
    }
}

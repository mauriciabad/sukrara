// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore

/// A treatment-row entry's own look (docs/50 "Treatments"; Android `MarkLook` the same ids): a bolus the pump hasn't
/// confirmed (the 3-2-1 ball pile, "1.5u?") and a meal announced by size (the level: a plate ring filled a third, two
/// thirds or full, its word as the label). It takes `kind`'s colour, settings and label order.
public enum MarkLook: String, Sendable, Codable, CaseIterable {
    case unconfirmed
    case mealLess = "meal-less"
    case mealUsual = "meal-usual"
    case mealMore = "meal-more"

    /// The treatment kind it stands beside: insulin for the pile, carbs for a meal.
    public var kind: String { self == .unconfirmed ? "rapid" : "carbs" }

    public static func meal(_ s: MealSize) -> MarkLook {
        switch s {
        case .less: .mealLess
        case .usual: .mealUsual
        case .more: .mealMore
        }
    }
}

/// What the pump puts on the treatment row that isn't a treatment: never counted, never in the last-treatment slot,
/// never quiets an alert (no alert rule reads the pump), no mute line. `units`: the pile's amount (nil = unknown).
public struct PumpEntry: Hashable, Sendable, Codable {
    public var id: String
    public var t: Int64
    public var look: MarkLook
    public var units: Double?

    public init(id: String, t: Int64, look: MarkLook, units: Double? = nil) {
        self.id = id
        self.t = t
        self.look = look
        self.units = units
    }
}

/// A pump alarm's icon on the treatment row: only what the curve can't show (docs/50 "The chart").
public enum AlarmIcon: String, Sendable, Codable, CaseIterable {
    /// Insulin stopped going in (red octagon).
    case stopped
    /// The sensor's signal lost (radio waves struck through).
    case signal
    /// The automation asks for something: a fingerstick, it left (shield struck through).
    case automation

    /// Which merges into which: the most serious wins.
    var rank: Int {
        switch self {
        case .stopped: 2
        case .signal: 1
        case .automation: 0
        }
    }

    /// The icon of an alarm kind; nil = none (lows, highs and care are the curve and the badges; a lost link fills
    /// back or shows as automation limited).
    public static func of(_ k: AlarmKind) -> AlarmIcon? {
        switch k {
        case .deliveryStopped, .occlusion, .insulinEmpty, .batteryEmpty, .siteDetached, .podExpired: .stopped
        case .sensorSignal: .signal
        case .bgRequired, .automationExit: .automation
        case .insulinLow, .batteryLow, .pumpLinkLost, .other: nil
        }
    }
}

/// An alarm on the chart: when it was raised, and its icon.
public struct ChartAlarm: Hashable, Sendable, Codable {
    public var t: Int64
    public var icon: AlarmIcon

    public init(t: Int64, icon: AlarmIcon) {
        self.t = t
        self.icon = icon
    }
}

/// THE pump's marks on the treatment row (contracts/graph/pump/marks.json; Android `PumpMarks` the same): its entries
/// beside the treatments, carbs riding on a bolus, and the alarm icons.
enum PumpMarks {
    /// Carbs this close to a bolus draw no marker of their own: the ▼ stands for both (their label stays).
    static let rideS: TimeInterval = 180
    /// An alarm icon's size (dp), and the room it keeps from a marker.
    static let iconDp: CGFloat = 9

    /// The status's entries: its bolus when the pump doesn't know whether it went in, and the meal she announced with it.
    /// Older ones come with the stored bolus details (S4 / I2).
    static func entries(_ st: PumpStatus, boluses: [PumpBolusDetail] = []) -> [PumpEntry] {
        var out: [PumpEntry] = boluses.filter(\.unconfirmed).map { d in
            PumpEntry(
                id: d.treatment ?? "pump-bolus-\(d.record)", t: d.t, look: .unconfirmed,
                units: d.programmed ?? d.delivered)
        }
        guard let b = st.bolus else { return out }
        if (b.phase == .uncertain || b.ended == .uncertain) && !out.contains(where: { $0.t == b.t }) {
            let units = b.programmed ?? b.delivered
            out.append(PumpEntry(id: "pump-bolus-\(b.t)", t: b.t, look: .unconfirmed, units: units))
        }
        if let m = b.meal { out.append(PumpEntry(id: "pump-meal-\(b.t)", t: b.t, look: .meal(m))) }
        return out
    }

    /// Every alarm with an icon, oldest first (the status's newest too, once).
    static func alarms(_ alarms: [PumpAlarm], status: PumpAlarm?) -> [ChartAlarm] {
        var all = alarms
        if let s = status, !all.contains(where: { $0.kind == s.kind && $0.t == s.t }) { all.append(s) }
        return all.compactMap { a in AlarmIcon.of(a.kind).map { ChartAlarm(t: a.t, icon: $0) } }
            .sorted { ($0.t, $1.icon.rank) < ($1.t, $0.icon.rank) }
    }

    /// The treatments with the pump's entries among them (an entry replaces a treatment with its id), and each entry's
    /// look by id.
    static func marks(_ marks: [GraphMark], entries: [PumpEntry]) -> ([GraphMark], [String: MarkLook]) {
        guard !entries.isEmpty else { return (marks, [:]) }
        let ids = Set(entries.map(\.id))
        let added = entries.map { GraphMark(t: TimeInterval($0.t), k: $0.look.kind, a: $0.units ?? 0, id: $0.id) }
        return (
            marks.filter { !ids.contains($0.id) } + added,
            Dictionary(entries.map { ($0.id, $0.look) }, uniquingKeysWith: { a, _ in a })
        )
    }

    /// Whether carbs `m` ride on a bolus (insulin, a pile too) among `marks`: no marker of their own.
    static func rides(_ m: GraphMark, _ marks: [GraphMark], looks: [String: MarkLook]) -> Bool {
        guard m.k == "carbs", looks[m.id] == nil else { return false }
        return marks.contains { $0.k == "rapid" && abs($0.t - m.t) <= rideS }
    }

    /// Where the icons go on a plot `left`…`right` (`x` places a time): each centred on its time, kept inside the
    /// plot; one closer than an icon (+ 1 dp) to the one before merges into it (the most serious wins); each moved right,
    /// clear of the row's markers at `avoid`.
    static func place(
        _ alarms: [ChartAlarm], x: (Int64) -> CGFloat, left: CGFloat, right: CGFloat, avoid: [CGFloat], d: CGFloat
    ) -> [(x: CGFloat, icon: AlarmIcon)] {
        let s = iconDp * d
        var out: [(x: CGFloat, icon: AlarmIcon)] = []
        for a in alarms {
            var px = min(max(x(a.t), left + s / 2), right - s / 2)
            if let g = out.last, px - g.x < s + 1 * d {
                if a.icon.rank > g.icon.rank { out[out.count - 1].icon = a.icon }
                continue
            }
            for _ in 0..<6 {
                guard let m = avoid.first(where: { abs($0 - px) < s * 1.05 - 0.01 * d }) else { break }
                px = m + s * 1.05
            }
            out.append((min(px, right - s / 2), a.icon))
        }
        return out
    }

    /// Material Symbols Rounded, filled (Apache 2.0; viewBox 0 -960 960 960; Android `PumpMarks` the same):
    /// `report` (the octagon), `sensors_off`, `remove_moderator`.
    static let paths: [AlarmIcon: String] = [
        .stopped:
            "M480-280q17 0 28.5-11.5T520-320q0-17-11.5-28.5T480-360q-17 0-28.5 11.5T440-320q0 17 11.5 28.5T480-280Zm0-160q17 0 28.5-11.5T520-480v-160q0-17-11.5-28.5T480-680q-17 0-28.5 11.5T440-640v160q0 17 11.5 28.5T480-440ZM363-120q-16 0-30.5-6T307-143L143-307q-11-11-17-25.5t-6-30.5v-234q0-16 6-30.5t17-25.5l164-164q11-11 25.5-17t30.5-6h234q16 0 30.5 6t25.5 17l164 164q11 11 17 25.5t6 30.5v234q0 16-6 30.5T817-307L653-143q-11 11-25.5 17t-30.5 6H363Z",
        .signal:
            "M763-84 325-521q-2 10-3.5 20t-1.5 21q0 23 6 43.5t17 38.5q9 14 8.5 31T339-338q-12 12-29 11.5T284-341q-21-29-32.5-65T240-480q0-28 6-54t17-49l-59-59q-21 36-32.5 76.5T160-480q0 56 17 105.5t49 89.5q11 14 11 30.5T225-226q-12 12-29 11.5T168-229q-42-52-65-115.5T80-480q0-62 17.5-117T146-700l-63-63q-12-12-12-28.5T83-820q12-12 28.5-12t28.5 12l680 680q12 12 12 28t-12 28q-12 12-28.5 12T763-84Zm27-214q-14-8-18.5-24t2.5-31q13-29 19.5-61t6.5-66q0-56-17-105.5T734-675q-11-14-11.5-30.5T734-734q12-12 29.5-11.5T792-731q42 51 65 115t23 136q0 45-9.5 87.5T843-312q-7 14-23 18t-30-4Zm-125-93q-17-4-25.5-17.5T635-439q2-10 3.5-20t1.5-21q0-23-6-43.5T617-562q-9-14-8-31t13-29q12-12 28-11.5t26 14.5q21 29 32.5 64.5T720-480q0 15-1.5 30t-5.5 29q-4 16-17.5 25t-30.5 5Z",
        .automation:
            "M800-705v189q0 33-5 65.5T780-386q-4 12-13 20t-20 10q-11 2-22.5-.5T703-369L316-758q-6-6-9-13t-3-15q0-12 6.5-22.5T330-824l122-45q14-5 28-5t28 5l240 90q23 9 37.5 29t14.5 45ZM662-186q-33 35-72.5 59T505-88q-6 2-12 3t-13 1q-4 0-25-4-135-45-215-166.5T160-516v-172l-76-76q-11-11-11-28t11-28q11-11 28-11t28 11l680 680q11 11 11 28t-11 28q-11 11-28 11t-28-11L662-186Z",
    ]
    nonisolated(unsafe) private static let parsed: [AlarmIcon: CGPath] = paths.mapValues { SVGPath.parse($0) }

    /// The icons placed by `place`, centred on `cy`: each cuts a disc out of what's under it (a marker, the grid), then
    /// draws its ink 0.9 of the icon tall: the stop in the low red, the others in the soft ink.
    static func draw(
        _ ctx: CGContext, _ placed: [(x: CGFloat, icon: AlarmIcon)], cy: CGFloat, _ pal: GraphPalette, d: CGFloat
    ) {
        let s = iconDp * d
        for (px, icon) in placed {
            ctx.saveGState()
            ctx.setBlendMode(.destinationOut)
            let cut = s * 0.62
            ctx.fillEllipse(in: CGRect(x: px - cut, y: cy - cut, width: 2 * cut, height: 2 * cut))
            ctx.restoreGState()
            guard let p = parsed[icon] else { continue }
            let ink = p.boundingBoxOfPath, size = s * 0.9
            let k = size / max(ink.width, ink.height, 1)
            ctx.saveGState()
            ctx.translateBy(x: px - ink.midX * k, y: cy - ink.midY * k)
            ctx.scaleBy(x: k, y: k)
            ctx.addPath(p)
            ctx.setFillColor(icon == .stopped ? pal.low : pal.inkSoft)
            ctx.fillPath(using: .evenOdd)
            ctx.restoreGState()
        }
    }
}

/// The treatment row's pump words (Android `meal_*`, `a11y_pump_unconfirmed`, `a11y_alarm_*`), English and Spanish: a
/// meal's size (drawn, words.json), what VoiceOver says of an unconfirmed bolus and of the alarm icons.
struct MarkWords: Sendable {
    let less, usual, more: String
    /// "bolus not confirmed, 1.5 units" (said).
    let unconfirmed: @Sendable (String) -> String
    let stopped, signal, automation: String

    func meal(_ s: MealSize) -> String {
        switch s {
        case .less: less
        case .usual: usual
        case .more: more
        }
    }

    func alarm(_ i: AlarmIcon) -> String {
        switch i {
        case .stopped: stopped
        case .signal: signal
        case .automation: automation
        }
    }

    static let en = MarkWords(
        less: "less", usual: "usual", more: "more", unconfirmed: { "bolus not confirmed, \($0)" },
        stopped: "pump alarm: insulin stopped", signal: "pump alarm: sensor signal lost",
        automation: "pump alarm: automation needs you")
    static let es = MarkWords(
        less: "menos", usual: "normal", more: "más", unconfirmed: { "bolo sin confirmar, \($0)" },
        stopped: "alarma de la bomba: insulina parada", signal: "alarma de la bomba: señal del sensor perdida",
        automation: "alarma de la bomba: la automatización te necesita")
}

extension CardWords {
    /// The treatment row's pump words in this language.
    var marks: MarkWords { language.hasPrefix("es") ? .es : .en }
}

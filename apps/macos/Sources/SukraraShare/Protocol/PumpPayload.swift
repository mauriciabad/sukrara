// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The wearer's pump source as its hub knows it (PROTOCOL-v2 "Pump" `src`): its id, rank, cadence and what it can say.
public struct PumpWireSource: Codable, Equatable, Sendable {
    public var id: String
    public var rank: String
    public var every: Int64
    public var delay: Int64
    /// The automatic boluses' own window, minutes (Control-IQ's 60); nil = the rate's window.
    public var bw: Int?
    public var caps: PumpCaps

    /// The caps on the wire: `rate`, `split`, `iob`, `minus`, `max`, `bolus` (PROTOCOL-v2 "Pump").
    static func caps(_ ids: [String]) -> PumpCaps {
        PumpCaps(
            liveRate: ids.contains("rate"), separatesAutoBoluses: ids.contains("split"), sendsIob: ids.contains("iob"),
            sendsMinus: ids.contains("minus"), sendsMax: ids.contains("max"), liveBolus: ids.contains("bolus"))
    }
}

/// The pump rows of a pump event's `rows` or an hour chunk's `p` (PROTOCOL-v2 "Pump"), absolute unix s.
public struct PumpRows: Codable, Equatable, Sendable {
    public var iob: [IobPoint] = []
    public var doses: [AutoDose] = []
    public var intervals: [DeliveryInterval] = []
    public var modes: [PumpMode] = []
    public var parts: [PumpPart] = []
    public var alarms: [PumpAlarm] = []

    public init() {}

    /// Every key time (`t` / `start`): the future check of a chunk.
    var times: [Int64] {
        iob.map(\.t) + doses.map(\.t) + intervals.map(\.start) + modes.map(\.start) + parts.map(\.start)
            + alarms.map(\.t)
    }

    static func decode(_ raw: [String: Any]) throws(PayloadError) -> PumpRows {
        let o = JSONObject(raw)
        var rows = PumpRows()
        for row in try PumpPayload.array(o, "iob") {
            guard let cells = row as? [Any], cells.count >= 2 else { throw PayloadError("bad pump row") }
            rows.iob.append(IobPoint(t: try PumpPayload.time(cells[0]), units: try PumpPayload.num(cells[1])))
        }
        for row in try PumpPayload.array(o, "dose") {
            guard let cells = row as? [Any], cells.count >= 3 else { throw PayloadError("bad pump row") }
            let b: Bool
            if let n = cells[2] as? NSNumber, CFGetTypeID(n) == CFBooleanGetTypeID() {
                b = n.boolValue
            } else {
                let i = try PumpPayload.time(cells[2])
                guard i == 0 || i == 1 else { throw PayloadError("bad pump row") }
                b = i == 1
            }
            let units = try PumpPayload.num(cells[1])
            guard units >= 0 else { throw PayloadError("bad dose row") }
            rows.doses.append(AutoDose(t: try PumpPayload.time(cells[0]), units: units, bolus: b))
        }
        for row in try PumpPayload.objects(o, "ivl") {
            rows.intervals.append(
                DeliveryInterval(
                    kind: row.string("k").flatMap(DeliveryKind.init(rawValue:)) ?? .unknown,
                    start: try row.time("start"), end: try row.optionalTime("end"),
                    expectedEnd: try row.optionalTime("exp"), rate: try row.units("uh"),
                    percent: try row.units("pct"), units: try row.units("u"),
                    why: row.string("why").flatMap(SuspendWhy.init(rawValue:))))
        }
        for row in try PumpPayload.objects(o, "mode") {
            guard let id = row.string("id") else { throw PayloadError("missing mode id") }
            let start = try row.time("start")
            guard let kind = row.string("k").flatMap(ModeKind.init(rawValue:)) else { continue }
            rows.modes.append(
                PumpMode(
                    id: id, kind: kind, name: row.string("name"), target: try row.units("target"),
                    percent: try row.units("pct"), start: start, expectedEnd: try row.optionalTime("exp"),
                    end: try row.optionalTime("end"), by: row.string("by").flatMap(ModeBy.init(rawValue:)) ?? .person))
        }
        for row in try PumpPayload.objects(o, "part") {
            let start = try row.time("start")
            // days in seconds must fit: none is said for longer than 32 bits hold (Android keeps no more either)
            let life = try row.optionalInt("life").map { Int(Int32(clamping: $0)) }
            guard let kind = row.string("k").flatMap(PartKind.init(rawValue:)) else { continue }
            rows.parts.append(
                PumpPart(
                    kind: kind, look: row.string("look").flatMap(SiteLook.init(rawValue:)), type: row.string("type"),
                    lifeDays: life, start: start, by: row.string("by").flatMap(PartBy.init(rawValue:)) ?? .person))
        }
        for row in try PumpPayload.objects(o, "alarm") {
            if let alarm = try PumpPayload.alarm(row) { rows.alarms.append(alarm) }
        }
        return rows
    }
}

/// The pump event's content (PROTOCOL-v2 "Pump", sharing 4): the wearer's source, the status with her usual and
/// typical peak, the pump's maximum, and the rows the card needs now. `source == nil`: the wearer has no pump source
/// any more. Enum ids a receiver doesn't know read as `unknown` where the enum has one, else the row goes.
public struct PumpPayload: Codable, Equatable, Sendable {
    public var source: PumpWireSource?
    public var status: PumpStatus?
    public var maxBasal: Double?
    public var rows: PumpRows

    public static let none = PumpPayload(source: nil, status: nil, maxBasal: nil, rows: PumpRows())

    public static func decode(_ json: String) throws(PayloadError) -> PumpPayload {
        let o = try JSONObject(json: json)
        try o.requireVersion(Wire.version)
        guard o.string("type") == "pump" else { throw PayloadError("type must be pump") }
        guard let rawSrc = o.object("src") else { return .none }
        let src = JSONObject(rawSrc)
        guard let id = src.string("id"), id.count <= StatusPayload.maxText else { throw PayloadError("missing src id") }
        guard let rank = src.string("rank") else { throw PayloadError("missing src rank") }
        let every = try src.time("every"), delay = try src.time("delay")
        guard every >= 0, delay >= 0 else { throw PayloadError("every or delay < 0") }
        let caps = (rawSrc["caps"] as? [Any])?.compactMap { $0 as? String } ?? []
        let source = PumpWireSource(
            id: id, rank: rank, every: every, delay: delay,
            bw: try src.optionalInt("bw"), caps: PumpWireSource.caps(caps))
        var status = PumpStatus(
            t: try o.time("t"), model: o.string("model"),
            algorithm: o.string("algo").flatMap(PumpAlgorithm.init(rawValue:)) ?? .unknown,
            uncertain: (o.raw["unc"] as? Bool) ?? false, usual: try o.units("usual"),
            peak: try o.units("peak"))
        if let a = o.object("auto").map(JSONObject.init) {
            status.automation = PumpAutomation(
                state: a.string("st").flatMap(Automation.init(rawValue:)) ?? .unknown, name: a.string("name"),
                since: try a.optionalTime("since"), t: try a.time("t"))
        }
        if let d = o.object("dlv").map(JSONObject.init) {
            status.delivery = PumpDeliveryNow(
                kind: d.string("k").flatMap(DeliveryKind.init(rawValue:)) ?? .unknown,
                why: d.string("why").flatMap(SuspendWhy.init(rawValue:)), rate: try d.units("uh"),
                until: try d.optionalTime("until"), t: try d.time("t"))
        }
        if let i = o.object("iob").map(JSONObject.init) {
            let units = try i.number("u"), t = try i.time("t")
            status.iob = i.string("counts").flatMap(IobCounts.init(rawValue:)).map {
                PumpIob(units: units, counts: $0, t: t)
            }
        }
        if let i = o.object("ins").map(JSONObject.init) {
            status.insulin = PumpInsulin(
                units: try i.units("u"), atLeast: try i.units("min"), t: try i.time("t"))
        }
        status.battery = try o.object("bat").map(JSONObject.init).map(battery)
        status.controller = try o.object("ctl").map(JSONObject.init).map(battery)
        if let b = o.object("bolus").map(JSONObject.init) {
            let t = try b.time("t")
            let bolus = PumpBolus(
                phase: .none, delivered: try b.units("u"), programmed: try b.units("of"),
                extUnits: try b.units("xu"), extMinutes: try b.optionalInt("xm"),
                estimated: (b.raw["est"] as? Bool) ?? false, end: try b.optionalTime("end"),
                ended: b.string("ended").flatMap(BolusEnd.init(rawValue:)), t: t,
                meal: b.string("meal").flatMap(MealSize.init(rawValue:)))
            status.bolus = b.string("ph").flatMap(BolusPhase.init(rawValue:)).map {
                var x = bolus
                x.phase = $0
                return x
            }
        }
        if let a = o.object("alarm") { status.alarm = try alarm(JSONObject(a)) }
        let rows = try o.object("rows").map(PumpRows.decode) ?? PumpRows()
        return PumpPayload(source: source, status: status, maxBasal: try o.units("max"), rows: rows)
    }

    private static func battery(_ b: JSONObject) throws(PayloadError) -> PumpBattery {
        guard let pct = try b.units("pct") else { throw PayloadError("missing pct") }
        return PumpBattery(pct: pct, charging: b.raw["chg"] as? Bool, t: try b.time("t"))
    }

    static func alarm(_ a: JSONObject) throws(PayloadError) -> PumpAlarm? {
        let t = try a.time("t"), cleared = try a.optionalTime("clr")
        guard let kind = a.string("k").flatMap(AlarmKind.init(rawValue:)) else { return nil }
        return PumpAlarm(kind: kind, code: a.string("code"), t: t, cleared: cleared)
    }

    static func array(_ o: JSONObject, _ key: String) throws(PayloadError) -> [Any] {
        guard o.has(key) else { return [] }
        guard let a = o.raw[key] as? [Any] else { throw PayloadError("\(key) must be an array") }
        return a
    }

    static func objects(_ o: JSONObject, _ key: String) throws(PayloadError) -> [JSONObject] {
        var out: [JSONObject] = []
        for x in try array(o, key) {
            guard let d = x as? [String: Any] else { throw PayloadError("bad pump row") }
            out.append(JSONObject(d))
        }
        return out
    }

    static func time(_ v: Any) throws(PayloadError) -> Int64 { Int64(try JSONObject(["x": v]).int("x")) }
    static func num(_ v: Any) throws(PayloadError) -> Double { try JSONObject(["x": v]).number("x") }
}

extension JSONObject {
    func time(_ key: String) throws(PayloadError) -> Int64 { Int64(try int(key)) }
    func optionalTime(_ key: String) throws(PayloadError) -> Int64? { try optionalInt(key).map(Int64.init) }
    /// A number that can't be negative (units, rates, a share, a battery level); nil when absent.
    func units(_ key: String) throws(PayloadError) -> Double? {
        let x = try optionalNumber(key)
        if let x, x < 0 { throw PayloadError("\(key) < 0") }
        return x
    }
}

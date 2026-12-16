// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// A Nightscout site's pump (docs/53 §3.1; contracts/sources/nightscout/devicestatus.json, treatments.json `pump`;
/// Android's `NsPump` the same): the newest `devicestatus` per device, the uploader told apart, and the treatments
/// mapped into THE pump model (contracts/pump). Pure: the source reads, this decides. What the data doesn't say stays
/// unknown, never a guess.
public enum NightscoutPump {
    /// Who writes the site's pump data: each says a different part of it (docs/53 §3.10).
    public enum Uploader: String, Sendable, CaseIterable {
        case aaps, trio, loop, openaps, tconnectsync, glooko, generic
    }

    /// What one read says: who uploads, the source's description, and the update for the hub.
    public struct Read: Sendable, Equatable {
        public var uploader: Uploader
        public var info: PumpSourceInfo
        public var update: PumpUpdate
    }

    public typealias Doc = [String: Any]

    public static let sourceId = "nightscout"

    /// The pump source's id for the site at `root`: one per site, so another site's (another person's) rows never mix
    /// into this one's and its replay ends when the site is left (`nightscout:` + FNV-1a 32 of the root, hex).
    public static func sourceId(root: String) -> String {
        var h: UInt32 = 0x811c_9dc5
        for b in root.utf8 {
            h ^= UInt32(b)
            h = h &* 0x0100_0193
        }
        let hex = String(h, radix: 16)
        return "\(sourceId):" + String(repeating: "0", count: 8 - hex.count) + hex
    }
    /// tconnectsync's `enteredBy` / `device` (its parser's `ENTERED_BY`).
    public static let tconnectsync = "Pump (tconnectsync)"
    /// Pump data older than this isn't a pump now (a loop given up, an old upload).
    public static let recentS: Int64 = 3 * 86_400
    /// A loop's evidence of closing the loop counts this long (Loop's 30-min temp basal, plus a cycle).
    public static let evidenceS: Int64 = 35 * 60
    static let mgdlPerMmol = 18.0182
    /// What a pod measures its insulin up to.
    static let podMeasures = 50.0

    static let loops: Set<Uploader> = [.aaps, .trio, .loop, .openaps]

    /// What each uploader can say (`PumpCaps`, docs/53 §3.10) and how fresh it is.
    public static func info(_ uploader: Uploader, model: String?) -> PumpSourceInfo {
        switch uploader {
        case .aaps, .trio, .loop, .openaps:
            return PumpSourceInfo(
                id: sourceId, model: model, algorithm: .phone,
                caps: PumpCaps(
                    liveRate: true, separatesAutoBoluses: true, sendsIob: true, sendsMinus: true, sendsMax: false,
                    liveBolus: false),
                rank: .online, everyS: 300, delayS: 60,
                // AAPS's own broadcast on the phone reads the same pump (PumpKin)
                system: uploader == .aaps ? "aaps" : nil)
        // Control-IQ runs on the pump; Tandem Source takes "a few minutes to many hours"
        case .tconnectsync:
            return PumpSourceInfo(
                id: sourceId, model: model ?? "tandem", algorithm: .pump,
                caps: PumpCaps(
                    liveRate: false, separatesAutoBoluses: true, sendsIob: false, sendsMinus: false, sendsMax: false,
                    liveBolus: false),
                rank: .online, everyS: 900, delayS: 3600, bolusWindowMin: 60)
        // Omnipod 5's algorithm runs on the pod; Glooko is history, ~40 min late
        case .glooko:
            return PumpSourceInfo(
                id: sourceId, model: model ?? "omnipod_5", algorithm: .pump,
                caps: PumpCaps(
                    liveRate: false, separatesAutoBoluses: false, sendsIob: false, sendsMinus: false, sendsMax: false,
                    liveBolus: false),
                rank: .online, everyS: 3600, delayS: 2400)
        case .generic:
            return PumpSourceInfo(
                id: sourceId, model: model, algorithm: .unknown,
                caps: PumpCaps(
                    liveRate: false, separatesAutoBoluses: false, sendsIob: true, sendsMinus: false, sendsMax: false,
                    liveBolus: false),
                rank: .online, everyS: 300, delayS: 120)
        }
    }

    /// The site's pump from `statuses` (`devicestatus` documents, any devices, any order), `treatments` (the window
    /// read plus each part's and long mode's newest) and `profile` (the newest profile document, nil = none) at `now`
    /// (epoch s); nil = no pump in the data. `windowFrom`: `treatments` hold every one created since then (the window
    /// read in full, not capped), so the update covers its doses and intervals (`coversOf`); nil = not known in full.
    public static func read(
        statuses: [Doc], treatments: [Doc], profile: Doc?, now: Int64, windowFrom: Int64? = nil
    ) -> Read? {
        let recent = now - recentS
        let docs = statuses.compactMap { d in time(d).map { ($0, d) } }.sorted { $0.0 < $1.0 }
        let pumpDocs = docs.filter { t, d in
            t >= recent && (obj(d, "pump") != nil || obj(d, "loop") != nil || obj(d, "openaps") != nil)
        }
        let chosen = pumpDocs.last
        let device = chosen.flatMap { text($0.1, "device") }
        let series = pumpDocs.filter { text($0.1, "device") == device }
        var seen = Set<String>()
        let txs = treatments.filter { bool($0, "isValid") != false }
            .compactMap { d in time(d).map { Tx(t: $0, doc: d) } }
            .filter { seen.insert($0.key).inserted }
        let lately = txs.filter { $0.t >= recent }
        let uploader: Uploader
        if let c = chosen {
            uploader = uploaderOf(c.1)
        } else if lately.contains(where: { text($0.doc, "enteredBy") == tconnectsync }) {
            uploader = .tconnectsync
        } else if lately.contains(where: { glooko($0.doc) }) {
            uploader = .glooko
        } else {
            return nil
        }
        let prof = Profile.of(profile)
        let newest = chosen?.1
        let model = model(uploader, newest, txs)
        let info = info(uploader, model: model)
        let c = Ctx(uploader: uploader, txs: stable(txs), profile: prof, now: now)
        let automation = automation(c, series)
        let modes = modes(c)
        let intervals = intervals(c, automation, modes)
        let parts = parts(c, model)
        let doses = doses(c)
        // the pump's last contact; a history uploader's newest event too (tconnectsync's devicestatus comes once a day)
        let docT: Int64? = chosen.map { t, d in
            // AAPS sends `pump: {}` once its pump is over an hour out of touch: the last contact it said stands
            if uploader == .aaps { return series.compactMap { pumpTime(uploader, $0.1) }.max() ?? t }
            return pumpTime(uploader, d) ?? t
        }
        let txT: Int64? =
            uploader == .tconnectsync || uploader == .glooko
            ? lately.filter { $0.fromUploader(uploader) }.map(\.t).max() : nil
        guard let statusT = [docT, txT].compactMap({ $0 }).max() else { return nil }
        let iob = info.caps.sendsIob ? series.compactMap { iobOf(uploader, $0.1, $0.0) } : []
        let status = PumpStatus(
            t: statusT, model: model, algorithm: info.algorithm, automation: automation,
            delivery: deliveryNow(c, newest, statusT, intervals),
            iob: iob.last.map { PumpIob(units: $0.units, counts: iobCounts(uploader, newest), t: $0.t) },
            insulin: newest.flatMap { insulinOf($0, docT ?? statusT, pod: pod(model)) },
            battery: newest.flatMap { batteryOf($0, docT ?? statusT) },
            controller: info.algorithm == .phone ? chosen.flatMap { controllerOf($0.1, $0.0) } : nil)
        return Read(
            uploader: uploader, info: info,
            update: PumpUpdate(
                status: status, iob: iob, doses: doses, intervals: intervals, modes: modes, parts: parts,
                covers: coversOf(c, windowFrom: windowFrom)))
    }

    /// The span the window mirrors in full: from its first temp basal to now, its doses and intervals are all the site
    /// has, so the hub drops the ones there it no longer lists (an SMB or temp basal deleted or edited on the site).
    /// Before that first temp a stretch at the profile's basal after an older temp isn't known (that temp is outside the
    /// window), so nothing earlier is cleared; no temp in the window, nothing.
    static func coversOf(_ c: Ctx, windowFrom: Int64?) -> PumpSpan? {
        guard let from = windowFrom else { return nil }
        let first = c.txs.filter { $0.t >= from && ($0.event == "Temp Basal" || $0.event == "Temporary Basal") }
            .map(\.t).min()
        return first.map { PumpSpan(from: $0, to: c.now) }
    }

    /// Sorted by time, ties kept in their order (Kotlin's sortedBy).
    static func stable(_ txs: [Tx]) -> [Tx] {
        txs.enumerated().sorted { ($0.element.t, $0.offset) < ($1.element.t, $1.offset) }.map(\.element)
    }

    // MARK: - the uploader

    /// Who wrote this `devicestatus` (its `device` and its blocks; docs/53 §3.1).
    public static func uploaderOf(_ d: Doc) -> Uploader {
        let device = text(d, "device") ?? ""
        let openaps = obj(d, "openaps")
        if obj(d, "loop") != nil { return .loop }
        if let o = openaps {
            if device.hasPrefix("Trio") || o["dosingMode"] != nil { return .trio }
            if device.range(of: "iAPS", options: .caseInsensitive) != nil { return .trio }
            if device.range(of: "freeaps", options: .caseInsensitive) != nil { return .trio }
            if d["uploaderBattery"] != nil || obj(obj(d, "pump"), "extended") != nil { return .aaps }
            return .openaps
        }
        if device == tconnectsync { return .tconnectsync }
        if device.contains("glooko") { return .glooko }
        return .generic
    }

    static func glooko(_ d: Doc) -> Bool {
        d["glookoGuid"] != nil || d["glookoPumpState"] != nil || (text(d, "enteredBy")?.contains("glooko") ?? false)
    }

    /// The pump's family where the data names it: pods and patches get the pod badge.
    static func model(_ uploader: Uploader, _ d: Doc?, _ txs: [Tx]) -> String? {
        let pump = obj(d, "pump")
        let words = [
            text(pump, "manufacturer"), text(pump, "model"),
            txs.last(where: { text($0.doc, "pumpType") != nil }).flatMap { text($0.doc, "pumpType") },
            text(obj(pump, "extended"), "PumpType"), text(obj(d, "configuration"), "pump"),
        ].compactMap { $0 }.joined(separator: " ").lowercased()
        if words.contains("omnipod") || words.contains("insulet") || words.contains("dash") || words.contains("eros") {
            return "omnipod"
        }
        if words.contains("medtrum") { return "medtrum" }
        if words.contains("tandem") || uploader == .tconnectsync { return "tandem" }
        if words.contains("dana") { return "dana" }
        if words.contains("combo") || words.contains("insight") || words.contains("accu") { return "accu_chek" }
        if words.contains("medtronic") || words.contains("minimed") { return "minimed" }
        if uploader == .glooko { return "omnipod_5" }
        return nil
    }

    static func pod(_ model: String?) -> Bool { model == "omnipod" || model == "omnipod_5" || model == "medtrum" }

    // MARK: - status parts

    /// The pump's last contact: AAPS's `pump.status.timestamp` (its `clock` is the upload), else `pump.clock`.
    static func pumpTime(_ uploader: Uploader, _ d: Doc) -> Int64? {
        guard let pump = obj(d, "pump") else { return nil }
        let s = uploader == .aaps ? text(obj(pump, "status"), "timestamp") ?? text(pump, "clock") : text(pump, "clock")
        return s.flatMap(iso)
    }

    static func iobOf(_ uploader: Uploader, _ d: Doc, _ t: Int64) -> IobPoint? {
        let o: Doc?
        switch uploader {
        case .loop: o = obj(obj(d, "loop"), "iob")
        case .aaps, .trio, .openaps:
            let oa = obj(d, "openaps")
            o = obj(oa, "iob") ?? ((oa?["iob"] as? [Any])?.first as? Doc)
        default: o = obj(obj(d, "pump"), "iob")
        }
        guard let o else { return nil }
        let units: Double?
        switch uploader {
        case .generic, .glooko, .tconnectsync: units = num(o, "iob") ?? num(o, "bolusiob")
        default: units = num(o, "iob")
        }
        guard let units else { return nil }
        let at = (text(o, "timestamp") ?? text(o, "time")).flatMap(iso) ?? t
        return IobPoint(t: at, units: units)
    }

    static func iobCounts(_ uploader: Uploader, _ d: Doc?) -> IobCounts {
        switch uploader {
        case .aaps, .trio, .loop, .openaps: return .net
        default: return num(obj(obj(d, "pump"), "iob"), "iob") == nil ? .bolus : .delivered
        }
    }

    /// `pump.reservoir`. Omnipod's rule: a pod measures only up to `podMeasures` U, so a pod above it is "at least 50":
    /// AAPS 4.0.1's "50+ U" (`reservoir_display_override`), the 75 stand-in older AAPS sent, Loop leaving the reservoir
    /// out for an Insulet pump (Nightscout's own rule, pump.js).
    static func insulinOf(_ d: Doc, _ t: Int64, pod: Bool) -> PumpInsulin? {
        guard let pump = obj(d, "pump") else { return nil }
        if let o = text(pump, "reservoir_display_override"),
            let m = o.firstMatch(of: /^\s*(\d+(?:\.\d+)?)\s*\+/), let floor = Double(m.1)
        {
            return PumpInsulin(units: nil, atLeast: floor, t: t)
        }
        let units = num(pump, "reservoir")
        if pod && (units ?? 0) > podMeasures { return PumpInsulin(units: nil, atLeast: podMeasures, t: t) }
        if units == nil && text(pump, "manufacturer") == "Insulet" {
            return PumpInsulin(units: nil, atLeast: podMeasures, t: t)
        }
        return units.map { PumpInsulin(units: $0, t: t) }
    }

    static func batteryOf(_ d: Doc, _ t: Int64) -> PumpBattery? {
        guard let b = obj(obj(d, "pump"), "battery") else { return nil }
        // Trio writes 100 for a pump that reports no battery (a pod), with display false
        if bool(b, "display") == false { return nil }
        guard let pct = num(b, "percent"), pct > 0 else { return nil }
        return PumpBattery(pct: pct, t: t)
    }

    /// The phone that runs the loop: AAPS's `uploaderBattery` / `isCharging`, the others' `uploader`.
    static func controllerOf(_ d: Doc, _ t: Int64) -> PumpBattery? {
        let up = obj(d, "uploader")
        guard let pct = num(d, "uploaderBattery") ?? num(up, "battery") else { return nil }
        return PumpBattery(pct: pct, charging: bool(d, "isCharging") ?? bool(up, "isCharging"), t: t)
    }

    // MARK: - automation

    /// The automation level now: Trio's `dosingMode`; AAPS's running mode (`OpenAPS Offline` `mode`); Loop's profile
    /// (`loopSettings.dosingEnabled`) or a manual temp running; OpenAPS's enacted temps; Glooko's newest pump-state
    /// note. Else unknown (Control-IQ through tconnectsync: docs/54 "Risks").
    static func automation(_ c: Ctx, _ series: [(Int64, Doc)]) -> PumpAutomation {
        let unknown = PumpAutomation(state: .unknown, t: series.last?.0 ?? c.txs.last?.t ?? c.now)
        switch c.uploader {
        case .trio:
            let modes = series.compactMap { t, d in text(obj(d, "openaps"), "dosingMode").map { (t, $0) } }
            guard let (t, m) = modes.last else { return evidence(c, series) ?? unknown }
            let since = modes.reversed().prefix { $0.1 == m }.last!.0
            let pick: (Automation, String)
            switch m {
            case "closed": pick = (.automatic, "Closed loop")
            case "open": pick = (.manual, "Open loop")
            case "lowGlucoseSuspend": pick = (.limited, "Low glucose suspend")
            case "basalTesting": pick = (.limited, "Basal testing")
            default: return PumpAutomation(state: .unknown, t: t)
            }
            return PumpAutomation(state: pick.0, name: pick.1, since: since, t: t)
        case .aaps:
            if let (m, start) = aapsMode(c), let (state, name) = aapsAutomation(m) {
                return PumpAutomation(state: state, name: name, since: start, t: max(start, series.last?.0 ?? start))
            }
            return evidence(c, series) ?? unknown
        // Loop says it only in its profile (`loopSettings.dosingEnabled`): its enacted temp shows in open loop too
        case .loop:
            if let m = manualTemp(c) { return m }
            guard let on = c.profile?.dosingEnabled else { return unknown }
            let since = c.profile?.t
            return PumpAutomation(
                state: on ? .automatic : .manual, name: on ? "Closed loop" : "Open loop", since: since,
                t: max(since ?? 0, unknown.t))
        case .openaps:
            return evidence(c, series) ?? unknown
        case .glooko:
            guard let n = c.txs.last(where: { text(obj($0.doc, "glookoPumpState"), "mode") != nil }) else {
                return unknown
            }
            let pick: (Automation, String)
            switch text(obj(n.doc, "glookoPumpState"), "mode") {
            case "automatic", "activity": pick = (.automatic, "Automated mode")
            case "limited": pick = (.limited, "Limited")
            case "manual": pick = (.manual, "Manual mode")
            default: return unknown
            }
            return PumpAutomation(state: pick.0, name: pick.1, since: n.t, t: n.end ?? n.t)
        default:
            return unknown
        }
    }

    /// A manual temp basal running (Loop's `automatic: false`, not a suspend).
    static func manualTemp(_ c: Ctx) -> PumpAutomation? {
        guard let tb = c.txs.last(where: { $0.event == "Temp Basal" }),
            bool(tb.doc, "automatic") == false, text(tb.doc, "reason")?.lowercased() != "suspend", tb.durationS > 0,
            tb.t + tb.durationS > c.now
        else { return nil }
        return PumpAutomation(state: .manual, name: "Manual temp basal", since: tb.t, t: tb.t)
    }

    /// OpenAPS (and an AAPS without running modes): the loop enacting by itself lately (oref enacts only closed).
    static func evidence(_ c: Ctx, _ series: [(Int64, Doc)]) -> PumpAutomation? {
        let from = c.now - evidenceS
        let enacted = series.last { t, d in
            let e = obj(obj(d, "loop"), "enacted") ?? obj(obj(d, "openaps"), "enacted")
            return t >= from && e != nil && bool(e, "received") != false
        }
        let dose = c.txs.last { tx in
            tx.t >= from
                && ((tx.event == "Temp Basal" && bool(tx.doc, "automatic") == true)
                    || ((num(tx.doc, "insulin") ?? 0) > 0 && automaticDose(tx.doc)))
        }
        guard let t = [enacted?.0, dose?.t].compactMap({ $0 }).max() else { return nil }
        return PumpAutomation(state: .automatic, name: "Closed loop", since: nil, t: t)
    }

    static let aapsTemporary: Set<String> = [
        "SUPER_BOLUS", "DISCONNECTED_PUMP", "SUSPENDED_BY_PUMP", "SUSPENDED_BY_USER", "SUSPENDED_BY_DST",
    ]

    /// AAPS's running mode at now: a temporary one (a suspend, a disconnect, a superbolus) over the lasting one.
    static func aapsMode(_ c: Ctx) -> (String, Int64)? {
        let all = c.txs.filter { $0.event == "OpenAPS Offline" && text($0.doc, "mode") != nil && $0.t <= c.now }
        if let tmp = all.last(where: { tx in
            aapsTemporary.contains(text(tx.doc, "mode")!) && tx.durationS > 0 && tx.t + tx.durationS > c.now
        }) {
            return (text(tmp.doc, "mode")!, tmp.t)
        }
        guard let lasting = all.last(where: { !aapsTemporary.contains(text($0.doc, "mode")!) }) else { return nil }
        return (text(lasting.doc, "mode")!, lasting.t)
    }

    /// AAPS's running modes (`RM.Mode`) as automation; nil = says nothing of it.
    static func aapsAutomation(_ mode: String) -> (Automation, String)? {
        switch mode {
        case "CLOSED_LOOP": return (.automatic, "Closed loop")
        case "CLOSED_LOOP_LGS": return (.limited, "LGS")
        case "OPEN_LOOP": return (.manual, "Open loop")
        case "DISABLED_LOOP": return (.off, "Loop disabled")
        case "SUSPENDED_BY_USER", "SUSPENDED_BY_DST": return (.off, "Loop suspended")
        case "SUPER_BOLUS": return (.manual, "Superbolus")
        case "DISCONNECTED_PUMP": return (.off, "Pump disconnected")
        case "SUSPENDED_BY_PUMP": return (.off, "Pump suspended")
        default: return nil
        }
    }

    // MARK: - delivery

    /// Temp basal records into intervals (`PumpDelivery.fromTemps`: a cancel, a 0 temp, absolute over percent), a
    /// percent from the profile's basal then, the gaps at the profile's basal (split where its schedule changes),
    /// suspends (Loop's `reason: suspend`, AAPS's suspend types, `Suspend Pump` / `Basal Suspension` / `PumpSuspend`
    /// until the resume), a loop's temps as automated unless manual, a history uploader's segments by what set them.
    static func intervals(_ c: Ctx, _ auto: PumpAutomation, _ modes: [PumpMode]) -> [DeliveryInterval] {
        let temps = c.txs.filter { $0.event == "Temp Basal" || $0.event == "Temporary Basal" }
        let loop = loops.contains(c.uploader)
        let records = temps.map { tx -> TempRecord in
            let d = tx.doc
            let type = text(d, "type")
            let suspend =
                text(d, "reason")?.lowercased() == "suspend" || type == "PUMP_SUSPEND"
                || type == "EMULATED_PUMP_SUSPEND"
            let percent = num(d, "percent")
            // `absolute`, else `rate` (AAPS's is always the absolute rate; a careportal percent temp's isn't)
            let rateIsAbsolute = c.uploader == .aaps || (text(d, "temp") != "percentage" && percent == nil)
            let absolute = num(d, "absolute") ?? (rateIsAbsolute ? num(d, "rate") : nil)
            let fromPercent = percent.flatMap { p in c.profile?.basal(tx.t).map { $0 * (100 + p) / 100 } }
            return TempRecord(
                t: tx.t, durationMin: Double(tx.durationS) / 60, absolute: absolute ?? fromPercent, percent: percent,
                suspend: suspend)
        }
        let suspends = suspendSpans(c)
        let base = PumpDelivery.fromTemps(records, scheduled: nil, now: c.now)
        // a manual temp: Loop's `automatic: false`, or one a person entered (the careportal), not the loop app
        let manualTemps = Set(
            temps.filter { bool($0.doc, "automatic") == false || !$0.fromUploader(c.uploader) }.map(\.t))
        // tconnectsync and Glooko send every basal segment as a temp basal, saying what set it
        var segments: [Int64: DeliveryKind] = [:]
        for tx in temps { if let k = segmentKind(c.uploader, tx.doc) { segments[tx.t] = k } }
        var out: [DeliveryInterval] = []
        for iv in base {
            switch iv.kind {
            case .scheduled:
                out += scheduled(c, iv.start, iv.end)
            case .temp:
                var x = iv
                if let seg = segments[iv.start] {
                    x.kind = seg
                    x.percent = nil
                    x.why = nil
                } else if !(manualTemps.contains(iv.start) || !loop || inManual(auto, modes, iv.start)) {
                    x.kind = .automated
                }
                out.append(x)
            default:
                out.append(iv)
            }
        }
        // a pump's suspend cuts what ran into it; what started inside it never ran (the gap before the first record
        // isn't known: nothing is drawn there)
        let merged =
            out
            .filter { iv in !suspends.contains { s in iv.start >= s.start && iv.start < (s.end ?? .max) } }
            .map { iv -> DeliveryInterval in
                let cut = suspends.filter { s in s.start > iv.start && s.start < (iv.end ?? .max) }.map(\.start).min()
                var x = iv
                if let cut { x.end = cut }
                return x
            }
        return (merged + suspends).enumerated().sorted { ($0.element.start, $0.offset) < ($1.element.start, $1.offset) }
            .map(\.element)
    }

    /// A history uploader's basal segment: what set it (tconnectsync's `reason`, Glooko's `glookoBasalType`).
    static func segmentKind(_ u: Uploader, _ d: Doc) -> DeliveryKind? {
        switch u {
        case .tconnectsync:
            switch text(d, "reason") {
            case "Profile": return .scheduled
            case "Algorithm", "TempRateAndAlgorithm": return .automated
            case "TempRate": return .temp
            case "Suspended": return .suspended
            default: return nil
            }
        case .glooko:
            switch text(d, "glookoBasalType") {
            case "delivered": return .automated
            case "temporary": return .temp
            case "suspended": return .suspended
            default: return nil
            }
        default: return nil
        }
    }

    static func inManual(_ auto: PumpAutomation, _ modes: [PumpMode], _ t: Int64) -> Bool {
        if (auto.state == .manual || auto.state == .off) && (auto.since ?? .max) <= t { return true }
        return modes.contains { $0.kind == .manual && $0.start <= t && ($0.end ?? .max) > t }
    }

    static let suspendEvents: Set<String> = ["Suspend Pump", "Basal Suspension"]
    static let resumeEvents: Set<String> = ["Resume Pump", "Basal Resume"]

    /// `Suspend Pump` / `Basal Suspension` (Trio's and OpenAPS's `PumpSuspend` note) to the resume.
    static func suspendSpans(_ c: Ctx) -> [DeliveryInterval] {
        func suspend(_ tx: Tx) -> Bool {
            suspendEvents.contains(tx.event ?? "")
                || (tx.event == "Note" && (text(tx.doc, "notes")?.hasPrefix("PumpSuspend") ?? false))
        }
        func resume(_ tx: Tx) -> Bool {
            resumeEvents.contains(tx.event ?? "")
                || (tx.event == "Note" && (text(tx.doc, "notes")?.hasPrefix("PumpResume") ?? false))
        }
        let events = c.txs.filter { suspend($0) || resume($0) }
        var out: [DeliveryInterval] = []
        for (i, tx) in events.enumerated() where suspend(tx) {
            let end = events[(i + 1)...].first(where: resume)?.t
            out.append(DeliveryInterval(kind: .suspended, start: tx.t, end: end, rate: 0, why: suspendWhy(tx.doc)))
        }
        // Omnipod 5's automated delivery paused before a low (Glooko's pump-state notes)
        for tx in c.txs where text(obj(tx.doc, "glookoPumpState"), "state") == "paused" {
            out.append(DeliveryInterval(kind: .suspended, start: tx.t, end: tx.end, rate: 0, why: .low))
        }
        return out
    }

    /// tconnectsync's reasons (Tandem's `suspendReason`): before a low, an alarm or fault, or hers; else not said.
    static func suspendWhy(_ d: Doc) -> SuspendWhy? {
        let r = text(d, "reason") ?? text(d, "notes") ?? ""
        if r.contains("AutoSuspendByPlgs") { return .low }
        if r.contains("TerminatedByAlarm") || r.contains("TerminatedByMalfunction") { return .fault }
        if r.contains("UserAborted") { return .person }
        return nil
    }

    /// A gap at the profile's basal, split where its schedule changes; unknown without a profile.
    static func scheduled(_ c: Ctx, _ start: Int64, _ end: Int64?) -> [DeliveryInterval] {
        guard let p = c.profile else { return [DeliveryInterval(kind: .scheduled, start: start, end: end)] }
        let stop = end ?? c.now
        var out: [DeliveryInterval] = []
        var t = start
        while true {
            let next = p.nextChange(t)
            if next >= stop || out.count > 200 {
                out.append(DeliveryInterval(kind: .scheduled, start: t, end: end, rate: p.basal(t)))
                break
            }
            out.append(DeliveryInterval(kind: .scheduled, start: t, end: next, rate: p.basal(t)))
            t = next
        }
        return out
    }

    /// What the basal does now: AAPS's own (`pump.extended`) where it sends it, else the interval running at the status
    /// time; a pump that says it is suspended is suspended.
    static func deliveryNow(_ c: Ctx, _ d: Doc?, _ t: Int64, _ intervals: [DeliveryInterval]) -> PumpDeliveryNow? {
        let pump = obj(d, "pump")
        let ext = obj(pump, "extended")
        let running = intervals.last { $0.start <= t && ($0.end ?? .max) > t }
        // Loop's `pump.suspended`, OpenAPS's `pump.status.suspended`; Trio's says true when the state is unknown
        let suspended =
            bool(pump, "suspended") == true || (c.uploader != .trio && bool(obj(pump, "status"), "suspended") == true)
        if suspended || running?.kind == .suspended {
            return PumpDeliveryNow(
                kind: .suspended, why: running?.why ?? (suspended ? .person : nil), rate: 0,
                until: running?.expectedEnd,
                t: t)
        }
        if c.uploader == .aaps, let ext {
            // a zero temp leaves its rate out (AAPS skips zeros): its time left still says it runs
            let remaining = num(ext, "TempBasalRemaining")
            if num(ext, "TempBasalAbsoluteRate") != nil || remaining != nil {
                let until = remaining.map { t + Int64(($0 * 60).rounded()) }
                return PumpDeliveryNow(
                    kind: running?.kind == .temp ? .temp : .automated, rate: num(ext, "TempBasalAbsoluteRate") ?? 0,
                    until: until, t: t)
            }
            if let base = num(ext, "BaseBasalRate") { return PumpDeliveryNow(kind: .scheduled, rate: base, t: t) }
        }
        guard let running else { return nil }
        return PumpDeliveryNow(
            kind: running.kind, why: running.why, rate: running.rate, until: running.expectedEnd, t: t)
    }

    // MARK: - automatic doses

    /// The loop's own boluses (SMBs, automatic boluses, Control-IQ's): the automatic-dose guard's, never treatments.
    static func doses(_ c: Ctx) -> [AutoDose] {
        c.txs.compactMap { tx in
            guard let u = num(tx.doc, "insulin"), u > 0, tx.event != "Temp Basal", tx.event != "Temporary Basal",
                automaticDose(tx.doc)
            else { return nil }
            return AutoDose(t: tx.t, units: u, bolus: true)
        }
    }

    static func automaticDose(_ d: Doc) -> Bool {
        AutomaticDose.nightscout(
            eventType: text(d, "eventType"), isSMB: bool(d, "isSMB"), type: text(d, "type"),
            automatic: bool(d, "automatic"), notes: text(d, "notes"))
    }

    // MARK: - modes

    /// The temporary modes, with the vendor's words and values: `Temporary Target` (AAPS, Trio), `Temporary Override`
    /// (Loop), `Exercise` / `Sleep` (Trio's overrides, tconnectsync), `Profile Switch` ≠ 100 % with a duration (AAPS),
    /// AAPS's running modes, Glooko's Omnipod 5 modes. A target whose direction can't be told is left out.
    static func modes(_ c: Ctx) -> [PumpMode] {
        var out: [PumpMode] = []
        let loop = loops.contains(c.uploader)
        let targets = c.txs.filter { $0.event == "Temporary Target" }
        for (i, tx) in targets.enumerated() {
            if tx.durationS <= 0 { continue }  // a cancel: it ends the one before
            let d = tx.doc
            guard let top = mgdl(num(d, "targetTop"), d) else { continue }
            let bottom = mgdl(num(d, "targetBottom"), d) ?? top
            let target = (top + bottom) / 2
            let reason = (text(d, "reason") ?? text(d, "notes")).flatMap { $0.isEmpty ? nil : $0 }
            var kind: ModeKind?
            if let r = reason,
                r.range(of: "activity|exercise|sport|hypo", options: [.regularExpression, .caseInsensitive]) != nil
            {
                kind = .less
            } else if let r = reason,
                r.range(of: "eating soon|pre-?meal", options: [.regularExpression, .caseInsensitive]) != nil
            {
                kind = .more
            } else if let normal = c.profile?.target(tx.t) {
                kind = target > normal ? .less : target < normal ? .more : nil
            }
            guard let kind else { continue }
            let cut = targets[(i + 1)...].first?.t
            out.append(timed(c.now, tx, kind, reason ?? "Temporary target", target: target, cutAt: cut))
        }
        for tx in c.txs where tx.event == "Temporary Override" {
            let d = tx.doc
            let factor = num(d, "insulinNeedsScaleFactor") ?? 1
            let range = (d["correctionRange"] as? [Any])?.compactMap { numberOf($0) }
            let target = range.flatMap { $0.count == 2 ? ($0[0] + $0[1]) / 2 : nil }
            let name = text(d, "reason").flatMap { $0.isEmpty ? nil : $0 }
            var kind: ModeKind?
            if factor < 1 {
                kind = .less
            } else if factor > 1 {
                kind = .more
            } else if let n = name, n.range(of: "pre-?meal", options: [.regularExpression, .caseInsensitive]) != nil {
                kind = .more
            } else if let target, let n = c.profile?.target(tx.t) {
                kind = target > n ? .less : target < n ? .more : nil
            }
            guard let kind else { continue }
            out.append(
                timed(
                    c.now, tx, kind, name ?? "Override", target: target,
                    percent: factor != 1 ? round1(factor * 100) : nil,
                    open: text(d, "durationType") == "indefinite"))
        }
        // Exercise / Sleep: a mode only when a loop or the pump's uploader wrote it (else her own exercise entry)
        for tx in c.txs where tx.event == "Exercise" || tx.event == "Sleep" || tx.event == "Sleeping" {
            guard tx.fromUploader(c.uploader), loop || c.uploader == .tconnectsync else { continue }
            let d = tx.doc
            let words = (text(d, "notes") ?? text(d, "reason")).flatMap { $0.isEmpty ? nil : $0 }
            let running = words?.range(of: "Not Ended", options: .caseInsensitive) != nil
            let name = words?.replacingOccurrences(
                of: #"\s*-\s*Not Ended"#, with: "", options: [.regularExpression, .caseInsensitive]
            ).trimmingCharacters(in: .whitespaces)
            if tx.event != "Exercise" {
                out.append(timed(c.now, tx, .sleep, name ?? "Sleep", open: running))
                continue
            }
            // Trio's override: its preset (the profile's overridePresets) says the direction; the rest is Exercise
            let preset = name.flatMap { n in c.profile?.presets.first { $0.name == n } }
            let pct = preset?.percentage
            let kind: ModeKind = (pct ?? 0) > 100 ? .more : .less
            // Trio's open-ended override is uploaded as 43 200 min (30 days)
            let open = running || (c.uploader == .trio && tx.durationS >= 43_200 * 60)
            out.append(
                timed(
                    c.now, tx, kind, name ?? "Exercise", target: preset?.target, percent: pct == 100 ? nil : pct,
                    open: open))
        }
        for tx in c.txs where tx.event == "Profile Switch" {
            guard let pct = num(tx.doc, "percentage"), pct != 100, tx.durationS > 0 else { continue }
            out.append(timed(c.now, tx, pct < 100 ? .less : .more, "Profile switch", percent: pct))
        }
        if c.uploader == .aaps { out += aapsModes(c) }
        if c.uploader == .glooko { out += glookoModes(c) }
        return out.enumerated().sorted { ($0.element.start, $0.offset) < ($1.element.start, $1.offset) }.map(\.element)
    }

    /// AAPS's running modes as modes: LGS limited, open loop / disabled / a superbolus manual, a disconnect a pause.
    static func aapsModes(_ c: Ctx) -> [PumpMode] {
        let all = c.txs.filter { $0.event == "OpenAPS Offline" && text($0.doc, "mode") != nil }
        var out: [PumpMode] = []
        for (i, tx) in all.enumerated() {
            let m = text(tx.doc, "mode")!
            let temporary = aapsTemporary.contains(m)
            // a lasting mode runs until the next lasting one (a suspend over it doesn't end it); a temporary one until
            // its set end or the next mode
            let next = all[(i + 1)...].first { temporary || !aapsTemporary.contains(text($0.doc, "mode")!) }?.t
            let kind: ModeKind
            var by: ModeBy = .person
            switch m {
            case "CLOSED_LOOP_LGS": kind = .limited
            case "OPEN_LOOP", "DISABLED_LOOP", "SUPER_BOLUS", "SUSPENDED_BY_USER", "SUSPENDED_BY_DST": kind = .manual
            case "DISCONNECTED_PUMP": kind = .pause
            case "SUSPENDED_BY_PUMP":
                kind = .pause
                by = .pump
            default: continue
            }
            if bool(tx.doc, "autoForced") == true { by = .automation }
            let expected = temporary && tx.durationS > 0 ? tx.t + tx.durationS : nil
            let end = [next, expected.flatMap { $0 <= c.now ? $0 : nil }].compactMap { $0 }.min()
            out.append(
                PumpMode(
                    id: tx.key, kind: kind, name: aapsAutomation(m)?.1, start: tx.t, expectedEnd: expected, end: end,
                    by: by
                ))
        }
        return out
    }

    /// Glooko's Omnipod 5 pump-state notes (nightscout-connect): manual, limited, activity.
    static func glookoModes(_ c: Ctx) -> [PumpMode] {
        c.txs.compactMap { tx in
            guard let s = obj(tx.doc, "glookoPumpState") else { return nil }
            let pick: (ModeKind, String)
            switch text(s, "mode") {
            case "manual": pick = (.manual, "Manual mode")
            case "limited": pick = (.limited, "Limited")
            case "activity": pick = (.less, "Activity")
            default: return nil
            }
            return PumpMode(
                id: tx.key, kind: pick.0, name: pick.1, start: tx.t, expectedEnd: tx.end, end: tx.end, by: .person)
        }
    }

    /// A mode from its start for its duration (cut by the next of its kind); `open` = until it's said to end.
    static func timed(
        _ now: Int64, _ tx: Tx, _ kind: ModeKind, _ name: String?, target: Double? = nil, percent: Double? = nil,
        open: Bool = false, cutAt: Int64? = nil
    ) -> PumpMode {
        let expected = open || tx.durationS <= 0 ? nil : tx.t + tx.durationS
        // its actual end: cut by the next, or its set end once passed (nil while it runs)
        let end = [cutAt, expected.flatMap { $0 <= now ? $0 : nil }].compactMap { $0 }.min()
        return PumpMode(
            id: tx.key, kind: kind, name: name, target: target.map(round1), percent: percent, start: tx.t,
            expectedEnd: expected, end: end, by: .person)
    }

    static func mgdl(_ v: Double?, _ d: Doc) -> Double? {
        guard let v else { return nil }
        let mmol = (text(d, "units")?.lowercased().contains("mmol") ?? false) || v < 30
        return mmol ? v * mgdlPerMmol : v
    }

    /// Half away from zero to one decimal (Kotlin's Math.round for these positive values).
    static func round1(_ v: Double) -> Double { (v * 10).rounded(.toNearestOrAwayFromZero) / 10 }

    // MARK: - parts

    /// `Site Change`, `Insulin Change`, `Pump Battery Change`: the parts' sessions (a pod's site lasts 3 days).
    static func parts(_ c: Ctx, _ model: String?) -> [PumpPart] {
        c.txs.compactMap { tx in
            let kind: PartKind
            switch tx.event {
            case "Site Change": kind = .site
            case "Insulin Change": kind = .insulin
            case "Pump Battery Change": kind = .battery
            default: return nil
            }
            let by: PartBy = tx.fromUploader(c.uploader) ? .pump : .person
            guard kind == .site else { return PumpPart(kind: kind, start: tx.t, by: by) }
            let pod = pod(model)
            // a system that only says *Omnipod* doesn't say which: the type stays open, the pod's 3 days don't
            return PumpPart(
                kind: kind, look: pod ? .pod : nil, type: pod ? PumpSets.only(model: model)?.id : nil,
                lifeDays: pod ? 3 : nil, start: tx.t,
                by: by)
        }
    }

    // MARK: - the profile

    /// The newest profile document's default profile: basal and target by local time, Trio's override presets.
    public struct Profile {
        public struct Preset {
            public var name: String
            public var percentage: Double?
            public var target: Double?
        }

        var basalList: [(Int, Double)]
        var targets: [(Int, Double)]
        var zone: TimeZone
        public var presets: [Preset]
        /// Loop's closed loop switch (`loopSettings.dosingEnabled`), nil = not said.
        public var dosingEnabled: Bool?
        /// When the profile was saved (epoch s).
        public var t: Int64?

        var calendar: Calendar {
            var c = Calendar(identifier: .gregorian)
            c.timeZone = zone
            return c
        }

        /// The scheduled basal at `t` (u/h), nil = none.
        public func basal(_ t: Int64) -> Double? { at(basalList, t) }

        /// Her usual target at `t` (mg/dL, the middle of low and high), nil = none.
        public func target(_ t: Int64) -> Double? { at(targets, t) }

        func secondOfDay(_ t: Int64) -> Int {
            let date = Date(timeIntervalSince1970: TimeInterval(t))
            let start = calendar.startOfDay(for: date)
            return Int(date.timeIntervalSince(start))
        }

        /// The next time after `t` the basal schedule changes.
        public func nextChange(_ t: Int64) -> Int64 {
            let cal = calendar
            let date = Date(timeIntervalSince1970: TimeInterval(t))
            let day = cal.startOfDay(for: date)
            let sec = Int(date.timeIntervalSince(day))
            if let next = basalList.map(\.0).first(where: { $0 > sec }) {
                return Int64(at(day, next).timeIntervalSince1970)
            }
            let tomorrow = cal.date(byAdding: .day, value: 1, to: day)!
            return Int64(at(tomorrow, basalList.first?.0 ?? 0).timeIntervalSince1970)
        }

        /// A wall-clock second of the day on `day` (as java.time's plusSeconds on the day's start).
        func at(_ day: Date, _ seconds: Int) -> Date { day.addingTimeInterval(TimeInterval(seconds)) }

        func at(_ list: [(Int, Double)], _ t: Int64) -> Double? {
            guard !list.isEmpty else { return nil }
            let sec = secondOfDay(t)
            return (list.last { $0.0 <= sec } ?? list.last!).1
        }

        public static func of(_ doc: Doc?) -> Profile? {
            guard let doc, let store = obj(doc, "store") else { return nil }
            let name = text(doc, "defaultProfile")
            guard let p = name.flatMap({ obj(store, $0) }) ?? store.values.first as? Doc else { return nil }
            let zone = text(p, "timezone").flatMap(TimeZone.init(identifier:)) ?? TimeZone(identifier: "UTC")!
            let mmol = (text(p, "units") ?? text(doc, "units"))?.lowercased().contains("mmol") ?? false
            func schedule(_ k: String) -> [(Int, Double)] {
                ((p[k] as? [Any]) ?? []).compactMap { e -> (Int, Double)? in
                    guard let o = e as? Doc, let v = num(o, "value") else { return nil }
                    guard let s = num(o, "timeAsSeconds").map({ Int($0) }) ?? text(o, "time").flatMap(hhmm) else {
                        return nil
                    }
                    return (s, v)
                }.sorted { $0.0 < $1.0 }
            }
            let low = schedule("target_low")
            let high = schedule("target_high")
            let targets = low.map { s, v -> (Int, Double) in
                let h = (high.last { $0.0 <= s } ?? high.first)?.1 ?? v
                let mid = (v + h) / 2
                return (s, mmol || mid < 30 ? mid * mgdlPerMmol : mid)
            }
            let presets = ((doc["overridePresets"] as? [Any]) ?? []).compactMap { e -> Preset? in
                guard let o = e as? Doc, let n = text(o, "name") else { return nil }
                return Preset(name: n, percentage: num(o, "percentage"), target: num(o, "target"))
            }
            let saved = time(doc) ?? text(doc, "startDate").flatMap(iso)
            return Profile(
                basalList: schedule("basal"), targets: targets, zone: zone, presets: presets,
                dosingEnabled: bool(obj(doc, "loopSettings"), "dosingEnabled"), t: saved)
        }

        static func hhmm(_ s: String) -> Int? {
            let parts = s.split(separator: ":")
            guard let h = parts.first.flatMap({ Int($0) }) else { return nil }
            let m = parts.count > 1 ? Int(parts[1]) ?? 0 : 0
            return h * 3600 + m * 60
        }
    }

    // MARK: - documents

    struct Ctx {
        var uploader: Uploader
        var txs: [Tx]
        var profile: Profile?
        var now: Int64
    }

    /// A treatment with its time and duration.
    struct Tx {
        var t: Int64
        var doc: Doc
        var event: String? { text(doc, "eventType") }
        var key: String { "ns-" + (text(doc, "identifier") ?? text(doc, "_id") ?? "\(event ?? "")@\(t)") }

        /// `durationInMilliseconds` (AAPS) else `duration` (minutes).
        var durationS: Int64 {
            if let ms = num(doc, "durationInMilliseconds") { return Int64((ms / 1000).rounded()) }
            if let m = num(doc, "duration") { return Int64((m * 60).rounded()) }
            return 0
        }

        /// Glooko's pump-state end.
        var end: Int64? {
            if let e = text(obj(doc, "glookoPumpState"), "end").flatMap(iso) { return e }
            return durationS > 0 && doc["glookoPumpState"] != nil ? t + durationS : nil
        }

        /// Written by the uploader that sends the pump (a loop app, tconnectsync), not by a person in the careportal.
        func fromUploader(_ u: Uploader) -> Bool {
            let by = text(doc, "enteredBy") ?? ""
            switch u {
            case .tconnectsync: return by == NightscoutPump.tconnectsync
            case .trio:
                return by.hasPrefix("Trio") || by.contains("iAPS")
                    || by.range(of: "freeaps", options: .caseInsensitive) != nil
            case .loop: return by.hasPrefix("loop://") || by == "Loop"
            case .aaps:
                return by.range(of: "AndroidAPS", options: .caseInsensitive) != nil || by.hasPrefix("openaps://")
                    || text(doc, "app") == "AAPS"
            case .openaps: return by.hasPrefix("openaps://")
            case .glooko: return by.contains("glooko") || doc["glookoGuid"] != nil
            case .generic: return false
            }
        }
    }

    static func obj(_ d: Doc?, _ k: String) -> Doc? { d?[k] as? Doc }

    static func isBool(_ v: Any) -> Bool {
        guard let n = v as? NSNumber else { return false }
        return CFGetTypeID(n) == CFBooleanGetTypeID()
    }

    static func text(_ d: Doc?, _ k: String) -> String? {
        guard let v = d?[k], !(v is NSNull) else { return nil }
        if let s = v as? String { return s }
        if isBool(v) { return (v as! NSNumber).boolValue ? "true" : "false" }
        if let n = v as? NSNumber { return n.stringValue }
        return nil
    }

    static func bool(_ d: Doc?, _ k: String) -> Bool? {
        guard let v = d?[k], isBool(v) else { return nil }
        return (v as! NSNumber).boolValue
    }

    static func numberOf(_ v: Any) -> Double? {
        if isBool(v) { return nil }
        if let n = v as? NSNumber { return n.doubleValue.isFinite ? n.doubleValue : nil }
        if let s = v as? String, let x = Double(s), x.isFinite { return x }
        return nil
    }

    static func num(_ d: Doc?, _ k: String) -> Double? {
        guard let v = d?[k], !(v is NSNull) else { return nil }
        return numberOf(v)
    }

    /// A document's time (epoch s): `created_at` (ISO, or ms as some v3 documents have it), else `eventTime`, `date` /
    /// `mills`.
    public static func time(_ d: Doc) -> Int64? {
        if let c = d["created_at"], !(c is NSNull) {
            if let s = c as? String {
                if let t = iso(s) { return t }
            } else if let ms = numberOf(c) {
                return Int64((ms / 1000).rounded())
            }
        }
        if let t = text(d, "eventTime").flatMap(iso) { return t }
        for k in ["date", "mills"] { if let ms = num(d, k) { return Int64((ms / 1000).rounded()) } }
        return nil
    }

    /// ISO 8601 (a zone-less one as UTC, tconnectsync's space for the T, "+0100" offsets) to epoch s.
    public static func iso(_ raw: String) -> Int64? {
        var s = raw
        if s.count > 10, s[s.index(s.startIndex, offsetBy: 10)] == " " {
            s.replaceSubrange(s.index(s.startIndex, offsetBy: 10)...s.index(s.startIndex, offsetBy: 10), with: "T")
        }
        if let m = s.wholeMatch(of: /(.*T.*)([+-]\d{2})(\d{2})/) { s = "\(m.1)\(m.2):\(m.3)" }
        if s.wholeMatch(of: /.*T[^Z+-]*/) != nil { s += "Z" }
        let full = ISO8601DateFormatter()
        full.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        if let d = full.date(from: s) { return Int64(d.timeIntervalSince1970.rounded(.down)) }
        let plain = ISO8601DateFormatter()
        plain.formatOptions = [.withInternetDateTime]
        if let d = plain.date(from: s) { return Int64(d.timeIntervalSince1970.rounded(.down)) }
        return nil
    }
}

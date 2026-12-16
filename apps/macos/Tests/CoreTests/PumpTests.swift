// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

/// The pump model and its rules against every case of contracts/pump (the cases Android's `PumpContractTest` passes).
@Suite struct PumpTests {
    typealias J = [String: Any]

    static func doc(_ path: String) -> J {
        let data = try! Data(contentsOf: Contracts.url("pump/\(path)"))
        return try! JSONSerialization.jsonObject(with: data) as! J
    }

    static func num(_ v: Any?) -> Double? { (v as? NSNumber)?.doubleValue }
    static func str(_ v: Any?) -> String? { v as? String }

    /// Minutes from `now` → epoch s.
    static func minutes(_ v: Any?, _ now: Int64) -> Int64? { num(v).map { now + Int64(($0 * 60).rounded()) } }

    static func near(_ expect: Double?, _ got: Double?, _ name: String) {
        if let expect {
            guard let got else {
                Issue.record("\(name): nil, expected \(expect)")
                return
            }
            #expect(abs(got - expect) < 1e-6, "\(name): \(got) ≠ \(expect)")
        } else {
            #expect(got == nil, "\(name): \(String(describing: got)) ≠ nil")
        }
    }

    struct Input {
        var status: PumpStatus
        var slots: [AutoSlot]
        var intervals: [DeliveryInterval]
        var modes: [PumpMode]
    }

    static func input(_ c: J, _ now: Int64) -> Input {
        let st = c["status"] as? J ?? [:]
        let auto = Automation(rawValue: str(st["automation"]) ?? "automatic")!
        let delivery = (st["delivery"] as? J).map {
            PumpDeliveryNow(
                kind: DeliveryKind(rawValue: $0["kind"] as! String)!, why: str($0["why"]).flatMap(SuspendWhy.init),
                rate: num($0["rate"]), until: minutes($0["until"], now), t: now)
        }
        let status = PumpStatus(
            t: minutes(st["t"], now) ?? now,
            automation: PumpAutomation(
                state: auto, name: str(st["automationName"]), since: minutes(st["automationSince"], now), t: now),
            delivery: delivery,
            bolus: (st["bolus"] as? J).map {
                PumpBolus(
                    phase: BolusPhase(rawValue: $0["phase"] as! String)!, delivered: num($0["delivered"]),
                    programmed: num($0["programmed"]), extUnits: num($0["extUnits"]),
                    extMinutes: num($0["extMinutes"]).map { Int($0) }, end: minutes($0["end"], now), t: now)
            })
        var slots: [Int64: AutoSlot] = [:]
        func add(_ start: Int64, _ basal: Double, _ bolus: Double) {
            let o = slots[start] ?? AutoSlot(start: start)
            slots[start] = AutoSlot(start: start, basal: o.basal + basal, bolus: o.bolus + bolus, count: o.count + 1)
        }
        for r in c["runs"] as? [J] ?? [] {
            var m = r["from"] as! Int
            let to = r["to"] as! Int
            while m < to {
                add(now + Int64(m) * 60, num(r["basal"]) ?? 0, num(r["bolus"]) ?? 0)
                m += 5
            }
        }
        for s in c["slots"] as? [[Any]] ?? [] {
            add(now + Int64((num(s[0])! * 60).rounded()), num(s[1])!, num(s[2])!)
        }
        let intervals = (c["intervals"] as? [J] ?? []).map {
            DeliveryInterval(
                kind: DeliveryKind(rawValue: $0["kind"] as! String)!, start: minutes($0["start"], now)!,
                end: minutes($0["end"], now), expectedEnd: minutes($0["expectedEnd"], now), rate: num($0["rate"]),
                percent: num($0["percent"]), units: num($0["units"]), why: str($0["why"]).flatMap(SuspendWhy.init))
        }
        let modes = (c["modes"] as? [J] ?? []).enumerated().map { n, m in
            PumpMode(
                id: "m\(n)", kind: ModeKind(rawValue: m["kind"] as! String)!, name: str(m["name"]),
                target: num(m["target"]), percent: num(m["percent"]), start: minutes(m["start"], now)!,
                expectedEnd: minutes(m["expectedEnd"], now), end: minutes(m["end"], now))
        }
        return Input(
            status: status, slots: slots.values.sorted { $0.start < $1.start }, intervals: intervals, modes: modes)
    }

    @Test func everyEnumHasModelJsonsIds() {
        let enums = Self.doc("model.json")["enums"] as! [String: J]
        let ours: [String: [String]] = [
            "algorithm": PumpAlgorithm.allCases.map(\.rawValue),
            "automation": Automation.allCases.map(\.rawValue),
            "delivery": DeliveryKind.allCases.map(\.rawValue),
            "suspendWhy": SuspendWhy.allCases.map(\.rawValue),
            "iobCounts": IobCounts.allCases.map(\.rawValue),
            "part": PartKind.allCases.map(\.rawValue),
            "siteLook": SiteLook.allCases.map(\.rawValue),
            "partBy": PartBy.allCases.map(\.rawValue),
            "mode": ModeKind.allCases.map(\.rawValue),
            "modeBy": ModeBy.allCases.map(\.rawValue),
            "bolusPhase": BolusPhase.allCases.map(\.rawValue),
            "bolusEnd": BolusEnd.allCases.map(\.rawValue),
            "mealSize": MealSize.allCases.map(\.rawValue),
            "alarm": AlarmKind.allCases.map(\.rawValue),
            "flow": PumpFlow.allCases.map(\.rawValue),
            "override": OverrideKind.allCases.map(\.rawValue),
            "level": CareLevel.allCases.map(\.rawValue),
            "link": PumpLink.allCases.map(\.rawValue),
            "rank": PumpRank.allCases.map(\.rawValue),
        ]
        #expect(Set(enums.keys) == Set(ours.keys))
        for (k, ids) in ours { #expect(enums[k]?["values"] as? [String] == ids, "\(k)") }
    }

    static func rateCases(_ file: String) {
        let d = doc(file)
        let base = Int64(d["now"] as! Int)
        let cases = d["cases"] as! [J]
        #expect(!cases.isEmpty)
        for c in cases {
            let name = c["name"] as! String
            let now = base + Int64(c["at"] as? Int ?? 0)
            let i = input(c, base)
            let got = PumpRate.now(
                now, status: i.status, modes: i.modes, slots: i.slots, intervals: i.intervals,
                windowMin: c["windowMin"] as? Int ?? 30, corrections: c["corrections"] as? Bool ?? true,
                bolusWindowMin: c["bolusWindowMin"] as? Int, liveRate: c["liveRate"] as? Bool ?? false)
            let e = c["expect"] as! J
            near(num(e["uh"]), got.uh, name)
            #expect(got.flow.rawValue == e["flow"] as? String, "\(name)")
        }
    }

    @Test func theRate() { Self.rateCases("cases/rate.json") }

    @Test func holdingAndTheFlow() { Self.rateCases("cases/holding.json") }

    @Test func herUsualAndTheDailyDose() {
        let d = Self.doc("cases/usual.json")
        let now = Int64(d["now"] as! Int)
        for c in d["usual"] as! [J] {
            let i = Self.input(c, now)
            let got = PumpUsual.uh(
                now, slots: i.slots, intervals: i.intervals, corrections: c["corrections"] as? Bool ?? true,
                days: c["days"] as? Int ?? 7)
            Self.near(Self.num(c["expect"]), got, c["name"] as! String)
        }
        for c in d["daily"] as! [J] {
            let i = Self.input(c, now)
            let boluses = (c["boluses"] as! [[Any]]).map {
                (t: now + Int64(Self.num($0[0])!) * 60, units: Self.num($0[1])!)
            }
            Self.near(
                Self.num(c["expect"]),
                PumpUsual.daily(now, slots: i.slots, intervals: i.intervals, boluses: boluses),
                c["name"] as! String)
        }
    }

    static func local(_ s: String, _ zone: TimeZone) -> Int64 {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = zone
        f.dateFormat = "yyyy-MM-dd'T'HH:mm"
        return Int64(f.date(from: s)!.timeIntervalSince1970)
    }

    @Test func herTypicalPeak() {
        let d = Self.doc("cases/peak.json")
        let zone = TimeZone(identifier: d["tz"] as! String)!
        let dayStart = d["dayStart"] as! Int
        for c in d["cases"] as! [J] {
            let iob = (c["iob"] as! [[Any]]).map {
                IobPoint(t: Self.local($0[0] as! String, zone), units: Self.num($0[1])!)
            }
            let got = PumpPeak.typical(
                iob, now: Self.local(c["now"] as! String, zone), dayStartMin: dayStart, zone: zone,
                days: c["days"] as? Int ?? 7)
            Self.near(Self.num(c["expect"]), got, c["name"] as! String)
        }
    }

    @Test func theScale() {
        for c in Self.doc("cases/scale.json")["cases"] as! [J] {
            let o = c["scale"] as? J ?? [:], start = PumpScale(), name = c["name"] as! String
            let s = PumpScale(
                auto: o["auto"] as? Bool ?? true, colourTimes: Self.num(o["colourTimes"]) ?? start.colourTimes,
                colourExtra: Self.num(o["colourExtra"]) ?? start.colourExtra,
                tipTimes: Self.num(o["tipTimes"]) ?? start.tipTimes,
                tipExtra: Self.num(o["tipExtra"]) ?? start.tipExtra)
            let e = c["expect"] as! J
            Self.near(Self.num(e["colour"]), s.colour(Self.num(c["typical"])!), name)
            #expect((s.tip(Self.num(c["usual"])) == nil) == (e["tip"] is NSNull), "\(name)")
            Self.near(Self.num(e["tip"]), s.tip(Self.num(c["usual"])), name)
        }
    }

    @Test func setDays() {
        let d = Self.doc("cases/days.json")
        for c in d["cases"] as! [J] {
            let name = c["name"] as! String
            let zone = TimeZone(identifier: (c["tz"] ?? d["tz"]) as! String)!
            let dayStart = (c["dayStart"] ?? d["dayStart"]) as! Int
            let left = PumpDays.left(
                start: Self.local(c["start"] as! String, zone), lifeDays: c["lifeDays"] as! Int,
                now: Self.local(c["now"] as! String, zone), dayStartMin: dayStart, zone: zone)
            let e = c["expect"] as! J
            #expect(left == e["left"] as? Int, "\(name)")
            #expect(PumpDays.text(left) == e["text"] as? String, "\(name)")
            #expect(PumpDays.level(left).rawValue == e["level"] as? String, "\(name)")
        }
    }

    @Test func setAndSensorDueTheSameDay() {
        let d = Self.doc("cases/days.json")
        let zone = TimeZone(identifier: d["tz"] as! String)!
        let dayStart = d["dayStart"] as! Int
        for c in d["sameDay"] as! [J] {
            let name = c["name"] as! String
            let got = PumpDays.sameDay(
                start: Self.local(c["start"] as! String, zone), lifeDays: c["lifeDays"] as? Int,
                sensorEnd: (c["sensorEnd"] as? String).map { Self.local($0, zone) },
                now: Self.local(c["now"] as! String, zone), dayStartMin: dayStart, zone: zone)
            let want = (c["expect"] as? String).map { Self.local($0 + "T12:00", TimeZone(identifier: "UTC")!) / 86400 }
            #expect(got == want, "\(name)")
        }
    }

    @Test func theDayASetIsDue() {
        let d = Self.doc("cases/days.json")
        let zone = TimeZone(identifier: d["tz"] as! String)!
        for c in d["due"] as! [J] {
            let got = PumpDays.due(
                start: Self.local(c["start"] as! String, zone), lifeDays: c["lifeDays"] as! Int,
                dayStartMin: d["dayStart"] as! Int, zone: zone)
            let want = Self.local((c["expect"] as! String) + "T12:00", TimeZone(identifier: "UTC")!) / 86400
            #expect(got == want, "\(c["name"]!)")
        }
    }

    static func checkLeft(_ e: J?, _ got: Int64?, _ name: String) {
        guard let e else {
            #expect(got == nil, "\(name)")
            return
        }
        #expect(got == Int64(e["s"] as! Int), "\(name): \(String(describing: got))")
        #expect(got.map { Durations.whole(Int($0 / 60)) } == e["text"] as? String, "\(name)")
    }

    @Test func timeLeft() {
        let d = Self.doc("cases/timeleft.json")
        let now = Int64(d["now"] as! Int)
        for c in d["insulin"] as! [J] {
            let own = Self.num(c["ownEnd"]).map { now + Int64(($0 * 3600).rounded()) }
            Self.checkLeft(
                c["expect"] as? J,
                PumpTimeLeft.insulin(
                    units: Self.num(c["units"]), dailyUnits: Self.num(c["daily"]), ownEnd: own, now: now),
                c["name"] as! String)
        }
        for c in d["battery"] as! [J] {
            let readings = (c["readings"] as! [[Any]]).map {
                (t: now + Int64((Self.num($0[0])! * 3600).rounded()), pct: Self.num($0[1])!)
            }
            Self.checkLeft(
                c["expect"] as? J,
                PumpTimeLeft.battery(
                    readings, now: now, charging: c["charging"] as? Bool ?? false, typicalH: Self.num(c["typicalH"])),
                c["name"] as! String)
        }
    }

    @Test func amounts() {
        let en = Locale(identifier: "en")
        let es = Locale(identifier: "es")
        for c in Self.doc("cases/amounts.json")["cases"] as! [J] {
            let a = Self.num(c["a"])!
            let name = c["name"] as! String
            switch c["k"] as! String {
            case "iob":
                #expect(PumpAmount.number(a) == c["n"] as? String, "\(name)")
                #expect(PumpAmount.units(a, locale: en) == c["en"] as? String, "\(name)")
                #expect(PumpAmount.units(a, locale: es) == c["es"] as? String, "\(name)")
            case "rate":
                #expect(PumpAmount.number(a) == c["n"] as? String, "\(name)")
                #expect(PumpAmount.rate(a, locale: en) == c["en"] as? String, "\(name)")
                #expect(PumpAmount.rate(a, locale: es) == c["es"] as? String, "\(name)")
                #expect(PumpAmount.rate(a, locale: en, short: true) == c["short"] as? String, "\(name)")
            case "dose":
                #expect(AmountText.exact(a) == c["n"] as? String, "\(name)")
                #expect(AmountText.units(a, locale: en) == c["en"] as? String, "\(name)")
                #expect(AmountText.units(a, locale: es) == c["es"] as? String, "\(name)")
            default: Issue.record("unknown kind in \(name)")
            }
        }
    }

    @Test func overrides() {
        let d = Self.doc("cases/overrides.json")
        let now = Int64(d["now"] as! Int)
        for c in d["cases"] as! [J] {
            let i = Self.input(c, now)
            let treatment = (c["treatment"] as? [Any]).map {
                PumpOverride(kind: .treatment, since: Self.minutes($0[0], now), end: Self.minutes($0[1], now))
            }
            let got = PumpOverrides.active(now, status: i.status, modes: i.modes, treatment: treatment)
            let want = (c["expect"] as! [J]).map {
                PumpOverride(
                    kind: OverrideKind(rawValue: $0["kind"] as! String)!, since: Self.minutes($0["since"], now),
                    end: Self.minutes($0["end"], now))
            }
            #expect(got == want, "\(c["name"] as! String)")
        }
    }

    @Test func readingTraps() {
        let d = Self.doc("cases/delivery.json")
        let now = Int64(d["now"] as! Int)
        for c in d["cases"] as! [J] {
            let name = c["name"] as! String
            let records = (c["records"] as! [J]).map {
                TempRecord(
                    t: Self.minutes($0["t"], now)!, durationMin: Self.num($0["duration"])!,
                    absolute: Self.num($0["absolute"]), percent: Self.num($0["percent"]),
                    suspend: $0["suspend"] as? Bool ?? false)
            }
            let got = PumpDelivery.fromTemps(records, scheduled: Self.num(c["scheduled"]), now: now)
            let want = c["expect"] as! [[Any]]
            #expect(got.count == want.count, "\(name)")
            for (w, g) in zip(want, got) {
                #expect(g.kind.rawValue == w[0] as? String, "\(name)")
                #expect(g.start == Self.minutes(w[1], now), "\(name)")
                #expect(g.end == Self.minutes(w[2], now), "\(name)")
                Self.near(Self.num(w[3]), g.rate, name)
                Self.near(Self.num(w[4]), g.percent, name)
                #expect(g.why?.rawValue == w[5] as? String, "\(name)")
            }
        }
    }

    /// The automatic-dose guard (cases/automatic.json; Android's `AutomaticDoseTest`).
    @Test func automaticDoses() {
        let cases = Self.doc("cases/automatic.json")["cases"] as! [J]
        #expect(cases.count >= 30)
        for c in cases {
            let fields = c["fields"] as! [String: String]
            let got = AutomaticDose.of(source: c["source"] as! String, fields: fields)
            #expect(got == c["automatic"] as? Bool, "\(c["name"] as! String)")
        }
    }

    /// The generated catalogue is the contract's (tools/looks/gen.py).
    @Test func setCatalogue() {
        let catalog = Self.doc("sets.json")
        let sets = (catalog["sets"] as! [J]).map { s in
            CatalogSet(
                id: s["id"] as! String, brand: s["brand"] as! String, name: s["name"] as! String,
                days: (s["days"] as! NSNumber).intValue, kind: SetKind(rawValue: s["kind"] as! String)!,
                look: s["look"] as! String, pumps: s["pumps"] as! [String],
                status: SetStatus(rawValue: s["status"] as! String)!)
        }
        #expect(SetCatalog.sets == sets)
        #expect(SetCatalog.pumps.count == (catalog["pumps"] as! [J]).count)
        for p in catalog["pumps"] as! [J] { #expect(SetCatalog.pumps[p["id"] as! String] == p["name"] as? String) }
        #expect(SetCatalog.customLooks == catalog["customLooks"] as! [String])
    }

    /// *My infusion sets* as stored: her order, custom sets whole, and what isn't a set left out (Android's
    /// `MySetsSettingTest` the same).
    @Test func mySetsAsStored() {
        let sets = [
            MySet(id: "minimed-extended", days: 6),
            MySet(id: "own-1a2b3c4d", days: 4, name: "The blue one", look: "grip"),
        ]
        #expect(SetConfig(json: SetConfig(sets).json).sets == sets)
        #expect(SetConfig([]).json.isEmpty)
        #expect(SetConfig(json: "set3,extended").sets.isEmpty)
        let odd =
            #"[{"id":"minimed-extended","days":99},{"id":"weird","days":3},{"id":"own-5e6f7a8b","days":3},"#
            + #"{"id":"own-1a2b3c4d","days":3,"name":" Blue ","look":"nope"},{"id":"minimed-extended","days":2}]"#
        #expect(
            SetConfig(json: odd).sets == [
                MySet(id: "minimed-extended", days: 7),
                MySet(id: "own-1a2b3c4d", days: 3, name: "Blue", look: "round"),
            ])
        #expect(PumpSets.newCustomId().wholeMatch(of: /own-[0-9a-f]{8}/) != nil)
    }

    /// The set's rules (contracts/pump/sets.json, cases/sets.json; Android's `PumpContractTest` the same).
    @Test func sets() {
        let d = Self.doc("cases/sets.json")
        func cases(_ k: String) -> [J] { d[k] as! [J] }
        func i64(_ v: Any?) -> Int64? { (v as? NSNumber)?.int64Value }
        func int(_ v: Any?) -> Int? { (v as? NSNumber)?.intValue }
        func mine(_ c: J) -> SetConfig {
            SetConfig(
                (c["mine"] as! [J]).map {
                    MySet(
                        id: $0["id"] as! String, days: int($0["days"])!, name: $0["name"] as? String,
                        look: $0["look"] as? String)
                })
        }
        func entries(_ c: J) -> [SiteEntry] {
            (c["entries"] as! [J]).map {
                SiteEntry(
                    t: i64($0["t"])!, type: $0["type"] as? String, days: int($0["days"]),
                    by: ($0["by"] as? String).flatMap(PartBy.init) ?? .person, deleted: $0["deleted"] as? Bool ?? false)
            }
        }
        for c in cases("forPump") {
            #expect(
                PumpSets.forPump(model: c["model"] as? String).map(\.id) == c["expect"] as! [String], "\(c["name"]!)")
        }
        for c in cases("brands") {
            let got = PumpSets.brands(model: c["model"] as? String)
            let want = (c["expect"] as! J).mapValues { ($0 as! NSNumber).intValue }
            #expect(Dictionary(uniqueKeysWithValues: got.map { ($0.brand, $0.sets.count) }) == want, "\(c["name"]!)")
        }
        for c in cases("search") {
            #expect(PumpSets.search(c["text"] as! String).map(\.id) == c["expect"] as! [String], "\(c["name"]!)")
        }
        for c in cases("choice") {
            let got = PumpSets.choice(config: mine(c), entries: entries(c))
            let e = c["expect"] as! J
            #expect(got.sets.map(\.id) == e["types"] as! [String], "\(c["name"]!)")
            #expect(got.next == e["next"] as? String, "\(c["name"]!)")
            #expect(got.days(got.next) == int(e["days"]), "\(c["name"]!)")
        }
        for c in cases("site") {
            let parts = (c["parts"] as! [J]).map {
                PumpPart(
                    kind: .site, look: ($0["look"] as? String).flatMap(SiteLook.init), type: $0["type"] as? String,
                    lifeDays: int($0["lifeDays"]), start: i64($0["start"])!, by: PartBy(rawValue: $0["by"] as! String)!)
            }
            let now = i64(c["now"])!
            let got = PumpSets.site(parts: parts, entries: entries(c), now: now, config: mine(c))
            let name = c["name"] as! String
            let want = (c["expect"] as? J).map { e in
                PumpPart(
                    kind: .site, look: (e["look"] as? String).flatMap(SiteLook.init), type: e["type"] as? String,
                    lifeDays: int(e["lifeDays"]), start: i64(e["start"])!, by: PartBy(rawValue: e["by"] as! String)!)
            }
            #expect(got == want, "\(name)")
            // a follower has no list of hers: from the part as it is told, the same set and the same days
            if let want, parts.contains(where: { $0.start == want.start }) {
                let told = PumpSets.told(parts: parts, entries: entries(c), now: now, config: mine(c))
                #expect(PumpSets.site(parts: told, entries: entries(c), now: now) == want, "told: \(name)")
            }
        }
        for c in cases("refill") {
            let got = PumpSets.refillAsk(
                now: i64(c["now"])!, refill: i64(c["refill"])!, site: i64(c["site"]), asked: i64(c["asked"]))
            #expect(got == c["expect"] as! Bool, "\(c["name"]!)")
        }
        // the quick actions window's Set side
        for c in cases("correct") {
            let entries = (c["entries"] as! [J]).map {
                SiteEntry(t: i64($0["t"])!, deleted: $0["deleted"] as? Bool ?? false, logged: i64($0["logged"])!)
            }
            #expect(PumpSets.correct(entries, now: i64(c["now"])!) == int(c["expect"]), "\(c["name"]!)")
        }
        for c in cases("opens") {
            func on(_ key: String) -> Bool { c[key] as! Bool }
            let got = PumpSets.opens(
                refill: on("refill"), correcting: on("correcting"), low: on("low"), ringing: on("ringing"),
                treatment: on("treatment"))
            #expect(got.rawValue == c["expect"] as! String, "\(c["name"]!)")
        }
        for c in cases("word") {
            let look = (c["look"] as? String).flatMap(SiteLook.init)
            #expect(
                PumpSets.word(model: c["model"] as? String, look: look).rawValue == c["expect"] as! String,
                "\(c["name"]!)")
        }
        for c in cases("first") {
            #expect(
                PumpSets.first(typeDays: int(c["typeDays"]), left: int(c["left"])).rawValue == c["expect"] as! String,
                "\(c["name"]!)")
        }
        for c in cases("jump") {
            let got = PumpSets.jumped(before: Self.num(c["before"]), after: Self.num(c["after"]))
            #expect(got == c["expect"] as! Bool, "\(c["name"]!)")
        }
    }

    /// The treatment list for pump users (cases/list.json; Android's `PumpListTest`).
    @Test func treatmentList() {
        let d = Self.doc("cases/list.json")
        let now = (d["now"] as! NSNumber).int64Value
        #expect(PumpList.nearS == (d["near_s"] as! NSNumber).int64Value)
        #expect(PumpList.runGapS == (d["run_gap_s"] as! NSNumber).int64Value)
        func m(_ v: Any?) -> Int64 { Self.minutes(v, now)! }
        func detail(_ v: Any) -> PumpBolusDetail {
            let a = v as! [Any]
            return PumpBolusDetail(
                record: a[0] as! String, t: m(a[1]), treatment: a[2] as? String, delivered: Self.num(a[3]),
                programmed: Self.num(a[4]), extUnits: Self.num(a[5]), extMinutes: (a[6] as? NSNumber)?.intValue,
                ended: (a[7] as? String).flatMap(BolusEnd.init(rawValue:)), unconfirmed: a[8] as! Bool)
        }
        for c in d["bolus"] as! [J] {
            let n = c["name"] as! String
            let e = c["expect"] as! J
            let got = PumpList.bolus(detail(c["detail"]!))
            #expect(got.look.rawValue == e["kind"] as! String, "\(n)")
            Self.near(Self.num(e["units"]), got.units, n)
            Self.near(Self.num(e["of"]), got.of, "\(n) of")
            Self.near(Self.num(e["now"]), got.now, "\(n) now")
            Self.near(Self.num(e["ext"]), got.ext, "\(n) ext")
            #expect(got.minutes == (e["minutes"] as? NSNumber)?.intValue, "\(n)")
        }
        let zone = TimeZone(identifier: d["zone"] as! String)!
        for c in d["rows"] as! [J] {
            let n = c["name"] as! String
            var entries: [String: Int64] = [:]
            for e in c["entries"] as! [[Any]] { entries[e[0] as! String] = m(e[1]) }
            let doses = (c["doses"] as! [[Any]]).map {
                AutoDose(t: m($0[0]), units: Self.num($0[1])!, bolus: $0[2] as! Bool)
            }
            let got = PumpList.rows(
                entries: entries, boluses: (c["boluses"] as! [Any]).map(detail), doses: doses, zone: zone,
                from: m(c["from"]), to: m(c["to"]))
            let e = c["expect"] as! J
            let piles = e["piles"] as! [[Any]]
            #expect(got.piles.count == piles.count, "\(n)")
            for (x, p) in zip(piles, got.piles) {
                #expect(p.record == x[0] as! String && p.t == m(x[1]), "\(n)")
                Self.near(Self.num(x[2]), p.units, n)
            }
            let runs = e["runs"] as! [[Any]]
            #expect(got.runs.count == runs.count, "\(n)")
            for (x, r) in zip(runs, got.runs) {
                #expect(r.from == m(x[0]) && r.to == m(x[1]) && r.count == (x[2] as! NSNumber).intValue, "\(n)")
                Self.near(Self.num(x[3]), r.units, n)
            }
        }
        for c in d["near"] as! [J] {
            let n = c["name"] as! String
            let got = PumpList.near((c["boluses"] as! [Any]).map(detail), t: m(c["t"]))
            if let e = c["expect"] as? [Any] {
                #expect(got?.t == m(e[0]), "\(n)")
                Self.near(Self.num(e[1]), got?.units, n)
            } else {
                #expect(got == nil, "\(n)")
            }
        }
        for c in d["given"] as! [J] {
            let n = c["name"] as! String
            let rapid = (c["rapid"] as! [[Any]]).map { (t: m($0[0]), units: Self.num($0[1])!) }
            let got = PumpList.given(rapid: rapid, boluses: (c["boluses"] as! [Any]).map(detail))
            let e = (c["expect"] as! [[Any]]).map { (t: m($0[0]), units: Self.num($0[1])!) }
            #expect(got.map(\.t) == e.map(\.t) && got.map(\.units) == e.map(\.units), "\(n)")
        }
    }
}

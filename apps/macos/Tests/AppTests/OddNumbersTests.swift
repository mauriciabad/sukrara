// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraAlerts
import SukraraTesting
import Testing

@testable import SukraraApp
@testable import SukraraCore
@testable import SukraraGraph
@testable import SukraraShare

/// No number that comes from outside ends the app: every one of each source's messages (contracts/sources, the relays'), once
/// far out of all sense, read as its source reads it, and then all the app makes of it: the card and its words, the menu bar,
/// the widget, the alerts, the lists, the report and the export.
@Suite(.serialized) struct OddNumbersTests {
    static let skip = Set(
        (ProcessInfo.processInfo.environment["ODD_SKIP"].flatMap { try? String(contentsOfFile: $0, encoding: .utf8) }
            ?? "")
            .split(separator: "\n").map(String.init))

    /// `ODD_SKIP`: the places of a message left out while the ones that end the app are looked for, one a line.
    static func skips(_ source: String, _ what: String) -> Bool {
        !skip.isEmpty && skip.contains(source + what.replacing(/\[[0-9]+\]/, with: "[]").replacing(#/ = .*/#, with: ""))
    }

    nonisolated static func json(_ path: String) -> [String: Any] {
        try! JSONSerialization.jsonObject(with: Data(contentsOf: Contracts.url(path))) as! [String: Any]
    }

    nonisolated static func cases(_ path: String, _ key: String = "cases") -> [[String: Any]] {
        json(path)[key] as! [[String: Any]]
    }

    /// What a source's reader made of a message.
    struct Heard {
        var readings: [Reading] = []
        var sensor: WearerSensor?
        var treatments: [Treatment] = []
        var pump: (info: PumpSourceInfo, update: PumpUpdate)?
        var status: WearerStatus?
    }

    /// The app of someone who follows, with the alerts on, and everything it makes of what it heard.
    struct Rig {
        let clock: FakeClock
        let alerts: AlertController
        let model: AppModel

        init(_ now: Double) {
            clock = FakeClock(Date(timeIntervalSince1970: now))
            alerts = AlertController(
                settings: AlertSettings(), clock: clock, store: MemoryAlertStore(), notifier: RecordingNotifier(),
                wake: RecordingWake())
            model = AppModel(
                plan: LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u"))),
                clock: clock, alerts: alerts)
        }

        func hear(_ h: Heard) {
            var s = FollowerSnapshot.empty
            s.link = .following(wearer: "Ana", canWrite: true)
            s.readings = h.readings.map(GlucoseRange.normalised)
            s.sensor = h.sensor
            s.treatments = h.treatments
            s.wearerStatus = h.status
            s.wearer = Profile(name: "Ana", avatar: nil)
            model.apply(s)
            if var p = h.pump {
                p.info.id = FollowerPumpFeed.sourceId
                model.showPump(p.info, p.update)
            }
            alerts.tick()
            look()
        }

        func look() {
            let now = clock.now, nowS = Int64(now.timeIntervalSince1970)
            let data = model.panelData
            let title = model.menubarTitle
            _ = (MenubarPicture.cgImage(title, dark: true), model.statusTitle, model.kindFacts, model.wearerQuiet)
            _ = (model.sourceNow, model.alertWhy, model.setBadge, model.wornSet(now: nowS), model.logsSetChanges)
            _ = model.noDataReason.map { NoDataText.of($0, now: now.timeIntervalSince1970, wearer: "Ana") }
            let config = model.graph
            for (surface, size) in [
                (CardSurface.menubarCard, CGSize(width: 340, height: 196)),
                (.widgetValue, CGSize(width: 155, height: 155)),
            ] {
                _ = GlucoseCard.image(
                    surface: surface, size: size, config: config, data: data, unit: .mgdl, dark: true, scale: 1,
                    words: .en)
                _ = GlucoseCard.accessibilityLabel(data, unit: .mmol, surface: surface, config: config, words: .en)
            }
            let shot = WidgetSnapshot(
                writtenAt: now.timeIntervalSince1970, data: data, config: config, unit: .mgdl,
                reason: model.noDataReason)
            if let back = (try? shot.light().encoded()).flatMap(WidgetSnapshot.decode) {
                for at in WidgetTimeline.dates(back, now: now).suffix(1) {
                    _ = GlucoseCard.image(
                        surface: .widgetCombined, size: CGSize(width: 329, height: 155), config: config,
                        data: back.data(at: at), unit: .mgdl, dark: false, scale: 1, words: .en)
                }
            }
            _ = GlucoseReport.of(data.readings, days: 7, now: now.timeIntervalSince1970, config: config, unit: .mgdl)
            _ = GlucoseCsv.write(
                readings: model.readings, treatments: model.treatments, from: .min, to: .max,
                zone: TimeZone(identifier: "Europe/Madrid")!, generatedAt: nowS)
            let rows = TreatmentsModel(rows: [], canWrite: true, actions: nil, now: { now })
            rows.sync(model.treatments, deliveries: [:], canWrite: true)
            for day in TreatmentsModel.byDay(rows.rows, pump: model.pump, now: now) {
                for case .entry(let r) in day.rows {
                    _ = (TreatmentsModel.bolus(r.treatment, model.pump), r.treatment.a)
                }
            }
            _ = PumpPageText.line(model.pump, now: now)
            for part in data.pump?.parts ?? [] {
                _ = PumpPaneText.left(part)
                if let d = part.days {
                    _ = PumpPageText.setState(left: d, life: model.wornSet(now: nowS)?.lifeDays ?? 3)
                }
            }
            if case .doing(let s, let age) = PumpSays.of(model.pump, card: data.pump, user: true, now: nowS) {
                _ = (PumpPaneText.updated(age), s)
            }
        }
    }

    /// Each of `messages`' numbers odd in turn, at each moment after `now`.
    func each(_ source: String, _ messages: [(name: String, now: Double, message: Any)], read: (Any, Double) -> Heard?)
    {
        var n = 0, slow: [String] = [], places: [String: Int] = [:]
        for (i, hours) in OddNumbers.hours.enumerated() {
            var seen: Set<String> = [], shown: Set<String> = []
            // each moment begins with another of them: a number that several have is odd in another one each time
            for k in messages.indices {
                let m = messages[(k + i * (messages.count / OddNumbers.hours.count)) % messages.count]
                let now = m.now + hours * 3600
                let rig = Rig(now)
                for v in OddNumbers.variants(m.message) where seen.insert(v.place).inserted {
                    let nth = places[v.place] ?? places.count
                    places[v.place] = nth
                    guard OddNumbers.all || nth % OddNumbers.hours.count == i, !Self.skips(source, v.what) else {
                        continue
                    }
                    let what = "\(source), \(m.name), \(hours) h: \(v.what)"
                    OddNumbers.running(what)
                    let t = Self.spent
                    // one that a reader refuses leaves what the message says without it, seen once
                    if let h = read(v.message, now), shown.insert("\(m.name)\(h)").inserted { rig.hear(h) }
                    if Self.spent - t > 5 { slow.append(what) }
                    n += 1
                }
            }
        }
        print("\(source): \(n) numbers")
        // it tried something: Dexcom Share's messages, the shortest, have 22
        #expect(n > 20)
        #expect(slow == [])
    }

    /// The seconds of work so far, whatever else the Mac does.
    static var spent: Double { Double(clock_gettime_nsec_np(CLOCK_PROCESS_CPUTIME_ID)) / 1e9 }

    static func treatment(_ e: NightscoutTreatments.Entry) -> Treatment {
        Treatment(id: e.id, k: e.k, a: e.a, t: e.t, n: e.n, u: 1, o: .phone)
    }

    /// As `NightscoutSource.pull` takes them.
    static func entries(_ body: Any, _ now: Double) -> [Reading] {
        (NightscoutEntries.parse(body, device: nil) ?? []).compactMap {
            $0.mgdl >= 1 && $0.mgdl <= 1000 && $0.t <= now + 60 ? GlucoseRange.normalised($0.reading) : nil
        }
    }

    @Test func nightscoutPump() {
        var messages =
            (Self.cases("sources/nightscout/devicestatus.json")
            + Self.cases("sources/nightscout/treatments.json", "pump"))
            .map { c in
                (
                    c["name"] as! String, 1_792_000_000.0,
                    ["devicestatus": c["devicestatus"]!, "treatments": c["treatments"]!, "profile": c["profile"]!]
                        as Any
                )
            }
        // hours of insulin and of a battery that falls: what is left of both can be told
        func at(_ ago: Double) -> Double { (1_792_000_000 - ago) * 1000 }
        func status(_ ago: Double, _ units: Double, _ percent: Double) -> [String: Any] {
            [
                "_id": "d\(ago)", "device": "openaps://phone", "date": at(ago), "openaps": ["iob": ["iob": 1.2]],
                "pump": ["reservoir": units, "battery": ["percent": percent], "extended": ["BaseBasalRate": 0.2]],
            ]
        }
        messages.append(
            (
                "a day of it", 1_792_000_000.0,
                [
                    "devicestatus": [status(60, 40, 60), status(28_800, 42, 70)],
                    "treatments": [
                        [
                            "_id": "t1", "eventType": "Temp Basal", "date": at(72_000), "duration": 1190,
                            "absolute": 0.2,
                        ],
                        ["_id": "t2", "eventType": "Meal Bolus", "date": at(3600), "insulin": 1, "carbs": 20],
                    ],
                    "profile": [
                        "defaultProfile": "D", "date": at(500_000),
                        "store": ["D": ["basal": [["timeAsSeconds": 0, "value": 0.2]]]],
                    ],
                ] as Any
            ))
        each("nightscout pump", messages) { m, now in
            let m = m as! [String: Any]
            let treatments = m["treatments"] as! [[String: Any]]
            let read = NightscoutPump.read(
                statuses: m["devicestatus"] as! [[String: Any]], treatments: treatments,
                profile: m["profile"] as? [String: Any], now: Int64(now), windowFrom: Int64(now) - 86_400)
            return Heard(
                readings: [Reading(t: Date(timeIntervalSince1970: now - 60), mgdl: 120)],
                treatments: treatments.flatMap(NightscoutTreatments.entries).map(Self.treatment),
                pump: read.map { ($0.info, $0.update) })
        }
    }

    @Test func nightscout() {
        var messages = Self.cases("sources/nightscout/entries.json").map { c in
            (c["name"] as! String, 1_792_000_060.0, ["entries": c["body"]!] as Any)
        }
        messages += Self.cases("sources/nightscout/treatments.json").map { c in
            (c["name"] as! String, 1_792_000_000.0, ["site": c["site"]!] as Any)
        }
        messages += Self.cases("sources/nightscout/sensor-life.json").map { c in
            (c["name"] as! String, 1_792_000_000.0, ["site": c["site"]!] as Any)
        }
        each("nightscout", messages) { m, now in
            let m = m as! [String: Any]
            let site = m["site"] as? [[String: Any]] ?? []
            return Heard(
                readings: Self.entries(m["entries"] ?? [Any](), now),
                sensor: NightscoutSensorLife.life(site: site, now: now)?.sensor,
                treatments: site.flatMap(NightscoutTreatments.entries).map(Self.treatment))
        }
    }

    @Test func libreLinkUp() {
        let now = Self.json("sources/librelinkup/graph.json")["now"] as! Double
        each(
            "librelinkup",
            Self.cases("sources/librelinkup/graph.json").map { ($0["name"] as! String, now, $0["body"]!) }
        ) {
            m, now in
            guard let g = (m as? [String: Any]).flatMap(LibreLinkUp.graph) else { return nil }
            return Heard(readings: g.readings.map(\.reading), sensor: g.sensor?.sensor)
        }
    }

    @Test func dexcomShare() {
        let now = Self.json("sources/dexcomshare/readings.json")["now"] as! Double
        let messages = Self.cases("sources/dexcomshare/readings.json").compactMap { c -> (String, Double, Any)? in
            guard let text = c["text"] as? String,
                let m = try? JSONSerialization.jsonObject(with: Data(text.utf8), options: .fragmentsAllowed)
            else { return nil }
            return (c["name"] as! String, now, m)
        }
        each("dexcom share", messages) { m, _ in
            guard
                case .readings(let r) = DexcomShare.read(
                    code: 200, body: try! JSONSerialization.data(withJSONObject: m, options: .fragmentsAllowed),
                    retryAfter: nil)
            else { return nil }
            return Heard(readings: r)
        }
    }

    @Test func careLink() {
        let messages =
            Self.cases("sources/carelink/display.json").map { ($0["name"] as! String, $0["payload"]!) }
            + Self.cases("sources/carelink/pump.json").flatMap { c in
                (c["steps"] as! [[String: Any]]).enumerated().map {
                    ("\(c["name"]!) \($0.offset)", $0.element["payload"]!)
                }
            }
        each(
            "carelink",
            messages.map { name, m in
                let p = (m as? [String: Any])?["patientData"] as? [String: Any]
                return (name, (p?["lastConduitUpdateServerDateTime"] as? Double ?? 1_797_106_524_000) / 1000, m)
            }
        ) { m, _ in
            guard let d = (m as? [String: Any]).flatMap({ CareLink.display($0) }) else { return nil }
            let (u, _) = CareLinkPumpMap.update(d, memory: CareLinkPumpMemory())
            // and once more on what it remembers
            _ = CareLink.display(m as! [String: Any], previous: d.sensor, clocks: d.clocks)
            return Heard(
                readings: d.readings,
                sensor: d.sensor.map {
                    WearerSensor(start: $0.end - 7 * 86_400, end: $0.end, warmupEnd: $0.end - 7 * 86_400)
                },
                treatments: d.treatments.map(\.treatment), pump: u.map { (CareLinkPumpMap.info, $0) })
        }
    }

    @Test func medtrum() {
        let messages = Self.cases("sources/medtrum/pump.json").flatMap { c in
            (c["steps"] as! [[String: Any]]).enumerated().map { i, s in
                (
                    "\(c["name"]!) \(i)", (s["pump_status"] as! [String: Any])["updateTime"] as? Double ?? 0,
                    s["pump_status"]!
                )
            }
        }
        each("medtrum", messages) { m, _ in
            let (u, memory) = EasyViewPumpMap.update(m as! [String: Any], memory: EasyViewPumpMemory())
            _ = EasyViewPumpMap.update(m as! [String: Any], memory: memory)
            return Heard(pump: u.map { (EasyViewPumpMap.info, $0) })
        }
    }

    @Test func anotherSukrara() throws {
        func object(_ text: String) -> Any { try! JSONSerialization.jsonObject(with: Data(text.utf8)) }
        let t = 1_792_086_400
        let pump = object(PumpEventText.event), hour = 1_792_083_600
        let messages: [(String, Double, Any)] = [
            (
                "live", Double(t),
                object(#"{"v":5,"t":\#(t),"sgv":112,"r":-0.52,"ss":1791900000,"se":1793196000,"sw":1791903600}"#)
            ),
            (
                "chunk", Double(t),
                object(
                    #"{"v":5,"h":\#(hour),"r":[[60,112,52],[360,115,null]],"p":{"iob":[[\#(hour),1.4]],"dose":[[\#(hour + 5),0.05,0]],"ivl":[{"k":"temp","start":\#(hour),"end":\#(hour + 900),"exp":\#(hour + 1800),"uh":0.8,"pct":80,"u":0.2}],"mode":[],"part":[{"k":"insulin","life":3,"start":1791900000,"by":"pump"}],"alarm":[{"k":"insulin_low","t":\#(hour)}]}}"#
                )
            ),
            ("pump", Double(t), pump),
            (
                "status", Double(t),
                object(
                    #"{"v":5,"type":"status","src":"librelinkup","st":"maintenance","until":1792090000,"every":300}"#)
            ),
            (
                "rapid", Double(t),
                object(
                    #"{"v":\#(Wire.treatmentVersion),"id":"6f1c2f2e-0000-4000-8000-000000000001","k":"rapid","a":4.5,"t":1792085020,"n":"","u":1792085200000,"del":false,"o":"phone","pr":2,"pd":[{"t":1792085000,"a":2,"p":true},{"t":1792085020,"a":4.5}]}"#
                )
            ),
            (
                "carbs", Double(t),
                object(
                    #"{"v":\#(Wire.treatmentVersion),"id":"6f1c2f2e-0000-4000-8000-000000000002","k":"carbs","a":30,"t":1792085020,"n":"","u":1792085200000,"del":false,"o":"mac"}"#
                )
            ),
            (
                "site", Double(t),
                object(
                    #"{"v":\#(Wire.treatmentVersion),"id":"6f1c2f2e-0000-4000-8000-000000000003","k":"site","a":0,"t":1791985020,"n":"","u":1792085200000,"del":false,"o":"mac","st":"omnipod-5","sd":3}"#
                )
            ),
        ]
        func text(_ m: Any) -> String {
            String(decoding: try! JSONSerialization.data(withJSONObject: m), as: UTF8.self)
        }
        // one this app refuses for its version would try nothing
        for m in messages.suffix(3) { #expect(throws: Never.self, "\(m.0)") { try TreatmentPayload.decode(text(m.2)) } }
        each("sukrara", messages) { m, now in
            let text = text(m)
            var h = Heard(readings: [Reading(t: Date(timeIntervalSince1970: Double(t) - 60), mgdl: 120)])
            if let live = try? LivePayload.decode(text) {
                h.readings += live.reading.map { [FollowerRuntime.reading($0)] } ?? []
                h.sensor = live.sensor.map { WearerSensor(start: $0.start, end: $0.end, warmupEnd: $0.warmupEnd) }
            }
            var feed = FollowerPumpFeed()
            if let chunk = try? ChunkPayload.decode(text) {
                h.readings = chunk.readings.map(FollowerRuntime.reading)
                if let rows = chunk.pump, let base = try? PumpPayload.decode(PumpEventText.event) {
                    _ = feed.pump(base)
                    if case .update(var u)? = feed.rows(hour: chunk.hour, rows).first {
                        u.status = base.status
                        h.pump = (feed.info!, u)
                    }
                }
            }
            if let pump = try? PumpPayload.decode(text), case .source(let info, let u)? = feed.pump(pump).first {
                h.pump = (info, u)
            }
            if let s = try? StatusPayload.decode(text) {
                h.readings = []
                h.status = WearerStatus(
                    src: s.src, st: s.st, sensor: s.sensor, until: s.until, every: s.every, at: Int(now) - 30)
            }
            if let e = try? TreatmentPayload.decode(text), let tr = FollowerRuntime.treatment(e) { h.treatments = [tr] }
            return h
        }
    }

    nonisolated enum PumpEventText {
        static let event = """
            {"v":5,"type":"pump",
             "src":{"id":"minimed","rank":"online","every":300,"delay":90,"bw":60,"caps":["iob","max","bolus","rate","split"]},
             "model":"minimed_780g","algo":"pump","t":1792086400,
             "auto":{"st":"automatic","name":"SmartGuard","since":1792000000,"t":1792086400},
             "dlv":{"k":"automated","uh":0.85,"until":1792088400,"t":1792086400},
             "iob":{"u":1.35,"counts":"bolus","t":1792086400},
             "ins":{"u":112,"min":50,"t":1792086100},"bat":{"pct":80,"chg":false,"t":1792086100},"ctl":{"pct":46,"t":1792086400},
             "bolus":{"ph":"extended","u":2.1,"of":6,"xu":2,"xm":60,"est":true,"end":1792089000,"t":1792086380},
             "alarm":{"k":"insulin_low","t":1792080000,"clr":null},
             "max":3,"usual":0.8,"peak":4.2,
             "rows":{"iob":[[1792082100,1.2],[1792085100,1.6]],
                     "dose":[[1791982100,0.05,0],[1792082100,0.05,0],[1792082400,0.1,1]],
                     "ivl":[{"k":"automated","start":1791980000,"end":1792080000,"uh":0.9,"u":3},{"k":"automated","start":1792080000,"uh":0.8}],
                     "mode":[{"id":"m1","k":"less","name":"Gym","target":150,"pct":70,"start":1792080000,"exp":1792090000,"by":"person"}],
                     "part":[{"k":"site","look":"set","life":3,"start":1791900000,"by":"pump"},
                             {"k":"insulin","life":3,"start":1791900000,"by":"pump"},{"k":"battery","start":1791900000,"by":"pump"}],
                     "alarm":[{"k":"insulin_low","t":1792080000,"clr":1792081000}]}}
            """
    }
}

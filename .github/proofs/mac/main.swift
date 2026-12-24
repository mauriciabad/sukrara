// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

// Not for the repo: `dump <seeds> <first>` writes one line per shared timeline (but dexcomapp.txt) and per random timeline, the hash of
// everything the engines said in it; `dump seed <n>` writes one random timeline out. compare.py compares two engines' dumps.

extension RandomNumberGenerator {
    mutating func int(_ r: Range<Int>) -> Int { Int.random(in: r, using: &self) }
    mutating func one(in n: Int) -> Bool { int(0..<n) == 0 }
    mutating func pick<T>(_ l: [T]) -> T { l[int(0..<l.count)] }
}

func settings(_ r: inout SplitMix) -> AlertSettings {
    var s = AlertSettings()
    for k in AlertKind.allCases {
        let was = s[k]
        let th: Double =
            switch k {
            case .noData: r.pick([5, 10, 20, 20, 20, 30, 45, 60])
            case .fallingFast, .risingFast: r.pick([1, 2, 3])
            default: was.threshold + r.pick([0, 0, 0, -10, 5, 10])
            }
        let on = !r.one(in: 8)
        let rule = AlertRule(on: on, threshold: th, repeatMin: r.pick([0, 1, 5, 10, 15, 30, 60]), alarm: r.one(in: 2))
        s[k] = rule
        if r.one(in: 3) {
            var n = rule
            n.threshold = th + 5
            s.night[k] = n
        }
    }
    s.on = !r.one(in: 25)
    s.night.on = r.one(in: 3)
    if r.one(in: 3) {
        s.persistence = PersistenceSettings(lowMin: r.int(0..<16), highMin: r.int(0..<40), marginMgdl: r.int(0..<21))
    }
    s.escalation = EscalationSettings(on: r.one(in: 2), min: 5 + r.int(0..<10), follow: r.one(in: 2))
    // the new switch, whatever it says, changes nothing for another source
    #if NEW
        s.waitForSameNumber = s.escalation.on
    #endif
    return s
}

/// 10 h of a source that isn't the Dexcom app's notification: the wearer's engine and her run for the followers, a Mac with its
/// own rules, and a Mac that mirrors the wearer's alerts (no data alone, with `AlertMirror`).
func random(_ seed: Int, keep: Bool = false) -> Log {
    var r = SplitMix(seed)
    let log = Log(keep: keep)
    let utc = TimeZone(identifier: "UTC")!
    let t0 = 1_760_000_000 + r.int(0..<86_400)
    var set = settings(&r)
    var sensor: SensorWindow?
    var treatments: [AlertTreatment] = []
    let names = ["wearer", "shared", "own", "mirror"]
    let (wearer, shared, own, mirroring) = (0, 1, 2, 3)
    func context(_ i: Int) -> AlertContext {
        AlertContext(
            settings: set, treatments: treatments, sensor: sensor, scope: i == mirroring ? .noDataOnly : .all,
            timeZone: utc, wearersOwn: i == wearer)
    }
    var engines = names.indices.map { AlertEngine(RealEngine(context: context($0)), SplitMix(seed * 8 + $0), log, names[$0]) }
    var next: [Int?] = names.map { _ in nil }
    var mirror = AlertMirror()
    var watch = EscalationWatch()
    var t = t0
    var back = 0
    func wall(_ i: Int) -> Date { Date(timeIntervalSince1970: TimeInterval(i == wearer || i == shared ? t + back : t)) }

    func toMirror(_ events: [EscalationWatch.Event]) {
        let now = wall(mirroring)
        for e in events {
            switch e {
            case .fire(let f, let esc):
                log.line("mirror fire \(d(f)) \(esc ?? -1) \(mirror.fire(f.kind, id: f.id, at: now, escalated: esc != nil))")
            case .show(let f): log.line("mirror show \(d(f)) \(mirror.show(f.kind, id: f.id, at: now))")
            case .clear(let f): log.line("mirror clear \(d(f)) \(mirror.clear(f.kind, id: f.id))")
            case .answered(let k, let id): log.line("mirror answered \(id) \(mirror.answered(k) ?? "-")")
            }
        }
    }
    func give(_ i: Int, _ input: AlertInput, answer: Bool = false) {
        #if NEW
            // as the app, before each input: what the sensor is doing. Whatever it says, nothing changes for another source
            engines[i].real.sensorIs([SensorPhase.warming, .active, .pastEnd, .ended][t % 4])
        #endif
        let fx = engines[i].handle(input, at: wall(i), monotonic: TimeInterval(t))
        if case .schedule(let at)? = fx.last {
            next[i] = at.map { Int($0.timeIntervalSince1970.rounded(.up)) - (i == wearer || i == shared ? back : 0) }
        }
        if i == shared || answer {
            toMirror(
                watch.step(
                    shared: i == shared ? fx : [], answer: answer, newest: engines[shared].showing(.level),
                    settings: set.escalation, at: wall(shared)))
        }
        if i == mirroring {
            let ended = mirror.expire(at: wall(i))
            if !ended.isEmpty { log.line("mirror expired \(ended)") }
        }
    }
    func all(_ input: (Int) -> AlertInput) { for i in names.indices { give(i, input(i)) } }

    let every = r.pick([60, 60, 300, 300, 300])
    var due = t0 + r.int(0..<900)
    var event = t0 + r.int(0..<2400)
    var g = 60 + r.int(0..<180)
    var sent: [(t: Int, v: Int, rate: Double?, held: Double?)] = []
    func reading(_ x: (t: Int, v: Int, rate: Double?, held: Double?)) {
        func sample(_ i: Int) -> GlucoseSample {
            let shift = i == wearer || i == shared ? back : 0
            return GlucoseSample(
                at: Date(timeIntervalSince1970: TimeInterval(x.t + shift)), mgdl: Double(x.v), rate: x.rate,
                band: x.rate.map { Int($0.rounded()) }, held: x.held)
        }
        all { .reading(sample($0)) }
        let backs = mirror.reading(sample(mirroring), set, at: wall(mirroring))
        if !backs.isEmpty { log.line("mirror back \(backs)") }
    }

    while t < t0 + 36_000 {
        if t >= due {
            g = min(401, max(39, g + r.int(-9..<10) + (r.one(in: 12) ? r.int(-60..<60) : 0)))
            let rate = g == 39 || g == 401 || r.one(in: 8) ? nil : Double(r.int(-40..<41)) / 10
            let new = (t: t - r.pick([0, 0, 0, 20, 90, 400]), v: g, rate: rate, held: r.one(in: 4) ? nil : rate)
            sent.append(new)
            reading(new)
            if r.one(in: 25) {  // corrected
                var c = new
                c.v = min(401, max(39, c.v + r.int(-40..<40)))
                reading(c)
            }
            if r.one(in: 25) { reading(r.pick(sent)) }  // late, or again
            // gaps: some of many minutes, some of hours
            due = t + (r.one(in: 9) ? r.int(300..<9000) : every + r.int(-5..<20))
        }
        if t >= event {
            event = t + r.int(30..<2400)
            let side = r.pick(AlertSide.allCases)
            let who = r.pick([wearer, own, mirroring])
            let now = wall(who)
            func act(_ input: AlertInput) { give(who, input, answer: who == wearer && side == .low) }
            switch r.int(0..<22) {
            case 0, 1:
                let m = r.pick([1, 10, 30, 60, 120])
                if who == mirroring { log.line("mute \(mirror.mute(side, until: now + Double(m * 60)))") }
                act(.mute(side, minutes: m))
            case 2: act(.mute(.noData, minutes: r.pick([5, 15, 60])))
            case 3:
                if who == mirroring { mirror.remindLess(side, relaxMin: set.notificationActions.relaxMin) }
                act(.remindLess(side))
            case 4:
                if who == mirroring { log.line("usual \(mirror.remindAsUsual(side, at: now) ?? "-")") }
                act(.remindAsUsual(side))
            case 5:
                if who == mirroring { log.line("unmute \(mirror.unmute(side, at: now) ?? "-")") }
                act(.unmute(side))
            case 6:
                let until = r.one(in: 4) ? muteAllForever : now + Double(r.int(300..<9000))
                if who == mirroring { log.line("mute all \(mirror.muteAll(until: until))") }
                act(.muteAll(until: until))
            case 7, 8:
                if who == mirroring { log.line("unmute all \(mirror.unmuteAll(at: now))") }
                act(.unmuteAll)
            case 9:
                #if NEW
                    act(.sameNumber(until: nil))  // as good as nothing for another source
                #else
                    act(.tick)
                #endif
            case 10:
                treatments.append(
                    AlertTreatment(kind: r.one(in: 2) ? .carbs : .rapidInsulin, at: Date(timeIntervalSince1970: Double(t))))
                all { _ in .treatments(treatments) }
            case 11:
                let at = Date(timeIntervalSince1970: Double(t))
                switch r.int(0..<8) {
                case 0: sensor = nil
                case 1, 2:  // ends soon, or now
                    sensor = SensorWindow(start: at - 900_000, end: at + Double(r.int(0..<7200)), warmupEnd: at - 896_400)
                case 3, 4:  // the same, and its source has to be asked (#353): it answered lately, or not at all
                    let said: Date? = r.one(in: 3) ? nil : at + Double(r.int(-600..<600))
                    sensor = SensorWindow(
                        start: at - 900_000, end: at + Double(r.int(-3600..<3600)), warmupEnd: at - 896_400, word: .asked(said))
                case 5:  // outlived, or nearly, or disproved (#343)
                    sensor = SensorWindow(
                        start: at - 900_000, end: at - 86_400 + Double(r.int(-3600..<3600)), warmupEnd: at - 896_400)
                    sensor?.disproved = r.one(in: 3)
                default:  // warming up
                    let start = at - Double(r.int(0..<3000))
                    sensor = SensorWindow(start: start, end: start + 14 * 86_400, warmupEnd: start + 3600)
                }
                all { _ in .sensor(sensor) }
            case 12:
                let none = r.one(in: 5)
                all { .source(since: none ? nil : wall($0)) }
            case 13:
                set = settings(&r)
                all { _ in .settings(set) }
            case 14, 15:
                // as the app does it (no reading until the stored one is given again), or with it
                let given = engines[who].context.latest
                var c = context(who)
                let again = r.one(in: 2)
                if !again { c.latest = given }
                let (e, fx) = AlertEngine.restore(
                    AlertEngine.Snapshot.decode(engines[who].snapshot.encoded()), context: c, at: now,
                    SplitMix(seed ^ t), log, names[who])
                engines[who] = e
                if case .schedule(let at)? = fx.last {
                    next[who] = at.map { Int($0.timeIntervalSince1970.rounded(.up)) - (who == wearer ? back : 0) }
                }
                if again, let given { give(who, .reading(given)) }
            case 17, 18:
                // as the app does it since #353: the source is taken out, set up again and asked, and the stored reading only
                // counts for no data
                let closed = Double(r.pick([20, 90, 1500, 7200]))
                var (e, _) = AlertEngine.restore(
                    AlertEngine.Snapshot.decode(engines[who].snapshot.encoded()), context: { var c = context(who); c.latest = nil; return c }(),
                    at: now, SplitMix(seed ^ t), log, names[who])
                let given = engines[who].context.latest
                let before = e.real.takeSource()
                let since = e.real.sourceStart(after: before, at: now)
                engines[who] = e
                give(who, .source(since: since, last: before?.last, closed: before == nil ? nil : closed))
                if let given { give(who, .kept(given)) }
            case 19, 20:
                // the Mac slept until now
                engines[who].real.slept(Double(r.pick([30, 600, 1500, 5400])), until: now)
                give(who, .tick)
            case 21:  // put forward (#359)
                back += r.int(30..<4000)
                give(wearer, .tick)
                give(shared, .tick)
            default:
                back -= r.int(30..<4000)
                give(wearer, .tick)
                give(shared, .tick)
            }
        }
        for i in names.indices { if let n = next[i], n <= t { give(i, .tick) } }
        // the next thing to happen, but never more than an hour on: a check nobody asked for must say nothing new either
        t = ([due, event, t + 3600] + next.compactMap { $0 }).filter { $0 > t }.min()!
    }
    for e in engines { log.line(saved(e.snapshot)) }
    let e = JSONEncoder()
    e.outputFormatting = .sortedKeys
    log.line(String(data: (try? e.encode(mirror)) ?? Data(), encoding: .utf8) ?? "?")
    return log
}

let args = CommandLine.arguments
if args.count > 2, args[1] == "seed", let seed = Int(args[2]) {
    print(random(seed, keep: true).text)
    exit(0)
}
var (alerts, checks, n) = (0, 0, 0)
for sc in Scenario.all() where sc.file != "dexcomapp.txt" {
    scenarioLog = Log()
    let wrong = try runScenario(sc)
    print("\(scenarioLog.sum) \(wrong.count) \(sc.file): \(sc.title)")
    alerts += scenarioLog.alerts
    checks += scenarioLog.checks
    n += 1
}
print("scenarios \(n) alerts \(alerts) checks \(checks)")
let seeds = args.count > 1 ? Int(args[1]) ?? 4000 : 4000
let first = args.count > 2 ? Int(args[2]) ?? 1 : 1
nonisolated(unsafe) var lines = [(sum: String, alerts: Int, checks: Int)?](repeating: nil, count: seeds)
let lock = NSLock()
let workers = max(1, ProcessInfo.processInfo.activeProcessorCount)
DispatchQueue.concurrentPerform(iterations: workers) { w in
    for i in stride(from: w, to: seeds, by: workers) {
        autoreleasepool {
            let l = random(first + i)
            let line = (l.sum, l.alerts, l.checks)
            lock.withLock { lines[i] = line }
        }
    }
}
for (i, l) in lines.enumerated() { print("\(l!.sum) seed \(first + i)") }
print("random \(seeds) alerts \(lines.reduce(0) { $0 + $1!.alerts }) checks \(lines.reduce(0) { $0 + $1!.checks })")

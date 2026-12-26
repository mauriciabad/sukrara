// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraShare
import SukraraTesting

@testable import PhoneModel

/// One iPhone of a timeline (`runScenario`): what its source tells goes in at the desk, and what it says it saw came out of
/// the real notifier. Between the two is the whole app without its screens: `LiveLogic`, its files, the Mac's alert path. A
/// restart is iOS ending the app and starting it again over the same files. The Mac's is `AlertPathDevice`.
final class HubDevice: ScenarioDevice {
    static let utc = TimeZone(identifier: "UTC")!

    private let role: ScenarioRole
    /// iOS ends the app and starts it again after every moment, and nobody may notice.
    private let restarts: Bool
    /// Their pump may ring for them (*Alert sources*), so it gets this glucose too: from a Dexcom that both read. No pump gets
    /// that of a sensor this iPhone reads itself.
    private let hasPumpToo: Bool
    /// The glucose is a pump's own, with its arrow (`source=pump`): only such a source makes the *Trend arrow* the pump's.
    private var isPumps: Bool { trends.values.contains { $0.pumpArrows } }
    /// The *Trend arrow* from each moment on (seconds since the beginning): the hub works out the trend itself.
    private let trends: [Int: GraphConfig]
    private let begin: Date
    private var zone = HubDevice.utc
    private let clock: FakeClock
    private var monotonic: TimeInterval?
    private var started: TimeInterval?
    private let home = URL.temporaryDirectory.appending(
        path: "timeline-" + UUID().uuidString, directoryHint: .isDirectory)
    private var desk = HandDesk()
    private var wake = HandWake()
    private let shade = NotificationShade()
    private let post = AlertPost()
    /// nil: iOS hasn't started the app yet, for a follower of whom nothing is asked.
    private var logic: LiveLogic?
    /// What iOS was given to ring if nothing new comes, soonest first, each with its time on the clock that never jumps.
    private var given: [(due: TimeInterval, ring: RingAhead)] = []

    // what the source has, to tell again after a restart
    private var settings: AlertSettings
    private var entries: [Treatment] = []
    private var sensor: SensorInfo?
    private var reading: Reading?
    private var answered: Date?
    private var pumpAlarms: PumpAlarmsNow?
    /// The pump of her own: its set went in then. A pump always says so again.
    private var pump: PumpState?
    /// Whose glucose, counted: another source has a history of its own.
    private var history: Int?

    init(
        _ role: ScenarioRole, _ settings: AlertSettings, at now: Date, trends: [Int: GraphConfig],
        restarts: Bool, hasPumpToo: Bool
    ) {
        self.role = role
        self.settings = settings
        self.trends = trends
        self.restarts = restarts
        self.hasPumpToo = hasPumpToo
        begin = now
        clock = FakeClock(now, steady: true)
        post.shade = shade
        post.mirrors = role == .mirroring
        post.planned = { [unowned self] rings in
            given = rings.map { (due: (monotonic ?? 0) + $0.at.timeIntervalSince(clock.now), ring: $0) }
        }
    }

    isolated deinit { try? FileManager.default.removeItem(at: home) }

    // MARK: the app

    /// `SUKRARA_NO_WATCH=1 swift test`: in a world without one. With and without, every timeline rings the same.
    static let hasWatch = ProcessInfo.processInfo.environment["SUKRARA_NO_WATCH"] == nil
    private var wrist: WristNotes?

    private func open() async -> LiveLogic {
        let settings = settings
        let zone: () -> TimeZone = { [weak self] in self?.zone ?? Self.utc }
        post.real = Notifier(
            center: shade, sounds: nil, text: AlertText(language: .en), clock: clock,
            throughFocus: { true }, zone: zone
        ) { [weak self] in self?.logic?.alerts.ringSettings(at: $0) ?? settings }
        (desk, wake) = (HandDesk(), HandWake())
        let files = LiveFiles(paths: SukraraPaths(home: home))
        if !FileManager.default.fileExists(atPath: files.alertSettings.path) {
            files.prepare()
            try? files.save(own(settings))
        }
        let logic = LiveLogic(
            desk: desk, files: files, notifier: post, outside: nil, clock: clock, wake: wake, zone: zone)
        self.logic = logic
        logic.partsPatience = 60
        // what an alert carries for the watch changes nothing of when and how it rings
        wrist = WristNotes(isThere: { Self.hasWatch }) { [weak logic] in
            logic?.wristAlert(GlucoseFacts(history: "person"), inOneTap: true)
        }
        post.real.carries = wrist?.info
        // as the app does (`PhoneAlerts.answers`): what rings if nothing new comes is with iOS
        logic.alerts.plansAhead = true
        // her *Alert sources* are about a pump that Sukrara can't read, whose data never stops
        if !settings.rings.isEmpty { logic.parts.pump.take(.init(isUsed: true, system: .tandem)) }
        logic.start { _ in }
        await logic.settled()
        // on the screen: a source that must be asked is heard, as a Mac awake hears it
        logic.cameToFront()
        await tell([.source(source)] + (history == nil ? [.history(nil)] : whose))
        return logic
    }

    /// This iPhone's own rules, or whose they are.
    private func own(_ s: AlertSettings) -> AlertSettings {
        var s = s
        s.source = role == .mirroring ? .wearer : .own
        if !s.rings.isEmpty { s.ringsPump = PumpSystem.tandem.rawValue }
        return s
    }

    private var source: SourceFacts {
        switch role {
        case .wearer where isPumps: SourceFacts(person: .yours, kind: .careLink)
        case .wearer where hasPumpToo: SourceFacts(person: .yours, kind: .dexcomShare)
        case .wearer: SourceFacts(person: .yours, kind: .sensor, pairing: history == nil ? .none : .paired)
        default: SourceFacts(person: .theirs, kind: .sukrara)
        }
    }

    /// Whose glucose, and everything the source knows of them, as at every start.
    private var whose: [SourceNews] {
        guard let history else { return [.history(nil)] }
        var news: [SourceNews] = [.history("person \(history)")]
        if let sensor { news.append(.sensor(sensor)) }
        if let pump { news.append(.pump(pump)) }
        guard role != .wearer else {
            return news + (hasPumpToo || isPumps ? answered.map { [.answered($0)] } ?? [] : [])
        }
        news.append(.link(LinkFacts(state: .following)))
        news.append(.treatments(LogFacts(entries: entries)))
        if let reading { news.append(.readings([reading])) }
        if let answered { news.append(.answered(answered)) }
        if let pumpAlarms { news.append(.pumpAlarms(pumpAlarms)) }
        return news + [.wearer(wearer)]
    }

    private var wearer: FollowerSnapshot {
        var snapshot = FollowerSnapshot.empty
        var all: [String: Any] = [:]
        all["alerts"] = try? JSONSerialization.jsonObject(with: settings.encoded())
        if let look = trend {
            all["graph"] = ["trend": look.trend.rawValue, "trendSame": look.trendSame.rawValue]
        }
        let json = (try? JSONSerialization.data(withJSONObject: all)) ?? Data()
        snapshot.wearerSettings = MirroredSettings(u: 1, json: String(decoding: json, as: UTF8.self))
        return snapshot
    }

    private func tell(_ news: [SourceNews]) async {
        news.forEach(desk.tell)
        await logic?.settled()
    }

    /// The source is there: whose glucose comes is known.
    private func read() async {
        guard history == nil else { return }
        history = 1
        await tell([.source(source)] + whose)
    }

    // MARK: what it hears

    func hear(_ input: ScenarioInput, now: Date, monotonic: TimeInterval) async throws
        -> [ScenarioSaw]
    {
        pass(to: now, monotonic)
        let isOpen = self.logic != nil
        if case .settings(let new) = input { settings = new }
        if !isOpen, role != .wearer {
            // nobody is followed yet
            switch input {
            case .tick, .settings, .clockChanged, .sensorEnd(nil): return []
            default: break
            }
        }
        let logic = if let logic = self.logic { logic } else { await open() }
        await followTrend()
        if role != .wearer { await read() }
        switch input {
        case .reading(let r):
            await read()
            if r.t >= reading?.t ?? .distantPast { reading = r }
            answered = clock.now
            await tell([.answered(clock.now), .readings([r])])
        case .treatments(let list): await log(list, logic)
        case .sensor(let window):
            await read()
            sensor = window.map {
                SensorInfo(
                    start: $0.start.timeIntervalSince1970, end: $0.end.timeIntervalSince1970,
                    warmupEnd: $0.warmupEnd.timeIntervalSince1970)
            }
            await tell([.sensor(sensor)])
        case .sensorEnd(let end):
            sensor = end.map {
                SensorInfo(
                    start: TimeInterval($0.start), end: $0.end.map(TimeInterval.init) ?? .infinity,
                    warmupEnd: TimeInterval($0.start) + 3600, endedAt: $0.endedAt.map(TimeInterval.init))
            }
            answered = clock.now
            await tell([.sensor(sensor), .answered(clock.now)])
        case .sourceStarted:
            guard let history else {
                await read()
                break
            }
            // another source than the one read
            self.history = history + 1
            (reading, sensor) = (nil, nil)
            await tell([.source(source)] + whose)
            if role == .wearer { _ = await logic.log(entries) }
        case .sensorScanned: await tell([.scanned])
        case .settings(let new):
            if !new.rings.isEmpty { logic.parts.pump.take(.init(isUsed: true, system: .tandem)) }
            _ = await logic.set(alerts: own(new))
            if role == .mirroring { await tell([.wearer(wearer)]) }
        case .clockChanged:
            logic.cameToFront()
            await logic.settled()
        case .tick: logic.alerts.tick()
        case .zoneChanged(let new):
            zone = new
            logic.cameToFront()
            await logic.settled()
        case .mute(let side, let minutes): _ = await logic.mute(side, minutes: minutes)
        case .remindLess(let side): _ = await logic.repeatLess(side)
        case .unmute(let side): _ = await logic.unmute(side)
        case .remindAsUsual(let side): _ = await logic.repeatAsUsual(side)
        case .muteAll(let until):
            _ = await logic.muteAll(until == muteAllForever ? .untilTurnedOff : .until(until))
        case .unmuteAll: _ = await logic.unmuteAll()
        case .wearer(let event): await tell([.wearerAlert(try event.payload(now: now))])
        case .pumpAlarms(let alarms):
            pumpAlarms = alarms
            await tell([.pumpAlarms(alarms)])
        case .pumpSet(let set):
            await read()
            var pump = PumpState()
            pump.source = CareLinkPumpMap.info
            pump.parts =
                set.start.map {
                    [PumpPart(kind: .site, look: .set, start: Int64($0.timeIntervalSince1970), by: .pump)]
                } ?? []
            self.pump = pump
            await tell([.pump(pump)])
        case .swiped(let what): swipe(what, logic)
        case .closed: break
        case .restart: await restart()
        }
        return saw()
    }

    func settle(now: Date, monotonic: TimeInterval) async throws -> [ScenarioSaw] {
        pass(to: now, monotonic)
        guard let logic else { return [] }
        // the followed phone is there, and goes on saying so
        if saysEnded {
            answered = clock.now
            await tell([.answered(clock.now)])
        }
        for _ in 0..<3 {
            guard let at = wake.at, at <= now else { break }
            wake.ring()
            await logic.settled()
        }
        let out = saw()
        guard restarts else { return out }
        await restart()
        return out
            + saw().filter {
                switch $0 {
                case .resumed: false
                case .says(let words): !words.hasPrefix("resume ")
                default: true
                }
            }
    }

    /// Without its app this iPhone rings what is due by itself: which.
    private func ringsByItself() -> Set<String> {
        var rang: Set<String> = []
        while let (due, ring) = given.first, due <= (monotonic ?? 0) + 0.001 {
            given.removeFirst()
            switch ring.what {
            case .alert(let f, _):
                rang.insert(f.id)
                post.rangByItself(
                    f, logic?.alerts.ringSettings(at: ring.at).at(ring.at, in: zone).ring(f.kind) ?? .notification)
            case .sensorEnded: post.saw.append(.says("Sensor ended"))
            }
        }
        return rang
    }

    private func restart() async {
        guard logic != nil else { return }
        // due this very moment, and the app has just ended: iOS rang it
        let rang = ringsByItself()
        defer {
            post.saw.removeAll { if case .resumed(_, let id) = $0 { rang.contains(id) } else { false } }
        }
        post.opening = true
        // one the person had swiped away is up all the same, and stays off the screen
        let swiped = (logic?.alerts.engine.snapshot.episodes ?? []).compactMap(\.shown)
            .filter { logic?.alerts.dismissed.contains($0.kind.group) == true }
        logic = nil
        _ = await open()
        post.opening = false
        for f in swiped where logic?.alerts.dismissed.contains(f.kind.group) == true {
            post.saw.append(.resumed(f.kind, id: f.id))
        }
        // of the wearer's alerts the mirror knows which are up
        guard role != .mirroring else { return }
        // (one that rang by a clock put back since goes with the next plan: `PhoneCenter`)
        for (group, f) in post.up where f.at <= clock.now && logic?.alerts.engine.showing(group) == nil {
            post.wrong("\(f.kind.rawValue) is over and stays on the Lock Screen")
        }
    }

    func nextCheck(after now: Date) -> Date? {
        saysEnded ? [wake.at, now.addingTimeInterval(60)].compactMap(\.self).min() : wake.at
    }

    func settleClosed(now: Date, monotonic: TimeInterval) -> [ScenarioSaw] {
        pass(to: now, monotonic)
        _ = ringsByItself()
        return saw()
    }

    func nextClosed(after now: Date) -> Date? {
        given.first.map { now.addingTimeInterval($0.due - (monotonic ?? 0)) }
    }

    /// A followed phone whose sensor has ended.
    private var saysEnded: Bool {
        guard role != .wearer, history != nil, let sensor else { return false }
        return min(sensor.end, sensor.endedAt ?? .infinity) <= clock.now.timeIntervalSince1970
    }

    /// Time passes, and the clock may have been changed.
    private func pass(to now: Date, _ monotonic: TimeInterval) {
        clock.advance(by: monotonic - (self.monotonic ?? monotonic))
        started = started ?? monotonic
        self.monotonic = monotonic
        post.time = monotonic
        let jump = now.timeIntervalSince(clock.now)
        if abs(jump) > 0.001 { clock.set(forward: jump) }
    }

    /// The *Trend arrow* of this moment, as the wearer chose it.
    private var trend: GraphConfig? {
        let passed = Int((monotonic ?? 0) - (started ?? 0))
        return trends.filter { $0.key <= passed }.max { $0.key < $1.key }?.value
    }

    /// The person chose another *Trend arrow*; who mirrors them hears it from their phone.
    private func followTrend() async {
        guard let logic, let now = trend, now != told else { return }
        told = now
        _ = await logic.set(look: LookFacts(config: now))
        if role == .mirroring, history != nil { await tell([.wearer(wearer)]) }
    }
    private var told: GraphConfig?

    /// The log as it is now: what is new in it, and what was deleted.
    private func log(_ list: [AlertTreatment], _ logic: LiveLogic) async {
        await read()
        var left = list.map {
            ($0.kind == .carbs ? Treatment.Kind.carbs : .rapid, Int64($0.at.timeIntervalSince1970))
        }
        var changed: [Treatment] = []
        for i in entries.indices where !entries[i].del {
            if let same = left.firstIndex(where: { $0 == (entries[i].k, entries[i].t) }) {
                left.remove(at: same)
            } else {
                entries[i].del = true
                entries[i].u += 1
                changed.append(entries[i])
            }
        }
        let new = left.map {
            Treatment(k: $0.0, a: 5, t: $0.1, u: Int64(clock.now.timeIntervalSince1970 * 1000), o: .phone)
        }
        entries += new
        if role == .wearer {
            if case .failure(let why) = await logic.log(changed + new) {
                post.wrong("not logged: \(why)")
            }
        } else {
            await tell([.treatments(LogFacts(entries: entries))])
        }
    }

    private func swipe(_ what: ScenarioSwipe, _ logic: LiveLogic) {
        let id =
            switch what {
            case .alert(let kind): AlertNotificationIDs.notificationID(kind.group)
            case .pump(let kind): AlertNotificationIDs.pumpNotificationID(kind)
            case .sensorEnded: AlertNotificationIDs.sensorEndedID
            case .setCheck: AlertNotificationIDs.highCheckID
            }
        guard let content = shade.items[id] else { return post.wrong("nothing to swipe away: \(id)") }
        shade.removeDelivered(ids: [id])
        switch what {
        case .alert(let kind):
            logic.alerts.dismissed(kind.side, firing: content.userInfo[Notifier.firingKey] as? String)
        case .pump(let kind): logic.alerts.pumpSeen(kind)
        case .sensorEnded: logic.alerts.sensorEndedSeen()
        case .setCheck: logic.alerts.highCheckSeen()
        }
    }

    private func saw() -> [ScenarioSaw] {
        guard let logic else { return [] }
        let quiet = logic.alerts.ringSettings.at(clock.now, in: zone)
        let out = post.saw.map { s -> ScenarioSaw in
            // shown without sound: a ring her Alert sources quiet, or the episode's alert there again
            guard case .shown(let kind, let id, let treated) = s, quiet.ring(kind) == .silent,
                let e = logic.alerts.engine.snapshot.episodes.first(where: { $0.shown?.id == id }),
                e.firedAt == e.shown?.at
            else { return s }
            return .rang(kind, id: id, treated: treated, escalated: false, how: .silent)
        }
        post.saw = []
        return out
    }
}

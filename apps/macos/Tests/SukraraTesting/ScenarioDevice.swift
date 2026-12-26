// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

/// Whose device a timeline runs.
public enum ScenarioRole: Sendable {
    /// Hers: its own rules on its own readings, with her pump and her *Alert sources*.
    case wearer
    /// It follows her and mirrors her alerts (`mirror`); also the one that only hears of her pump and her sensor's end.
    case mirroring
    /// It follows her with rules of its own (`mirror own`).
    case ownRules
}

/// What a device hears, as an app gives it, and what its person does.
public enum ScenarioInput {
    /// A reading, with its trend.
    case reading(Reading)
    case treatments([AlertTreatment])
    case sensor(SensorWindow?)
    /// What the source says now of the sensor's end (SPEC §10).
    case sensorEnd(SensorEndNow?)
    case sourceStarted
    /// The person scanned the sensor that this device reads itself, and it paired: the same source, started anew (SPEC §1).
    case sensorScanned
    case settings(AlertSettings)
    /// The device's clock was changed (the system's notice).
    case clockChanged
    /// The device is in this time zone now (it starts in UTC), the same.
    case zoneChanged(TimeZone)
    /// Its timer is due.
    case tick
    case mute(AlertSide, minutes: Int)
    case remindLess(AlertSide)
    case unmute(AlertSide)
    case remindAsUsual(AlertSide)
    case muteAll(until: Date)
    case unmuteAll
    /// The wearer's phone published this.
    case wearer(EscalationWatch.Event)
    /// The wearer's pump event came.
    case pumpAlarms(PumpAlarmsNow)
    /// Her pump's set (SPEC §9).
    case pumpSet(PumpSetNow)
    case swiped(ScenarioSwipe)
    /// The app's process ends, without a word: until `restart` it hears nothing.
    case closed
    /// The app ends and starts again: it knows what it saved, and hears the rest anew.
    case restart

    /// It comes from the wearer's phone: a follower's device without a connection, or asleep, never hears it.
    var isHers: Bool {
        switch self {
        case .reading, .treatments, .sensor, .wearer: true
        default: false
        }
    }
}

/// The notification the person swipes away.
public enum ScenarioSwipe: Sendable {
    case alert(AlertKind)
    case pump(PumpAlertKind)
    case sensorEnded
    case setCheck
}

/// What its person notices.
public enum ScenarioSaw: Equatable, Sendable {
    /// An alert came, ringing as `how` (`silent`: her *Alert sources* leave the sound to another device).
    case rang(AlertKind, id: String, treated: Int, escalated: Bool, how: AlertRing)
    /// An alert is on screen without having rung.
    case shown(AlertKind, id: String, treated: Int)
    /// It is there again after a restart.
    case resumed(AlertKind, id: String)
    case gone(AlertKind, id: String)
    /// A side's Mute or Remind less ended, back by the margin.
    case back(AlertSide)
    /// The escalated very low was answered on the wearer's phone.
    case answered(AlertKind)
    /// The unexplained-high checklist asks.
    case asked(quiet: Bool)
    /// A pump alarm shows another cause, without sound.
    case pumpShown(String)
    /// The rest, in the timelines' words.
    case says(String)
    /// Something no person should see: no timeline expects it.
    case wrong(String)
}

/// One device of a timeline (`runScenario`): the rules alone (`RulesDevice`), or an app's whole path, from what it hears to
/// the notifications on screen and the answers on them. Its times are by its own clock, `now`; `monotonic` never jumps.
@MainActor public protocol ScenarioDevice: AnyObject {
    func hear(_ input: ScenarioInput, now: Date, monotonic: TimeInterval) async throws -> [ScenarioSaw]
    /// Everything of this moment was heard.
    func settle(now: Date, monotonic: TimeInterval) async throws -> [ScenarioSaw]
    /// When it asked to be woken (nil = it didn't).
    func nextCheck(after now: Date) -> Date?
    /// Its app has no process (`closed`): what its person notices all the same. An iPhone rings what iOS was given before.
    func settleClosed(now: Date, monotonic: TimeInterval) -> [ScenarioSaw]
    /// When there is more of that (nil = never).
    func nextClosed(after now: Date) -> Date?
}

extension ScenarioDevice {
    public func settleClosed(now: Date, monotonic: TimeInterval) -> [ScenarioSaw] { [] }
    public func nextClosed(after now: Date) -> Date? { nil }
}

/// SPEC §1 "On the wrist", for one phone: the alerts up on it (by group), the ones swiped away until their next ring,
/// the ones whose last ring found it locked with no unlock since, whether it is locked (it starts so: in a pocket) and
/// what its watches were last told. A restart changes none of it (a resume is no ring). The Mac has no watch link of its
/// own; the timelines hold the rule every phone's watches follow.
final class WristShade {
    var up: [AlertGroup: AlertKind] = [:]
    var swiped: Set<AlertGroup> = []
    var onWrist: Set<AlertGroup> = []
    var locked = true
    var said: Set<AlertKind> = []

    func saw(_ s: ScenarioSaw) {
        switch s {
        case .rang(let k, _, _, _, let how): if how == .silent { shown(k) } else { rang(k) }
        case .shown(let k, _, _), .resumed(let k, _), .answered(let k): shown(k)
        case .gone(let k, _):
            up[k.group] = nil
            onWrist.remove(k.group)
        case .back, .asked, .pumpShown, .says, .wrong: break
        }
    }
    private func rang(_ k: AlertKind) {
        swiped.remove(k.group)
        up[k.group] = k
        if locked { onWrist.insert(k.group) } else { onWrist.remove(k.group) }
    }
    private func shown(_ k: AlertKind) { if !swiped.contains(k.group) { up[k.group] = k } }
    func swipe(_ k: AlertKind) {
        swiped.insert(k.group)
        up[k.group] = nil
        onWrist.remove(k.group)
    }
    func lock(_ on: Bool) {
        locked = on
        if !on { onWrist = [] }  // unlocked: the person saw it
    }
    var now: Set<AlertKind> { Set(up.filter { onWrist.contains($0.key) }.values) }
}

/// The shared rules alone, without an app around them.
@MainActor public final class RulesDevice: ScenarioDevice {
    static let utc = TimeZone(identifier: "UTC")!

    private let role: ScenarioRole
    private var zone = RulesDevice.utc
    private var s: AlertSettings
    /// The rules this device runs (a mirroring one's keep only its clock).
    private var engine: AlertEngine
    private var mirror = AlertMirror()
    /// The wearer's firings by id: the mirror remembers ids only.
    private var published: [String: AlertFiring] = [:]
    /// The wearer's alert on screen here, by group.
    private var up: [AlertGroup: AlertFiring] = [:]
    /// The alerts that were up as it last started, by their id.
    private var away: [AlertGroup: String] = [:]
    /// The newest reading heard, for the margin between readings.
    private var latest: GlucoseSample?
    private var doses: [AlertTreatment] = []
    private var muteAll: Int64 = 0
    // SPEC §8
    private var pumpAlerts = PumpAlerts()
    // SPEC §9
    private var highCheck = HighCheck()
    private var pumpSet: PumpSetNow?
    // SPEC §10
    private var sensorEnded = SensorEndedNotice()
    private var sensorEnd: SensorEndNow?
    private var hearsEnd = false
    /// Its process has ended: nothing here sees the clock go on.
    private var closed = false
    private var disproved = false

    public init(_ role: ScenarioRole, _ settings: AlertSettings, at now: Date) {
        self.role = role
        s = settings
        engine = AlertEngine(
            context: AlertContext(settings: settings, timeZone: Self.utc, wearersOwn: role == .wearer))
    }

    public func hear(_ input: ScenarioInput, now: Date, monotonic: TimeInterval) throws -> [ScenarioSaw] {
        try did(input, now: now, monotonic: monotonic) + look(now)
    }

    /// The wearer's alerts here, after everything that comes in (`AlertMirror.look`).
    private func look(_ now: Date) -> [ScenarioSaw] {
        guard role == .mirroring else { return [] }
        let did = mirror.look(latest, s.at(now, in: zone), doses: doses, at: now)
        var out = gone(did.gone)
        for ring in did.rings {
            guard var f = published[ring.id] else {
                out.append(.wrong("rings an alert nobody sent"))
                continue
            }
            f.kind = ring.kind
            up[f.kind.group] = f
            out.append(
                .rang(f.kind, id: f.id, treated: f.treated, escalated: ring.escalated, how: .notification))
        }
        for g in did.shows {
            guard let id = away[g], let f = published[id] else { continue }
            up[g] = f
            out.append(.resumed(f.kind, id: id))
        }
        return out
    }

    private func did(_ input: ScenarioInput, now: Date, monotonic: TimeInterval) throws -> [ScenarioSaw] {
        if case .closed = input { closed = true }
        let back = closed ? 0 : engine.observeClock(now, monotonic: monotonic)
        if back > 0 {
            mirror.shiftBack(back)
            highCheck.shiftBack(back)
            sensorEnded.shiftBack(Int64(back))
            latest?.at.addTimeInterval(-back)
            if muteAll != .max, muteAll != 0 { muteAll -= Int64(back) }
        }
        func run(_ i: AlertInput) -> [ScenarioSaw] {
            role == .mirroring ? [] : engine.handle(i, at: now, monotonic: monotonic).compactMap { saw($0, now: now) }
        }
        switch input {
        case .reading(let r):
            let sample = GlucoseSample(r)
            if latest.map({ sample.at >= $0.at }) ?? true { latest = sample }
            if role == .wearer { highCheck.reading(sample) }
            return role == .mirroring ? margin(sample, now: now) : run(.reading(sample))
        case .treatments(let list):
            doses = list
            return run(.treatments(list))
        case .sensor(let w): return run(.sensor(w))
        case .sensorEnd(let e):
            sensorEnd = e
            hearsEnd = true
            return []
        case .sourceStarted: return run(.source(since: now))
        case .sensorScanned: return run(.sourceAnew)
        case .settings(let new):
            s = new
            return run(.settings(new))
        case .clockChanged, .tick, .zoneChanged:
            if case .zoneChanged(let new) = input {
                zone = new
                engine.timeZone = new
            }
            return role == .mirroring ? margin(latest, now: now) : run(.tick)
        case .mute(let side, let minutes):
            guard role == .mirroring else { return run(.mute(side, minutes: minutes)) }
            let hides = mirror.mute(side, until: now.addingTimeInterval(TimeInterval(minutes * 60)))
            return hides ? gone([side.mainKind.group]) : []
        case .remindLess(let side):
            guard role == .mirroring else { return run(.remindLess(side)) }
            mirror.remindLess(side, relaxMin: s.notificationActions.relaxMin)
            return []
        case .unmute(let side):
            guard role == .mirroring else { return run(.unmute(side)) }
            mirror.unmute(side, at: now)
            return []
        case .remindAsUsual(let side):
            guard role == .mirroring else { return run(.remindAsUsual(side)) }
            mirror.remindAsUsual(side)
            return []
        case .muteAll(let until):
            muteAll = until == muteAllForever ? .max : Int64(until.timeIntervalSince1970)
            return pumps(now) + (role == .mirroring ? gone(mirror.muteAll(until: until)) : run(.muteAll(until: until)))
        case .unmuteAll:
            muteAll = 0
            guard role == .mirroring else { return pumps(now) + run(.unmuteAll) }
            mirror.unmuteAll()
            return pumps(now)
        case .wearer(let event): return role == .mirroring ? wearer(event, now: now) : []
        case .pumpAlarms(let alarms):
            pumpAlerts.feed(alarms)
            return pumps(now)
        case .pumpSet(let set):
            pumpSet = set
            return []
        case .swiped(let what):
            switch what {
            case .alert: break
            case .pump(let kind): pumpAlerts.seen(kind)
            case .sensorEnded: sensorEnded.seen()
            case .setCheck: highCheck.seen()
            }
            return []
        case .closed: return []
        case .restart:
            closed = false
            return try restart(now, monotonic)
        }
    }

    private func restart(_ now: Date, _ monotonic: TimeInterval) throws -> [ScenarioSaw] {
        func saved<T: Codable>(_ value: T) throws -> T {
            try JSONDecoder().decode(T.self, from: try JSONEncoder().encode(value))
        }
        var out: [ScenarioSaw] = []
        // one with rules of its own stays as it is: no timeline restarts it
        if role == .mirroring {
            mirror = try saved(mirror)
            mirror.sanitize(at: now)
            away = up.mapValues(\.id)
            out += gone(mirror.endOver(latest, s.at(now, in: zone), at: now) + mirror.dropOld(latest, at: now))
            out += AlertGroup.allCases.compactMap { up[$0] }.map { .resumed($0.kind, id: $0.id) }
        }
        if role == .wearer {
            let (restarted, effects) = AlertEngine.restore(
                AlertEngine.Snapshot.decode(engine.snapshot.encoded()), context: engine.context, at: now)
            engine = restarted
            out += effects.compactMap { saw($0, now: now) }
            // an app that starts gives its rules what it has, and they look
            out += engine.handle(.tick, at: now, monotonic: monotonic).compactMap { saw($0, now: now) }
            highCheck = HighCheck(try saved(highCheck.state))
            out += checks(highCheck.resume())
        }
        pumpAlerts = PumpAlerts(try saved(pumpAlerts.snapshot))
        out += pumpAlerts.resume().map { .says("resume \($0.kind.rawValue)") }
        sensorEnded = SensorEndedNotice(sensorEnded.state)
        return out + ended(sensorEnded.resume())
    }

    public func settle(now: Date, monotonic: TimeInterval) throws -> [ScenarioSaw] {
        var out = pumps(now)
        out += look(now)
        if role == .wearer {
            out += checks(
                highCheck.evaluate(
                    s, pump: pumpSet, boluses: engine.doses.filter { $0.kind == .rapidInsulin }.map(\.at),
                    muteAllUntil: engine.muteAllEnd(at: now), now: now, zone: zone))
        }
        if hearsEnd {
            let t = Int64(now.timeIntervalSince1970)
            out += ended(
                sensorEnded.evaluate(
                    sensorEnd, latest: newestRead, on: s.on && s.sensorEnded, muteAllUntil: muteAll, now: t,
                    quietUntil: s.noDataOffUntil(now, in: zone)))
            // SPEC §1 "A disproved end": the rules hear of it from *Sensor ended*, as the apps' do
            let new = sensorEnded.disproves(sensorEnd, latest: newestRead)
            if role == .ownRules, new != disproved, var w = engine.context.sensor {
                w.disproved = new
                out += engine.handle(.sensor(w), at: now, monotonic: monotonic).compactMap { saw($0, now: now) }
            }
            disproved = new
        }
        return out
    }

    public func nextCheck(after now: Date) -> Date? {
        let t = Int64(now.timeIntervalSince1970)
        let others = [
            pumpAlerts.nextCheckAt(muteAllUntil: muteAll, now: t),
            hearsEnd
                ? sensorEnded.nextCheckAt(
                    sensorEnd, latest: newestRead, muteAllUntil: muteAll, now: t,
                    quietUntil: s.noDataOffUntil(now, in: zone)) : nil,
        ].compactMap { $0 }.map { Date(timeIntervalSince1970: TimeInterval($0)) }
        let own = role == .mirroring ? mirror.nextCheck(after: now) : engine.nextCheck(after: now)
        return (others + [own].compactMap { $0 }).min()
    }

    private var newestRead: Int64? { latest.map { Int64($0.at.timeIntervalSince1970) } }

    private func saw(_ e: AlertEffect, now: Date) -> ScenarioSaw? {
        switch e {
        case .fire(let f):
            // her own device rings as her Alert sources ask (SPEC §2): a quiet one is shown without sound
            .rang(
                f.kind, id: f.id, treated: f.treated, escalated: false,
                how: role == .wearer ? s.at(now, in: zone).ring(f.kind) : .notification)
        case .show(let f): .shown(f.kind, id: f.id, treated: f.treated)
        case .resume(let f): .resumed(f.kind, id: f.id)
        case .clear(let f): .gone(f.kind, id: f.id)
        case .back(let side): .back(side)
        case .schedule: nil
        }
    }

    private func margin(_ r: GlucoseSample?, now: Date) -> [ScenarioSaw] {
        mirror.reading(r, s, at: now).map { .back($0) }
    }

    private func wearer(_ event: EscalationWatch.Event, now: Date) -> [ScenarioSaw] {
        switch event {
        case .fire(let f, let esc):
            published[f.id] = f
            let escalated = esc != nil && s.escalation.follow
            guard mirror.fire(f, at: now, last: latest, on: s.on, escalated: escalated) else { return [] }
            up[f.kind.group] = f
            return [.rang(f.kind, id: f.id, treated: f.treated, escalated: escalated, how: .notification)]
        case .show(let f):
            published[f.id] = f
            guard mirror.show(f, at: now, last: latest, on: s.on) else { return [] }
            up[f.kind.group] = f
            return [.shown(f.kind, id: f.id, treated: f.treated)]
        case .clear(let f): return mirror.clear(f.kind, id: f.id) ? gone([f.kind.group]) : []
        case .answered(let kind, _): return mirror.answered(kind) == nil ? [] : [.answered(kind)]
        }
    }

    private func gone(_ groups: [AlertGroup]) -> [ScenarioSaw] {
        groups.compactMap { g in up.removeValue(forKey: g).map { .gone($0.kind, id: $0.id) } }
    }

    private func pumps(_ now: Date) -> [ScenarioSaw] {
        pumpAlerts.evaluate(
            kinds: s.on ? s.pump : [], muteAllUntil: muteAll, now: Int64(now.timeIntervalSince1970)
        ).map { e in
            switch e {
            case .ring(let k, _): .says(Self.headline(k))
            case .show(let k, _): .pumpShown(Self.headline(k))
            case .clear(let k): .says("clear \(k.rawValue)")
            }
        }
    }

    private func checks(_ effects: [HighCheckEffect]) -> [ScenarioSaw] {
        effects.map { e in
            switch e {
            case .ask(let quiet): .asked(quiet: quiet)
            case .resume: .says("resume set_check")
            case .clear: .says("clear set_check")
            }
        }
    }

    private func ended(_ e: SensorEndedNotice.Effect?) -> [ScenarioSaw] {
        switch e {
        case .ring: [.says("Sensor ended")]
        case .show: [.says("resume sensor_ended")]
        case .clear: [.says("clear sensor_ended")]
        case nil: []
        }
    }

    private static func headline(_ k: PumpAlertKind) -> String {
        switch k {
        case .stopped: "Insulin stopped"
        case .blocked: "Insulin flow blocked"
        case .empty: "No insulin left"
        case .insulinLow: "Insulin low"
        case .batteryLow: "Pump battery low"
        case .automation: "Automation off"
        case .bg: "Fingerstick needed"
        }
    }
}

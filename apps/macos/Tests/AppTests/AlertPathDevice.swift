// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare
import SukraraTesting
import UserNotifications

@testable import SukraraApp

/// Notification Center as the person has it: what is on screen, by its identifier. Using a button takes a notification away,
/// as macOS does; a restart of Sukrara takes none.
final class NotificationShade: NotificationPosting {
    private(set) var items: [String: UNNotificationContent] = [:]
    let timeSensitiveAllowed = true
    func add(_ request: UNNotificationRequest, done: @escaping @MainActor ((any Error)?) -> Void) {
        items[request.identifier] = request.content
        done(nil)
    }
    func removeDelivered(ids: [String]) { for id in ids { items[id] = nil } }
}

/// One device of a timeline (`runScenario`) through all of the Mac's alert path (#385): the `AlertController` hears what the
/// app model gives it, the real `Notifier` posts to a `NotificationShade`, the person answers on what is on screen
/// (`AlertAnswers`), and a restart is a new controller over what was saved. What it says it saw is what was posted and taken
/// away. After every moment it also holds what no timeline can say (`check`): the glucose an alert names, and what is said
/// of every Mute.
///
/// For the iPhone app: the timelines and their driver are `SukraraTesting`'s; this device goes with the controller and the
/// notifier when they move to a target both apps share, and `ScenarioRole.wearer` already is her own phone.
final class AlertPathDevice: ScenarioDevice {
    static let utc = TimeZone(identifier: "UTC")!

    private let role: ScenarioRole
    /// Sukrara ends and opens again after every moment, and nobody may notice.
    private let restarts: Bool
    /// Where this device is.
    private var zone = AlertPathDevice.utc
    private let clock: FakeClock
    private var monotonic: TimeInterval?
    private let store = MemoryAlertStore()
    private let wake = RecordingWake()
    private let shade = NotificationShade()
    private let post = Post()
    private let text = AlertText(language: .en)
    /// The buttons each category offers.
    private let buttons = Dictionary(
        uniqueKeysWithValues: Notifier.categories(AlertText(language: .en)).map {
            ($0.identifier, Set($0.actions.map(\.identifier)))
        })
    private var alerts: AlertController!
    private var answers: AlertAnswers!

    // what the app has, to give again after a restart
    private var settings: AlertSettings
    private var treatments: [AlertTreatment] = []
    private var sensor: SensorWindow?
    private var sensorEnd: SensorEndNow?
    private var reading: Reading?
    private var pumpSet: PumpSetNow?
    private var pumpAlarms: PumpAlarmsNow?
    private var started = false

    // what the person knows, whatever the app says of it
    /// The newest glucose this device was given, in a reading or with an alert of the wearer's, and the time of the newest reading
    /// (an older one that comes late, or from the wearer's history, is not the newest).
    private var glucose: Int?
    private var glucoseAt = Date.distantPast
    private var alertsHeard: Set<String> = []
    /// The Mutes and Remind Less the person set and hasn't seen end, until when on the clock that never jumps.
    private var muted: [AlertSide: TimeInterval] = [:]
    private var relaxed: Set<AlertSide> = []
    private var allMuted: TimeInterval?

    init(_ role: ScenarioRole, _ settings: AlertSettings, at now: Date, restarts: Bool = false) {
        self.role = role
        self.restarts = restarts
        self.settings = settings
        clock = FakeClock(now, steady: true)
        post.shade = shade
        post.mirrors = role == .mirroring
        open()
    }

    // MARK: the app

    /// Sukrara opens over what it saved, and is told whose alerts these are.
    private func open() {
        let settings = settings
        let zone: () -> TimeZone = { [weak self] in self?.zone ?? Self.utc }
        post.real = Notifier(
            center: shade, sounds: nil, text: text, clock: clock, throughFocus: { true }, zone: zone
        ) { [weak self] in self?.alerts?.ringSettings ?? settings }
        alerts = AlertController(
            settings: settings, clock: clock, store: store, notifier: post, wake: wake, zone: zone,
            wearersOwn: role == .wearer)
        answers = AlertAnswers(alerts: { [weak self] in self?.alerts })
        guard role != .wearer else { return }
        // in the order of `AppModel.apply`: the source that is read, whose it is, and the log before it mirrors
        if started { start() }
        alerts.setFollowsSomeoneElse(true)
        alerts.treatments(treatments)
        alerts.setMirroring(role == .mirroring)
        alerts.setPumpFollowing(true)
    }

    /// The source is read: no data counts (`AppModel.countNoData`).
    private func start() {
        started = true
        alerts.sourceStarted("source")
    }

    // MARK: what it hears

    func hear(_ input: ScenarioInput, now: Date, monotonic: TimeInterval) throws -> [ScenarioSaw] {
        pass(to: now, monotonic)
        switch input {
        case .reading(let r):
            if !started { start() }
            if r.t >= glucoseAt { (glucose, glucoseAt, reading) = (r.mgdl, r.t, r) }
            alerts.reading(r)
        case .treatments(let list):
            treatments = list
            alerts.treatments(list)
        case .sensor(let window):
            sensor = window
            alerts.sensor(window)
        case .sensorEnd(let end):
            sensorEnd = end
            alerts.sensorEnd(end)
        case .sourceStarted:
            // another source than the one read: the app starts afresh (`AppModel.countNoData`), and gives what it has again
            if started {
                alerts.resetMonitoring()
                alerts.treatments(treatments)
                (glucose, glucoseAt, reading) = (nil, .distantPast, nil)
            }
            start()
        case .settings(let s):
            settings = s
            alerts.settings(s)
        case .clockChanged, .tick: alerts.tick()
        case .zoneChanged(let new):
            zone = new
            alerts.tick()
        case .mute(let side, let minutes):
            muted[side] = monotonic + TimeInterval(minutes * 60)
            answer(side, AlertNotificationIDs.muteAction, typed: "\(minutes)", else: .mute(side, minutes: minutes))
        case .remindLess(let side):
            relaxed.insert(side)
            answer(side, AlertNotificationIDs.remindLessAction, else: .remindLess(side))
        case .unmute(let side):
            muted[side] = nil
            answer(side, AlertNotificationIDs.unmuteAction, else: .unmute(side))
        case .remindAsUsual(let side):
            relaxed.remove(side)
            answer(side, AlertNotificationIDs.remindAsUsualAction, else: .remindAsUsual(side))
        case .muteAll(let until):
            allMuted = until == muteAllForever ? .infinity : monotonic + until.timeIntervalSince(now)
            alerts.perform(.muteAll(until: until))
        case .unmuteAll:
            allMuted = nil
            alerts.perform(.unmuteAll)
        case .wearer(let event):
            let decided: AlertFiring? =
                switch event {
                case .fire(let f, _): f
                case .show(let f): f
                case .clear, .answered: nil
                }
            // the wearer's newest, which may come before the reading itself (sent again escalated it is an older one)
            if let decided, alertsHeard.insert(decided.id).inserted, let r = decided.reading { glucose = Int(r.mgdl) }
            alerts.wearerAlert(try payload(event, now: now))
        case .pumpAlarms(let alarms):
            pumpAlarms = alarms
            alerts.pumpAlarms(alarms)
        case .pumpSet(let set):
            pumpSet = set
            alerts.setPumpSet(set)
        case .swiped(let what): swipe(what)
        case .restart: restart()
        }
        return saw(now)
    }

    func settle(now: Date, monotonic: TimeInterval) throws -> [ScenarioSaw] {
        pass(to: now, monotonic)
        for _ in 0..<3 {
            guard let at = wake.at, at <= now else { break }
            alerts.tick()
        }
        let out = saw(now) + check(now, monotonic)
        guard restarts else { return out }
        restart()
        let after = saw(now) + check(now, monotonic)
        return out
            + after.filter {
                switch $0 {
                case .resumed: false
                case .says(let words): !words.hasPrefix("resume ")
                default: true
                }
            }
    }

    /// The app ends and opens again. It gives the alerts what it has in the order it does (`AppModel`): the source that is read,
    /// the log, the pump, the sensor, the last reading (a follow's is the stored one, a source's own answers with it), what
    /// is said of the sensor's end, and the wearer's pump event.
    private func restart() {
        alerts.stop()
        post.opening = true
        open()
        post.opening = false
        // one the person had swiped away is up all the same, and stays off the screen
        for case let f? in (store.state?.engine.episodes ?? []).map(\.shown)
        where alerts.dismissed.contains(f.kind.group) {
            post.saw.append(.resumed(f.kind, id: f.id))
        }
        if started { start() }
        alerts.treatments(treatments)
        if role == .wearer { alerts.setPumpSet(pumpSet) }
        if let sensor { alerts.sensor(sensor) }
        if let reading { alerts.reading(reading, answered: role == .wearer) }
        alerts.sensorEnd(sensorEnd)
        if let pumpAlarms { alerts.pumpAlarms(pumpAlarms) }
    }

    func nextCheck(after now: Date) -> Date? { wake.at }

    /// Time passes, and the clock may have been changed: put ahead, what is over by it is over.
    private func pass(to now: Date, _ monotonic: TimeInterval) {
        clock.advance(by: monotonic - (self.monotonic ?? monotonic))
        self.monotonic = monotonic
        post.time = monotonic
        let jump = now.timeIntervalSince(clock.now)
        guard abs(jump) > 0.001 else { return }
        clock.set(forward: jump)
        guard jump > 0 else {
            glucoseAt.addTimeInterval(jump)
            return
        }
        muted = muted.mapValues { $0 - jump }
        allMuted = allMuted.map { $0 - jump }
    }

    private func payload(_ event: EscalationWatch.Event, now: Date) throws -> AlertPayload {
        func json(_ f: AlertFiring, _ state: String, esc: Int? = nil) -> String {
            var o =
                #"{"v":\#(Wire.version),"type":"alert","k":"\#(f.kind.rawValue)","state":"\#(state)","id":"\#(f.id)","#
                + #""at":\#(Int(f.at.timeIntervalSince1970)),"th":\#(f.threshold),"n":\#(f.n),"tr":\#(f.treated)"#
            if let r = f.reading {
                o += #","t":\#(Int(r.at.timeIntervalSince1970)),"sgv":\#(Int(r.mgdl))"#
                if let rate = r.rate { o += #","r":\#(rate)"# }
            }
            if let esc { o += #","esc":\#(esc)"# }
            return o + "}"
        }
        let sent =
            switch event {
            case .fire(let f, let esc): json(f, "fire", esc: esc)
            case .show(let f): json(f, "show")
            case .clear(let f): json(f, "clear")
            case .answered(let kind, let id):
                json(
                    AlertFiring(id: id, kind: kind, at: now, reading: nil, threshold: 0, n: 1, treated: 0), "answered")
            }
        return try AlertPayload.decode(sent)
    }

    // MARK: the person

    /// The person uses the button `action` where a notification about `side` offers it, else what the panel has (`other`).
    private func answer(_ side: AlertSide, _ action: String, typed: String? = nil, else other: AlertAction) {
        let ids = [
            AlertNotificationIDs.notificationID(side.mainKind.group), AlertNotificationIDs.mutedNotificationID(side),
        ]
        let on = ids.first { id in
            guard let c = shade.items[id], c.userInfo[Notifier.sideKey] as? String == side.rawValue
            else { return false }
            return buttons[c.categoryIdentifier]?.contains(action) == true
        }
        guard let on, let content = shade.items[on] else { return alerts.perform(other) }
        shade.removeDelivered(ids: [on])  // macOS takes a notification away once one of its buttons is used
        answers.take(
            action, side: side.rawValue, typed: typed, firing: content.userInfo[Notifier.firingKey] as? String)
    }

    private func swipe(_ what: ScenarioSwipe) {
        let (id, key) =
            switch what {
            case .alert(let kind): (AlertNotificationIDs.notificationID(kind.group), Notifier.sideKey)
            case .pump(let kind): (AlertNotificationIDs.pumpNotificationID(kind), Notifier.pumpKey)
            case .sensorEnded: (AlertNotificationIDs.sensorEndedID, Notifier.sensorEndedKey)
            case .setCheck: (AlertNotificationIDs.highCheckID, Notifier.highCheckKey)
            }
        guard let content = shade.items[id] else { return post.wrong("nothing to swipe away: \(id)") }
        shade.removeDelivered(ids: [id])
        answers.take(
            UNNotificationDismissActionIdentifier, side: content.userInfo[key] as? String, typed: nil,
            firing: content.userInfo[Notifier.firingKey] as? String)
    }

    // MARK: what is seen

    private func saw(_ now: Date) -> [ScenarioSaw] {
        let quiet = alerts.ringSettings.at(now, in: zone)
        let out = post.saw.map { s -> ScenarioSaw in
            // shown without sound: a ring her Alert sources quiet, or the episode's alert there again
            guard case .shown(let kind, let id, let treated) = s, quiet.ring(kind) == .silent,
                let e = store.state?.engine.episodes.first(where: { $0.shown?.id == id }), e.firedAt == e.shown?.at
            else { return s }
            return .rang(kind, id: id, treated: treated, escalated: false, how: .silent)
        }
        post.saw = []
        for case .back(let side) in out {
            muted[side] = nil
            relaxed.remove(side)
        }
        return out
    }

    /// What holds at every moment, whatever the timeline.
    private func check(_ now: Date, _ monotonic: TimeInterval) -> [ScenarioSaw] {
        var wrong: [String] = []
        for (group, f) in post.up {
            let dismissed = alerts.dismissed.contains(group)
            guard let content = shade.items[AlertNotificationIDs.notificationID(group)] else {
                if !dismissed { wrong.append("\(f.kind.rawValue) is up and not on screen") }
                continue
            }
            if dismissed { wrong.append("\(f.kind.rawValue) was swiped away and is on screen") }
            // SPEC §1 "Showing an alert": the value now, 10 s after a ring at the latest
            let rang = post.rangAt[group].map { monotonic - $0 }
            let late = rang.map { (0..<AlertLiveValue.afterRing).contains($0) } ?? false
            // no data keeps the last value from when it rang (a mirroring device's own isn't run)
            guard let glucose, group == .noData ? rang == 0 && role != .mirroring : !late else { continue }
            let value =
                GlucoseRange.isLo(glucose) ? "LO" : GlucoseRange.isHi(glucose) ? "HI" : "\(glucose) mg/dL"
            let named = group == .noData ? content.body.contains("· \(value)") : content.body.hasPrefix(value)
            if !named { wrong.append("\(content.title) names \(content.body), the glucose is \(value)") }
        }
        for side in AlertSide.allCases {
            let left = muted[side].map { $0 - monotonic } ?? 0
            let line = alerts.ui.quiets.first { $0.side == side }
            var said: Date?
            if case .sideMuted(let until)? = line?.quiet { said = until }
            // a treatment that quiets for longer is what the line names (#181)
            var treated = false
            if case .treatment? = line?.quiet { treated = true }
            let note = shade.items[AlertNotificationIDs.mutedNotificationID(side)]
            if left > 0 {
                let until = now.addingTimeInterval(left)
                if !treated, abs((said ?? .distantPast).timeIntervalSince(until)) > 1 {
                    wrong.append("\(side.rawValue) is muted, the panel says \(said.map { "until \($0)" } ?? "nothing")")
                }
                let body = text.mutedBody(until: SukraraCore.Clock.time(until))
                if note?.body != body {
                    wrong.append("\(side.rawValue) is muted: \(body), its note says \(note?.body ?? "nothing")")
                }
            } else {
                if said != nil { wrong.append("\(side.rawValue) isn't muted, the panel says it is") }
                if note != nil { wrong.append("\(side.rawValue) isn't muted, its note is there") }
            }
            if ((line?.relaxMin ?? 0) > 0) != relaxed.contains(side) {
                wrong.append("the panel is wrong about Remind Less of \(side.rawValue)")
            }
        }
        let all = allMuted.map { $0 - monotonic } ?? 0
        let saysAll = alerts.ui.muteAllUntil.map { $0 >= muteAllForever ? .infinity : $0.timeIntervalSince(now) } ?? 0
        if all > 0 || saysAll > 0, all != saysAll, abs(all - saysAll) > 1 {
            wrong.append("Mute all has \(all) s left, the panel says \(saysAll)")
        }
        return wrong.map { .wrong($0) }
    }

    /// The controller's way to the real notifier, noting what comes out of it.
    private final class Post: AlertNotifying {
        var real: Notifier!
        var shade: NotificationShade!
        /// Now, on the clock that never jumps.
        var time: TimeInterval = 0
        var saw: [ScenarioSaw] = []
        /// Sukrara is opening: what was up is shown again.
        var opening = false
        /// The alerts are the wearer's.
        var mirrors = false
        /// The alert last posted per group, until it is taken away.
        private(set) var up: [AlertGroup: AlertFiring] = [:]
        private(set) var rangAt: [AlertGroup: TimeInterval] = [:]
        private var known: Set<String> = []

        func wrong(_ what: String) { saw.append(.wrong(what)) }

        func post(_ f: AlertFiring, sound: Bool, category: String, escalated: Bool) {
            real.post(f, sound: sound, category: category, escalated: escalated)
            let group = f.kind.group
            guard let content = shade.items[AlertNotificationIDs.notificationID(group)] else {
                return wrong("\(f.kind.rawValue) wasn't posted")
            }
            let title = AlertText(language: .en).title(f, escalated: escalated)
            if content.title != title { wrong("\(title) says \(content.title)") }
            let rings = content.interruptionLevel != .passive
            if rings != sound || rings != (content.sound != nil) { wrong("\(title): rang \(rings), decided \(sound)") }
            let was = up[group]
            up[group] = f
            defer { known.insert(f.id) }
            if rings {
                rangAt[group] = time
                saw.append(
                    .rang(
                        f.kind, id: f.id, treated: f.treated, escalated: escalated,
                        how: content.interruptionLevel == .timeSensitive ? .alarm : .notification))
            } else if opening || (was == nil && known.contains(f.id)) {
                // after a start, or once a glucose confirmed what the start had taken away
                saw.append(.resumed(f.kind, id: f.id))
            } else if !known.contains(f.id), !(mirrors && was?.kind == f.kind) {
                // (what is up takes the glucose of now, or looks late, as the wearer's newest: maybe a repeat that was skipped here)
                saw.append(.shown(f.kind, id: f.id, treated: f.treated))
            }
        }

        func clear(_ group: AlertGroup) {
            real.clear(group)
            guard let f = up.removeValue(forKey: group) else { return }
            saw.append(.gone(f.kind, id: f.id))
        }

        func postMuted(_ side: AlertSide, until: Date, category: String) {
            real.postMuted(side, until: until, category: category)
        }
        func removeMuted(_ side: AlertSide) { real.removeMuted(side) }
        func postTest(_ kind: AlertKind) { real.postTest(kind) }
        func monitoringStopped(_ reason: String?) { real.monitoringStopped(reason) }

        func log(_ line: String) {
            real.log(line)
            if let side = AlertSide.allCases.first(where: { AlertLog.back($0) == line }) { saw.append(.back(side)) }
            if let kind = AlertKind.allCases.first(where: { AlertLog.answered($0) == line }) {
                saw.append(.answered(kind))
            }
        }

        func postPump(_ kind: PumpAlertKind, cause: PumpAlarm, sound: Bool) {
            real.postPump(kind, cause: cause, sound: sound)
            let words = shade.items[AlertNotificationIDs.pumpNotificationID(kind)]?.title ?? "nothing"
            saw.append(sound ? .says(words) : opening ? .says("resume \(kind.rawValue)") : .pumpShown(words))
        }
        func clearPump(_ kind: PumpAlertKind) {
            real.clearPump(kind)
            saw.append(.says("clear \(kind.rawValue)"))
        }

        func postHighCheck(sound: Bool) {
            real.postHighCheck(sound: sound)
            saw.append(opening ? .says("resume set_check") : .asked(quiet: !sound))
        }
        func clearHighCheck() {
            real.clearHighCheck()
            saw.append(.says("clear set_check"))
        }

        func postSensorEnded(sure: Bool, sound: Bool) {
            real.postSensorEnded(sure: sure, sound: sound)
            let content = shade.items[AlertNotificationIDs.sensorEndedID]
            let rings = content.map { $0.interruptionLevel != .passive } ?? false
            saw.append(.says(rings ? "Sensor ended" : "resume sensor_ended"))
        }
        func clearSensorEnded() {
            real.clearSensorEnded()
            saw.append(.says("clear sensor_ended"))
        }
    }
}

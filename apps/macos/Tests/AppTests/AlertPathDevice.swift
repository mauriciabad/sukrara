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
    /// As on an iPhone: what rings if nothing new comes is given to the system ahead.
    private let plansAhead: Bool
    /// Who hears the lines of an iPhone's *Last 24 Hours*; nil = nobody, as on a Mac.
    private let onNote: ((AlertNote) -> Void)?
    /// Where this device is.
    private var zone = AlertPathDevice.utc
    private let clock: FakeClock
    private var monotonic: TimeInterval?
    private let store = MemoryAlertStore()
    private let wake = RecordingWake()
    private let shade = NotificationShade()
    private let post = AlertPost()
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
    /// Its process ended without a word.
    private var closed = false
    /// The last moment it heard anything, by its clock and by the one that never jumps.
    private var heard: (now: Date, monotonic: TimeInterval)?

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

    init(
        _ role: ScenarioRole, _ settings: AlertSettings, at now: Date, restarts: Bool = false, plansAhead: Bool = false,
        onNote: ((AlertNote) -> Void)? = nil
    ) {
        self.role = role
        self.restarts = restarts
        (self.plansAhead, self.onNote) = (plansAhead, onNote)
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
        ) { [weak self] in self?.alerts?.ringSettings(at: $0) ?? settings }
        alerts = AlertController(
            settings: settings, clock: clock, store: store, notifier: post, wake: wake, zone: zone,
            wearersOwn: role == .wearer)
        if plansAhead { alerts.plansAhead = true }
        if let onNote { alerts.onNote = onNote }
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

    /// All that the alerts leave behind: what is kept on the disk, when they look again, what is on screen.
    struct Left: Equatable {
        var kept: AlertState?
        var wake: Date?
        var screen: [String: String]
    }
    var left: Left {
        Left(
            kept: store.state, wake: wake.at,
            screen: shade.items.mapValues {
                "\($0.title) | \($0.body) | \($0.categoryIdentifier) | \($0.interruptionLevel.rawValue) | \($0.sound != nil)"
            })
    }
    /// Told of each plan the system is given.
    func onPlan(_ hear: @escaping ([RingAhead]) -> Void) { post.planned = hear }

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
        // no Mac reads a sensor; the alerts it shares with the iPhone hear it all the same
        case .sensorScanned: alerts.sourceStartsAnew()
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
            alerts.wearerAlert(try event.payload(now: now))
        case .pumpAlarms(let alarms):
            pumpAlarms = alarms
            alerts.pumpAlarms(alarms)
        case .pumpSet(let set):
            pumpSet = set
            alerts.setPumpSet(set)
        case .swiped(let what): swipe(what)
        case .closed: closed = true
        case .restart: restart()
        }
        if !closed { heard = (now, monotonic) }
        return saw(now)
    }

    func settle(now: Date, monotonic: TimeInterval) throws -> [ScenarioSaw] {
        pass(to: now, monotonic)
        for _ in 0..<3 {
            guard let at = wake.at, at <= now else { break }
            alerts.tick()
        }
        let out = saw(now) + check(now, monotonic)
        heard = (now, monotonic)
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
        if !closed { alerts.stop() }
        closed = false
        // the clock was set back meanwhile: nobody knows how long it was closed, so for the rules no time has passed (SPEC §1 "The clock")
        if let heard, let monotonic, heard.now.timeIntervalSince(clock.now) > 60 {
            muted = muted.mapValues { $0 + monotonic - heard.monotonic }
            allMuted = allMuted.map { $0 + monotonic - heard.monotonic }
        }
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
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CryptoKit
import Foundation
import SukraraAlerts
import SukraraCore
@preconcurrency import UserNotifications

/// What iOS holds of Sukrara's: notifications and the system's alarms (AlarmKit). Tests put a made-up iPhone here.
///
/// *Waits*: the main thread stands still until iOS has answered, however long that takes (seen in the frameworks of iOS 27). Only
/// AlarmKit's do; none of these may come before an alert. Of the notifications nothing waits (`Seats`).
protocol SystemRings: AnyObject {
    var timeSensitiveAllowed: Bool { get }
    /// Hands all of them over, in their order, before it first waits. What iOS says of each comes together: nil = it took it. Once it has
    /// taken all of them those of `old` go, waiting or shown, also when Sukrara gets no turn any more.
    func add(_ requests: [UNNotificationRequest], inPlaceOf old: [String]) async -> [(any Error)?]
    /// The app ends as soon as this comes back: once iOS has it, or didn't answer in time.
    func addAtTheEnd(_ request: UNNotificationRequest)
    /// The notifications still to come.
    func waiting() async -> [UNNotificationRequest]
    /// What was given to come goes, whether it still waits or is shown by now.
    func takeAway(_ ids: [String])
    /// What is shown goes.
    func removeDelivered(_ ids: [String])

    /// Waits.
    var alarmsAllowed: Bool { get }
    /// Sukrara's alarms, to come or ringing now (true); nil = iOS doesn't say. Waits.
    func alarms() -> [UUID: Bool]?
    func setAlarm(_ alarm: AlarmToSet) async throws
    /// Ringing or to come: it goes. Waits.
    func endAlarm(_ id: UUID)
}

extension SystemRings {
    /// nil = it took it.
    func add(_ request: UNNotificationRequest) async -> (any Error)? { await add([request], inPlaceOf: [])[0] }
}

/// One of the system's alarms: it goes through silent mode and a Focus, and rings until it is stopped.
nonisolated struct AlarmToSet: Equatable, Sendable {
    var id: UUID
    var at: Date
    var title: String
    /// A sound file's name; nil = the system's own.
    var sound: String?
}

/// The iPhone's end of the Mac's `Notifier`: what it posts rings here as the alert's settings say, by a notification or
/// (*Ring Like an Alarm*) by the system's alarm with the notification beside it, silent; and what rings if nothing new comes
/// waits in iOS (`plan`).
///
/// - What rings now, what rings after it and what no longer holds: iOS is told all of it in the very turn in which the rules decide
///   it. Away from the screen iOS gives an app little of the processor: on a busy iPhone each further turn of the main thread can take
///   seconds, and the time in the background ends. So nothing here waits for what was asked before. iOS gets everything in the order
///   of the rules, and by when an answer is heard something newer may stand in the place of what it is about: then it changes nothing
///   (`rings`, `gone`, the book).
/// - Nothing that keeps the main thread waiting for iOS comes before an alert. What is over goes once everything that rings is
///   with iOS, in the same turn (`goes`); and what iOS has of the alarms is known from the last time it said it (`isAllowed`,
///   `there`).
/// - Later turns only mend: what iOS refused, and what it lost of an older plan.
/// - A ring that was planned is known by its id: when the rules catch up with it, iOS has sounded it already, so it isn't
///   sounded again. iOS is asked: one still waiting there (the clock was changed) rings now.
/// - One alarm at a time: a new one takes the place of the one ringing, unless that one is of a worse alert; then its
///   notification sounds.
/// - No permission for alarms, or iOS refuses one: the notification sounds, Time Sensitive where that is allowed.
/// - iOS may not answer at all: nothing waits for it longer than `patience`.
final class PhoneCenter: NotificationPosting {
    /// AlarmKit refuses a time that is past when it gets there.
    static let lead: TimeInterval = 2
    /// The second time, when the first wasn't taken: the app in the background, or iOS, can be slow (3 seconds and more
    /// were seen on a busy Mac's simulator).
    static let longLead: TimeInterval = 10
    /// Planned alarms are this far apart: one nobody stopped still rings, a second on top of it says nothing new. The
    /// rings between them are notifications with sound.
    static let alarmsApart: TimeInterval = 15 * 60
    /// A planned ring nobody wants any more goes before anything else when it is this near.
    static let aboutToRing: TimeInterval = 10
    /// A notification that sounded this recently isn't touched: taking it away would cut its sound.
    static let sounding: TimeInterval = 30

    /// How long iOS may take to answer before the next thing is asked.
    static let patience: TimeInterval = 3

    private let system: any SystemRings
    private let clock: any TimeSource
    private let patience: TimeInterval
    private let store: any BookStoring
    /// Holds the app awake while something is on its way to iOS.
    var hold: (() -> () -> Void)?
    /// What isn't done yet, by its number.
    private var works: [Int: Task<Void, Never>] = [:]
    private var count = 0
    /// The rules' newest plan; nil = none in this run.
    private var notes: [PlannedNote]?
    private var newestPlan = 0
    /// The number of each place's newest ring. An older one, or one whose alert went, does nothing more.
    private var rings: [String: Int] = [:]
    /// The number of what was last posted there, with a sound or without.
    private var posts: [String: Int] = [:]
    /// The places whose alert went: a notification still on its way there goes too.
    private var gone: Set<String> = []
    /// The alarms iOS hasn't answered for yet.
    private var asked: Set<UUID> = []
    /// The planned rings that are to ring by an alarm, by the newest plan. One that iOS didn't take in time (`Planned.alarm` is false
    /// then) may still come.
    private var byAlarm: Set<String> = []
    /// Whether Sukrara may have alarms and which there are, as iOS said it last: asked at the first need, and anew after each plan
    /// (`check`).
    private lazy var isAllowed = system.alarmsAllowed
    private lazy var there: Set<UUID> = isAllowed ? Set((system.alarms() ?? [:]).keys) : []
    /// An alert that rings by what iOS said last of the alarms (`makeSureItRings`): without a sound beside `alarm`, which iOS hasn't
    /// taken yet; nil = by its notification alone, for they were forbidden. `ring`: its number (`rings`).
    private var unsure: (request: UNNotificationRequest, alarm: UUID?, ring: Int?)?
    /// Whether the newest plan was made with alarms.
    private var isPlannedByAlarm = false
    /// What is over and hasn't been taken back yet (`goes`).
    private var over = Over()
    private var isOverDue = false
    /// The planned notifications that go as soon as iOS has the new ones.
    private var leaving: Set<String> = []
    private var book: Book
    private var saved: Book

    /// What iOS doesn't tell, kept on the disk: Sukrara may be started again in between.
    struct Book: Codable, Equatable {
        /// When each planned ring is due, by its notification's id; true = by an alarm.
        var planned: [String: Planned] = [:]
        /// The alarm that was rung last and hasn't been ended by Sukrara.
        var alarm: Rung?

        struct Planned: Codable, Equatable {
            var at: Date
            var place: String
            var kind: String
            /// What it says and how it sounds: another one is planned again.
            var look: String
            /// The alarm's own title and sound.
            var sounds: [String]
            var alarm: Bool
        }
        struct Rung: Codable, Equatable {
            var id: UUID
            var place: String
            var kind: String
            var at: Date
        }
    }

    private struct Over: Equatable {
        var waiting: [String] = []
        var alarms: [UUID] = []
        var shown: [String] = []
    }

    init(
        system: any SystemRings, clock: any TimeSource, store: any BookStoring, patience: TimeInterval = patience
    ) {
        self.patience = patience
        self.system = system
        self.clock = clock
        self.store = store
        book = store.load() ?? Book()
        saved = book
    }

    var timeSensitiveAllowed: Bool { system.timeSensitiveAllowed }

    /// When everything asked so far is done.
    func settled() async {
        while let work = works.first?.value { await work.value }
    }

    /// Begins in this turn: when it returns, `work` has done all that comes before its first wait.
    private func begin(_ work: @escaping () async -> Void) {
        let release = hold?()
        count += 1
        let mine = count
        var isDone = false
        let task = Task.immediate { [self] in
            await work()
            isDone = true
            works[mine] = nil
            release?()
        }
        if !isDone { works[mine] = task }
    }

    // MARK: asking iOS, which may not answer

    /// iOS didn't answer in time. It may still do what it was asked.
    struct NoAnswer: Error {}

    private func hand(_ requests: [UNNotificationRequest], inPlaceOf old: [String] = []) async -> [(any Error)?] {
        let requests = requests.map(QuickLog.withField)
        let answers = await atMost(patience) { [system] in await system.add(requests, inPlaceOf: old) }
        guard var answers else {
            AppLog.alerts.error("notification: no answer from iOS")
            return requests.map { _ in NoAnswer() }
        }
        // what an alert carries for the watch is never why it doesn't ring: once more without it
        let plain = requests.indices.compactMap { i in
            answers[i] == nil || answers[i] is NoAnswer ? nil : requests[i].withoutWrist.map { (i, $0) }
        }
        if !plain.isEmpty {
            for (i, answer) in zip(plain.map(\.0), await hand(plain.map(\.1), inPlaceOf: old)) { answers[i] = answer }
        }
        return answers
    }

    private func waiting() async -> [UNNotificationRequest]? {
        await atMost(patience) { [system] in await system.waiting() }
    }

    /// `ended`: Sukrara ended it before iOS had taken it.
    private enum Taken { case taken, refused, noAnswer, ended }

    /// `isWanted`: whether it still is when iOS answers; else it is ended then, for iOS knew nothing of it before.
    /// `heard` runs in the very turn in which the answer comes. One that comes after `patience` still counts: the alarm is there, or
    /// goes if nobody wants it any more.
    private func set(_ alarm: AlarmToSet, isWanted: @escaping () -> Bool, heard: @escaping (Taken) -> Void) {
        asked.insert(alarm.id)
        atMost(patience) { [self] in
            var isTaken = true
            do { try await system.setAlarm(alarm) } catch { isTaken = false }
            guard isWanted() else {
                end(alarm.id)
                return Taken.ended
            }
            if isTaken { there.insert(alarm.id) }
            return isTaken ? .taken : .refused
        } heard: { [self] (answer: Taken?) in
            asked.remove(alarm.id)
            if let answer { return heard(answer) }
            AppLog.alerts.error("alarm: no answer from iOS")
            guard isWanted() else {
                end(alarm.id)
                return heard(.ended)
            }
            heard(.noAnswer)
        }
    }

    private func set(_ alarm: AlarmToSet, isWanted: @escaping () -> Bool) async -> Taken {
        await withCheckedContinuation { answer in set(alarm, isWanted: isWanted) { answer.resume(returning: $0) } }
    }

    // MARK: what is over

    /// It goes, but not before what rings in this turn is with iOS: iOS keeps the main thread waiting until it has taken each of these
    /// back. The plan of the same turn takes them away last (`handOver`), else the next turn does.
    private func goes(waiting: [String] = [], alarms: [UUID] = [], shown: [String] = []) {
        over.waiting += waiting
        over.alarms += alarms.filter { !over.alarms.contains($0) }
        over.shown += shown
        guard !isOverDue, over != Over() else { return }
        isOverDue = true
        begin { [self] in
            await Task.yield()
            isOverDue = false
            takeBack()
            save()
        }
    }

    private func takeBack() {
        let now = over
        over = Over()
        // one planned anew since has taken the place of the older one in iOS
        let isPlanned = { [book] (id: String) in book.planned[id] != nil }
        let waiting = now.waiting.filter { !isPlanned($0) }
        let shown = now.shown.filter { !isPlanned($0) }
        let notes = waiting + shown.filter { !waiting.contains($0) }
        if !notes.isEmpty { system.takeAway(notes) }
        if !now.alarms.isEmpty {
            let wanted = Set(byAlarm.map(Self.alarmID))
            // a plan has dozens of rings, few of them alarms: one question tells which there are, and each end is a wait of its own
            let has = now.alarms.count > 1 ? system.alarms().map { Set($0.keys) } : nil
            if let has { there.subtract(now.alarms.filter { !has.contains($0) }) }
            for id in now.alarms where !wanted.contains(id) && has?.contains(id) != false { end(id) }
        }
    }

    private func end(_ alarm: UUID) {
        there.remove(alarm)
        system.endAlarm(alarm)
    }

    /// iOS may have an alarm for it, also when it didn't say so in time.
    private func mayRingByAlarm(_ p: Book.Planned) -> Bool { p.alarm || isAllowed && !p.kind.isEmpty }

    // MARK: now

    func add(_ request: UNNotificationRequest, done: @escaping @MainActor ((any Error)?) -> Void) {
        begin { [self] in done(await post(request)) }
    }

    func removeDelivered(ids: [String]) {
        // a very low may be about to take the place of a low: it waits neither for what goes nor for the disk
        for id in ids { clear(id) }
        system.removeDelivered(ids)
    }

    private func post(_ request: UNNotificationRequest) async -> (any Error)? {
        let content = request.content
        let place = request.identifier
        posts[place, default: 0] += 1
        let post = posts[place]
        // the same alert's value, or shown again
        guard content.interruptionLevel != .passive else { return await show(request) }
        rings[place, default: 0] += 1
        let mine = rings[place]
        guard let (id, planned) = twin(of: content, place) else { return await ring(request) }
        let alarmBefore = book.alarm
        if planned.alarm {
            // it rings by all that is known, and an answer of the person ends it. A worse alert may be about to take its place: that one
            // doesn't wait for the question
            book.alarm = .init(id: Self.alarmID(id), place: place, kind: planned.kind, at: planned.at)
            // the same alert's one before may still ring: nobody stopped it, and the book knows only one
            if let alarmBefore, alarmBefore.place == place, alarmBefore.id != Self.alarmID(id) {
                goes(alarms: [alarmBefore.id])
            }
            await Task.yield()
            guard rings[place] == mine else { return nil }
        }
        let hasRung: Bool
        if planned.alarm, let alarms = system.alarms() {
            hasRung = alarms[Self.alarmID(id)] != false
        } else {
            // no answer: better twice than not at all
            hasRung = await waiting().map { !$0.contains { $0.identifier == id } } ?? false
            // a newer one has rung in its place meanwhile, or its alert went
            guard rings[place] == mine else { return nil }
        }
        guard hasRung else {
            // still waiting there: its time didn't come by iOS's clock. Or it comes in this very moment: it doesn't stay beside this one
            let mayBeAlarm = mayRingByAlarm(planned)
            if book.alarm?.id == Self.alarmID(id) { book.alarm = alarmBefore?.place == place ? nil : alarmBefore }
            book.planned[id] = nil
            byAlarm.remove(id)
            let rung = Task.immediate { [self] in await ring(request) }
            goes(waiting: [id], alarms: mayBeAlarm ? [Self.alarmID(id)] : [], shown: [id])
            makeSureItRings()
            takeBack()
            return await rung.value
        }
        // what came meanwhile shows it already, with newer words
        guard posts[place] == post else { return nil }
        // it is on the screen with its sound still going
        if clock.now.timeIntervalSince(planned.at) < Self.sounding {
            system.removeDelivered([place])
            save()
            return nil
        }
        return await show(Self.silent(request))
    }

    /// In the place of what iOS showed for the same alert up to now.
    private func show(_ request: UNNotificationRequest) async -> (any Error)? {
        let place = request.identifier
        let now = clock.now
        gone.remove(place)
        let error = await hand([request])[0]
        if gone.contains(place) {
            system.removeDelivered([place])
        } else if error == nil {
            takeAwayShown(place, until: now)
        }
        save()
        return error
    }

    private func ring(_ request: UNNotificationRequest) async -> (any Error)? {
        switch alarmToRing(request, in: Self.lead) {
        case .none: return await show(request)
        case .rings: return await show(Self.quietBeside(request))
        case .new(let alarm): return await ring(request, by: alarm)
        }
    }

    private func ring(_ request: UNNotificationRequest, by alarm: AlarmToSet) async -> (any Error)? {
        var isRefused = false
        let louder = Task.immediate { [self] in
            await withCheckedContinuation { (next: CheckedContinuation<Task<(any Error)?, Never>?, Never>) in
                set(alarm, isWanted: isRinging(alarm)) { [self] answer in
                    isRefused = answer == .refused || answer == .noAnswer
                    next.resume(returning: isRefused ? Task.immediate { await ringLouder(request) } : nil)
                }
            }
        }
        if !isRefused { unsure = (request, alarm.id, rings[request.identifier]) }
        // its value and its answers beside it, in this same turn too
        let error = isRefused ? nil : await show(Self.quietBeside(request))
        guard let louder = await louder.value else { return error }
        return await louder.value
    }

    /// iOS didn't take the alarm: the notification sounds. Silent mode mutes that, so the alarm is asked for once more.
    private func ringLouder(_ request: UNNotificationRequest) async -> (any Error)? {
        let shown = Task.immediate { [self] in await show(request) }
        let again = alarmToRing(request, in: Self.longLead)
        unsure = nil
        if case .new(let alarm) = again, await set(alarm, isWanted: isRinging(alarm)) == .refused {
            book.alarm = nil
            // the next ring may be an alarm, now that none rings
            handOver()
        }
        return await shown.value
    }

    /// Whether the person has forbidden or allowed alarms since the last plan can be asked now that everything is with iOS; a turn later it
    /// may be too late, for Sukrara may get none. Forbidden: iOS will refuse the alarm, so the notification sounds. Allowed: silent mode
    /// mutes the notification, so the alarm rings too.
    private func makeSureItRings() {
        guard let (request, alarm, ring) = unsure else { return }
        unsure = nil
        let place = request.identifier
        guard rings[place] == ring, !gone.contains(place) else { return }
        if let alarm {
            guard asked.contains(alarm), book.alarm?.id == alarm, !system.alarmsAllowed else { return }
            isAllowed = false
            there = []
            // iOS's answer changes nothing any more
            book.alarm = nil
            begin { [self] in _ = await show(request) }
        } else if system.alarmsAllowed {
            isAllowed = true
            if let now = system.alarms() { there = Set(now.keys) }
            guard case .new(let alarm) = alarmToRing(request, in: Self.lead) else { return }
            // the notification stays as it is, with its sound: iOS may refuse the alarm, and Sukrara get no turn to hear of it
            begin { [self] in
                let answer = await set(alarm, isWanted: isRinging(alarm))
                guard answer == .refused || answer == .noAnswer, book.alarm?.id == alarm.id else { return save() }
                book.alarm = nil
                handOver()
            }
        }
    }

    /// Whether `alarm` is still the one that is to ring now.
    private func isRinging(_ alarm: AlarmToSet) -> () -> Bool { { [self] in book.alarm?.id == alarm.id } }

    private enum Alarm { case none, rings, new(AlarmToSet) }

    /// The system's alarm that rings for `request` in `lead` seconds, if the alert rings like one here. From now on it is the one that
    /// rings: any other ends.
    private func alarmToRing(_ request: UNNotificationRequest, in lead: TimeInterval) -> Alarm {
        let content = request.content
        let place = request.identifier
        // the notifier's plain words, because iOS took no notification for this alert (they aren't allowed): its alarm
        // rings all the same
        if content.userInfo[Notifier.firingKey] == nil, let alarm = book.alarm, alarm.place == place, isThere(alarm.id)
        {
            return .rings
        }
        // without a sound of its own it can't ring like one: an alarm always sounds
        guard let kind = content.userInfo[Notifier.alarmKey] as? String, content.sound != nil else {
            // the same alert, by a rule that no longer rings like an alarm
            if book.alarm?.place == place { endAlarm() }
            return .none
        }
        guard isAllowed else {
            // of two in one turn the worse one, as it is with alarms
            if case (let other, nil, let ring)? = unsure, other.identifier != place, rings[other.identifier] == ring,
                !gone.contains(other.identifier), let worse = other.content.userInfo[Notifier.alarmKey] as? String,
                Self.rank(worse) < Self.rank(kind)
            {
                return .none
            }
            unsure = (request, nil, rings[place])
            return .none
        }
        if let now = book.alarm, now.place != place, isThere(now.id), Self.rank(now.kind) < Self.rank(kind) {
            return .none
        }
        endAlarm()
        let alarm = AlarmToSet(
            id: UUID(), at: clock.now.addingTimeInterval(lead), title: Self.alarmTitle(content),
            sound: content.userInfo[Notifier.soundKey] as? String)
        // without an answer it may still come: then it ends with its alert
        book.alarm = .init(id: alarm.id, place: place, kind: kind, at: alarm.at)
        return .new(alarm)
    }

    private func endAlarm() {
        if let alarm = book.alarm { goes(alarms: [alarm.id]) }
        book.alarm = nil
    }

    /// It rings, is to ring, or is on its way to iOS.
    private func isThere(_ id: UUID) -> Bool { asked.contains(id) || there.contains(id) }

    /// *Stop* or *Open* on the system's alarm `id`, which is silent then. Sukrara hears of it a moment later: another alert's alarm may be
    /// in its place by now, set and not heard yet, and that one is to ring.
    func alarmAnswered(_ id: UUID?, by rules: AlertController) {
        // they first take what iOS rang meanwhile as rung: until then nobody here knows that this alarm rings
        rules.tick()
        guard let alarm = book.alarm, alarm.id == id else { return }
        endRung(alarm.place)
        alarmAnswered(alarm.place)
    }

    /// The person answered the alert in `place`: its alarm ends.
    func alarmAnswered(_ place: String) {
        guard book.alarm?.place == place else { return }
        endAlarm()
        // the next ring may be an alarm again, now that none rings
        handOver()
        save()
    }

    /// The person answered the alert of `side`: its alarm ends. One of the other side has the same place in iOS (a low where a high was)
    /// and may have come while they read or typed: nobody has heard that one, and it rings on.
    /// `onlyIfHeard`: nor does one that hasn't sounded yet.
    func alarmAnswered(of side: AlertSide, onlyIfHeard: Bool = false) {
        let place = AlertNotificationIDs.notificationID(side.mainKind.group)
        guard let alarm = book.alarm, alarm.place == place, AlertKind(rawValue: alarm.kind)?.side == side,
            !onlyIfHeard || alarm.at <= clock.now
        else { return }
        alarmAnswered(place)
    }

    /// More than one alarm of the plan can ring for the alert in `place` by now, for nobody stopped the one before: whoever answers it has
    /// heard them all. Before `alarmAnswered`, which knows the newest.
    func endRung(_ place: String, of side: AlertSide? = nil) {
        let rung = book.planned.filter { _, p in
            p.place == place && p.at <= clock.now && mayRingByAlarm(p)
                && (side == nil || AlertKind(rawValue: p.kind)?.side == side)
        }
        // no plan wants them any more, and what a plan wants isn't taken back
        for id in rung.keys { byAlarm.remove(id) }
        goes(alarms: rung.keys.map(Self.alarmID))
    }

    /// iOS takes a notification away once it is answered, by its place: an alert of the other side that is up there by now is back, without
    /// a sound. One that was swiped away stays away.
    func showAgain(besides side: AlertSide, by rules: AlertController) {
        let group = side.mainKind.group
        guard !rules.dismissed.contains(group), let up = rules.onScreen(group), up.kind.side != side else { return }
        rules.perform(.reshow(up.kind.side))
    }

    /// The person answered the alert of `group` with something that isn't the rules' (*Forget This Sensor*): heard all the same.
    func heard(_ group: AlertGroup, by rules: AlertController) {
        // they first take what iOS rang meanwhile as rung: until then nobody here knows that this alarm rings
        rules.tick()
        endRung(AlertNotificationIDs.notificationID(group))
        alarmAnswered(AlertNotificationIDs.notificationID(group))
    }

    /// The alert in `place` is over: its alarm, and what iOS showed for it.
    private func clear(_ place: String) {
        rings[place, default: 0] += 1
        gone.insert(place)
        if book.alarm?.place == place { endAlarm() }
        takeAwayShown(place, until: clock.now, over: true)
    }

    /// The planned notifications of `place` whose time had come at `time`: another one is in their place, or none.
    private func takeAwayShown(_ place: String, until time: Date, over: Bool = false) {
        let shown = book.planned.filter { $0.value.place == place && $0.value.at <= time }
        guard !shown.isEmpty else { return }
        let alarms = shown.filter { mayRingByAlarm($0.value) }
        for id in shown.keys {
            book.planned[id] = nil
            byAlarm.remove(id)
        }
        if over {
            // iOS may be a moment late with one
            return goes(waiting: Array(shown.keys), alarms: alarms.keys.map(Self.alarmID), shown: Array(shown.keys))
        }
        system.takeAway(Array(shown.keys))
        guard !alarms.isEmpty, let now = system.alarms() else { return }
        // its alarm may still ring: it goes with the alert
        for (id, p) in alarms where now[Self.alarmID(id)] == true {
            book.alarm = .init(id: Self.alarmID(id), place: place, kind: p.kind, at: p.at)
        }
    }

    // MARK: planned

    /// The planned ring that `content` is, if iOS was given it.
    private func twin(of content: UNNotificationContent, _ place: String) -> (String, Book.Planned)? {
        if let firing = content.userInfo[Notifier.firingKey] as? String {
            let id = Notifier.plannedID(firing: firing)
            return book.planned[id].map { (id, $0) }
        }
        // *Sensor ended* has no firing: the newest that was due. An alert's plain words have none either, and are no planned ring
        guard place == AlertNotificationIDs.sensorEndedID else { return nil }
        return book.planned.filter { $0.value.place == place && $0.value.at <= clock.now.addingTimeInterval(1) }
            .max { $0.value.at < $1.value.at }.map { ($0.key, $0.value) }
    }

    func plan(_ notes: [PlannedNote]) {
        self.notes = notes
        handOver()
    }

    /// All of the newest plan that iOS hasn't been given yet, soonest first, and then what no longer holds goes, all in this turn:
    /// Sukrara may be stopped right after it, and then nothing rings that shouldn't and nothing is missing.
    ///
    /// *No data* and *Sensor ended* move on with every reading. The old one goes when iOS says that it has the new one: a ring too many
    /// rather than none. A repeat of a low that is over, muted or another one now never waits for that.
    ///
    /// `isAgain`: by what iOS has just said of the alarms.
    private func handOver(isAgain: Bool = false) {
        guard let notes else { return }
        newestPlan += 1
        let mine = newestPlan
        isPlannedByAlarm = isAllowed
        let now = clock.now
        let wanted = Set(notes.map(\.id))
        let moving = Set(notes.map { Self.place(of: $0.content) }).intersection(Self.movesOn)
        let old = book.planned.filter { $0.value.at > now && !wanted.contains($0.key) && !leaving.contains($0.key) }
        let isNear = { (p: Book.Planned) in p.at < now.addingTimeInterval(Self.aboutToRing) }
        let near = old.filter { isNear($0.value) }
        if !near.isEmpty {
            leave(near)
            takeBack()
        }
        var new: [UNNotificationRequest] = []
        var newAlarms: [PlannedNote] = []
        var lastAlarm = book.alarm.flatMap { isThere($0.id) ? $0.at : nil }
        byAlarm = []
        for note in notes where note.at > now {
            let kind = note.content.sound == nil ? nil : note.content.userInfo[Notifier.alarmKey] as? String
            let far = lastAlarm.map { note.at.timeIntervalSince($0) >= Self.alarmsApart } ?? true
            let isAlarm = kind != nil && isAllowed && far
            let id = Self.alarmID(note.id)
            // the alarm shows no value and no reason: a new one in the notification doesn't touch it
            let sounds = [Self.alarmTitle(note.content), note.content.userInfo[Notifier.soundKey] as? String ?? ""]
            let had = leaving.remove(note.id) == nil ? book.planned[note.id] : nil
            if isAlarm {
                lastAlarm = note.at
                byAlarm.insert(note.id)
                // iOS keeps an alarm that it has: another one takes its place only once it is gone
                if had?.sounds != sounds, there.contains(id) { end(id) }
                // one that iOS took late is there too
                if had?.sounds != sounds || !isThere(id) { newAlarms.append(note) }
            } else if had?.alarm == true || there.contains(id) {
                // its notification sounds: it did beside the alarm too
                goes(alarms: [id])
            }
            let look = Self.look(note.content)
            if had?.look != look || had?.alarm != isAlarm { new.append(request(note, besideAlarm: isAlarm)) }
            book.planned[note.id] = .init(
                at: note.at, place: Self.place(of: note.content), kind: kind ?? "", look: look, sounds: sounds,
                alarm: isAlarm)
        }
        let moved = new.isEmpty ? [:] : old.filter { moving.contains($0.value.place) && !isNear($0.value) }
        leaving.formUnion(moved.keys)
        begin { [self] in
            await give(new, inPlaceOf: moved)
            await check(mine, isAgain: isAgain)
        }
        let movedAlarms = moved.filter { mayRingByAlarm($0.value) }.map(\.key)
        if !newAlarms.isEmpty || !movedAlarms.isEmpty {
            begin { [self] in await setAlarms(newAlarms, inPlaceOf: movedAlarms) }
        }
        leave(old.filter { !isNear($0.value) && moved[$0.key] == nil })
        makeSureItRings()
        takeBack()
        save()
    }

    /// The places of the alerts that say that nothing comes.
    private static let movesOn: Set<String> = [
        AlertNotificationIDs.notificationID(.noData), AlertNotificationIDs.sensorEndedID,
    ]

    /// Planned rings nobody wants any more.
    private func leave(_ old: [String: Book.Planned]) {
        guard !old.isEmpty else { return }
        for id in old.keys {
            book.planned[id] = nil
            byAlarm.remove(id)
        }
        // soonest first
        let alarms = old.filter { mayRingByAlarm($0.value) }.sorted { $0.value.at < $1.value.at }
        goes(waiting: Array(old.keys), alarms: alarms.map { Self.alarmID($0.key) }, shown: Array(old.keys))
    }

    private func give(_ new: [UNNotificationRequest], inPlaceOf moved: [String: Book.Planned]) async {
        guard !new.isEmpty else { return }
        let answers = await hand(new, inPlaceOf: Array(moved.keys))
        for (request, error) in zip(new, answers) where error != nil {
            let id = request.identifier
            if error is NoAnswer {
                // it may be there or not: the next plan gives it again
                book.planned[id]?.look = ""
            } else if book.planned[id]?.alarm == false, !byAlarm.contains(id) {
                // the same. An alarm rings all the same
                book.planned[id] = nil
            }
        }
        let gone = moved.keys.filter { leaving.remove($0) != nil }
        if !answers.contains(where: { $0 is NoAnswer }) {
            // they went when iOS took all; it doesn't take any while notifications aren't allowed
            if answers.contains(where: { $0 != nil }) { system.takeAway(gone) }
            for id in gone { book.planned[id] = nil }
        }
        save()
    }

    private func setAlarms(_ new: [PlannedNote], inPlaceOf moved: [String]) async {
        func ask(_ note: PlannedNote, _ lead: TimeInterval) -> Task<Taken, Never> {
            let alarm = AlarmToSet(
                id: Self.alarmID(note.id), at: max(note.at, clock.now.addingTimeInterval(lead)),
                title: Self.alarmTitle(note.content), sound: note.content.userInfo[Notifier.soundKey] as? String)
            return Task.immediate { [self] in
                await set(alarm) { [self] in byAlarm.contains(note.id) || book.alarm?.id == alarm.id }
            }
        }
        var refused: [(note: PlannedNote, answer: Taken)] = []
        for (note, answer) in new.map({ ($0, ask($0, Self.lead)) }) {
            let answer = await answer.value
            if answer == .refused || answer == .noAnswer { refused.append((note, answer)) }
        }
        // asked for twice, because the first answer was late: iOS keeps the one it has
        if !refused.isEmpty, let now = system.alarms() {
            there.formUnion(now.keys)
            refused.removeAll { now[Self.alarmID($0.note.id)] != nil }
        }
        // iOS has the new ones, or no room for them
        let wanted = Set((notes ?? []).map(\.id))
        for id in moved where !wanted.contains(id) { end(Self.alarmID(id)) }
        // too many of them: there is room now, once. Or its time came first: once more
        var isFull = false
        var sounding: [UNNotificationRequest] = []
        for (note, answer) in refused {
            if answer == .refused, !isFull || note.at < clock.now.addingTimeInterval(Self.longLead) {
                let answer = await ask(note, Self.longLead).value
                if answer == .taken || answer == .ended { continue }
                isFull = true
            }
            guard book.planned[note.id]?.alarm == true, let now = notes?.first(where: { $0.id == note.id }) else {
                continue
            }
            // the notification rings, and the next plan tries again
            book.planned[note.id]?.alarm = false
            if now.at > clock.now { sounding.append(request(now, besideAlarm: false)) }
        }
        if !sounding.isEmpty { _ = await hand(sounding) }
        save()
    }

    /// iOS drops what waits there now and then, and Sukrara may have been stopped before it wrote down what it gave: what is missing is
    /// given again, and what waits under our name and nobody knows goes. What iOS says of the alarms now holds until the next plan.
    private func check(_ mine: Int, isAgain: Bool) async {
        guard mine == newestPlan else { return }
        let answer = await waiting()
        // from here on iOS keeps the main thread waiting: what has come by now goes first
        await Task.yield()
        guard mine == newestPlan, let notes else { return }
        if let waiting = answer.map({ Set($0.map(\.identifier)) }) {
            let wanted = Set(notes.map(\.id))
            let strays = waiting.filter { $0.hasPrefix(Notifier.plannedID) && !wanted.contains($0) }
            let missing = notes.filter { $0.at > clock.now && !waiting.contains($0.id) && book.planned[$0.id] != nil }
            if !missing.isEmpty {
                let requests = missing.map { request($0, besideAlarm: book.planned[$0.id]?.alarm == true) }
                _ = await hand(requests, inPlaceOf: Array(strays))
            } else if !strays.isEmpty {
                system.takeAway(Array(strays))
            }
        }
        guard mine == newestPlan else { return save() }
        let wasThere = book.alarm.map { isThere($0.id) }
        isAllowed = system.alarmsAllowed
        if !isAllowed {
            there = []
        } else if let now = system.alarms() {
            there = Set(now.keys)
        }
        let known = Set(book.planned.keys.map(Self.alarmID) + [book.alarm?.id].compactMap { $0 }).union(asked)
        for id in there where !known.contains(id) { end(id) }
        // the person allowed them or not since the last plan, silenced the one that rang without Sukrara hearing of it, or iOS dropped
        // one to come: once more by what holds now
        let isLost = book.planned.contains { id, p in
            p.alarm && p.at > clock.now.addingTimeInterval(Self.lead) && !isThere(Self.alarmID(id))
        }
        let isSilenced = wasThere == true && book.alarm.map { isThere($0.id) } == false
        if !isAgain, isAllowed != isPlannedByAlarm || isLost || isSilenced { handOver(isAgain: true) }
        save()
    }

    private func request(_ note: PlannedNote, besideAlarm: Bool) -> UNNotificationRequest {
        let request = UNNotificationRequest(
            identifier: note.id, content: note.content,
            trigger: UNTimeIntervalNotificationTrigger(
                timeInterval: max(1, note.at.timeIntervalSince(clock.now)), repeats: false))
        return besideAlarm ? Self.plannedBeside(request) : request
    }

    // MARK: parts

    private func save() {
        guard book != saved else { return }
        saved = book
        store.save(book)
    }

    /// The place on the Lock Screen of the alert `content` is of: the id its notification is posted with.
    static func place(of content: UNNotificationContent) -> String {
        guard let side = (content.userInfo[Notifier.sideKey] as? String).flatMap(AlertSide.init(rawValue:)) else {
            return AlertNotificationIDs.sensorEndedID
        }
        return AlertNotificationIDs.notificationID(side.mainKind.group)
    }

    /// The alarm of a planned ring: always the same for the same ring.
    static func alarmID(_ planned: String) -> UUID {
        let b = Array(Insecure.MD5.hash(data: Data(planned.utf8)))
        return UUID(
            uuid: (b[0], b[1], b[2], b[3], b[4], b[5], b[6], b[7], b[8], b[9], b[10], b[11], b[12], b[13], b[14], b[15])
        )
    }

    private static func alarmTitle(_ c: UNNotificationContent) -> String {
        c.userInfo[Notifier.alarmTitleKey] as? String ?? c.title
    }

    private static func look(_ c: UNNotificationContent) -> String {
        [
            c.title, c.body, c.categoryIdentifier, "\(c.interruptionLevel.rawValue)",
            c.userInfo[Notifier.soundKey] as? String ?? (c.sound == nil ? "none" : "default"),
            c.userInfo[Notifier.alarmKey] as? String ?? "",
        ].joined(separator: "\n")
    }

    /// The worst first: what may not be silenced by what.
    private static func rank(_ kind: String) -> Int {
        let order: [AlertKind] = [
            .veryLow, .low, .extremelyHigh, .noData, .fallingFast, .veryHigh, .high, .risingFast,
        ]
        return order.firstIndex { $0.rawValue == kind } ?? order.count
    }

    /// `request` beside an alarm that sounds: it shows, with its value and its answers.
    private static func quietBeside(_ request: UNNotificationRequest) -> UNNotificationRequest {
        changed(request) {
            $0.sound = nil
            $0.userInfo[besideKey] = true
        }
    }

    /// Beside a planned alarm: it keeps its sound. iOS drops an app's alarms with an update or a permission taken away,
    /// at night too, and the notification is then all that rings.
    private static func plannedBeside(_ request: UNNotificationRequest) -> UNNotificationRequest {
        changed(request) { $0.userInfo[besideKey] = true }
    }

    nonisolated static let besideKey = "besideAlarm"
    /// With Sukrara on the screen the alarm's own *Stop* comes only after a banner has left: beside one there is none.
    nonisolated static func isBesideAlarm(_ content: UNNotificationContent) -> Bool {
        content.userInfo[besideKey] as? Bool == true
    }

    /// `request` once it sounded: it only replaces what the list shows.
    private static func silent(_ request: UNNotificationRequest) -> UNNotificationRequest {
        changed(request) {
            $0.sound = nil
            $0.interruptionLevel = .passive
        }
    }

    private static func changed(
        _ request: UNNotificationRequest, _ change: (UNMutableNotificationContent) -> Void
    ) -> UNNotificationRequest {
        guard let content = request.content.mutableCopy() as? UNMutableNotificationContent else { return request }
        change(content)
        return UNNotificationRequest(identifier: request.identifier, content: content, trigger: request.trigger)
    }
}

/// Where the center's book is kept.
protocol BookStoring {
    func load() -> PhoneCenter.Book?
    func save(_ book: PhoneCenter.Book)
}

/// A small file beside the alerts' state, readable while the iPhone is locked.
struct BookFile: BookStoring {
    let url: URL

    init(paths: SukraraPaths) {
        url = paths.appSupport.appending(path: "rings.json", directoryHint: .notDirectory)
    }

    func load() -> PhoneCenter.Book? {
        (try? Data(contentsOf: url)).flatMap { try? JSONDecoder().decode(PhoneCenter.Book.self, from: $0) }
    }

    func save(_ book: PhoneCenter.Book) {
        guard let data = try? JSONEncoder().encode(book) else { return }
        try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? data.write(to: url, options: .atomic)
    }
}

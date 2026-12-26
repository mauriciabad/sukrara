// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CryptoKit
import Foundation
import SukraraAlerts
import SukraraCore
@preconcurrency import UserNotifications

/// What iOS holds of Sukrara's: notifications and the system's alarms (AlarmKit). Tests put a made-up iPhone here.
protocol SystemRings: AnyObject {
    var timeSensitiveAllowed: Bool { get }
    /// nil = it took it.
    func add(_ request: UNNotificationRequest) async -> (any Error)?
    /// The notifications still to come.
    func waiting() async -> [UNNotificationRequest]
    func removeWaiting(_ ids: [String])
    func removeDelivered(_ ids: [String])

    var alarmsAllowed: Bool { get }
    /// Sukrara's alarms, to come or ringing now (true); nil = iOS doesn't say.
    func alarms() -> [UUID: Bool]?
    func setAlarm(_ alarm: AlarmToSet) async throws
    /// Ringing or to come: it goes.
    func endAlarm(_ id: UUID)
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
/// - Everything is done in the order it was asked, one thing at a time.
/// - What must ring now goes to iOS in the very turn in which the rules decide it, before anything else of Sukrara's runs. Away
///   from the screen iOS gives an app little of the processor: on a busy iPhone each further turn can take seconds, and the time in
///   the background ends. Only what iOS is being asked in that moment comes first: a step of a plan, or whether a ring that was
///   planned has rung.
/// - A ring that was planned is known by its id: when the rules catch up with it, iOS has sounded it already, so it isn't
///   sounded again. iOS is asked: one still waiting there (the clock was changed) rings now.
/// - One alarm at a time: a new one takes the place of the one ringing, unless that one is of a worse alert; then its
///   notification sounds.
/// - No permission for alarms, or iOS refuses one: the notification sounds, Time Sensitive where that is allowed.
/// - iOS may not answer at all: nothing waits for it longer than `patience`, and a newer plan takes over from the one
///   being set.
final class PhoneCenter: NotificationPosting {
    /// AlarmKit refuses a time that is past when it gets there.
    static let lead: TimeInterval = 2
    /// The second time, when the first wasn't taken: the app in the background, or iOS, can be slow (3 seconds and more
    /// were seen on a busy Mac's simulator).
    static let longLead: TimeInterval = 10
    /// Planned alarms are this far apart: one nobody stopped still rings, a second on top of it says nothing new. The
    /// rings between them are notifications with sound.
    static let alarmsApart: TimeInterval = 15 * 60
    /// A planned ring nobody wants any more goes first when it is this near.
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
    private var last: Task<Void, Never>?
    private var planning: Task<Void, Never>?
    private var newestPlan = 0
    private var book: Book

    /// What iOS doesn't tell, kept on the disk: Sukrara may be started again in between.
    nonisolated struct Book: Codable, Equatable {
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

    init(
        system: any SystemRings, clock: any TimeSource, store: any BookStoring,
        patience: TimeInterval = patience
    ) {
        self.patience = patience
        self.system = system
        self.clock = clock
        self.store = store
        book = store.load() ?? Book()
    }

    var timeSensitiveAllowed: Bool { system.timeSensitiveAllowed }

    /// When everything asked so far is done.
    func settled() async {
        await planning?.value
        await last?.value
    }

    /// `atOnce`: begins in this turn, if nothing else is being done.
    private func then(atOnce: Bool = false, _ work: @escaping () async -> Void) {
        let before = last
        let release = hold?()
        let turn: @MainActor () async -> Void = {
            await before?.value
            await work()
            release?()
        }
        last = atOnce ? .immediate(operation: turn) : Task(operation: turn)
    }

    // MARK: asking iOS, which may not answer

    /// iOS didn't answer in time. It may still do what it was asked.
    struct NoAnswer: Error {}

    private func hand(_ request: UNNotificationRequest) async -> (any Error)? {
        let answer = await atMost(patience) { [system] in await system.add(request) }
        guard let answer else {
            AppLog.alerts.error("notification: no answer from iOS")
            return NoAnswer()
        }
        return answer
    }

    private func waiting() async -> [UNNotificationRequest]? {
        await atMost(patience) { [system] in await system.waiting() }
    }

    private func set(_ alarm: AlarmToSet) async throws {
        let answer: Result<Void, any Error>? = await atMost(patience) { [system] in
            do { return .success(try await system.setAlarm(alarm)) } catch { return .failure(error) }
        }
        guard let answer else {
            AppLog.alerts.error("alarm: no answer from iOS")
            throw NoAnswer()
        }
        try answer.get()
    }

    // MARK: now

    func add(_ request: UNNotificationRequest, done: @escaping @MainActor ((any Error)?) -> Void) {
        then(atOnce: true) { [self] in
            let error = await post(request)
            // whoever hears of it may ask for the next thing: that is behind this one
            await Task.yield()
            done(error)
        }
    }

    func removeDelivered(ids: [String]) {
        // at once too: a low that goes for a very low stands before it
        then(atOnce: true) { [self] in
            for id in ids { clear(id) }
            system.removeDelivered(ids)
            save()
        }
    }

    private func post(_ request: UNNotificationRequest) async -> (any Error)? {
        let content = request.content
        let place = request.identifier
        guard content.interruptionLevel != .passive else {
            // the same alert's value, or shown again: in the place of what iOS showed for it meanwhile
            let error = await hand(request)
            if error == nil { takeAwayShown(place) }
            return error
        }
        if let (id, planned) = twin(of: content, place), await rang(id, planned) {
            book.planned[id] = planned
            if planned.alarm {
                book.alarm = .init(id: Self.alarmID(id), place: place, kind: planned.kind, at: planned.at)
            }
            save()
            // it is on the screen with its sound still going
            if clock.now.timeIntervalSince(planned.at) < Self.sounding {
                system.removeDelivered([place])
                return nil
            }
            let error = await hand(Self.silent(request))
            if error == nil { takeAwayShown(place) }
            return error
        }
        if let (id, _) = twin(of: content, place) {
            // still waiting there: its time didn't come by iOS's clock
            system.removeWaiting([id])
            system.endAlarm(Self.alarmID(id))
            book.planned[id] = nil
        }
        let alarm = await ringAlarm(content, place, in: Self.lead)
        let error = await hand(alarm == .set ? Self.quietBeside(request) : request)
        // the notification has sounded, but silent mode mutes it
        if alarm == .notTaken { _ = await ringAlarm(content, place, in: Self.longLead) }
        if error == nil { takeAwayShown(place) }
        save()
        return error
    }

    /// Anything but `set`: the notification must sound.
    private enum Ring { case set, notTaken, notWanted }

    /// Rings the system's alarm for `content` in `lead` seconds, if the alert rings like one here.
    private func ringAlarm(_ content: UNNotificationContent, _ place: String, in lead: TimeInterval)
        async -> Ring
    {
        // the notifier's plain words, because iOS took no notification for this alert (they aren't allowed): its alarm
        // rings all the same
        if content.userInfo[Notifier.firingKey] == nil, let alarm = book.alarm, alarm.place == place,
            system.alarms()?[alarm.id] != nil
        {
            return .set
        }
        // without a sound of its own it can't ring like one: an alarm always sounds
        guard let kind = content.userInfo[Notifier.alarmKey] as? String, content.sound != nil else {
            // the same alert, by a rule that no longer rings like an alarm
            if book.alarm?.place == place { endAlarm() }
            return .notWanted
        }
        guard system.alarmsAllowed else { return .notWanted }
        if let now = book.alarm, now.place != place, isRinging(now.id),
            Self.rank(now.kind) < Self.rank(kind)
        {
            return .notWanted
        }
        endAlarm()
        let alarm = AlarmToSet(
            id: UUID(), at: clock.now.addingTimeInterval(lead), title: Self.alarmTitle(content),
            sound: content.userInfo[Notifier.soundKey] as? String)
        let rung = Book.Rung(id: alarm.id, place: place, kind: kind, at: alarm.at)
        do { try await set(alarm) } catch {
            // without an answer it may still come: then it ends with its alert
            if error is NoAnswer { book.alarm = rung }
            return .notTaken
        }
        book.alarm = rung
        return .set
    }

    private func endAlarm() {
        if let alarm = book.alarm { system.endAlarm(alarm.id) }
        book.alarm = nil
    }

    private func isRinging(_ id: UUID) -> Bool { system.alarms()?[id] == true }

    /// The person pressed *Stop* or *Open*, or answered the notification.
    /// `place`: only that alert's; nil = whichever rings.
    func alarmAnswered(_ place: String? = nil) {
        then { [self] in
            guard place == nil || book.alarm?.place == place else { return }
            endAlarm()
            save()
        }
    }

    /// The person answered the alert of `group` with something that isn't the rules' (*Forget This Sensor*): heard all the same.
    func heard(_ group: AlertGroup, by rules: AlertController) {
        // they first take what iOS rang meanwhile as rung: until then nobody here knows that this alarm rings
        rules.tick()
        alarmAnswered(AlertNotificationIDs.notificationID(group))
    }

    /// The alert in `place` is over: its alarm, and what iOS showed for it.
    private func clear(_ place: String) {
        if book.alarm?.place == place { endAlarm() }
        for (id, p) in book.planned where p.place == place && p.at <= clock.now && p.alarm {
            system.endAlarm(Self.alarmID(id))
        }
        takeAwayShown(place, over: true)
    }

    /// The planned notifications of `place` whose time has come: another one is in their place, or none.
    private func takeAwayShown(_ place: String, over: Bool = false) {
        let shown = book.planned.filter { $0.value.place == place && $0.value.at <= clock.now }
        guard !shown.isEmpty else { return }
        system.removeDelivered(Array(shown.keys))
        for (id, p) in shown {
            // its alarm may still ring: it goes with the alert
            let alarm = Self.alarmID(id)
            if !over, p.alarm, isRinging(alarm) {
                book.alarm = .init(id: alarm, place: place, kind: p.kind, at: p.at)
            }
            book.planned[id] = nil
        }
        save()
    }

    // MARK: planned

    /// The planned ring that `content` is, if iOS was given it.
    private func twin(of content: UNNotificationContent, _ place: String) -> (String, Book.Planned)? {
        if let firing = content.userInfo[Notifier.firingKey] as? String {
            let id = Notifier.plannedID(firing: firing)
            return book.planned[id].map { (id, $0) }
        }
        // *Sensor ended* has no firing: the newest that was due
        return book.planned.filter {
            $0.value.place == place && $0.value.at <= clock.now.addingTimeInterval(1)
        }
        .max { $0.value.at < $1.value.at }.map { ($0.key, $0.value) }
    }

    private func rang(_ id: String, _ p: Book.Planned) async -> Bool {
        if p.alarm, let alarms = system.alarms() { return alarms[Self.alarmID(id)] != false }
        // no answer: better twice than not at all
        guard let waiting = await waiting() else { return false }
        return !waiting.contains { $0.identifier == id }
    }

    func plan(_ notes: [PlannedNote]) {
        newestPlan += 1
        let mine = newestPlan
        let made = clock.now
        let release = hold?()
        // takes its place a turn later: an alert of the same moment stands before it. Of several inputs at once only the last one's
        // plan counts
        planning = Task { [self] in
            if mine == newestPlan {
                then { [self] in
                    guard mine == newestPlan else { return }
                    await arrange(notes, made: made) { [self] in mine == newestPlan }
                }
                await last?.value
            }
            release?()
        }
    }

    /// First what is new, soonest first, then what no longer holds goes: Sukrara may be stopped at any point, and must
    /// leave a ring too many rather than none. Only one that no longer holds and is about to ring goes before.
    ///
    /// `made`: the rules knew nothing due up to then that isn't in `notes`. Whatever falls due while iOS is given the plan
    /// and isn't in it goes too, with its sound: this is the one place that ends a planned ring nobody wants any more.
    ///
    /// `isNewest`: once it is no longer, the next plan does the rest, and what must ring now goes first. The same when iOS
    /// doesn't answer.
    private func arrange(_ notes: [PlannedNote], made: Date, isNewest: () -> Bool) async {
        defer { save() }
        let waiting = Set(await waiting()?.map(\.identifier) ?? Array(book.planned.keys))
        let alarms = system.alarmsAllowed ? system.alarms() ?? [:] : [:]
        let wanted = Set(notes.map(\.id))
        var roomMade = false
        var hasAnswer = true
        var alarmsAnswer = true
        var lastAlarm = book.alarm.flatMap { alarms[$0.id] != nil ? $0.at : nil }
        func leave(until end: Date = .distantFuture) {
            for (id, p) in book.planned where !wanted.contains(id) && p.at > made && p.at < end {
                system.removeWaiting([id])
                system.removeDelivered([id])
                if p.alarm { system.endAlarm(Self.alarmID(id)) }
                book.planned[id] = nil
            }
        }
        leave(until: made.addingTimeInterval(Self.aboutToRing))
        for note in notes where note.at > clock.now {
            guard isNewest() else { return }
            let kind =
                note.content.sound == nil ? nil : note.content.userInfo[Notifier.alarmKey] as? String
            let far = lastAlarm.map { note.at.timeIntervalSince($0) >= Self.alarmsApart } ?? true
            var alarm = kind != nil && system.alarmsAllowed && far
            let look = Self.look(note.content)
            let had = book.planned[note.id]
            // the alarm shows no value and no reason: a new one in the notification doesn't touch it
            let sounds = [
                Self.alarmTitle(note.content), note.content.userInfo[Notifier.soundKey] as? String ?? "",
            ]
            if alarm, had?.alarm != true || had?.sounds != sounds || alarms[Self.alarmID(note.id)] == nil {
                func toSet(_ lead: TimeInterval) -> AlarmToSet {
                    AlarmToSet(
                        id: Self.alarmID(note.id), at: max(note.at, clock.now.addingTimeInterval(lead)),
                        title: Self.alarmTitle(note.content),
                        sound: note.content.userInfo[Notifier.soundKey] as? String
                    )
                }
                if had?.alarm == true || alarms[Self.alarmID(note.id)] != nil {
                    system.endAlarm(Self.alarmID(note.id))
                }
                do {
                    guard alarmsAnswer else { throw NoAnswer() }
                    try await set(toSet(Self.lead))
                } catch {
                    // too many of them: those that no longer hold make room, once. Or its time came first: once more
                    if error is NoAnswer {
                        // the notifications sound, and the next reading tries again
                        alarmsAnswer = false
                        alarm = false
                    } else if !roomMade || note.at < clock.now.addingTimeInterval(Self.longLead) {
                        roomMade = true
                        leave()
                        alarm = (try? await set(toSet(Self.longLead))) != nil
                    } else {
                        alarm = false
                    }
                }
            }
            if alarm { lastAlarm = note.at }
            if had?.look != look || had?.alarm != alarm || !waiting.contains(note.id) {
                let request = UNNotificationRequest(
                    identifier: note.id, content: note.content,
                    trigger: UNTimeIntervalNotificationTrigger(
                        timeInterval: max(1, note.at.timeIntervalSince(clock.now)), repeats: false))
                let error = await hand(alarm ? Self.plannedBeside(request) : request)
                hasAnswer = !(error is NoAnswer)
                if !hasAnswer, !alarm { return }
                if error != nil && !alarm {
                    book.planned[note.id] = nil
                    continue
                }
                if had?.alarm == true, !alarm { system.endAlarm(Self.alarmID(note.id)) }
            }
            book.planned[note.id] = .init(
                at: note.at, place: Self.place(of: note.content), kind: kind ?? "", look: look,
                sounds: sounds,
                alarm: alarm)
            if !hasAnswer { return }
        }
        leave()
        // whatever waits under our name without being in the book (a stop between the two)
        let strays = waiting.filter { $0.hasPrefix(Notifier.plannedID) && !wanted.contains($0) }
        if !strays.isEmpty { system.removeWaiting(Array(strays)) }
        let known = Set(book.planned.keys.map(Self.alarmID) + [book.alarm?.id].compactMap { $0 })
        for id in (system.alarms() ?? alarms).keys where !known.contains(id) { system.endAlarm(id) }
    }

    // MARK: parts

    private func save() { store.save(book) }

    /// The place on the Lock Screen of the alert `content` is of: the id its notification is posted with.
    static func place(of content: UNNotificationContent) -> String {
        guard
            let side = (content.userInfo[Notifier.sideKey] as? String).flatMap(AlertSide.init(rawValue:))
        else {
            return AlertNotificationIDs.sensorEndedID
        }
        return AlertNotificationIDs.notificationID(side.mainKind.group)
    }

    /// The alarm of a planned ring: always the same for the same ring.
    static func alarmID(_ planned: String) -> UUID {
        let b = Array(Insecure.MD5.hash(data: Data(planned.utf8)))
        return UUID(
            uuid: (
                b[0], b[1], b[2], b[3], b[4], b[5], b[6], b[7], b[8], b[9], b[10], b[11], b[12], b[13],
                b[14], b[15]
            )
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
        guard let content = request.content.mutableCopy() as? UNMutableNotificationContent else {
            return request
        }
        change(content)
        return UNNotificationRequest(
            identifier: request.identifier, content: content, trigger: request.trigger)
    }
}

/// Where the center's book is kept.
protocol BookStoring {
    func load() -> PhoneCenter.Book?
    func save(_ book: PhoneCenter.Book)
}

/// A small file beside the alerts' state, readable while the iPhone is locked.
final class BookFile: BookStoring {
    private var file: KeptFile<PhoneCenter.Book>
    private var kept: PhoneCenter.Book?

    init(paths: SukraraPaths) {
        // what iOS was given before and nobody ended stays known, so that the next start can take it back
        file = .json(paths.appSupport.appending(path: "rings.json", directoryHint: .notDirectory)) {
            had, now in
            var all = now
            all.planned.merge(had.planned) { now, _ in now }
            all.alarm = now.alarm ?? had.alarm
            return all
        }
    }

    func load() -> PhoneCenter.Book? {
        kept = file.read(now: Date())
        return kept
    }

    func save(_ book: PhoneCenter.Book) {
        guard book != kept else { return }
        kept = try? file.save(book, now: Date())
        file.taken()
    }
}

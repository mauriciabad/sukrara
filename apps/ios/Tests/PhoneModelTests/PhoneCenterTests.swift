// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing
@preconcurrency import UserNotifications

@testable import PhoneModel

/// iOS as Sukrara sees it: what waits in it rings at its time by itself, whether Sukrara runs or not.
final class MadeUpIOS: SystemRings {
    struct Waiting {
        var request: UNNotificationRequest
        var at: Date
    }
    /// Everything that sounded, in order: `kind` by which way.
    var sounded: [String] = [] {
        didSet { if sounded.count > oldValue.count { soundedAt.append(clock.now) } }
    }
    private(set) var soundedAt: [Date] = []
    /// By Sukrara's own ids, as `toCome`: in iOS they may be under a seat (`Seats`).
    var delivered: [String: UNNotificationContent] {
        get { Dictionary(list.compactMap { id, it in Self.whose(id, it).map { ($0, it) } }) { $1 } }
        set {
            list = list.filter { Self.whose($0.key, $0.value).map { newValue[$0] != nil } ?? true }
            for (id, it) in newValue where delivered[id] == nil { list[id] = it }
        }
    }
    /// The ids of all that were shown, in order.
    private(set) var shown: [String] = []
    var toCome: [String: Waiting] {
        get { Dictionary(row.compactMap { id, it in Self.whose(id, it.request.content).map { ($0, it) } }) { $1 } }
        set {
            row = row.filter { Self.whose($0.key, $0.value.request.content).map { newValue[$0] != nil } ?? true }
            for (id, it) in newValue where toCome[id] == nil { row[id] = it }
        }
    }
    private var list: [String: UNNotificationContent] = [:]
    private var row: [String: Waiting] = [:] {
        didSet { if let few = fewest { fewest = min(few, toCome.count) } }
    }
    /// Set to how many are to come: the fewest there ever were since.
    var fewest: Int?
    /// nil = an empty seat.
    private static func whose(_ id: String, _ content: UNNotificationContent) -> String? {
        let ring = content.userInfo[Seats.ringKey] as? String ?? id
        return ring.isEmpty ? nil : ring
    }
    var alarmsToCome: [UUID: AlarmToSet] = [:]
    var ringing: [UUID: AlarmToSet] = [:]
    /// Every change asked for, in order.
    var asked: [String] = []
    var timeSensitiveAllowed = true
    private var isAlarmAllowed = true
    var alarmsAllowed: Bool {
        get {
            wait()
            return isAlarmAllowed
        }
        set { isAlarmAllowed = newValue }
    }
    var refusesAlarms = false
    var refusesNotifications = false
    /// It takes nothing that carries this.
    var refusesKey: String?
    var mostAlarms = 100
    /// How long iOS takes for each thing it is given: its own clock goes on meanwhile.
    var takes: TimeInterval = 0
    /// How long it keeps the main thread waiting where the real one does: everything about alarms but setting one. Everybody's clock goes
    /// on meanwhile.
    var waits: TimeInterval = 0
    /// Each alert, with when it was given: a notification with a sound, or an alarm.
    private(set) var given: [(what: String, at: Date)] = []
    /// How often it was asked to set an alarm, and how many that were there it was asked to end.
    private(set) var alarmsAsked = 0
    private(set) var alarmsEnded = 0
    /// How often it was asked to end one, there or not.
    var endsAsked = 0
    /// Questions of these kinds never get an answer; what was asked isn't done (before `answers`).
    var silent: Set<Question> = []
    /// `said`: it sets the alarm, and doesn't say so.
    nonisolated enum Question: CaseIterable { case add, waiting, alarm, said }
    /// What it answers is heard a turn of the main thread later, as the real one's is. It has done by then what it was asked.
    var answersLater = false
    /// Its scheduler hangs: what is to come and what is taken away waits there, in its order, until `answers`. What is posted at once
    /// shows.
    var isStuck = false
    private var stuck: [() -> Void] = []
    private func inTurn(_ what: @escaping () -> Void) { if isStuck { stuck.append(what) } else { what() } }
    let clock: FakeClock

    init(_ clock: FakeClock, seated: Bool = MadeUpIOS.isSeated) {
        self.clock = clock
        if seated { startsAgain(seated: true) }
    }

    // MARK: the real `Seats` between Sukrara and this iPhone

    /// `SUKRARA_SEATS=1 swift test`: in every test. Without it only where a test says so.
    nonisolated static let isSeated = ProcessInfo.processInfo.environment["SUKRARA_SEATS"] != nil
    private var seats: Seats?
    private var desk: Desk?
    private var seatsFile: URL?

    /// Sukrara is started: what it kept is all it knows, and the run before hears nothing more.
    func startsAgain(seated: Bool? = nil) {
        guard seated ?? (seats != nil) else { return }
        let file = FileManager.default.temporaryDirectory.appending(path: "seats-\(UUID().uuidString).json")
        if let seatsFile { try? FileManager.default.moveItem(at: seatsFile, to: file) }
        desk?.ios = nil
        let desk = Desk()
        desk.ios = self
        (self.desk, seatsFile, seats) = (
            desk, file, Seats(center: desk, file: file, ends: [ClosedNotice.id, LockedStart.id])
        )
    }
    /// The version before is put back over this one: it knows nothing of seats, and iOS keeps what waits.
    func goesBackToBeforeSeats() {
        desk?.ios = nil
        (desk, seats) = (nil, nil)
    }
    /// What waits, by the ids iOS has.
    var idsInIOS: Set<String> { Set(row.keys) }
    isolated deinit { if let seatsFile { try? FileManager.default.removeItem(at: seatsFile) } }

    /// Everything but a removal comes on the main thread here; `SeatsTests` has the other threads.
    private nonisolated final class Desk: NoteCenter, @unchecked Sendable {
        @MainActor weak var ios: MadeUpIOS?

        func add(_ request: UNNotificationRequest, _ done: @escaping @Sendable ((any Error)?) -> Void) {
            nonisolated(unsafe) let request = request
            MainActor.assumeIsolated {
                guard let ios else { return done(Refused()) }
                let take = { [weak ios] in done(ios.map { $0.take(request) } ?? Refused()) }
                if request.trigger == nil { take() } else { ios.inTurn(take) }
            }
        }
        func removeDelivered(_ ids: [String]) {
            MainActor.assumeIsolated { for id in ids { ios?.list[id] = nil } }
        }
        func pending() async -> [UNNotificationRequest] {
            await MainActor.run { ios?.row.values.map(\.request) ?? [] }
        }
        func removeWaiting(_ ids: [String]) {
            DispatchQueue.main.async { MainActor.assumeIsolated { for id in ids { self.ios?.row[id] = nil } } }
        }
    }

    private func later() async { if answersLater { await Task.yield() } }

    private var hanging: [CheckedContinuation<Void, Never>] = []
    private func hang(_ question: Question) async {
        guard silent.contains(question) else { return }
        await withCheckedContinuation { hanging.append($0) }
    }

    /// It does now what it was asked for long ago, and says so, or not.
    func answers(saying: Bool = true) async {
        silent = saying ? [] : [.said]
        isStuck = false
        stuck.forEach { $0() }
        stuck = []
        hanging.forEach { $0.resume() }
        hanging = []
        for _ in 0..<20 { await Task.yield() }
    }

    private func wait() {
        guard waits > 0 else { return }
        clock.advance(by: waits)
        pass()
    }

    /// The time goes to now: what was due happens.
    func pass() {
        for (id, a) in alarmsToCome where a.at <= clock.now {
            alarmsToCome[id] = nil
            ringing[id] = a
            sounded.append("alarm \(a.title)")
        }
        for (id, w) in row.sorted(by: { $0.value.at < $1.value.at }) where w.at <= clock.now {
            row[id] = nil
            show(w.request)
        }
    }

    /// The App Store updated Sukrara: iOS drops its alarms and keeps its notifications.
    func update() {
        alarmsToCome = [:]
        ringing = [:]
    }

    private func show(_ r: UNNotificationRequest) {
        list[r.identifier] = r.content
        shown.append(Self.whose(r.identifier, r.content) ?? "")
        // in the same second as its alarm: one ring
        let isOne = PhoneCenter.isBesideAlarm(r.content) && ringing.values.contains { $0.title == r.content.title }
        if r.content.sound != nil, !isOne { sounded.append("notification \(r.content.title)") }
    }

    private func work() {
        guard takes > 0 else { return }
        clock.advance(by: takes)
        pass()
    }

    func add(_ requests: [UNNotificationRequest], inPlaceOf old: [String]) async -> [(any Error)?] {
        await hang(.add)
        let answers: [(any Error)?]
        if let seats {
            answers = await seats.add(requests, inPlaceOf: old)
        } else if isStuck, requests.contains(where: { $0.trigger != nil }) {
            answers = await withCheckedContinuation { heard in
                stuck.append { [self] in heard.resume(returning: takeAll(requests, inPlaceOf: old)) }
            }
        } else {
            answers = takeAll(requests, inPlaceOf: old)
        }
        await later()
        return answers
    }
    /// On a thread of iOS's own: before Sukrara hears of it.
    private func takeAll(_ requests: [UNNotificationRequest], inPlaceOf old: [String]) -> [(any Error)?] {
        let answers = requests.map { take($0) }
        if !old.isEmpty, answers.allSatisfy({ $0 == nil }) { takeAway(old) }
        return answers
    }
    private func take(_ request: UNNotificationRequest) -> (any Error)? {
        if refusesNotifications || refusesKey.map({ request.content.userInfo[$0] != nil }) ?? false { return Refused() }
        let isEmpty = Self.whose(request.identifier, request.content) == nil
        if !isEmpty { work() }
        if let trigger = request.trigger as? UNTimeIntervalNotificationTrigger {
            asked.append(isEmpty ? "remove" : "plan")
            row[request.identifier] = Waiting(
                request: request, at: clock.now.addingTimeInterval(trigger.timeInterval))
        } else {
            if request.content.sound != nil { given.append((request.content.title, clock.now)) }
            show(request)
        }
        return nil
    }
    func addAtTheEnd(_ request: UNNotificationRequest) {
        if let seats { return seats.addAtTheEnd(request) {} }
        let seconds = (request.trigger as? UNTimeIntervalNotificationTrigger)?.timeInterval ?? 0
        row[request.identifier] = Waiting(request: request, at: clock.now.addingTimeInterval(seconds))
    }
    func waiting() async -> [UNNotificationRequest] {
        await hang(.waiting)
        let now = if let seats { await seats.waiting() } else { row.values.map(\.request) }
        await later()
        return now
    }
    func takeAway(_ ids: [String]) {
        if let seats { return seats.takeAway(ids) }
        asked.append("remove")
        inTurn { [self] in for id in ids { (row[id], list[id]) = (nil, nil) } }
    }
    func removeDelivered(_ ids: [String]) {
        if let seats { seats.removeDelivered(ids) } else { for id in ids { list[id] = nil } }
    }
    func alarms() -> [UUID: Bool]? {
        wait()
        return alarmsToCome.mapValues { _ in false }.merging(ringing.mapValues { _ in true }) { $1 }
    }
    struct Refused: Error {}
    func setAlarm(_ alarm: AlarmToSet) async throws {
        await hang(.alarm)
        do { try take(alarm) } catch {
            await later()
            throw error
        }
        await hang(.said)
        await later()
    }
    private func take(_ alarm: AlarmToSet) throws {
        alarmsAsked += 1
        guard isAlarmAllowed, !refusesAlarms, alarmsToCome.count + ringing.count < mostAlarms else { throw Refused() }
        // AlarmKit keeps the one it has
        guard alarmsToCome[alarm.id] == nil, ringing[alarm.id] == nil else { throw Refused() }
        work()
        // AlarmKit: "Cannot schedule an alarm with a fixed date in the past"; as good as past, it may never ring
        guard alarm.at > clock.now else { throw Refused() }
        guard alarm.at.timeIntervalSince(clock.now) >= 1 else { return }
        alarmsToCome[alarm.id] = alarm
        given.append((alarm.title, clock.now))
    }
    func endAlarm(_ id: UUID) {
        endsAsked += 1
        if alarmsToCome[id] != nil || ringing[id] != nil { alarmsEnded += 1 }
        alarmsToCome[id] = nil
        ringing[id] = nil
        wait()
    }
}

private final class MadeUpBook: BookStoring {
    var book: PhoneCenter.Book?
    func load() -> PhoneCenter.Book? { book }
    func save(_ book: PhoneCenter.Book) { self.book = book }
}

private final class KeptState: AlertStateStoring {
    var state: AlertState?
    func load() -> AlertState? { state }
    func save(_ state: AlertState) { self.state = state }
}

/// The rules, the notifier and the center together over a made-up iOS. Sukrara runs only in `wake`; time passes in
/// `sleep`, as in a pocket.
@MainActor final class Pocket {
    let clock = FakeClock(steady: true)
    let ios: MadeUpIOS
    fileprivate let book = MadeUpBook()
    private let state = KeptState()
    private var settings: AlertSettings
    /// Pieces of background time taken and not given back.
    private(set) var held = 0
    private(set) var alerts: AlertController!
    private var center: PhoneCenter!

    private final class NoWake: WakeScheduling {
        func schedule(at date: Date?, _ fire: @escaping @MainActor () -> Void) {}
    }

    /// One run of the app: once it has ended, what iOS was given stays there, and it hears and asks no more.
    private var run: Run?
    private final class Run: SystemRings {
        let ios: MadeUpIOS
        var isOver = false
        init(_ ios: MadeUpIOS) { self.ios = ios }
        var timeSensitiveAllowed: Bool { ios.timeSensitiveAllowed }
        func add(_ requests: [UNNotificationRequest], inPlaceOf old: [String]) async -> [(any Error)?] {
            isOver ? requests.map { _ in MadeUpIOS.Refused() } : await ios.add(requests, inPlaceOf: old)
        }
        func addAtTheEnd(_ request: UNNotificationRequest) { ios.addAtTheEnd(request) }
        func waiting() async -> [UNNotificationRequest] { isOver ? [] : await ios.waiting() }
        func takeAway(_ ids: [String]) { if !isOver { ios.takeAway(ids) } }
        func removeDelivered(_ ids: [String]) { if !isOver { ios.removeDelivered(ids) } }
        var alarmsAllowed: Bool { ios.alarmsAllowed }
        func alarms() -> [UUID: Bool]? { ios.alarms() }
        func setAlarm(_ alarm: AlarmToSet) async throws {
            guard !isOver else { throw MadeUpIOS.Refused() }
            try await ios.setAlarm(alarm)
        }
        func endAlarm(_ id: UUID) { if !isOver { ios.endAlarm(id) } }
    }

    init(_ settings: AlertSettings = AlertSettings(), mostAlarms: Int = 100, seated: Bool = MadeUpIOS.isSeated) async {
        self.settings = settings
        ios = MadeUpIOS(clock, seated: seated)
        ios.mostAlarms = mostAlarms
        await launch()
    }

    /// iOS starts the app, also after it ended it.
    func launch() async {
        run?.isOver = true
        ios.startsAgain()
        let run = Run(ios)
        self.run = run
        center = PhoneCenter(system: run, clock: clock, store: book, patience: 0.05)
        center.hold = { [self] in
            held += 1
            return { [self] in held -= 1 }
        }
        weak var made: AlertController?
        let kept = settings
        let notifier = Notifier(
            center: center, sounds: nil, text: AlertText(language: .en), clock: clock, throughFocus: { true }
        ) { made?.ringSettings(at: $0) ?? kept }
        alerts = AlertController(settings: settings, clock: clock, store: state, notifier: notifier, wake: NoWake())
        made = alerts
        alerts.plansAhead = true
        alerts.sourceStarted("sensor")
        await center.settled()
    }

    func read(_ mgdl: Int) async {
        alerts.reading(Reading(t: clock.now, mgdl: mgdl, sensorRate: 0))
        await center.settled()
    }

    func wake(_ what: (AlertController) -> Void) async {
        what(alerts)
        await center.settled()
    }

    /// Nothing of Sukrara's runs; iOS goes on.
    func sleep(_ seconds: Int) {
        for _ in 0..<seconds {
            clock.advance(by: 1)
            ios.pass()
        }
    }

    /// *Forget This Sensor* on the No data that is up: Sukrara opens and asks.
    func forgets() async {
        center.heard(.noData, by: alerts)
        await center.settled()
    }

    /// As `PhoneAlerts` does it with every answer to a notification, which iOS has taken away then.
    func answered(_ side: AlertSide) async {
        ios.delivered[AlertNotificationIDs.notificationID(side.mainKind.group)] = nil
        center.showAgain(besides: side, by: alerts)
        center.alarmAnswered(of: side)
        await center.settled()
    }

    /// The newest notification of `side`: its alert's, one that iOS rang by the plan, or the muted note.
    func note(_ side: AlertSide) -> UNNotificationContent? { noteID(side).flatMap { ios.delivered[$0] } }
    private func noteID(_ side: AlertSide) -> String? {
        ios.shown.last { ios.delivered[$0]?.userInfo[Notifier.sideKey] as? String == side.rawValue }
    }

    /// A button on the notification of `side`, the way `PhoneAlerts` hands it on; iOS takes the notification away with it. `note`: the one
    /// that was under the finger, if another one is up by now.
    func presses(_ action: String, at side: AlertSide, on note: UNNotificationContent? = nil, typed: String? = nil)
        async
    {
        let note = note ?? self.note(side)
        #expect(note != nil, "nothing to press on")
        if let id = noteID(side) { ios.delivered[id] = nil }
        let firing = note?.userInfo[Notifier.firingKey] as? String
        center.answered(AlertAnswer(action: action, side: side, firing: firing, typed: typed), by: alerts)
        await center.settled()
    }

    /// *Sensor ended* was opened or swiped away.
    func answersSensorEnded(_ action: String) async {
        ios.delivered[AlertNotificationIDs.sensorEndedID] = nil
        center.sensorEndedAnswered(action, by: alerts)
        await center.settled()
    }

    /// Something was typed at the alert of `side`.
    func types(at side: AlertSide) async {
        center.typed(at: side, by: alerts)
        await center.settled()
    }

    /// *Stop* on the alarm: iOS silences it and tells Sukrara.
    func stopAlarm() async {
        let rang = ios.ringing.values.sorted { $0.at < $1.at }.map(\.id)
        ios.ringing = [:]
        for id in rang { await stopped(id) }
        await wake { $0.tick() }
    }

    /// Sukrara hears of a *Stop* on the alarm `id`.
    func stopped(_ id: UUID) async {
        center.alarmAnswered(id, by: alerts)
        await center.settled()
    }

    var shown: [String] { ios.delivered.values.map(\.title).sorted() }
}

@MainActor @Suite struct PhoneCenterTests {
    private var likeAnAlarm: AlertSettings {
        var s = AlertSettings()
        s[.noData].alarm = true
        return s
    }

    /// A low and a high have one place in iOS. The high's notification, still open under a finger when the low comes, is no answer to the low:
    /// that one rings on, and is there to be answered itself.
    @Test func anAnswerToTheHighBeforeItEndsNoLowsAlarm() async {
        var settings = AlertSettings()
        settings[.low].alarm = true
        let p = await Pocket(settings)
        await p.read(200)
        p.sleep(5 * 60)
        await p.read(65)
        p.sleep(60)
        #expect(p.ios.ringing.values.map(\.title) == ["Low"])
        for side in AlertSide.allCases where side != .low {
            await p.answered(side)
            #expect(p.ios.ringing.values.map(\.title) == ["Low"], "\(side)")
            #expect(p.shown.contains("Low"), "\(side)")
        }
        await p.answered(.low)
        #expect(p.ios.ringing.isEmpty)
    }

    /// The same with somebody who is followed: what is up is an alert of theirs, and it is back too.
    @Test func anAnswerToTheHighTakesNoFollowedLowAway() async throws {
        let p = await Pocket()
        await p.wake { $0.setMirroring(true) }
        await p.read(60)
        let now = Int(p.clock.now.timeIntervalSince1970)
        let low = try AlertPayload.decode(
            #"{"v":\#(Wire.version),"type":"alert","id":"low-1","k":"low","state":"fire","at":\#(now),"t":\#(now),"sgv":60,"th":65}"#
        )
        await p.wake { $0.wearerAlert(low) }
        let up = p.shown
        #expect(up.count == 1)
        await p.answered(.high)
        #expect(p.shown == up)
    }

    /// A low that was swiped away stays away, also when the high's muted note beside it is answered.
    @Test func aLowThatWasSwipedAwayIsNotBack() async {
        let p = await Pocket()
        await p.read(65)
        p.sleep(60)
        #expect(p.shown == ["Low"])
        p.ios.delivered = [:]
        await p.wake { $0.dismissed(.low) }
        await p.answered(.high)
        #expect(p.shown.isEmpty, "\(p.shown)")
    }

    /// iOS tells of a *Stop* a moment late, when a very low has come: its alarm is set and hasn't been heard. The *Stop* was for the other one.
    @Test func aStopThatComesLateEndsNoOtherAlarm() async throws {
        let p = await Pocket(likeAnAlarm)
        await p.read(120)
        p.sleep(20 * 60 + 5)
        #expect(p.ios.ringing.values.map(\.title) == ["No data"])
        let pressed = try #require(p.ios.ringing.keys.first)
        p.ios.ringing = [:]
        await p.read(45)
        #expect(p.ios.ringing.isEmpty && p.ios.alarmsToCome.values.contains { $0.title == "Very low" })
        await p.stopped(pressed)
        p.sleep(3)
        #expect(p.ios.ringing.values.map(\.title) == ["Very low"])
        #expect(p.ios.sounded.last == "alarm Very low")
        // its own *Stop* ends it
        await p.stopped(try #require(p.ios.ringing.keys.first))
        #expect(p.ios.ringing.isEmpty)
    }

    /// iOS rang it by its plan with Sukrara asleep: Sukrara hears of that alarm only by the *Stop* on it, and it is over then.
    @Test func aStopEndsAnAlarmOfThePlan() async throws {
        let p = await Pocket(likeAnAlarm)
        await p.read(120)
        p.sleep(20 * 60 + 5)
        await p.stopped(try #require(p.ios.ringing.keys.first))
        #expect(p.ios.ringing.isEmpty && p.shown == ["No data"])
        let before = p.ios.sounded.count
        p.sleep(60)
        await p.wake { $0.tick() }
        p.sleep(60)
        #expect(p.ios.ringing.isEmpty && p.ios.sounded.count == before)
    }

    /// iOS rang it by its plan with Sukrara asleep: whoever then chooses *Forget This Sensor* has heard it, and it doesn't ring on
    /// behind the question. The alert itself stays until the yes.
    @Test func anAlarmDoesntRingOnBehindTheQuestion() async {
        let p = await Pocket(likeAnAlarm)
        await p.read(120)
        p.sleep(20 * 60 + 5)
        #expect(!p.ios.ringing.isEmpty)
        await p.forgets()
        #expect(p.ios.ringing.isEmpty && p.shown.contains("No data"))
        // the next one is planned as ever
        p.sleep(60 * 60)
        #expect(!p.ios.ringing.isEmpty)
    }

    /// Away from the screen every step Sukrara takes may wait for seconds (a very low came 15 seconds after its reading on a busy
    /// Mac's simulator, or not at all before iOS stopped the app): the alert is with iOS in the turn that decides it. Also right after
    /// a plan was asked for, and when a low is up, which goes for it.
    @Test(arguments: [110, 65], [true, false])
    func iOSHasAnAlertBeforeAnythingElseIsDone(before: Int, byAlarm: Bool) async {
        let p = await Pocket()
        p.ios.alarmsAllowed = byAlarm
        await p.read(before)
        p.sleep(60)
        p.ios.sounded = []
        p.alerts.tick()
        p.alerts.reading(Reading(t: p.clock.now, mgdl: 50, sensorRate: 0))
        if byAlarm {
            #expect(p.ios.alarmsToCome.values.map(\.title) == ["Very low"])
        } else {
            #expect(p.ios.sounded == ["notification Very low"] && p.shown == ["Very low"])
        }
        await p.wake { _ in }
        p.sleep(3)
        #expect(p.ios.sounded == [byAlarm ? "alarm Very low" : "notification Very low"])
        #expect(p.shown == ["Very low"])
        // and what rings if nothing new comes is planned as ever
        #expect(p.ios.toCome.values.contains { $0.request.content.title == "Very low" })
    }

    /// Alarms were forbidden in iOS's settings since the last reading, and iOS gives Sukrara no turn but this one: its refusal of the
    /// alarm is never heard. The alert sounds all the same, by its notification, and once.
    @Test(arguments: [110, 65]) func anAlarmForbiddenUnheardSoundsInTheSameTurn(before: Int) async {
        let p = await Pocket()
        p.ios.answersLater = true
        await p.read(before)
        p.sleep(60)
        p.ios.sounded = []
        p.ios.alarmsAllowed = false
        p.alerts.reading(Reading(t: p.clock.now, mgdl: 50, sensorRate: 0))
        #expect(p.ios.sounded == ["notification Very low"] && p.shown == ["Very low"])
        await p.wake { _ in }
        p.sleep(3)
        #expect(p.ios.sounded == ["notification Very low"] && p.shown == ["Very low"])
        // its repeats sound by their notifications too
        #expect(p.ios.alarmsToCome.isEmpty)
        let repeats = p.ios.toCome.values.map(\.request.content).filter { $0.title == "Very low" }
        #expect(!repeats.isEmpty && repeats.allSatisfy { $0.sound != nil })
    }

    /// The other way round: allowed in iOS's settings since the last reading. Silent mode mutes a notification, so the alarm rings too.
    @Test(arguments: [110, 65]) func anAlarmAllowedUnheardRingsInTheSameTurn(before: Int) async {
        let p = await Pocket()
        p.ios.alarmsAllowed = false
        p.ios.answersLater = true
        await p.read(before)
        p.sleep(60)
        p.ios.alarmsAllowed = true
        p.alerts.reading(Reading(t: p.clock.now, mgdl: 50, sensorRate: 0))
        #expect(p.ios.alarmsToCome.values.map(\.title) == ["Very low"])
        // iOS may refuse the alarm, and Sukrara never hear of it: the notification keeps its sound
        #expect(p.ios.delivered.values.first { $0.title == "Very low" }?.sound != nil)
        await p.wake { _ in }
        p.sleep(3)
        #expect(p.ios.sounded.last == "alarm Very low" && p.shown == ["Very low"])
        // and once it is stopped its repeats ring like it
        await p.stopAlarm()
        #expect(p.ios.alarmsToCome.values.contains { $0.title == "Very low" })
        // over: nothing rings on
        await p.read(110)
        #expect(p.ios.ringing.isEmpty && p.ios.alarmsToCome.values.allSatisfy { $0.title != "Very low" })
    }

    /// The same, and iOS takes no alarm: it has sounded by its notification, once, and nothing is left behind.
    @Test func anAlarmAllowedAndRefusedHasSounded() async {
        let p = await Pocket()
        p.ios.alarmsAllowed = false
        p.ios.answersLater = true
        await p.read(110)
        p.sleep(60)
        (p.ios.alarmsAllowed, p.ios.refusesAlarms, p.ios.sounded) = (true, true, [])
        p.alerts.reading(Reading(t: p.clock.now, mgdl: 50, sensorRate: 0))
        #expect(p.ios.sounded == ["notification Very low"])
        await p.wake { _ in }
        p.sleep(3)
        #expect(p.ios.sounded == ["notification Very low"] && p.ios.alarmsToCome.isEmpty)
        // its repeats sound by their notifications
        #expect(
            p.ios.toCome.values.contains { $0.request.content.title == "Very low" && $0.request.content.sound != nil })
    }

    /// Nobody stopped a very low's alarm, and 20 minutes later iOS rang the next one beside it: both go in the turn that says it is over.
    @Test func anAlarmNobodyStoppedGoesWithItsAlertToo() async {
        let p = await Pocket()
        for _ in 0..<19 {
            await p.read(50)
            p.sleep(60)
        }
        #expect(p.ios.ringing.count == 1)
        p.sleep(65)
        #expect(p.ios.ringing.count == 2, "\(p.ios.sounded)")
        p.alerts.reading(Reading(t: p.clock.now, mgdl: 110, sensorRate: 0))
        #expect(p.ios.ringing.isEmpty)
    }

    /// Each end of an alarm keeps the main thread waiting for iOS, and what comes behind it: only those that are there are ended.
    @Test func onlyAlarmsThatAreThereAreEnded() async {
        let p = await Pocket()
        await p.read(50)
        p.sleep(60)
        let had = p.ios.alarmsToCome.count + p.ios.ringing.count
        p.ios.endsAsked = 0
        await p.read(110)
        #expect(p.ios.endsAsked <= had, "\(p.ios.endsAsked) asked, \(had) there")
    }

    @Test func aHighRingsByNotificationAVeryLowByTheAlarmAlone() async {
        let p = await Pocket()
        await p.read(200)
        await p.wake { _ in }
        p.sleep(3)
        #expect(!p.ios.sounded.contains { $0.hasPrefix("alarm") })
        let before = p.ios.sounded.count
        p.sleep(57)
        await p.read(50)
        p.sleep(3)
        #expect(Array(p.ios.sounded.dropFirst(before)) == ["alarm Very low"])
        #expect(p.shown == ["Very low"])
        #expect(p.ios.delivered.values.first?.interruptionLevel == .timeSensitive)
    }

    /// iPhone Yoli's version before `Seats` is put back over one with them, in a low: from its first look on only its own plan waits. Nothing
    /// that the newer one planned rings when the low is over and readings come.
    @Test func theVersionBeforeSeatsClearsThem() async {
        let p = await Pocket(seated: true)
        await p.read(60)
        #expect(p.ios.idsInIOS.count > 3)
        p.ios.goesBackToBeforeSeats()
        await p.launch()
        await p.read(60)
        #expect(p.ios.idsInIOS == Set(p.book.book?.planned.keys.map { $0 } ?? []))
        p.sleep(60)
        await p.read(120)
        #expect(p.shown.isEmpty)
        p.ios.sounded = []
        for _ in 0..<24 {
            p.sleep(300)
            await p.read(120)
        }
        #expect(p.ios.sounded.isEmpty, "\(p.ios.sounded)")
    }

    @Test func theAlarmGoesWithTheLow() async {
        let p = await Pocket()
        await p.read(50)
        p.sleep(60)
        #expect(p.ios.ringing.count == 1)
        await p.read(95)
        #expect(p.ios.ringing.isEmpty && p.shown.isEmpty)
        #expect(!p.ios.toCome.values.contains { $0.request.content.title != "No data" })
    }

    @Test func aMuteEndsItAndWhatWasToCome() async {
        let p = await Pocket()
        await p.read(50)
        p.sleep(10)
        await p.wake { $0.perform(.mute(.low, minutes: 60)) }
        #expect(p.ios.ringing.isEmpty)
        #expect(p.shown.count == 1)  // the muted note
        #expect(p.ios.toCome.values.allSatisfy { $0.at >= p.clock.now.addingTimeInterval(19 * 60) })
        #expect(p.ios.alarmsToCome.values.allSatisfy { $0.at >= p.clock.now.addingTimeInterval(19 * 60) })
    }

    /// Asleep from the reading on: iOS rings the repeat at its minute, the next reading adds no ring.
    @Test func theRepeatRingsInItsMinuteOnceWhetherSukraraRunsOrNot() async {
        let p = await Pocket()
        await p.read(50)
        p.sleep(20)
        await p.stopAlarm()
        p.sleep(300)
        #expect(
            p.ios.sounded == ["alarm Very low", "notification Very low"]
                || p.ios.sounded == ["alarm Very low", "alarm Very low"])
        await p.read(49)
        p.sleep(20)
        #expect(p.ios.sounded.count == 2)
        #expect(p.shown == ["Very low"])
    }

    /// A side button silences the alarm, and nobody tells Sukrara: with the next reading the repeat is an alarm again.
    @Test func afterAnAlarmSilencedUnheardTheRepeatIsOneToo() async {
        let p = await Pocket()
        await p.read(50)
        p.sleep(10)
        #expect(p.ios.ringing.count == 1 && p.ios.alarmsToCome.isEmpty)
        p.ios.ringing = [:]
        p.sleep(50)
        await p.read(50)
        #expect(p.ios.alarmsToCome.values.map(\.title) == ["Very low"])
        p.sleep(4 * 60 + 5)
        #expect(p.ios.sounded == ["alarm Very low", "alarm Very low"])
    }

    /// A reading a minute for half an hour at 50, every alarm stopped by hand: a ring each five minutes, from 0 to 30.
    @Test func aLongLowRingsAtItsRepeatsAndNoMore() async {
        let p = await Pocket()
        for _ in 0..<30 {
            await p.read(50)
            p.sleep(15)
            await p.stopAlarm()
            p.sleep(45)
        }
        #expect(p.ios.sounded.count == 7, "\(p.ios.sounded)")
    }

    /// The next reading comes half a second before the repeat, with another value: the repeat rings all the same.
    @Test func aReadingJustBeforeTheRepeatDoesNotSilenceIt() async {
        let p = await Pocket()
        await p.read(50)
        p.sleep(10)
        await p.stopAlarm()
        p.sleep(289)
        p.clock.advance(by: 0.5)
        await p.read(48)
        p.sleep(10)
        await p.wake { $0.tick() }
        p.sleep(10)
        #expect(p.ios.sounded.count == 2, "\(p.ios.sounded)")
    }

    /// The app is slow in the background, so the alarm gets to iOS when its time is past: the notification sounds, and
    /// the alarm is set once more.
    @Test func aSlowPhoneRingsTheAlarmToo() async {
        let p = await Pocket()
        p.ios.takes = 3
        await p.read(50)
        p.ios.takes = 0
        p.sleep(20)
        #expect(p.ios.sounded == ["notification Very low", "alarm Very low"])
        await p.read(95)
        #expect(p.ios.ringing.isEmpty)
    }

    /// The same with another sound chosen in that moment: the alarm itself is set anew.
    @Test func anAlarmSetAnewJustBeforeItsTimeRings() async {
        let p = await Pocket()
        await p.read(50)
        p.sleep(10)
        await p.stopAlarm()
        p.sleep(289)
        p.clock.advance(by: 0.5)
        var s = AlertSettings()
        s.sounds.pack = "system"
        await p.wake { $0.settings(s) }
        p.sleep(10)
        await p.wake { $0.tick() }
        p.sleep(10)
        #expect(p.ios.sounded.count == 2, "\(p.ios.sounded)")
    }

    /// The low is over half a second before its repeat, which falls due while iOS is still being given the new plan.
    @Test func aRepeatDueWhileTheNewPlanIsSetDoesNotRingOn() async {
        let p = await Pocket()
        await p.read(50)
        p.sleep(10)
        await p.stopAlarm()
        p.sleep(289)
        p.clock.advance(by: 0.5)
        p.ios.takes = 1
        await p.read(95)
        p.ios.takes = 0
        p.sleep(5)
        #expect(p.ios.ringing.isEmpty && p.shown.isEmpty, "\(p.ios.sounded) \(p.shown)")
        #expect(p.ios.toCome.values.allSatisfy { $0.request.content.title == "No data" })
    }

    /// Nobody stops the first alarm: it rings on, and never a second beside it.
    @Test func neverTwoAlarmsAtOnce() async {
        let p = await Pocket()
        for _ in 0..<12 {
            await p.read(50)
            for _ in 0..<60 {
                p.sleep(1)
                #expect(p.ios.ringing.count <= 1)
            }
        }
    }

    @Test func noDataRingsWithSukraraDead() async {
        let p = await Pocket(likeAnAlarm)
        await p.read(110)
        p.sleep(19 * 60)
        #expect(p.ios.sounded.isEmpty)
        p.sleep(90)
        #expect(p.ios.sounded == ["alarm No data"])
        p.sleep(3600)
        #expect(p.ios.sounded.count == 2)
    }

    /// An update at night, seen on the simulator: every planned alarm is gone, and Sukrara doesn't run before it is opened.
    @Test func noDataRingsAfterAnUpdateToo() async {
        let p = await Pocket(likeAnAlarm)
        await p.read(110)
        p.sleep(600)
        p.ios.update()
        p.sleep(11 * 60)
        #expect(p.ios.sounded == ["notification No data"])
        await p.launch()
        p.sleep(30)
        #expect(p.ios.sounded.count == 1)
        #expect(p.shown == ["No data"])
    }

    /// Started again after an update, by the sensor or the person: the alarms iOS dropped are set again at once, before
    /// any reading.
    @Test func theFirstStartAfterAnUpdatePlansTheAlarmsAgain() async {
        let p = await Pocket(likeAnAlarm)
        await p.read(110)
        let before = p.ios.alarmsToCome
        #expect(!before.isEmpty)
        p.sleep(60)
        p.ios.update()
        p.sleep(60)
        await p.launch()
        #expect(p.ios.alarmsToCome.keys == before.keys)
    }

    /// Alarms turned off in Settings while Sukrara isn't open: iOS drops them, and the notifications sound.
    @Test func thePermissionForAlarmsTakenAway() async {
        let p = await Pocket(likeAnAlarm)
        await p.read(110)
        p.ios.alarmsAllowed = false
        p.ios.update()
        await p.read(110)
        #expect(p.ios.alarmsToCome.isEmpty)
        p.sleep(21 * 60)
        #expect(p.ios.sounded == ["notification No data"])
        p.clock.advance(by: 1)
        await p.read(50)
        #expect(p.ios.sounded.last == "notification Very low")
    }

    @Test func eachReadingMovesNoDataOn() async {
        let p = await Pocket()
        for _ in 0..<60 {
            await p.read(110)
            p.sleep(60)
        }
        #expect(p.ios.sounded.isEmpty)
        #expect(p.ios.toCome.count == 12)
        #expect(p.ios.toCome.values.map(\.at).min() == p.clock.now.addingTimeInterval(19 * 60))
    }

    /// Ended by iOS, started again by the sensor 25 min later: what rang isn't rung again, and goes with the reading.
    @Test func aRestartAfterTheRing() async {
        let p = await Pocket(likeAnAlarm)
        await p.read(110)
        p.sleep(25 * 60)
        #expect(p.ios.sounded.count == 1)
        await p.launch()
        p.sleep(30)
        #expect(p.ios.sounded.count == 1)
        #expect(p.shown == ["No data"])
        await p.read(112)
        #expect(p.ios.ringing.isEmpty && p.shown.isEmpty)
        // silent again within the hour, it is the same alert (SPEC §1): its repeat, an hour after the ring
        #expect(p.ios.toCome.values.map { $0.at.timeIntervalSince(p.clock.now) }.min() == 3270.0)
    }

    @Test func aRestartBeforeTheRingPlansNothingTwice() async {
        let p = await Pocket()
        await p.read(110)
        p.sleep(300)
        await p.launch()
        #expect(p.ios.toCome.count == 12)
        p.sleep(16 * 60)
        #expect(p.ios.sounded == ["notification No data"])
    }

    /// The new ring is there before the old one goes: Sukrara may be ended in between.
    /// (With seats nothing is removed, for each new one takes an old one's place: `noRingIsMissingWhileThePlanMovesOn`.)
    @Test(.enabled(if: !MadeUpIOS.isSeated)) func theNewPlanComesBeforeTheOldOneGoes() async {
        let p = await Pocket()
        await p.read(110)
        p.sleep(60)
        p.ios.asked = []
        await p.read(110)
        let removed = p.ios.asked.firstIndex(of: "remove") ?? 0
        #expect(removed > 0 && !p.ios.asked[removed...].contains("plan"))
    }

    @Test func anUnchangedPlanIsNotTouched() async {
        let p = await Pocket(likeAnAlarm)
        await p.read(110)
        p.ios.asked = []
        await p.wake { $0.tick() }
        #expect(p.ios.asked.isEmpty)
    }

    /// The sensor turns the iPhone away: what waits says it, and no alarm is touched. iOS may not answer in that short wake, and
    /// the notification that is left in an alarm's place is one that silent mode mutes.
    @Test func aReasonThatComesLaterTouchesNoAlarm() async {
        let p = await Pocket(likeAnAlarm)
        await p.read(110)
        let alarms = p.ios.alarmsToCome.mapValues(\.at)
        #expect(!alarms.isEmpty)
        p.ios.refusesAlarms = true
        await p.wake {
            $0.setWhy { .elsewhere(isSure: false) }
            $0.whyChanged()
        }
        #expect(p.ios.alarmsToCome.mapValues(\.at) == alarms)
        #expect(p.ios.alarmsToCome.values.allSatisfy { $0.title == "No data" })
        #expect(
            p.ios.toCome.values.allSatisfy { $0.request.content.title.hasSuffix("another phone may have the sensor") })
    }

    @Test func withoutPermissionForAlarmsTheNotificationSounds() async {
        let p = await Pocket(likeAnAlarm)
        p.ios.alarmsAllowed = false
        await p.read(50)
        #expect(p.ios.sounded == ["notification Very low"])
        #expect(p.ios.delivered.values.first?.interruptionLevel == .timeSensitive)
        await p.read(110)
        p.sleep(21 * 60)
        #expect(p.ios.sounded.last == "notification No data")
    }

    /// Alarms allowed, notifications not: the alarm rings and goes with the low.
    @Test func withoutPermissionForNotificationsTheAlarmRings() async {
        let p = await Pocket()
        p.ios.refusesNotifications = true
        await p.read(50)
        p.sleep(20)
        #expect(p.ios.sounded == ["alarm Very low"])
        await p.read(95)
        #expect(p.ios.ringing.isEmpty)
    }

    @Test func anAlarmIOSRefusesSoundsAsANotification() async {
        let p = await Pocket(likeAnAlarm)
        p.ios.refusesAlarms = true
        await p.read(50)
        #expect(p.ios.sounded == ["notification Very low"])
        p.sleep(60)
        await p.read(110)
        p.sleep(21 * 60)
        #expect(p.ios.sounded.last == "notification No data")
    }

    /// Room for three alarms only: the rest of the night rings by notification.
    @Test func tooManyAlarms() async {
        let p = await Pocket(likeAnAlarm, mostAlarms: 3)
        await p.read(110)
        p.sleep(4 * 3600 + 1260)
        #expect(p.ios.sounded.count == 5)
        #expect(p.ios.sounded.filter { $0.hasPrefix("alarm") }.count >= 1)
    }

    /// The clock put forward an hour: iOS's notification hasn't come, so Sukrara rings now, once.
    // MARK: iOS doesn't answer

    @Test func anAlarmWithoutAnAnswerSoundsAsANotification() async {
        let p = await Pocket()
        p.ios.silent = [.alarm]
        await p.read(50)
        #expect(p.ios.sounded.filter { $0.hasPrefix("notification") }.count == 1, "\(p.ios.sounded)")
        #expect(p.held == 0)
        // and what is to come: iOS rings it from the notification alone
        p.sleep(6 * 60)
        #expect(p.ios.sounded.filter { $0.hasPrefix("notification") }.count >= 2, "\(p.ios.sounded)")
    }

    /// iOS takes the alarm of a very low's repeat, but says so too late, or Sukrara had no turn since: it is there all the same. It
    /// isn't asked for again, and once the low is over it goes in that very turn: an alarm rings through silent mode.
    @Test(arguments: [true, false]) func anAlarmTakenLateGoesWithItsLow(_ isHeard: Bool) async {
        let p = await Pocket()
        p.ios.silent = [.alarm]
        await p.read(50)
        p.sleep(60)
        await p.read(50)
        await p.ios.answers(saying: isHeard)
        #expect(p.ios.alarmsToCome.values.map(\.title) == ["Very low"])
        p.sleep(60)
        if isHeard {
            let asked = p.ios.alarmsAsked
            await p.read(50)
            #expect(p.ios.alarmsAsked == asked)
            #expect(p.ios.alarmsToCome.values.map(\.title) == ["Very low"])
            p.sleep(60)
        }
        p.alerts.reading(Reading(t: p.clock.now, mgdl: 110, sensorRate: 0))
        #expect(p.ios.alarmsToCome.isEmpty && p.ios.ringing.isEmpty)
        await p.wake { _ in }
        let before = p.ios.sounded.count
        p.sleep(18 * 60)
        #expect(p.ios.sounded.count == before, "\(p.ios.sounded)")
    }

    /// The same one rings, and the person mutes the notification beside it: it is silent in that turn.
    @Test func anAlarmTakenLateIsMutedAtOnce() async {
        let p = await Pocket()
        p.ios.silent = [.alarm]
        await p.read(50)
        p.sleep(60)
        await p.read(50)
        await p.ios.answers(saying: false)
        p.sleep(4 * 60 + 5)
        #expect(p.ios.ringing.values.map(\.title) == ["Very low"], "\(p.ios.sounded)")
        p.alerts.perform(.mute(.low, minutes: 60))
        #expect(p.ios.ringing.isEmpty)
        await p.wake { _ in }
    }

    /// iOS didn't say whether it has the plan, and it hasn't: the next plan gives it again in its own turn, also when it says the same.
    @Test func aPlanWithoutAnAnswerIsGivenAgain() async {
        let p = await Pocket()
        p.ios.silent = [.add, .waiting]
        await p.read(50)
        p.ios.silent = []
        p.sleep(60)
        p.alerts.tick()
        #expect(p.ios.toCome.values.filter { $0.request.content.title == "Very low" }.count == 3)
        #expect(p.ios.toCome.values.contains { $0.request.content.title == "No data" })
        await p.wake { _ in }
    }

    /// Notifications not allowed, alarms yes: the alarm of a repeat that Sukrara rings itself isn't taken for that of an earlier one
    /// that iOS rang. It rings until somebody stops it.
    @Test func withoutPermissionForNotificationsARepeatRingsOn() async {
        let p = await Pocket()
        p.ios.refusesNotifications = true
        await p.read(50)
        p.sleep(10)
        await p.stopAlarm()
        p.sleep(50)
        for _ in 1..<10 {
            await p.read(50)
            p.sleep(60)
        }
        // iOS rang the alarm of the first repeat, nobody stopped it, and now the second is due
        #expect(p.ios.sounded.count == 2 && p.ios.ringing.count == 1, "\(p.ios.sounded)")
        await p.read(50)
        p.sleep(5)
        #expect(p.ios.sounded.count == 3 && p.ios.ringing.count == 1, "\(p.ios.sounded)")
        p.sleep(55)
        await p.read(50)
        #expect(p.ios.ringing.count == 1)
        p.sleep(60)
        await p.read(110)
        #expect(p.ios.ringing.isEmpty)
    }

    /// Whatever hangs, it comes to an end and everything is given back; answers again, all is well again.
    @Test(arguments: [[.add], [.waiting], [.alarm], [.add, .waiting, .alarm]] as [Set<MadeUpIOS.Question>])
    fileprivate func aCenterThatNeverAnswersHoldsNothing(_ silent: Set<MadeUpIOS.Question>) async {
        let p = await Pocket()
        p.ios.silent = silent
        for mgdl in [110, 64, 50, 50] {
            await p.read(mgdl)
            p.sleep(60)
        }
        #expect(p.held == 0)
        p.ios.silent = []
        p.sleep(120)
        await p.read(50)
        p.sleep(60)
        #expect(!p.ios.sounded.isEmpty)
        await p.read(110)
        p.sleep(15 * 60)
        #expect(p.ios.ringing.isEmpty, "\(p.ios.ringing.values) \(p.ios.sounded)")
        let before = p.ios.sounded.count
        p.sleep(4 * 60)
        #expect(p.ios.sounded.count == before, "\(p.ios.sounded)")
    }

    /// Readings come faster than iOS takes the plan: the new low doesn't wait for the old plan.
    @Test func aNewerPlanTakesOver() async {
        let p = await Pocket()
        p.ios.asked = []
        p.alerts.reading(Reading(t: p.clock.now, mgdl: 66, sensorRate: 0))
        p.alerts.reading(Reading(t: p.clock.now.addingTimeInterval(1), mgdl: 50, sensorRate: 0))
        await p.wake { _ in }
        #expect(p.ios.sounded.contains { $0.hasPrefix("alarm") || $0.hasPrefix("notification") })
        #expect(p.held == 0)
    }

    @Test func theClockPutForward() async {
        let p = await Pocket()
        await p.read(110)
        p.clock.set(forward: 3600)
        await p.wake { $0.tick() }
        p.sleep(5)
        #expect(p.ios.sounded == ["notification No data"])
    }

    @Test func theSourceStoppedLeavesNothing() async {
        let p = await Pocket(likeAnAlarm)
        await p.read(50)
        p.sleep(5)
        await p.wake { $0.resetMonitoring() }
        #expect(p.ios.toCome.isEmpty && p.ios.alarmsToCome.isEmpty && p.ios.ringing.isEmpty && p.shown.isEmpty)
    }

    // MARK: Sukrara gone for a while with an alert up (#406)

    /// iOS ended it, or an update did, and iOS rang on as planned. Back with the glucose in range: all that iOS showed and
    /// rings goes, also when what it rang last was *No data*, by which the low had ended already.
    @Test(arguments: [65, 50], [4, 12, 18, 25, 180])
    func nothingStaysOfALowThatIsOver(_ mgdl: Int, _ away: Int) async {
        let p = await Pocket()
        await p.read(mgdl)
        p.sleep(away * 60)
        let rang = p.ios.sounded.count
        await p.launch()
        // over 15 min old, a glucose is no longer now's
        let left = away <= 15 ? [mgdl == 50 ? "Very low" : "Low"] : away < 20 ? [] : ["No data"]
        #expect(p.shown == left)
        #expect(p.ios.ringing.isEmpty || left == ["Very low"], "\(p.ios.ringing.values.map(\.title))")
        p.sleep(60)
        await p.read(110)
        #expect(p.shown.isEmpty && p.ios.ringing.isEmpty, "\(p.shown) \(p.ios.ringing.values.map(\.title))")
        p.sleep(10 * 60)
        #expect(p.ios.sounded.count == rang, "\(p.ios.sounded)")
    }

    /// It lasts: there again once, and it rings as if Sukrara had been there, no more often and no less.
    @Test(arguments: [(3, 0), (12, 0), (18, 0), (25, 1), (180, 1)])
    func aLowThatLastsIsThereOnce(_ away: Int, _ rings: Int) async {
        let p = await Pocket()
        await p.read(50)
        p.sleep(away * 60)
        let rang = p.ios.sounded.count
        await p.launch()
        #expect(p.ios.sounded.count == rang, "\(p.ios.sounded)")
        p.sleep(10)
        await p.read(49)
        p.sleep(10)
        #expect(p.ios.sounded.count == rang + rings, "\(p.ios.sounded)")
        #expect(p.shown == ["Very low"] && p.ios.ringing.count <= 1)
        await p.read(110)
        #expect(p.shown.isEmpty && p.ios.ringing.isEmpty)
    }

    /// Two alerts up, and *No data* rings like an alarm too: both go, and it stays until something comes.
    @Test func ofMoreThanOneAlertAllThatAreOverGo() async {
        var s = likeAnAlarm
        s[.fallingFast].on = true
        let p = await Pocket(s)
        let falling = TrendRate.annotate([Reading(t: p.clock.now, mgdl: 50, sensorRate: -4)], setting: .sensor)
        await p.wake { $0.reading(falling[0]) }
        #expect(p.shown == ["Falling fast", "Very low"], "\(p.shown)")
        p.sleep(25 * 60)
        await p.launch()
        #expect(p.shown == ["No data"], "\(p.shown)")
        #expect(p.ios.ringing.values.allSatisfy { $0.title == "No data" })
        await p.read(110)
        #expect(p.shown.isEmpty && p.ios.ringing.isEmpty)
    }

    /// No data while an alarm of a low rings nobody stopped: the low's stays, never both.
    @Test func theWorseAlarmStays() async {
        let p = await Pocket(likeAnAlarm)
        await p.read(50)
        p.sleep(22 * 60)
        #expect(p.ios.ringing.count <= 2)
        await p.wake { $0.tick() }
        #expect(p.ios.ringing.count <= 1)
    }
}

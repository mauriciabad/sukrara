// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import OSLog
import SukraraCore
import SukraraGraph
@preconcurrency import WatchConnectivity

/// The iPhone's end of the line to its Apple Watch. It is told last, once what must ring is with iOS and the widgets have
/// theirs, and hands everything over to its own queue: `WCSession` can stand still for seconds. Never
/// `updateApplicationContext`: it held up the main thread of other glucose apps until iOS ended them.
///
/// A build without the watch app (`SUKRARA_WATCH`, Config/App.xcconfig) sends nothing.
final class WatchLink {
    static let shared = WatchLink()

    /// The report's numbers, counted over the whole history.
    var counts: () async -> [GlucoseReport.Counted] = { [] }
    /// What can be logged from the watch now.
    var offers: () -> WatchLogging? = { nil }
    /// How the alerts stand.
    var bells: () -> WatchBell? = { nil }
    /// The watch said what it opens on.
    var watchOpensOn: (WatchOpensOn) async -> Void = { _ in }
    /// They are counted again after this long, for an open app or with the next message.
    static let countsEvery: TimeInterval = 30 * 60

    #if WATCH
        /// This build brings the watch app along.
        static let isInThisBuild = true
        private let line: WatchLine? = .shared
    #else
        static let isInThisBuild = false
        private let line: WatchLine? = nil
    #endif
    private weak var desk: WatchDesk?
    private var counted: (at: Date, whose: String, report: [GlucoseReport.Counted])?
    private var newest = 0

    /// Who does what is pressed on the watch.
    func connect(_ desk: WatchDesk) {
        guard let line else { return }
        self.desk = desk
        Task { await line.take(acts: { await desk.take($0, atOnce: $1) }) }
    }

    /// What stands now; it comes back at once.
    func tell(_ facts: OutsideFacts, _ card: WidgetSnapshot?) {
        guard let line else { return }
        newest += 1
        let mine = newest
        var stand = WatchFeed.Stand(card, alerts: facts.alerts)
        stand.opensOn = facts.look.watchOpensOn
        let night = facts.night
        let release = ThisApp.time.take("watch")
        Task {
            defer { release() }
            await desk?.remind()
            guard await line.hasWatch(), mine == newest else { return }
            let whose = facts.glucose.history ?? ""
            let log = offers()
            stand.log = "\(log?.whose ?? "") \(log?.no.map { "\($0)" } ?? "")"
            let bell = bells()
            stand.bell = bell?.stand
            await line.take(
                .init(
                    card: card, report: counted?.whose == whose ? counted?.report ?? [] : [], log: log, bell: bell,
                    stand: stand),
                night: night)
            // a month and more of readings: after the message, and seldom
            guard counted?.whose != whose || Date.now.timeIntervalSince(counted?.at ?? .distantPast) > Self.countsEvery
            else { return }
            let report = card == nil ? [] : await counts()
            counted = (.now, whose, report)
            guard mine == newest else { return }
            await line.take(.init(card: card, report: report, log: log, bell: bells(), stand: stand), night: night)
        }
    }
}

/// Everything asked of `WCSession`, one after the other on a queue of its own. It is the only one: a session has one delegate.
actor WatchLine {
    /// Made, and the session with it, by the first who needs it.
    static let shared = WatchLine()

    nonisolated struct Told: Sendable {
        var card: WidgetSnapshot?
        var report: [GlucoseReport.Counted]
        var log: WatchLogging?
        var bell: WatchBell?
        var stand: WatchFeed.Stand
    }

    private let queue = DispatchSerialQueue(label: "app.mauri.sukrara.watch", qos: .utility)
    nonisolated var unownedExecutor: UnownedSerialExecutor { queue.asUnownedSerialExecutor() }

    private let ears = Ears()
    private var feed = WatchFeed()
    private var told: Told?
    private var night = (from: 23 * 60, to: 7 * 60)
    /// Watches that asked before anything stood.
    private var asking: [@Sendable (Data?) -> Void] = []
    /// What the watch was pressed for, and whether it came at once.
    typealias Acts = @Sendable (Data, Bool) async -> Data?
    private var acts: Acts?
    /// Those that came before anybody was there to do them: iOS brings each only once.
    private var early: [(Data, answer: (@Sendable (Data?) -> Void)?)] = []
    private var tells: (@Sendable (WatchState) -> Void)?
    /// What the watch opens on, as it said when it asked.
    private var theirs: WatchOpensOn?
    private static let log = Logger(subsystem: SukraraIDs.appBundleID, category: "watch")

    private init() {
        ears.asked = { [weak self] opensOn, answer in
            Task { [weak self] in if let self { await self.answer(opensOn, answer) } else { answer(nil) } }
        }
        ears.pressed = { [weak self] data, answer in
            Task { [weak self] in if let self { await self.pressed(data, answer) } else { answer?(nil) } }
        }
        ears.got = { [weak self] in Task { [weak self] in await self?.got() } }
        ears.changed = { [weak self] in Task { [weak self] in await self?.again() } }
        // its answer comes on a thread of iOS's. The first who needs the line is the start of the app, on the main thread: iOS is asked
        // nothing there
        queue.async { [ears] in
            guard WCSession.isSupported() else { return }
            WCSession.default.delegate = ears
            WCSession.default.activate()
        }
    }

    private var session: WCSession? {
        let s = WCSession.default
        return WCSession.isSupported() && s.activationState == .activated && s.isPaired && s.isWatchAppInstalled
            ? s : nil
    }

    func hasWatch() -> Bool {
        session != nil || WCSession.isSupported() && WCSession.default.activationState != .activated
    }

    func take(acts: @escaping Acts) {
        self.acts = acts
        let early = early
        self.early = []
        for (data, answer) in early { pressed(data, answer) }
    }

    /// Something was pressed on the watch. Away from here: the log may ask a site, and the glucose goes on meanwhile. `answer`: the watch
    /// waits for it; nil = iOS's queue brought it, and its answer goes the same way.
    private func pressed(_ data: Data, _ answer: (@Sendable (Data?) -> Void)?) {
        guard let acts else { return early.append((data, answer)) }
        Task {
            let said = await acts(data, answer != nil)
            if let answer { answer(said) } else if let said { tell(said) }
        }
    }

    private func tell(_ said: Data) { session?.transferUserInfo([WatchSaid.key: said]) }

    func take(_ new: Told, night: (from: Int, to: Int)) {
        let isReport =
            told?.stand == new.stand && told?.card?.data.latest == new.card?.data.latest && told?.report != new.report
        (told, self.night) = (new, night)
        let waiting = asking
        asking = []
        for answer in waiting { self.answer(theirs, answer) }
        send(alsoTheSame: isReport)
    }

    /// `alsoTheSame`: an open app hears it though nothing of the glucose is new.
    private func send(alsoTheSame: Bool = false) {
        guard let session, let told else { return }
        let link = WatchFeed.Link(
            isInFront: session.isReachable, isOnFace: session.isComplicationEnabled,
            left: session.remainingComplicationUserInfoTransfers)
        var ways = feed.ways(told.stand, reading: told.card?.data.latest?.t, link, now: .now, night: night)
        if alsoTheSame, link.isInFront { ways.insert(.message) }
        guard !ways.isEmpty, let bytes = message(told) else { return }
        let envelope = [WatchMessage.key: bytes]
        if ways.contains(.message) {
            // `@Sendable`: iOS calls it on a thread of its own, and one that belonged to this actor would end the app there
            session.sendMessage(envelope, replyHandler: nil) { @Sendable error in
                Self.log.info("not heard: \(error.localizedDescription, privacy: .public)")
            }
        }
        if ways.contains(.face) {
            session.transferCurrentComplicationUserInfo(envelope)
        }
        if ways.contains(.queue) {
            // only the newest one waits
            for old in session.outstandingUserInfoTransfers
            where !old.isCurrentComplicationInfo && old.userInfo[WatchMessage.key] != nil {
                old.cancel()
            }
            session.transferUserInfo(envelope)
        }
    }

    /// The watch app was opened, or looks by itself: what stands now goes back as the answer.
    private func answer(_ opensOn: WatchOpensOn?, _ answer: @escaping @Sendable (Data?) -> Void) {
        theirs = opensOn
        guard let told else {
            // iOS started Sukrara for this: its first word comes in a moment
            asking.append(answer)
            let count = asking.count
            Task {
                try? await Task.sleep(for: .seconds(8))
                if asking.count == count {
                    let late = asking
                    asking = []
                    for answer in late { answer(nil) }
                }
            }
            return
        }
        feed.answered(told.stand, reading: told.card?.data.latest?.t)
        answer(message(told))
        got()
        if told.stand.opensOn == nil, let opensOn {
            Task { @MainActor in await WatchLink.shared.watchOpensOn(opensOn) }
        }
    }

    /// The watch came near, was paired anew or has another face.
    private func again() {
        tellState()
        send()
    }

    /// A message arrived there.
    private func got() {
        UserDefaults.standard.set(Date.now.timeIntervalSince1970, forKey: Self.gotKey)
        tellState()
    }

    /// How the watch stands, now and whenever that changes.
    func tellState(_ tell: @escaping @Sendable (WatchState) -> Void) {
        tells = tell
        tellState()
    }

    private func tellState() {
        // before the session is active `isPaired` means nothing: what was known stays
        guard WCSession.isSupported(), WCSession.default.activationState == .activated else { return }
        let s = WCSession.default
        let got = UserDefaults.standard.double(forKey: Self.gotKey)
        let state = WatchState(
            isPaired: s.isPaired, hasSukrara: s.isPaired && s.isWatchAppInstalled,
            got: got > 0 ? Date(timeIntervalSince1970: got) : nil)
        UserDefaults.standard.set(state.hasSukrara, forKey: Self.thereKey)
        tells?(state)
    }

    /// Sukrara is on a paired watch, as iOS said last, also before it says so anew after a start; it never said = no.
    nonisolated static var hasSukrara: Bool { UserDefaults.standard.bool(forKey: thereKey) }
    private static let thereKey = "watch.there"

    private func message(_ told: Told) -> Data? {
        let defaults = UserDefaults.standard
        let count = defaults.integer(forKey: Self.countKey) + 1
        defaults.set(count, forKey: Self.countKey)
        let m = WatchMessage(
            count: count, sent: Date.now.timeIntervalSince1970, card: told.card, report: told.report,
            log: told.log, bell: told.bell, opensOn: told.stand.opensOn)
        do { return try m.packed() } catch {
            Self.log.error("no message: \(error, privacy: .public)")
            return nil
        }
    }

    private static let countKey = "watch.count"
    private static let gotKey = "watch.got"
}

/// iOS calls these on threads of its own.
nonisolated private final class Ears: NSObject, WCSessionDelegate, @unchecked Sendable {
    /// Set once, before the session is activated.
    var asked: @Sendable (WatchOpensOn?, @escaping @Sendable (Data?) -> Void) -> Void = { $1(nil) }
    /// iOS brought it a message that waited.
    var got: @Sendable () -> Void = {}
    var pressed: @Sendable (Data, (@Sendable (Data?) -> Void)?) -> Void = { $1?(nil) }
    var changed: @Sendable () -> Void = {}

    func session(_ session: WCSession, activationDidCompleteWith state: WCSessionActivationState, error: (any Error)?) {
        changed()
    }

    // another watch: the session is made anew for it
    func sessionDidBecomeInactive(_ session: WCSession) {}
    func sessionDidDeactivate(_ session: WCSession) { session.activate() }
    func sessionWatchStateDidChange(_ session: WCSession) { changed() }
    func sessionReachabilityDidChange(_ session: WCSession) { changed() }

    func session(
        _ session: WCSession, didFinish transfer: WCSessionUserInfoTransfer, error: (any Error)?
    ) {
        if error == nil { got() }
    }

    func session(
        _ session: WCSession, didReceiveMessage message: [String: Any], replyHandler: @escaping ([String: Any]) -> Void
    ) {
        nonisolated(unsafe) let reply = replyHandler
        if let acts = message[WatchParcel.key] as? Data {
            return pressed(acts) { reply($0.map { [WatchSaid.key: $0] } ?? [:]) }
        }
        let opensOn = (message[WatchMessage.opensOnKey] as? String).flatMap(WatchOpensOn.init)
        asked(opensOn) { reply($0.map { [WatchMessage.key: $0] } ?? [:]) }
    }

    func session(_ session: WCSession, didReceiveUserInfo info: [String: Any]) {
        if let acts = info[WatchParcel.key] as? Data { pressed(acts, nil) }
    }
}

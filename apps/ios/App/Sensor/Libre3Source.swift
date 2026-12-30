// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraSensor
import UIKit

/// The FreeStyle Libre 3 / 3 Plus this iPhone reads itself. The package has the sensor's language and the link; here are
/// iOS's scan sheet, the account and the words of the seam.
///
/// Make it and call `start` in the app's `init`, before anything waits: iOS starts the app in the background for the
/// sensor's Bluetooth, and gives the event only to who is there at once.
final class Libre3Source: SensorSource {
    private static let folder = URL.applicationSupportDirectory.appending(path: "Sensor", directoryHint: .isDirectory)
    /// What a person can send when a scan or the readings fail (`SensorLogPage`).
    static let log = SensorLog(folder: folder)
    /// A short loss of the link is no news.
    private static let quietAfter: TimeInterval = 180
    /// Nor is the moment a link takes, when the app was just opened and the last reading is older than that.
    private static let linkTakes: TimeInterval = 20
    /// After its warm-up: it should have worked by then.
    private static let firstTakes: TimeInterval = 300

    let kind = SourceKind.sensor
    private let reader: Libre3Reader
    private let tags = SensorTagReader { Libre3Source.log.add($0) }
    private var tell: ((SourceNews) -> Void)?
    private var newest: Date?
    private var quiet: Task<Void, Never>?
    /// Since when it isn't heard; nil while it is.
    private var unheardSince: Date?
    private var awake: (() -> Void)?
    /// The last reason that was told.
    private var why = WhyFacts()
    /// The log says when Sukrara was on the screen, for iOS says a sensor's name only then; and the package has to know when it
    /// left it.
    private var screen: [Task<Void, Never>] = []

    init() {
        let info = Bundle.main.infoDictionary
        var system = utsname()
        uname(&system)
        let model = withUnsafeBytes(of: &system.machine) { String(decoding: $0.prefix { $0 != 0 }, as: UTF8.self) }
        Self.log.add(
            "— Sukrara \(info?["CFBundleShortVersionString"] ?? "") (\(info?["CFBundleVersion"] ?? "")), "
                + "iOS \(UIDevice.current.systemVersion), \(model) —")
        #if DEBUG && targetEnvironment(simulator)
            if let maker = SimulatedSensor.maker {
                reader = Libre3Reader(folder: Self.folder, log: Self.log, simulated: maker)
                reader.wake()
                return
            }
        #endif
        reader = Libre3Reader(folder: Self.folder, log: Self.log)
        reader.wake()
    }

    // MARK: LiveSource

    func start(since: Date?, telling tell: @escaping (SourceNews) -> Void) {
        self.tell = tell
        newest = since
        screen = [
            Self.each(UIApplication.didBecomeActiveNotification) { Self.log.add("Sukrara is on the screen") },
            Self.each(UIApplication.didEnterBackgroundNotification) { [reader] in
                Self.log.add("Sukrara left the screen")
                reader.leftTheScreen()
            },
        ]
        reader.start(fromNothing: since == nil) { [weak self] in self?.take($0) }
    }

    private static func each(_ name: Notification.Name, _ then: @escaping @MainActor () -> Void) -> Task<Void, Never> {
        Task {
            for await _ in NotificationCenter.default.notifications(named: name).map({ _ in () }) { then() }
        }
    }

    func stop() async {
        tell = nil
        quiet?.cancel()
        screen.forEach { $0.cancel() }
        reader.stop()
        sleep()
    }

    func look() { reader.look() }

    private func take(_ news: ReaderNews) {
        switch news {
        case .scanned: tell?(.scanned)
        case .readings(let readings):
            // no reading is of a time to come: that one is from before the clock was set back
            newest = max(min(newest ?? .distantPast, .now), readings.map(\.t).max() ?? .distantPast)
            // the wake doesn't end before they are on the disk and judged
            let release = ThisApp.time.take("reading", anew: true)
            guard let tell else { return release() }
            tell(.readings(readings))
            tell(.stored { release() })
        case .kept(let done): tell?(.stored(done))
        case .said(let live, let fives):
            guard let tell else { return }
            tell(
                .said(
                    SensorSaid(live: live.map(Self.value), fives: fives.map(Self.value)),
                    done: ThisApp.time.take("libreview")))
        case .resent(let from): tell?(.resent(from: from))
        case .heard(let at):
            tell?(.answered(at))
            sayRefused()
        case .facts(let facts):
            tell?(
                .sensor(
                    facts.map {
                        SensorInfo(
                            start: $0.start.timeIntervalSince1970, end: $0.end.timeIntervalSince1970,
                            warmupEnd: $0.warmupEnd.timeIntervalSince1970, renew: .here,
                            endedAt: $0.ended?.timeIntervalSince1970)
                    }))
            tell?(
                .worn(
                    facts.map {
                        WornSensor(
                            serial: $0.serial, start: $0.start, warmupEnd: $0.warmupEnd, end: $0.end,
                            scanned: $0.scanned)
                    }))
        case .state(let state):
            quiet?.cancel()
            switch state {
            case .searching, .connecting: break
            default: unheardSince = nil
            }
            say(state)
            // iOS gives a woken app some ten seconds: enough for a value, not always for a new link
            if case .connecting = state { stayAwake() } else { sleep() }
        }
    }

    private static func value(_ said: MinuteValue) -> SensorSaid.Value {
        SensorSaid.Value(minute: said.minute, mgdl: said.mgdl, at: said.at, rate: said.rate)
    }

    private func say(_ now: WhyFacts) {
        let before = why
        why = now
        why.isRefused = reader.refusedSince != nil
        guard let tell else { return }
        tell(.why(why))
        guard why.isRefused != before.isRefused || why.state == .sensorTaken else { return }
        // what iOS rings later has to say it, and is given to it now: a sensor that is linked elsewhere wakes nobody again
        let release = ThisApp.time.take("refused")
        tell(.stored { release() })
    }

    /// The sensor turned this iPhone away, or lets it in again. Home waits with it until readings are missing (`sayQuiet`).
    private func sayRefused() {
        guard why.isRefused != (reader.refusedSince != nil) else { return }
        var now = why
        if now.state == .sensorElsewhere { now.state = .sensorQuiet }
        say(now)
    }

    private func say(_ state: ReaderState) {
        let first = reader.firstReading
        switch state {
        case .live: say(WhyFacts())
        case .none: say(WhyFacts(state: .sensorQuiet))
        case .bluetoothOff: say(WhyFacts(state: .bluetoothOff, since: newest, isFirst: first != nil))
        case .bluetoothRefused: say(WhyFacts(state: .bluetoothRefused, since: newest, isFirst: first != nil))
        case .searching, .connecting:
            if let first { return say(first) }
            sayRefused()
            let since = unheardSince ?? .now
            unheardSince = since
            if let end = reader.facts?.warmupEnd, end > .now {
                // it warms up by its own clock, near this iPhone or not
                say(WhyFacts(state: .warmUp, until: end))
                sayQuiet(at: end + Self.firstTakes)
            } else {
                sayQuiet(at: max(since + Self.linkTakes, (newest ?? since) + Self.quietAfter))
            }
        case .warmingUp(let until):
            if let first { return say(first) }
            say(WhyFacts(state: .warmUp, until: until))
        case .ended(let at): say(WhyFacts(state: .sensorEnded, since: at))
        case .taken: say(WhyFacts(state: .sensorTaken, since: newest, isFirst: first != nil))
        }
    }

    /// From the scan to the first reading; said anew when it takes too long, and when the warm-up is over.
    private func say(_ first: FirstReading) {
        let ready = reader.facts?.warmupEnd
        switch first.stage {
        case .warmingUp: say(WhyFacts(state: .warmUp, until: ready, isFirst: true))
        case .looking, .connected:
            if first.isLate, reader.refusedSince != nil {
                return say(WhyFacts(state: .sensorElsewhere, since: newest, isFirst: true))
            }
            let link = FirstLink(
                isConnected: first.stage == .connected, isLate: first.isLate, tookOver: first.tookOver,
                ready: ready.flatMap { $0 > .now ? $0 : nil })
            say(WhyFacts(state: .connecting(link), isFirst: true))
        }
        guard let next = first.next else { return }
        quiet = Task { [weak self] in
            try? await Task.sleep(for: .seconds(max(0.1, next.timeIntervalSinceNow)))
            guard !Task.isCancelled, let self, let now = reader.firstReading else { return }
            say(now)
        }
    }

    private func sayQuiet(at time: Date) {
        quiet = Task { [weak self] in
            try? await Task.sleep(for: .seconds(max(0, time.timeIntervalSinceNow)))
            guard !Task.isCancelled, let self else { return }
            say(
                WhyFacts(
                    state: reader.refusedSince == nil ? .sensorQuiet : .sensorElsewhere, since: newest,
                    listensSince: unheardSince))
        }
    }

    private func stayAwake() {
        if awake == nil { awake = ThisApp.time.take("sensor") }
    }

    private func sleep() {
        awake?()
        awake = nil
    }

    // MARK: SensorSource

    var isPaired: Bool { reader.pairing != nil }

    func scan() async -> Result<ScanOutcome, Refusal> {
        Self.log.add("scan: asked for")
        guard SensorTagReader.isAvailable else {
            Self.log.add("scan: no NFC on this device")
            return .failure(.noNfc)
        }
        let account = reader.account
        // a scan that takes over ends the other phone's readings: whatever this one still lacks comes first
        if account != nil {
            do { try await reader.prepare() } catch { return .failure(.offline) }
        }
        let scan = Libre3Scan(account: account, log: Self.log.add)
        var isTaken = false
        // the takeover was sent and nothing came back: it may have happened
        var isUnsure = false
        let result = await tags.scan { [reader] tag, command in
            let result = try await scan.run { code, parameters in
                let changes = Libre3Scan.changesTheSensor(code)
                if changes { isUnsure = true }
                let answer = try await command(code, parameters)
                if changes { isUnsure = false }
                return answer
            }
            // saved while the phone is still at the sensor: this PIN is said once
            if case .paired(var pairing, _) = result {
                isTaken = true
                pairing.tag = tag.isEmpty ? nil : tag
                if !reader.take(pairing) { Self.log.add("scan: the pairing lasts only until the app ends") }
            }
            return result
        }
        // the sheet was closed, or its time was over, as the sensor answered: it is this iPhone's all the same
        if isTaken { return .success(.paired) }
        if isUnsure { return .failure(.noAnswer) }
        switch result {
        case .success(.paired): return .success(.paired)
        case .success(.needsAccount(let isNew)): return .success(isNew ? .newNeedsAccount : .libreAppHasIt)
        case .success(.otherAccount):
            // the next scan asks for the other account
            try? reader.keep(account: nil)
            return .failure(.otherAccount)
        case .success(.ended): return .failure(.sensorEnded)
        case .success(.libre2): return .failure(.libre2)
        case .success(.notASensor), .success(.unsupported): return .failure(.notASensor)
        case .success(.failed), .failure(.other): return .failure(.noAnswer)
        case .failure(.timedOut): return .failure(.timedOut)
        case .failure(.closed): return .failure(.cancelled)
        case .failure(.notAllowed), .failure(.noRadio): return .failure(.noNfc)
        }
    }

    private static var libreView: LibreViewSignIn {
        #if DEBUG && targetEnvironment(simulator)
            if SimulatedSensor.isThere { return LibreViewSignIn(http: SimulatedSensor.libreView, log: log.add) }
        #endif
        return LibreViewSignIn(log: log.add)
    }

    func signInToLibreView(email: String, password: String) async -> Answer {
        switch await Self.libreView.signIn(email: email, password: password) {
        case .success(let account):
            do {
                try reader.keep(account: account)
                return .success(())
            } catch {
                Self.log.add("the account couldn't be saved")
                return .failure(.notStored)
            }
        case .failure(.wrongPassword): return .failure(.refused)
        case .failure(.terms): return .failure(.terms)
        case .failure(.tooManyTries): return .failure(.tooManyTries)
        case .failure(.maintenance): return .failure(.maintenance)
        case .failure(.offline): return .failure(.offline)
        case .failure(.other): return .failure(.noAnswer)
        }
    }

    func forget() async { reader.forget() }

    func resend(from minute: Int) { reader.resend(from: minute) }
}

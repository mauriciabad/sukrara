// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import RoundWhiteDiscKit
import SukraraCore

/// Where the reading of the sensor stands.
public enum ReaderState: Equatable, Sendable {
    /// No sensor was scanned.
    case none
    case bluetoothOff
    case bluetoothRefused
    /// Not connected: it isn't near, or it is being looked for the first time.
    case searching(isFirst: Bool)
    /// Connected; no value yet.
    case connecting(isFirst: Bool)
    case warmingUp(until: Date)
    case live
    case ended(Date)
    /// Another phone or app scanned it since.
    case taken
}

/// The sensor's facts as the card needs them; nil until its start is known.
public struct SensorFacts: Equatable, Sendable {
    public var start: Date
    public var warmupEnd: Date
    public var end: Date
    /// When it said that it ended.
    public var ended: Date?
    /// Which one it is, never for a log.
    public var serial: String
    /// When it was scanned here last; nil = not known.
    public var scanned: Date?
}

#if DEBUG
    /// The keys of a simulated sensor as libre3sim gives them, both JSON: the app's credential, and what signs the sensors.
    public struct SimulatedMaker {
        let credential: Data
        let signingKey: Data

        public init(credential: Data, signingKey: Data) {
            self.credential = credential
            let key = try? JSONDecoder().decode([String: String].self, from: signingKey)["publicKey"]
            self.signingKey = key.flatMap { Data(hex: $0) } ?? Data()
        }
    }
#endif

public enum ReaderNews: Sendable {
    /// A sensor was scanned and is this iPhone's from now on, the one of before or another. Before anything is told of it.
    case scanned
    case state(ReaderState)
    case facts(SensorFacts?)
    /// It answered; a value may not have come with it.
    case heard(Date)
    case readings([Reading])
    /// What it said in its own words, after the readings made of it: a live value with the number that it gave, and 5-minute
    /// values, whether told before or not.
    case said(live: MinuteValue?, fives: [MinuteValue])
    /// All that it keeps from that minute on came again (`resend`), and was said.
    case resent(from: Int)
    /// Run it once all told before is kept: until then the reader asks the sensor for it again after a restart.
    case kept(@MainActor () -> Void)
}

/// The sensor this iPhone reads: its pairing in the Keychain, the link that is always kept, and what comes of it.
public final class Libre3Reader {
    private static let pairingName = "pairing"
    private static let accountName = "libreview-account"

    private let secrets: any SecretStore
    private let progressFile: URL
    private let credential: AppCredential
    private let trusted: [Data]
    private let clock: SensorClock
    private let makeRadio: (@escaping (String) -> Void) -> any SensorRadio
    private let attach: (any SensorRadio, LinkKeeper) -> Void
    private let later: Later
    public let log: SensorLog
    private var tell: (ReaderNews) -> Void = { _ in }

    public private(set) var pairing: SensorPairing?
    /// The Keychain couldn't be read yet (the phone wasn't unlocked since it started): there may be a sensor.
    private var isBlind = false
    /// What was told, kept or not.
    private var progress = SensorProgress()
    /// Another sensor, or everything wanted anew: what was told before counts no more.
    private var era = 0
    private var keeper: LinkKeeper?
    private var driver: Libre3Driver?
    private var takenAt: TimeInterval = 0
    private var state = ReaderState.none
    /// Since when it isn't connected; nil while it is.
    private var lost: TimeInterval?
    /// When it came back after more than a moment.
    private var back: TimeInterval?
    private var isStarted = false

    /// The real one: everything in `folder` and the Keychain.
    public convenience init(folder: URL, log: SensorLog) {
        self.init(
            folder: folder, secrets: Keychain(), credential: AppCredential(folder: folder, log: log.add),
            trusted: Libre3PatchSigningKey.known, log: log, makeRadio: { BluetoothRadio(log: $0) },
            attach: { ($0 as? BluetoothRadio)?.delegate = $1 })
    }

    #if DEBUG
        /// The same with a simulated sensor's maker in the place of the real one.
        public convenience init(folder: URL, log: SensorLog, simulated: SimulatedMaker) {
            self.init(
                folder: folder, secrets: Keychain(),
                credential: AppCredential(
                    folder: folder, log: log.add, known: AppCredential.parse(simulated.credential)),
                trusted: [simulated.signingKey], log: log, makeRadio: { BluetoothRadio(log: $0) },
                attach: { ($0 as? BluetoothRadio)?.delegate = $1 })
        }
    #endif

    init(
        folder: URL, secrets: any SecretStore, credential: AppCredential, trusted: [Data], log: SensorLog,
        clock: SensorClock = .phone,
        later: @escaping Later = LinkKeeper.onMain,
        makeRadio: @escaping (@escaping (String) -> Void) -> any SensorRadio,
        attach: @escaping (any SensorRadio, LinkKeeper) -> Void
    ) {
        self.secrets = secrets
        self.credential = credential
        self.trusted = trusted
        self.log = log
        self.clock = clock
        self.later = later
        self.makeRadio = makeRadio
        self.attach = attach
        progressFile = folder.appending(path: "sensor-progress.json")
        load()
    }

    private func load() {
        do {
            pairing = try secrets.read(Self.pairingName).map { try JSONDecoder().decode(SensorPairing.self, from: $0) }
            isBlind = false
        } catch {
            isBlind = !(error is DecodingError)
            log.add("the saved sensor can't be read, \(error.short)")
        }
        progress =
            (try? Data(contentsOf: progressFile))
            .flatMap { try? JSONDecoder().decode(SensorProgress.self, from: $0) } ?? SensorProgress()
    }

    private func save(_ change: (inout SensorPairing) -> Void) {
        guard var pairing else { return }
        change(&pairing)
        guard pairing != self.pairing else { return }
        self.pairing = pairing
        store()
    }

    @discardableResult
    private func store() -> Bool {
        do {
            try secrets.write(JSONEncoder().encode(pairing), Self.pairingName)
            return true
        } catch {
            log.add("the sensor couldn't be saved, \(error.short)")
            return false
        }
    }

    /// The file says a minute was told only once whoever was told has it on the disk: iOS may end the app in between, and
    /// the sensor still has it then.
    private func told(_ progress: SensorProgress) {
        self.progress = progress
        let now = era
        tell(
            .kept { [weak self] in
                guard let self, era == now else { return }
                write(progress)
            })
    }

    /// Nothing was told yet of the sensor `mark`; what is still on its way to the disk for the one before comes too late.
    private func startAnew(_ mark: String) {
        era += 1
        progress = SensorProgress(sensor: mark)
        write(progress)
    }

    private func write(_ progress: SensorProgress) {
        #if os(iOS)
            let how: Data.WritingOptions = [.atomic, .completeFileProtectionUntilFirstUserAuthentication]
        #else
            let how: Data.WritingOptions = .atomic
        #endif
        try? JSONEncoder().encode(progress).write(to: progressFile, options: how)
    }

    // MARK: the account

    /// The LibreView account's id; nil = never signed in on this iPhone.
    public var account: String? {
        (try? secrets.read(Self.accountName)).flatMap { $0.flatMap { String(data: $0, encoding: .utf8) } }
    }

    public func keep(account: String?) throws {
        if let account {
            try secrets.write(Data(account.utf8), Self.accountName)
        } else {
            try secrets.remove(Self.accountName)
        }
    }

    // MARK: reading

    /// Call it while the app launches, before anything waits: iOS gives a woken app its Bluetooth events only then.
    /// `fromNothing`: whoever keeps the readings has none of this sensor, so all that it still has is wanted.
    public func start(fromNothing: Bool = false, telling tell: @escaping (ReaderNews) -> Void) {
        self.tell = tell
        isStarted = true
        if isBlind { load() }
        // without a sensor there is nothing to ask for, and one that comes back still knows what was told
        if fromNothing, let mark = pairing?.mark { startAnew(mark) }
        tell(.facts(facts))
        connect()
    }

    public func stop() {
        isStarted = false
        tell = { _ in }
        disconnect()
    }

    /// The app came to the front, or iOS gave it a moment.
    public func look() {
        guard isStarted else { return }
        if isBlind {
            load()
            tell(.facts(facts))
        }
        if keeper == nil { return connect() }
        if let driver, driver.isLate {
            log.add("no glucose for a while: connecting again")
            keeper?.reconnect()
        }
        // someone else's by all signs, but the person opened the app: one more try now and then
        if state == .taken, clock.now() - takenAt > 600 {
            log.add("trying once more")
            // not again with every glance: it would drop the link in the middle of its handshake
            takenAt = clock.now()
            disconnect()
            connect()
        }
        keeper?.look()
    }

    /// Somebody lacks the sensor's 5-minute values from that minute of its life on: it is asked for them once nothing else is asked,
    /// at most once in a connection if it doesn't send them. Without a connection nothing happens: ask again.
    public func resend(from minute: Int) { driver?.resend(from: minute) }

    /// iOS tells no names from now on, and may let the app sleep.
    public func leftTheScreen() { keeper?.leftTheScreen() }

    private func disconnect() {
        let keeper = keeper
        self.keeper = nil
        driver = nil
        keeper?.close()
    }

    private var radio: (any SensorRadio)?

    /// At launch, before anything is read from the disk: iOS has events for who is there at once. Only with a sensor, for
    /// it makes iOS ask for Bluetooth.
    public func wake() {
        if pairing != nil, radio == nil { radio = makeRadio(log.add) }
    }

    private func connect() {
        guard isStarted, let pairing else { return set(.none) }
        if let ended = pairing.ended, clock.now() - ended > 3600 {
            // it said so, and had its last wait
            return set(.ended(Date(timeIntervalSince1970: ended)))
        }
        guard let identity = credential.saved() else {
            log.add("the app credential isn't on this iPhone: fetching it")
            Task { if (try? await credential.load()) != nil { connect() } }
            return
        }
        guard keeper == nil else { return }
        let radio = radio ?? makeRadio(log.add)
        self.radio = radio
        let keeper = LinkKeeper(radio: radio, clock: clock, later: later, log: log.add)
        attach(radio, keeper)
        let driver = Libre3Driver(
            pairing: pairing, credential: identity, trusted: trusted, progress: progress, events: events, clock: clock,
            log: log.add)
        self.keeper = keeper
        self.driver = driver
        log.add("reading sensor \(pairing.shortSerial)" + (pairing.key == nil ? ", for the first time" : ""))
        keeper.keep(
            name: pairing.address, id: pairing.peripheral, driver: driver, isAwaited: pairing.wait != nil,
            others: pairing.others ?? [], doubted: pairing.doubted ?? [:], knowsStart: pairing.start > 0,
            identified: { [weak self] id in
                self?.save { ($0.peripheral, $0.others, $0.doubted) = (id, nil, nil) }
            },
            isOther: { [weak self] id in
                self?.save {
                    $0.others = ($0.others ?? []).union([id])
                    $0.unproven?[id] = nil
                    $0.doubted?[id] = nil
                }
            },
            isDoubted: { [weak self] id, until in
                self?.save { $0.doubted = ($0.doubted ?? [:]).merging([id: until]) { $1 } }
            },
            changed: { [weak self] in self?.link($0) })
        link(keeper.phase)
    }

    private var isFirst: Bool { pairing?.isProven != true }

    /// Since when the sensor turns this iPhone away, though it had let it in before; nil = it doesn't. Another phone or app may
    /// have scanned it, which is certain only once it has done so again and again (`ReaderState.taken`): one that is linked
    /// elsewhere says nothing more, and out of reach is as silent.
    public var refusedSince: Date? { pairing?.refused.map { Date(timeIntervalSince1970: $0) } }

    /// How it stands with the first value since the scan; nil = it was here.
    public var firstReading: FirstReading? {
        guard let pairing, let wait = pairing.wait else { return nil }
        return .of(
            wait, isKnown: pairing.isProven, lost: lost, back: back,
            warmupEnd: pairing.start > 0 ? pairing.warmupEnd : nil,
            now: clock.now())
    }

    private func set(_ state: ReaderState) {
        guard state != self.state else { return }
        self.state = state
        switch state {
        case .searching, .none: lost = lost ?? clock.now()
        case .bluetoothOff, .bluetoothRefused, .taken, .connecting, .warmingUp, .live, .ended:
            if let lost, clock.now() - lost > 60 { back = clock.now() }
            lost = nil
        }
        // the first value is here, or none will come
        switch state {
        case .live, .ended: save { $0.wait = nil }
        default: break
        }
        tell(.state(state))
    }

    private func link(_ phase: LinkKeeper.Phase) {
        // the end stays said when the link closes, and a taken sensor until it says yes
        switch state {
        case .ended: if phase == .off || phase == .waiting { return }
        case .taken: if phase != .blocked { return }
        default: break
        }
        switch phase {
        case .off, .open: break
        case .blocked:
            switch radio?.state {
            case .off: set(.bluetoothOff)
            case .refused: set(.bluetoothRefused)
            case .on, .unknown, nil: break
            }
        case .searching, .waiting: set(.searching(isFirst: isFirst))
        case .preparing: set(.connecting(isFirst: isFirst))
        }
    }

    private var events: SensorEvents {
        SensorEvents(
            state: { [weak self] in self?.driver($0) },
            live: { [weak self] reading in self?.tell(.readings([reading])) },
            filled: { [weak self] readings in
                guard let self else { return }
                tell(.readings(readings))
                // the last minutes were among them: nothing is missing, though the next live value is still to come
                if case .connecting = state, let last = readings.map(\.t).max(),
                    clock.now() - last.timeIntervalSince1970 < 180
                {
                    set(.live)
                }
            },
            said: { [weak self] in self?.tell(.said(live: $0, fives: $1)) },
            resent: { [weak self] in self?.tell(.resent(from: $0)) },
            progress: { [weak self] in self?.told($0) },
            started: { [weak self] start in
                guard let self else { return }
                log.add("it started at \(Date(timeIntervalSince1970: start).formatted(.iso8601))")
                save { $0.start = start }
                tell(.facts(facts))
            },
            key: { [weak self] key in
                guard let self else { return }
                save {
                    ($0.key, $0.unproven) = (key, nil)
                    $0.wait?.yes = self.clock.now()
                }
            },
            unproven: { [weak self] sensor, keys in
                self?.save { $0.unproven = ($0.unproven ?? [:]).merging([sensor: keys]) { $1 } }
            },
            refused: { [weak self] in
                guard let self else { return }
                save { $0.refused = $0.refused ?? self.clock.now() }
            },
            ended: { [weak self] in
                guard let self else { return }
                save { $0.ended = $0.ended ?? self.clock.now() }
                tell(.facts(facts))
            })
    }

    private func driver(_ said: SensorDriverState) {
        let now = Date(timeIntervalSince1970: clock.now())
        switch said {
        case .handshake: if !isOver, state != .taken { set(.connecting(isFirst: isFirst)) }
        case .authorized:
            save { $0.refused = nil }
            tell(.heard(now))
            if !isOver { set(.connecting(isFirst: false)) }
        case .warmingUp(let left):
            tell(.heard(now))
            // its end moves by seconds from one status to the next: only a real change is news
            let end = pairing.map { Date(timeIntervalSince1970: $0.warmupEnd) } ?? now + TimeInterval(left * 60)
            set(.warmingUp(until: end))
        case .live:
            tell(.heard(now))
            set(.live)
        case .ended: set(.ended(pairing?.ended.map { Date(timeIntervalSince1970: $0) } ?? now))
        case .taken:
            takenAt = clock.now()
            set(.taken)
        }
    }

    private var isOver: Bool { if case .ended = state { true } else { false } }

    public var facts: SensorFacts? {
        guard let pairing, pairing.start > 0 else { return nil }
        return SensorFacts(
            start: Date(timeIntervalSince1970: pairing.start),
            warmupEnd: Date(timeIntervalSince1970: pairing.warmupEnd), end: Date(timeIntervalSince1970: pairing.end),
            ended: pairing.ended.map { Date(timeIntervalSince1970: $0) }, serial: pairing.serial,
            scanned: pairing.scanned.map { Date(timeIntervalSince1970: $0) })
    }

    // MARK: a sensor comes and goes

    /// What a scan needs before it may change anything on the sensor: afterwards the other phone is out, so nothing this
    /// one lacks may turn up then.
    public func prepare() async throws { _ = try await credential.load() }

    /// The scanned sensor is read from now on. Saved before anything else: its PIN was made for this scan only.
    public func take(_ new: SensorPairing) -> Bool {
        disconnect()
        let isSame = pairing?.serial == new.serial
        var new = new
        // iOS's id stays the sensor's
        if isSame { new.peripheral = pairing?.peripheral }
        // and what was told of it, also when it was forgotten in between; another one's counts no more
        if progress.sensor != new.mark { startAnew(new.mark) }
        if new.start == 0, isSame { new.start = pairing?.start ?? 0 }
        pairing = new
        isBlind = false
        let isKept = store()
        state = .none
        if isStarted {
            tell(.scanned)
            tell(.facts(facts))
        }
        connect()
        return isKept
    }

    /// The sensor goes on, for whoever scans it next. This iPhone keeps no key of it, only how far its values are told,
    /// for the case that it is scanned here again.
    public func forget() {
        if pairing != nil { log.add("the sensor is forgotten") }
        disconnect()
        pairing = nil
        do { try secrets.remove(Self.pairingName) } catch { log.add("couldn't be removed, \(error.short)") }
        tell(.facts(nil))
        set(.none)
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

enum RadioState: Equatable, Sendable {
    /// iOS hasn't said yet, or Bluetooth starts again.
    case unknown
    case on, off
    /// The person didn't let Sukrara use Bluetooth.
    case refused
}

/// Core Bluetooth as the keeper uses it; a fake one in tests.
protocol SensorRadio: AnyObject {
    var state: RadioState { get }
    /// Asks iOS to connect whenever this sensor is near, however long it takes. False: iOS doesn't know it (any more).
    func connect(_ id: UUID, delay: TimeInterval) -> Bool
    /// Looks for the one that advertises `name`.
    func search(for name: String)
    /// Connects to one that was seen without a name, only to hear it: nothing is written to it.
    func ask(_ id: UUID)
    /// Lets go of one that was asked.
    func leave(_ id: UUID)
    /// Lets go of all that were asked, too, but for `id`.
    func stopSearch(keeping id: UUID?)
    /// Ends the connection, or the wish for one.
    func drop()
    func listen(_ channel: SensorChannel)
    func write(_ data: Data, _ channel: SensorChannel)
}

/// What the radio tells.
protocol SensorRadioDelegate: AnyObject {
    func radioChanged()
    func found(_ id: UUID)
    /// Seen in a search, and iOS doesn't say its name.
    func nameless(_ id: UUID)
    /// One that was asked is connected; again when iOS learns its name.
    func met(_ id: UUID, name: String?)
    /// One that was asked is gone.
    func parted(_ id: UUID)
    func connected()
    /// Its characteristics are there; `missing`: those that aren't.
    func ready(missing: [SensorChannel])
    func lost(_ why: String?, bySensor: Bool)
    func done(_ channel: SensorChannel, error: String?)
    func received(_ data: Data, _ channel: SensorChannel)
}

/// Runs something on the main actor after so many seconds; what it gives cancels that.
typealias Later = @MainActor (TimeInterval, @escaping @MainActor () -> Void) -> @MainActor () -> Void

/// Keeps one sensor connected (Android `GattLink`, by iOS's rules): there is always one connect pending, never cancelled
/// to try again, because it is what wakes a sleeping app; one operation at a time; whatever hangs drops the link.
final class LinkKeeper: SensorLink, SensorRadioDelegate {
    enum Phase: Equatable, Sendable {
        case off
        /// Waiting for Bluetooth.
        case blocked
        case searching
        /// The pending connect: the sensor isn't near, or something else has it.
        case waiting
        case preparing
        case open
    }

    private enum Operation {
        case listen(SensorChannel)
        case write(Data, SensorChannel)

        var channel: SensorChannel {
            switch self {
            case .listen(let c), .write(_, let c): c
            }
        }
        var name: String {
            switch self {
            case .listen: "listening to";
            case .write: "writing to"
            }
        }
    }

    static let operationWait: TimeInterval = 15
    static let discoveryWait: TimeInterval = 20
    /// Failures in a row after which iOS waits before the next connect.
    static let failuresToSlowDown = 5
    /// How long then. Somebody who has just scanned the sensor sits there without glucose: short.
    static let slow: TimeInterval = 30
    static let slowWhileAwaited: TimeInterval = 5
    /// With Sukrara on the screen the name follows at once: only one that stays without it is asked.
    static let nameFollows: TimeInterval = 2
    /// iOS asks every device it connects to for its name. A sensor of somebody else is held no longer than this.
    static let nameTakes: TimeInterval = 3

    private let radio: any SensorRadio
    private let clock: SensorClock
    private let later: Later
    private let log: (String) -> Void
    private weak var driver: (any SensorDriver)?
    private var name = ""
    private var id: UUID?
    /// iOS's id of the sensor, to be kept.
    private var identified: (UUID) -> Void = { _ in }
    private var changed: (Phase) -> Void = { _ in }
    private(set) var phase = Phase.off { didSet { if phase != oldValue { changed(phase) } } }
    private var isWanted = false
    /// The first value since the scan is still to come.
    private var isAwaited = false
    private var waitsSince: TimeInterval = 0
    /// Connections in a row in which the sensor sent nothing that counts.
    private var failures = 0
    /// Sensors without a name, before and while they are asked for it.
    private var asked: [UUID: () -> Void] = [:]
    /// Asked and not ours, or it didn't say: each is asked once.
    private var others: Set<UUID> = []

    private var operations: [Operation] = []
    private var running: Operation?
    private var timers: [SensorTimer: () -> Void] = [:]
    private var operationTimer: (() -> Void)?

    init(
        radio: any SensorRadio, clock: SensorClock = .phone,
        later: @escaping Later = LinkKeeper.onMain,
        log: @escaping (String) -> Void
    ) {
        self.radio = radio
        self.clock = clock
        self.later = later
        self.log = log
    }

    static func onMain(_ seconds: TimeInterval, _ work: @escaping @MainActor () -> Void) -> @MainActor () -> Void {
        let item = DispatchWorkItem { MainActor.assumeIsolated(work) }
        DispatchQueue.main.asyncAfter(deadline: .now() + seconds, execute: item)
        return { item.cancel() }
    }

    // MARK: for the source

    func keep(
        name: String, id: UUID?, driver: any SensorDriver, isAwaited: Bool = false,
        identified: @escaping (UUID) -> Void, changed: @escaping (Phase) -> Void
    ) {
        self.name = name
        self.id = id
        self.driver = driver
        self.isAwaited = isAwaited
        self.identified = identified
        self.changed = changed
        isWanted = true
        failures = 0
        go()
    }

    /// The app woke, came to the front, or the person asks: nothing may be left waiting for something that won't come.
    func look() {
        guard isWanted else { return }
        switch phase {
        case .off, .blocked: go()
        case .waiting where clock.now() - waitsSince > 90 && radio.state == .on:
            // a pending connect is enough by all accounts; looking for it as well costs little while the app is open
            radio.search(for: name)
        case .searching:
            // iOS tells of a sensor once a search, and with the app not on the screen without its name (`BluetoothRadio`): anew
            log("link: looking for the sensor, once more")
            radio.search(for: name)
        case .waiting, .preparing, .open: break
        }
    }

    private func go() {
        guard isWanted, phase == .off || phase == .blocked else { return }
        switch radio.state {
        case .unknown, .off, .refused:
            phase = .blocked
            return
        case .on: break
        }
        if let id, radio.connect(id, delay: delay) {
            waitsSince = clock.now()
            phase = .waiting
            log("link: iOS connects when the sensor is near")
        } else {
            log("link: looking for the sensor")
            // before the search: the sensor may be found at once
            phase = .searching
            radio.search(for: name)
        }
    }

    private var delay: TimeInterval {
        if failures < Self.failuresToSlowDown { return 0 }
        return isAwaited ? Self.slowWhileAwaited : Self.slow
    }

    private func end() {
        operationTimer?()
        operationTimer = nil
        stopAsking()
        operations = []
        running = nil
        timers.values.forEach { $0() }
        timers = [:]
    }

    // MARK: SensorRadioDelegate

    func radioChanged() {
        switch radio.state {
        case .on:
            log("Bluetooth is on")
            go()
        case .unknown, .off, .refused:
            log("Bluetooth: \(radio.state)")
            let was = phase
            guard was != .off else { return }
            end()
            // every connection and wish for one ended with it, without a word for each
            phase = .blocked
            if was == .open { driver?.disconnected(bySensor: false) }
        }
    }

    func found(_ id: UUID) {
        guard isWanted, phase == .searching || phase == .waiting else { return }
        stopAsking()
        radio.stopSearch(keeping: id)
        log("link: found it")
        if self.id != id {
            if phase == .waiting { radio.drop() }
            self.id = id
            identified(id)
        }
        phase = .off
        go()
    }

    /// With the screen dark iOS finds the sensor but not its name, which is in its second packet (`BluetoothRadio`). It may be
    /// the one of somebody else: only the name says whose it is, and connecting is enough to hear it.
    func nameless(_ id: UUID) {
        guard isWanted, phase == .searching, asked[id] == nil, !others.contains(id) else { return }
        asked[id] = later(Self.nameFollows) { [weak self] in
            guard let self else { return }
            asked[id] = {}
            log("link: asking the sensor without a name for it")
            radio.ask(id)
        }
    }

    func met(_ id: UUID, name said: String?) {
        guard isWanted, phase == .searching, asked[id] != nil else { return radio.leave(id) }
        guard let said else {
            asked[id]?()
            asked[id] = later(Self.nameTakes) { [weak self] in self?.isOther(id, "it doesn't say its name") }
            return
        }
        if said.uppercased() == name { return found(id) }
        // of a name that is an address no log says more
        let isAddress = said.count == 12 && said.allSatisfy(\.isHexDigit)
        isOther(id, isAddress ? "it is another one" : "it calls itself \"\(said)\"")
    }

    func parted(_ id: UUID) {
        guard asked[id] != nil else { return }
        isOther(id, "it left before it said its name")
    }

    private func isOther(_ id: UUID, _ why: String) {
        log("link: \(why), let go")
        asked.removeValue(forKey: id)?()
        others.insert(id)
        radio.leave(id)
    }

    private func stopAsking() {
        asked.values.forEach { $0() }
        asked = [:]
    }

    func connected() {
        guard isWanted else { return radio.drop() }
        radio.stopSearch(keeping: nil)
        phase = .preparing
        log("link: connected")
        operationTimer?()
        operationTimer = later(Self.discoveryWait) { [weak self] in
            self?.operationTimer = nil
            self?.log("link: its services didn't come")
            self?.reconnect()
        }
    }

    func ready(missing: [SensorChannel]) {
        guard phase == .preparing else { return }
        operationTimer?()
        operationTimer = nil
        guard missing.isEmpty else {
            log("link: it lacks \(missing.map(\.rawValue).joined(separator: ", "))")
            return reconnect()
        }
        phase = .open
        driver?.connected(self)
    }

    func lost(_ why: String?, bySensor: Bool) {
        guard phase != .off else { return }
        if phase != .waiting || why != nil { log("link: ended" + (why.map { ", \($0)" } ?? "")) }
        let was = phase
        end()
        failures += 1
        phase = .off
        if was == .open { driver?.disconnected(bySensor: bySensor) }
        go()
    }

    func done(_ channel: SensorChannel, error: String?) {
        guard let running, running.channel == channel else { return }
        operationTimer?()
        operationTimer = nil
        self.running = nil
        if let error {
            log("link: \(running.name) \(channel) failed, \(error)")
            if driver?.refused(channel) != true { return reconnect() }
        }
        next()
    }

    func received(_ data: Data, _ channel: SensorChannel) {
        guard phase == .open else { return }
        if channel == .glucose { (failures, isAwaited) = (0, false) }
        driver?.received(data, channel)
    }

    // MARK: SensorLink

    func listen(_ channel: SensorChannel) { add(.listen(channel)) }
    func write(_ data: Data, _ channel: SensorChannel) { add(.write(data, channel)) }

    private func add(_ operation: Operation) {
        guard phase == .open else { return }
        operations.append(operation)
        next()
    }

    private func next() {
        guard running == nil, phase == .open, !operations.isEmpty else { return }
        let operation = operations.removeFirst()
        running = operation
        operationTimer = later(Self.operationWait) { [weak self] in
            self?.operationTimer = nil
            self?.log("link: \(operation.name) \(operation.channel) took too long")
            self?.reconnect()
        }
        switch operation {
        case .listen(let channel): radio.listen(channel)
        case .write(let data, let channel): radio.write(data, channel)
        }
    }

    func reconnect() {
        guard isWanted, phase == .open || phase == .preparing else { return }
        let was = phase
        end()
        failures += 1
        phase = .off
        radio.drop()
        if was == .open { driver?.disconnected(bySensor: false) }
        go()
    }

    func close() {
        let was = phase
        isWanted = false
        end()
        phase = .off
        radio.stopSearch(keeping: nil)
        radio.drop()
        if was == .open { driver?.disconnected(bySensor: false) }
    }

    func wait(_ seconds: TimeInterval, _ timer: SensorTimer, then: @escaping () -> Void) {
        cancel(timer)
        timers[timer] = later(seconds) { [weak self] in
            self?.timers[timer] = nil
            then()
        }
    }

    func cancel(_ timer: SensorTimer) { timers.removeValue(forKey: timer)?() }
}

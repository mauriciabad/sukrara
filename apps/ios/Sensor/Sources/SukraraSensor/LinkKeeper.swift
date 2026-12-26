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
    /// iOS tells the names of the sensors it sees: Sukrara is on the screen.
    var hearsNames: Bool { get }
    /// Asks iOS to connect whenever this sensor is near, however long it takes. False: iOS doesn't know it (any more).
    func connect(_ id: UUID, delay: TimeInterval) -> Bool
    /// Looks for the one that advertises `name`.
    func search(for name: String)
    /// Connects to one that was seen without a name, `delay` from now, only to hear it: nothing is written to it.
    func ask(_ id: UUID, delay: TimeInterval)
    /// Lets go of one that was asked.
    func leave(_ id: UUID)
    /// Those that were asked stay so.
    func stopSearch()
    /// Ends the connection, or the wish for one.
    func drop()
    func listen(_ channel: SensorChannel)
    func write(_ data: Data, _ channel: SensorChannel)
}

/// What the radio tells.
protocol SensorRadioDelegate: AnyObject {
    func radioChanged()
    /// Seen in a search; nil = iOS doesn't say its name. Again when it learns it.
    func saw(_ id: UUID, name: String?)
    /// One that was asked is connected; again when iOS learns its name, also while it is tried.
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
    /// iOS asks every device it connects to for its name.
    static let nameTakes: TimeInterval = 2
    /// The services of one that is tried (a real one took a second): it may be somebody else's, whose phone waits.
    static let trialDiscovery: TimeInterval = 5
    /// One that refused so many full pairings is somebody else's by all signs. Once is a glitch, as on Android.
    static let refusalsToLeave = 3
    /// A trial that broke says nothing of whose it is, only that it is at the edge of reach: after so many a rest, and then
    /// again.
    static let breaksToRest = 3
    static let rest: TimeInterval = 600
    /// For one that is another person's by all signs. Not for good: nobody is there to notice if it was ours after all.
    static let longRest: TimeInterval = 3600
    /// A connect that fails so soon after it was asked for wasn't tried: iOS refused it (as LoopKit/G7SensorKit #103 tells).
    static let refusedWithin: TimeInterval = 2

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
    /// Ours is another phone's by all signs: no connect before (on the clock that only runs).
    private var restsUntil: TimeInterval = 0
    /// When iOS was asked to connect only after a while; nil = whenever the sensor is near.
    private var askedForLater: TimeInterval?
    /// iOS has never refused to wait: it takes whole seconds, by all accounts (`left`).
    private var canWait = true
    /// Sensors whose name may follow by itself.
    private var following: [UUID: () -> Void] = [:]
    /// Those that are asked for it.
    private var asked: [UUID: () -> Void] = [:]
    /// Those of them that iOS was asked to connect to only later.
    private var resting: Set<UUID> = []
    /// Not ours, by their name: never asked again.
    private var others: Set<UUID> = []
    private var isOther: (UUID) -> Void = { _ in }
    /// Not ours by all other signs: until when it is left alone (epoch s).
    private var isDoubted: (UUID, TimeInterval) -> Void = { _, _ in }
    /// The scan gave the sensor's start: its minutes can show that one without a name is ours.
    private var knowsStart = true
    /// One that doesn't say its name, while the sensor itself tells whether it is ours. Its id is kept only then.
    private var trial: UUID?
    /// It answered, so it isn't one that broke.
    private var isJudged = false
    private var trialOver: (() -> Void)?
    /// How the trials of each went.
    private var trials: [UUID: Trials] = [:]
    private struct Trials {
        var refusals = 0
        var breaks = 0
        /// On the clock that only runs.
        var restsUntil: TimeInterval = 0
    }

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
        others: Set<UUID> = [], doubted: [UUID: TimeInterval] = [:], knowsStart: Bool = true,
        identified: @escaping (UUID) -> Void, isOther: @escaping (UUID) -> Void = { _ in },
        isDoubted: @escaping (UUID, TimeInterval) -> Void = { _, _ in },
        changed: @escaping (Phase) -> Void
    ) {
        self.name = name
        self.id = id
        self.driver = driver
        self.isAwaited = isAwaited
        self.others = others
        self.knowsStart = knowsStart
        self.identified = identified
        self.isOther = isOther
        self.isDoubted = isDoubted
        self.changed = changed
        isWanted = true
        (failures, restsUntil, canWait) = (0, 0, true)
        trials = doubted.mapValues { until in
            // the clock may have been set meanwhile
            let rest = min(max(0, until - clock.now()), Self.longRest)
            return Trials(refusals: Self.refusalsToLeave, restsUntil: clock.running() + rest)
        }
        go()
    }

    /// The app woke, came to the front, or the person asks: nothing may be left waiting for something that won't come.
    func look() {
        guard isWanted else { return }
        switch phase {
        case .off, .blocked: go()
        case .waiting where clock.now() - waitsSince > 90 && clock.running() >= restsUntil && radio.state == .on:
            // a pending connect is enough by all accounts; looking for it as well costs little while the app is open
            radio.search(for: name)
        case .searching:
            // iOS tells of a sensor once a search, and with the app not on the screen without its name (`BluetoothRadio`): anew
            log("link: looking for the sensor, once more")
            // on some iPhones a connect asked for later never comes (LoopKit/G7SensorKit #149): whoever rests is asked anew,
            // for what is left of the rest
            for id in resting {
                asked.removeValue(forKey: id)?()
                radio.leave(id)
            }
            resting = []
            searchAnew()
        case .waiting, .preparing, .open: break
        }
    }

    /// `isHere`: it was heard just now, so nothing waits.
    private func go(isHere: Bool = false) {
        guard isWanted, phase == .off || phase == .blocked else { return }
        switch radio.state {
        case .unknown, .off, .refused:
            phase = .blocked
            return
        case .on: break
        }
        if id != nil, trial == nil, !isHere, !canWait, failures >= Self.failuresToSlowDown {
            // iOS takes neither the connect nor a pause before it: the sensor's own next call is the pause
            (waitsSince, askedForLater) = (clock.now(), nil)
            phase = .waiting
            log("link: waiting for the sensor to call")
            return radio.search(for: name)
        }
        let pause = isHere ? 0 : delay
        if let id, radio.connect(id, delay: pause) {
            waitsSince = clock.now()
            askedForLater = pause > 0 ? clock.running() : nil
            phase = .waiting
            log("link: iOS connects when the sensor is near" + (pause > 0 ? ", not before \(Int(pause)) s" : ""))
        } else {
            if trial != nil { (id, trial) = (nil, nil) }
            log("link: looking for the sensor")
            // before the search: the sensor may be found at once
            phase = .searching
            searchAnew()
        }
    }

    /// iOS lets go of whoever was heard in the search before: one whose name was still waited for is told of again.
    private func searchAnew() {
        following.values.forEach { $0() }
        following = [:]
        radio.search(for: name)
    }

    /// What is left until `end`, in whole seconds upwards: iOS refuses any other delay at once, with `CBErrorDomain 1`
    /// (LoopKit/G7SensorKit #103), and there is always a fraction left.
    private func left(until end: TimeInterval) -> TimeInterval { max(0, end - clock.running()).rounded(.up) }

    private var delay: TimeInterval {
        guard canWait else { return 0 }
        let rest = left(until: restsUntil)
        if rest > 0 { return rest }
        if failures < Self.failuresToSlowDown { return 0 }
        return isAwaited ? Self.slowWhileAwaited : Self.slow
    }

    private func end() {
        operationTimer?()
        operationTimer = nil
        trialOver?()
        // whoever was tried wasn't ours yet
        if trial != nil { id = nil }
        (trial, trialOver) = (nil, nil)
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
            // off and on is what a person tries first: the hour's rest is over. If another phone does have the sensor, one
            // refusal starts it again
            restsUntil = 0
            go()
        case .unknown, .off, .refused:
            log("Bluetooth: \(radio.state)")
            let was = phase
            guard was != .off else { return }
            end()
            stopAsking()
            // every connection and wish for one ended with it, without a word for each
            phase = .blocked
            if was == .open { driver?.disconnected(bySensor: false) }
        }
    }

    enum Whose { case ours, another, unsaid }

    /// A Libre 3's name is its address. Any other one doesn't say whose it is.
    static func whose(_ said: String?, ours: String) -> Whose {
        guard let said else { return .unsaid }
        if said.uppercased() == ours { return .ours }
        return said.count == 12 && said.allSatisfy(\.isHexDigit) ? .another : .unsaid
    }

    func saw(_ id: UUID, name said: String?) {
        if id == trial { return met(id, name: said) }
        // with the screen dark it has no name, and iOS's id of it is as good
        switch id == self.id ? .ours : Self.whose(said, ours: name) {
        case .ours: found(id)
        case .another: if phase == .searching { isAnother(id) }
        case .unsaid: nameless(id)
        }
    }

    private func found(_ id: UUID) {
        guard isWanted, trial == nil, phase == .searching || phase == .waiting else { return }
        // one that rests is let go of too: iOS would keep the connect that it has for later
        if !resting.contains(id) { asked.removeValue(forKey: id)?() }
        stopAsking()
        radio.stopSearch()
        log("link: found it")
        if self.id != id {
            if phase == .waiting { radio.drop() }
            self.id = id
            identified(id)
        }
        phase = .off
        go(isHere: true)
    }

    /// With the screen dark iOS finds the sensor but not its name, which is in its second packet (`BluetoothRadio`). It may be
    /// the one of somebody else: only the name says whose it is, and connecting is enough to hear it. It calls once a minute,
    /// so where no name can follow it is asked at once.
    private func nameless(_ id: UUID) {
        guard isWanted, phase == .searching, asked[id] == nil, following[id] == nil, !others.contains(id) else {
            return
        }
        if radio.hearsNames {
            following[id] = later(Self.nameFollows) { [weak self] in self?.ask(id) }
        } else {
            ask(id)
        }
    }

    private func ask(_ id: UUID) {
        following.removeValue(forKey: id)?()
        asked[id] = {}
        let rest = left(until: trials[id]?.restsUntil ?? 0)
        if rest > 0 { resting.insert(id) }
        log("link: asking the sensor without a name for it" + (rest > 0 ? ", \(Int(rest)) s from now" : ""))
        radio.ask(id, delay: rest)
    }

    /// Sukrara left the screen: iOS lets it sleep soon, and no name follows any more.
    func leftTheScreen() { following.keys.forEach(ask) }

    func met(_ id: UUID, name said: String?) {
        let whose = Self.whose(said, ours: name)
        if id == trial {
            // iOS learned its name only now
            switch whose {
            case .ours: recognised()
            case .another:
                isAnother(id)
                endTrial()
            case .unsaid: break
            }
            return
        }
        resting.remove(id)
        guard isWanted, phase == .searching, let cancel = asked[id] else {
            // one is tried already: the next search tells of this one again
            asked.removeValue(forKey: id)?()
            return radio.leave(id)
        }
        switch whose {
        case .ours: found(id)
        case .another: isAnother(id)
        case .unsaid:
            cancel()
            if let said {
                log("link: it has a name that isn't an address, of \(said.count) characters")
                tryOut(id)
            } else {
                asked[id] = later(Self.nameTakes) { [weak self] in self?.tryOut(id) }
            }
        }
    }

    func parted(_ id: UUID) {
        guard let cancel = asked.removeValue(forKey: id) else { return }
        cancel()
        log("link: it left before it said its name")
        // one that rests wasn't tried: iOS refused to wait, or gave it up. Its rest goes on, and must not begin anew each time
        if resting.remove(id) == nil { broke(id) }
        // the search tells of each once
        if phase == .searching { searchAnew() }
    }

    /// Its name says so.
    private func isAnother(_ id: UUID) {
        following.removeValue(forKey: id)?()
        guard isWanted, !others.contains(id) else { return }
        others.insert(id)
        isOther(id)
        resting.remove(id)
        guard let cancel = asked.removeValue(forKey: id) else { return }
        cancel()
        log("link: it is another one, let go")
        radio.leave(id)
    }

    /// Whose it is, then the sensor itself has to say: ours answers the handshake and its minutes fit the scan, and somebody
    /// else's refuses the PIN that only our scan got. The others in the room stay asked meanwhile: ours may be among them.
    private func tryOut(_ id: UUID) {
        asked.removeValue(forKey: id)?()
        // another one's turn: the next search tells of this one again
        guard phase == .searching else { return radio.leave(id) }
        guard knowsStart else {
            log("link: it doesn't say its name, and nothing else could tell whether it is ours: open Sukrara beside it")
            rests(id, for: Self.rest)
            radio.leave(id)
            return searchAnew()
        }
        log("link: it doesn't say its name: the handshake and its minutes tell whether it is ours")
        radio.stopSearch()
        (self.id, trial, isJudged) = (id, id, false)
        phase = .off
        go()
    }

    private func rests(_ id: UUID, for seconds: TimeInterval) {
        trials[id, default: Trials()].restsUntil = clock.running() + seconds
    }

    /// Another person's by all signs but its name. It may be ours after a bad quarter of an hour, or with a start by a clock
    /// that was wrong, and with the iPhone locked nobody would notice: so not for good.
    private func doubt(_ id: UUID) {
        log("link: another person's by all signs: again in \(Int(Self.longRest / 60)) min")
        rests(id, for: Self.longRest)
        isDoubted(id, clock.now() + Self.longRest)
    }

    /// A trial that came to nothing: it stays unknown whose it is.
    private func broke(_ id: UUID) {
        trials[id, default: Trials()].breaks += 1
        guard let breaks = trials[id]?.breaks, breaks % Self.breaksToRest == 0 else { return }
        log("link: \(Self.breaksToRest) tries came to nothing: again in \(Int(Self.rest / 60)) min")
        rests(id, for: Self.rest)
    }

    /// Lets go of it and looks for the next.
    private func endTrial() {
        guard let tried = trial else { return }
        if !isJudged, !others.contains(tried) { broke(tried) }
        let was = phase
        end()
        phase = .off
        radio.drop()
        if was == .open { driver?.disconnected(bySensor: false) }
        go()
    }

    var sensor: UUID? { id }
    var isTrial: Bool { trial != nil }

    func recognised() {
        guard let trial else { return }
        log("link: it is ours")
        trialOver?()
        (self.trial, trialOver) = (nil, nil)
        stopAsking()
        identified(trial)
    }

    func refusedUs(counts: Bool) -> Bool {
        guard let trial else { return false }
        guard !isJudged else { return true }
        isJudged = true
        if counts {
            let refusals = min((trials[trial]?.refusals ?? 0) + 1, Self.refusalsToLeave)
            trials[trial, default: Trials()].refusals = refusals
            log("link: it doesn't know us (\(refusals) of \(Self.refusalsToLeave))")
            if refusals == Self.refusalsToLeave { doubt(trial) }
        } else {
            log("link: it never took that key")
        }
        // once the driver is done with it
        trialOver = later(0) { [weak self] in self?.endTrial() }
        return true
    }

    func disown() {
        guard let trial else { return }
        isJudged = true
        doubt(trial)
        endTrial()
    }

    private func stopAsking() {
        following.values.forEach { $0() }
        following = [:]
        for (id, cancel) in asked {
            cancel()
            radio.leave(id)
        }
        (asked, resting) = ([:], [])
    }

    func connected() {
        guard isWanted else { return radio.drop() }
        if trial == nil {
            stopAsking()
            radio.stopSearch()
        }
        phase = .preparing
        log("link: connected")
        operationTimer?()
        operationTimer = later(trial == nil ? Self.discoveryWait : Self.trialDiscovery) { [weak self] in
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
        if trial != nil {
            // the driver hears it while the trial still counts: a goodbye at the PIN is a no
            if was == .open { driver?.disconnected(bySensor: bySensor) }
            phase = .preparing
            return endTrial()
        }
        end()
        failures += 1
        // a goodbye of the sensor may still come for the link that was let go of: that is no word of iOS's
        if was == .waiting, why != nil, !bySensor, let at = askedForLater, clock.running() - at < Self.refusedWithin {
            log("link: iOS doesn't take a pause: from now on without one")
            (canWait, restsUntil, failures) = (false, 0, 0)
        }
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
        if trial != nil { return endTrial() }
        let was = phase
        end()
        failures += 1
        phase = .off
        radio.drop()
        if was == .open { driver?.disconnected(bySensor: false) }
        go()
    }

    func retreat() {
        if canWait { restsUntil = clock.running() + Self.longRest }
        reconnect()
    }

    func close() {
        let was = phase
        isWanted = false
        end()
        stopAsking()
        phase = .off
        radio.stopSearch()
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

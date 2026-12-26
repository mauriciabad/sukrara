// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

// Its part of the hub: what it keeps is stored here, what it wants to hear is a function of `HubPart`, and `hub` has the rest (its log,
// alerts, files, clock). For the screens it changes `door`; what they ask is a function of `RunningAsks` (Model/Logic+Running.swift).

/// Juggluco, running: in the hub.
final class RunningPart: HubPart, RunningAsks {
    private unowned let hub: LiveLogic
    private let door: RunningDoor
    /// iOS's notifications, given by the app; nil = none (a test, made-up glucose).
    var system: (any SystemRings)? { didSet { notice = system.map(LookNotice.init) } }
    /// Keeps what a restart of the iPhone needs to know.
    var beforeUnlock: LockedStart?
    private var notice: LookNotice?
    private lazy var looksFile: JSONFileStore<Looks> = hub.files.store("looks", hub.clock)
    private lazy var settingsFile: JSONFileStore<RunningSettings> = hub.files.store("running", hub.clock)
    /// Opened before the files were read.
    private var opened: Date?
    private var hasBegun = false
    private var last: OutsideFacts?
    /// What iOS is given, one after the other.
    private var line: Task<Void, Never>?

    init(_ hub: LiveLogic, _ door: RunningDoor) {
        (self.hub, self.door) = (hub, door)
        door.hub = self
    }

    func begin() async {
        door.sayUnlooked = await settingsFile.load()?.sayUnlooked ?? .off
        door.looks = await looksFile.load() ?? Looks()
        hasBegun = true
        if let opened { door.looks.opened(at: opened) }
    }

    func filesAgain() async {
        if let was = await looksFile.back() {
            door.looks = .joined(was, door.looks)
            await looksFile.taken()
        }
        if let was = await settingsFile.back() {
            door.sayUnlooked = RunningSettings.joined(was, RunningSettings(sayUnlooked: door.sayUnlooked)).sayUnlooked
            await settingsFile.taken()
            plan()
        }
    }

    // MARK: How often iOS lets it look

    func cameToFront() {
        guard hasBegun else { return opened = hub.clock.now }
        door.looks.opened(at: hub.clock.now)
    }

    func woken() async {
        door.looks.looked(at: hub.clock.now)
        await keepLooks()
    }

    func wentAway() async {
        door.looks.left(at: hub.clock.now)
        await keepLooks()
        await settled()
    }

    /// Best effort: a disk that refuses costs a line of a statistic.
    private func keepLooks() async { try? await looksFile.save(door.looks) }

    // MARK: The notices

    func shown(_ facts: OutsideFacts) {
        last = facts
        beforeUnlock?.stands(facts)
        plan()
    }

    /// Gives iOS the notice anew: Sukrara looks now.
    private func plan() {
        guard let last, let notice else { return }
        let isAsked = last.glucose.history != nil && !last.ownSensor
        let after = isAsked ? door.sayUnlooked.hours : nil
        guard after != nil || notice.mayBeThere else { return }
        let name = last.glucose.whose == .theirs ? last.glucose.name : nil
        let (before, release) = (line, hub.hold("unlooked"))
        line = Task {
            await before?.value
            await notice.looks(sayAfter: after, newest: last.newest?.t, name: name)
            release()
        }
    }

    func settled() async { await line?.value }

    func say(_ say: SayUnlooked) async -> Bool {
        guard (try? await settingsFile.save(RunningSettings(sayUnlooked: say))) != nil else { return false }
        door.sayUnlooked = say
        plan()
        return true
    }
}

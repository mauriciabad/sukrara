// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

/// Apple Health: in the hub. `HealthWriter` does the work; here is whose glucose and log it may have.
final class HealthPart: HubPart, HealthAsks {
    private unowned let hub: LiveLogic
    private let door: HealthDoor
    /// iOS's own; nil = this build can't, or the glucose is made up and never goes there. A test puts one here before the hub starts.
    var store: (any HealthStoring)?
    private(set) var writer: HealthWriter?

    init(_ hub: LiveLogic, _ door: HealthDoor) {
        (self.hub, self.door) = (hub, door)
        door.hub = self
        #if os(iOS) && HEALTHKIT_YES
            if !hub.isMadeUp, AppleHealth.isBuiltIn { store = AppleHealth() }
        #endif
    }

    /// One's own, read here, and without what came from files (#402): asked for anew each time.
    private var own: HealthOwn? {
        guard hub.goesOut, let history = hub.history, let kind = hub.state.source.kind else { return nil }
        return HealthOwn(history: history.id, kind: kind, readings: hub.readings.all, log: hub.log)
    }

    func begin() async {
        guard let store else { return }
        door.isHere = true
        let writer = HealthWriter(
            store: store,
            files: (hub.files.store("health", hub.clock), hub.files.store("health-log", hub.clock)), clock: hub.clock,
            own: { [weak self] in self?.own }, telling: { [door] in door.facts = $0 })
        self.writer = writer
        await writer.begin()
    }

    func heard(_ fact: Fact) {
        switch fact {
        case .glucose, .source, .treatments: writer?.look()
        default: break
        }
    }

    func added(_ readings: [Reading]) { writer?.added(readings) }
    func filesAgain() async { await writer?.lookAgain() }
    func cameToFront() { writer?.cameToFront() }
    func woken() async { _ = await atMost(3) { [writer] in await writer?.settled() } }
    func wentAway() async { writer?.isInFront = false }

    func set(on: Bool) async -> Answer { await writer?.set(on: on) ?? .failure(.noLogic) }
}

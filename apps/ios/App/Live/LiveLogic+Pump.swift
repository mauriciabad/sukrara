// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

// Its part of the hub: what it keeps is stored here, what it wants to hear is a function of `HubPart`, and `hub` has the rest (its log,
// alerts, files, clock). For the screens it changes `door`; what they ask is a function of `PumpAsks` (Model/Logic+Pump.swift).

/// The pump's pages and alerts: in the hub.
final class PumpHubPart: HubPart, PumpAsks {
    private unowned let hub: LiveLogic
    private let door: PumpDoor
    /// The infusion set, its reminders, the pump's clock, and what the rules know of the pump.
    let care: PumpCare

    init(_ hub: LiveLogic, _ door: PumpDoor) {
        (self.hub, self.door) = (hub, door)
        care = PumpCare(
            kept: hub.files.pumpCare(hub.clock), memory: hub.files.pumpCareMemory(hub.clock), rules: hub.pumpRules,
            clock: hub.clock, zone: hub.zone)
        door.hub = self
        door.care = care
        care.log = { [weak hub] in await hub?.log($0) ?? .failure(.notStored) }
        care.changed = { [weak self] in
            self?.look()
            self?.hub.tellOutside()
        }
    }

    /// When a set's reminders come: Android's rules. nil in a build without Kotlin: their rows stay greyed.
    static var rules: (any PumpCareRules)? {
        #if canImport(SukraraKotlin)
            KotlinPumpCareRules()
        #else
            nil
        #endif
    }

    func begin() async {
        await care.load()
        look()
    }

    func filesAgain() async { await care.lookAgain() }

    func heard(_ fact: Fact) {
        switch fact {
        case .pumpUse(let now): take(PumpCare.PumpUse(now))
        case .pump, .treatments, .source: look()
        // the night's hours are among the alerts' settings
        case .alerts: if night != care.now.night { look() }
        default: break
        }
    }

    /// Which pump is in use, as somebody said or as its source says it.
    func take(_ use: PumpCare.PumpUse) {
        care.take(use)
        look()
    }

    private var night: Night {
        let night = hub.alerts.settings.night
        return Night(from: night.from, to: night.to)
    }

    /// The pump, the set or whose they are may have changed.
    private func look() {
        let source = hub.state.source
        let before = care.now
        care.look(
            .init(
                history: hub.history?.id, isTheirs: source.person == .theirs, isLinked: source.isLinked,
                glucose: source.kind, pump: hub.pump, changes: hub.log.entries.filter { $0.k == .site }, night: night,
                use: care.now.use))
        if let set = care.checklist { hub.alerts.setPumpSet(set) }
        // in no turn of the hub's line: it waits for all settings, and no reading waits for those
        if care.isAboutAnother(hub.own) {
            Task { [weak self, weak hub] in
                guard let self, let hub else { return }
                await forgetRings()
                withExtendedLifetime(hub) {}
            }
        }
        // how long the pump's data counts moved: what iOS was given to ring later goes by it
        if !hub.own.rings.isEmpty, care.now != before || care.now.use != asked { hub.alerts.ringsMoved() }
        asked = care.now.use
        tellFollowers()
    }
    private var asked = PumpCare.PumpUse()

    /// One's own pump goes where one's own glucose goes, and nobody else's ever does.
    func tellFollowers() {
        // sharing begins while the next person's history opens: what is known here is still about the one before
        guard hub.goesOut, care.now.history == hub.history?.id else { return }
        hub.share?.pump(care.told(hub.look.config))
    }

    /// *Where should your alerts ring?* was answered about another pump: every alert rings as set, and it is asked again.
    private func forgetRings() async {
        guard care.isAboutAnother(hub.own) else { return }
        var new = hub.own
        (new.rings, new.ringsPump) = ([], "")
        // refused by the disk it doesn't hold all the same (`holds`), and goes with the next look
        _ = await hub.set(alerts: new)
    }

    /// iOS may have started the app for just this answer: what was kept is read first.
    @discardableResult
    func answer(_ answer: PumpAnswer) async -> Answer {
        await hub.settled()
        let done = await care.answer(answer)
        await hub.settled()
        return done
    }

    /// *Turn Off* on the high's checklist: this iPhone's own switch, whosever levels are in force.
    func turnHighCheckOff() async {
        await hub.settled()
        var new = hub.alerts.settings
        new.highCheck = false
        _ = await hub.set(alerts: new)
    }
}

extension PumpCare.PumpUse {
    init(_ facts: PumpFacts) {
        isUsed = facts.usesPump ? true : facts.isAnswered ? false : nil
        system = facts.pump
        clock = facts.clock.map { PumpClock(offsetS: $0.offsetS, t: $0.t) }
    }
}

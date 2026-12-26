// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// What a package adds to the hub (`LiveLogic`), in a file of its own: `LiveLogic+<Name>.swift`. It writes the functions it needs. The alerts were
/// always first: whatever takes long goes into a `Task` of its own.
protocol HubPart: AnyObject {
    /// Once, before the source tells anything: reads its own files (`hub.files.store`), and waits for nothing else.
    func begin() async
    /// Every state the screens are told, also those from before `begin`, after the rules have heard it.
    func heard(_ fact: Fact)
    /// New or changed readings of the glucose that is open. Whether it may leave the iPhone: `hub.goesOut`.
    func added(_ readings: [Reading])
    /// What widgets and the Live Activity show from here on. Not told where nothing leaves the app.
    func shown(_ facts: OutsideFacts)
    func cameToFront()
    /// iOS woke the app in the background: some seconds at most, for iOS stops it when this takes too long.
    func woken() async
    /// The app went to the background, and may be stopped at any moment.
    func wentAway() async
}

extension HubPart {
    func begin() async {}
    func heard(_ fact: Fact) {}
    func added(_ readings: [Reading]) {}
    func shown(_ facts: OutsideFacts) {}
    func cameToFront() {}
    func woken() async {}
    func wentAway() async {}
}

/// All of them, for the hub.
final class HubParts {
    let careLink: CareLinkPart
    let pump: PumpHubPart
    let look: LookPart
    let widgets: WidgetsPart
    let siri: SiriPart
    let sending: SendingPart
    let health: HealthPart
    let pens: PensPart
    let nearby: NearbyPart
    let sharing: SharingPart
    let history: HistoryPart
    let settings: SettingsPart
    let running: RunningPart

    /// Changed only by a test, before the hub starts.
    var all: [any HubPart]
    /// Told before they had begun; nil = they have.
    private var early: [Fact]? = []

    init(_ hub: LiveLogic, _ doors: Doors) {
        careLink = CareLinkPart(hub, doors.careLink)
        pump = PumpHubPart(hub, doors.pump)
        look = LookPart(hub, doors.look)
        widgets = WidgetsPart(hub, doors.widgets)
        siri = SiriPart(hub, doors.siri)
        sending = SendingPart(hub, doors.sending)
        health = HealthPart(hub, doors.health)
        pens = PensPart(hub, doors.pens)
        nearby = NearbyPart(hub, doors.nearby)
        sharing = SharingPart(hub, doors.sharing)
        history = HistoryPart(hub, doors.history)
        settings = SettingsPart(hub, doors.settings)
        running = RunningPart(hub, doors.running)
        all = [
            careLink, pump, look, widgets, siri, sending, health, pens, nearby, sharing, history, settings, running,
        ]
    }

    func begin() async {
        for part in all { await part.begin() }
        let told = early ?? []
        early = nil
        told.forEach(heard)
    }

    func heard(_ fact: Fact) {
        guard early == nil else { return early!.append(fact) }
        for part in all { part.heard(fact) }
    }

    func added(_ readings: [Reading]) { for part in all { part.added(readings) } }
    func shown(_ facts: OutsideFacts) { for part in all { part.shown(facts) } }
    func cameToFront() { for part in all { part.cameToFront() } }
    func woken() async { await together { await $0.woken() } }
    func wentAway() async { await together { await $0.wentAway() } }

    /// iOS gives little time: nobody waits for another one.
    private func together(_ work: @escaping (any HubPart) async -> Void) async {
        for task in all.map({ part in Task { await work(part) } }) { await task.value }
    }
}

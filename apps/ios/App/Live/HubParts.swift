// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// What a package adds to the hub (`LiveLogic`), in a file of its own: `LiveLogic+<Name>.swift`. It writes the functions it needs. The alerts were
/// always first: whatever takes long goes into a `Task` of its own.
/// A part holds its hub `unowned`: what goes on by itself (a `Task`, an answer to an upload) takes the hub weakly and keeps it until it has
/// ended, else a hub that went meanwhile ends the whole app.
protocol HubPart: AnyObject {
    /// Once, before the source tells anything: reads its own files (`hub.files.store`), and waits for nothing else.
    func begin() async
    /// Every state the screens are told, after the rules have heard it. What is told before `begin` has ended (it may take 2 s, then the
    /// source starts without it) comes right after it, in order; `added`, `shown` and `cameToFront` too.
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
    /// Some file couldn't be read, maybe one of its own: what it had joins what the part goes on with (`JSONFileStore.back`).
    func filesAgain() async
}

extension HubPart {
    func begin() async {}
    func heard(_ fact: Fact) {}
    func added(_ readings: [Reading]) {}
    func shown(_ facts: OutsideFacts) {}
    func cameToFront() {}
    func woken() async {}
    func wentAway() async {}
    func filesAgain() async {}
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
    private var begun: Set<ObjectIdentifier> = []
    /// What each was told before it had begun.
    private var missed: [ObjectIdentifier: [(any HubPart) -> Void]] = [:]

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

    /// Side by side: one that hangs keeps no other from beginning.
    func begin() async {
        await together(all) { [self] part in
            await part.begin()
            let id = ObjectIdentifier(part)
            begun.insert(id)
            for tell in missed.removeValue(forKey: id) ?? [] { tell(part) }
        }
    }

    func heard(_ fact: Fact) { tell { $0.heard(fact) } }
    func added(_ readings: [Reading]) { tell { $0.added(readings) } }
    func shown(_ facts: OutsideFacts) { tell { $0.shown(facts) } }
    func cameToFront() { tell { $0.cameToFront() } }
    func woken() async { await together(ready) { await $0.woken() } }
    func wentAway() async { await together(ready) { await $0.wentAway() } }
    func filesAgain() async { await together(ready) { await $0.filesAgain() } }

    private var ready: [any HubPart] { all.filter { begun.contains(ObjectIdentifier($0)) } }

    /// In order; one that hasn't begun hears it once it has.
    private func tell(_ what: @escaping (any HubPart) -> Void) {
        for part in all {
            let id = ObjectIdentifier(part)
            if begun.contains(id) { what(part) } else { missed[id, default: []].append(what) }
        }
    }

    /// iOS gives little time: nobody waits for another one.
    private func together(_ parts: [any HubPart], _ work: @escaping (any HubPart) async -> Void) async {
        for task in parts.map({ part in Task { await work(part) } }) { await task.value }
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraShare
import SukraraTesting

@testable import PhoneModel

/// An engine that writes down what the hub hands over, in its order: nothing of it may be about anybody else (#402).
final class HandSharing: SharingEngine {
    private(set) var lines: [String] = []
    private(set) var alerts: [AlertPayload] = []
    private(set) var settings: (graph: String, alerts: String)?
    private(set) var log: any SharedLog
    private let telling: (SharingFacts) -> Void
    var facts = SharingFacts() { didSet { telling(facts) } }
    /// What a relay answers.
    var isSent = true
    var asked = 0
    /// Whether the relays give all that followers logged, and what of it only comes then.
    var isAdded = true
    var adds: [(entry: SharedEntry, history: String)] = []

    init(_ log: any SharedLog, _ telling: @escaping (SharingFacts) -> Void) {
        (self.log, self.telling) = (log, telling)
    }

    func clearLines() { (lines, alerts, stored) = ([], [], []) }

    /// How the followers would see the person now.
    private(set) var me: Me?
    func goesOn(isOn: Bool, me: Me?) {
        self.me = me
        lines.append("goes on \(isOn ? "on" : "off") \(me?.name ?? "-")")
    }
    /// *Upload Interval*, once it was said.
    private(set) var every: Int?
    func goesOn(every minutes: Int) { every = minutes }
    func set(every minutes: Int) async -> Answer {
        every = minutes
        return yes
    }
    /// Whether anything may go out over Bluetooth, once it was said.
    private(set) var isNearby: Bool?
    func goesOn(nearby: Bool) { isNearby = nearby }
    func set(nearby: Bool) async -> Answer {
        isNearby = nearby
        return yes
    }
    func wasPutBack() { lines.append("was put back") }
    /// The identity's name and key; nil = it can't be read now.
    var identity: (name: String, key: String)? = ("Sukrara · npub1a", "nsec1a")
    func key(_ keep: @escaping @Sendable (String, String) -> Void) async -> Bool {
        // none before the first invite
        if facts.state == .never { return true }
        if let identity { keep(identity.name, identity.key) }
        return identity != nil
    }
    /// With which codes the followers were asked for, and what comes of it.
    private(set) var brought: [String] = []
    var brings: Result<Int, NotBrought> = .success(2)
    func bring(code: String, password: String?, replaces: Bool) async -> Result<Int, NotBrought> {
        brought.append(code)
        return brings
    }
    func history(_ id: String?, from kind: String) { lines.append("history \(id ?? "nobody") \(kind)") }
    func readings(_ new: [Reading], from source: String, of history: String, whole: Bool) {
        lines.append("\(whole ? "all" : "new") \(history) \(new.map { Int($0.mgdl) })")
    }
    /// Every version of an entry that went to the followers.
    private(set) var stored: [Treatment] = []
    func stored(_ entry: SharedEntry, in history: String) {
        stored.append(entry.treatment)
        lines.append("\(entry.treatment.del ? "gone" : "entry") \(history) \(entry.treatment.a)")
    }
    func source(says state: String, until: Date?, of history: String) { lines.append("source \(history) \(state)") }
    /// One's own pump each time it was handed over, and of which history; nil = none shows any more.
    private(set) var pumps: [(said: String?, history: String)] = []
    func pump(_ said: String?, of history: String) { pumps.append((said, history)) }
    func sensor(_ life: SensorInfo?, of history: String) {
        lines.append("sensor \(history) \(life == nil ? "none" : "on")")
    }
    func alert(json: String, of history: String) {
        lines.append("alert \(history)")
        if let one = try? AlertPayload.decode(json) { alerts.append(one) } else { lines.append("NOT AN ALERT \(json)") }
    }
    func settings(graph: String, alerts: String) { settings = (graph, alerts) }
    func look() { lines.append("look") }
    func sent(within seconds: Double) async -> Bool {
        asked += 1
        return isSent
    }

    func added(within seconds: Double) async -> Bool {
        for one in adds { _ = await log.store(one.entry, in: one.history) }
        adds = []
        return isAdded
    }

    private let yes = Answer.success(())
    func invite(label: String, canAdd: Bool) async -> Result<SentInvite.Link, Refusal> {
        let made = SentInvite(
            id: "invite \(facts.invites.count + 1)", label: label, sent: .now, ends: .now + 86_400, canAdd: canAdd)
        facts.state = .sharing
        facts.invites.append(made)
        return .success(
            SentInvite.Link(invite: made, url: URL(string: "https://sukrara.mauri.app/join#\(made.id.count)")!))
    }
    func allow(_ request: FollowRequest.ID, canAdd: Bool, code: String?) async -> Answer { yes }
    func deny(_ request: FollowRequest.ID) async -> Answer { yes }
    func remove(_ follower: Follower.ID) async -> Answer { yes }
    func set(canAdd: Bool, for follower: Follower.ID) async -> Answer { yes }
    func set(me: Me) async -> Answer {
        self.me = me
        lines.append("name \(me.name)")
        return yes
    }
    func set(on: Bool) async -> Answer {
        lines.append(on ? "on" : "off")
        return yes
    }
    func stop() async -> Answer { yes }
    func goOn() async -> Answer { yes }
    func startAnew() async -> Answer { yes }
    func sawWhoLeft() async {}
    func forgetLost() async {}
}

/// Such an engine for a `LiveWorld`: made anew with each start of the app, as the real one.
final class HandEngines {
    /// The one of the last start.
    private(set) var engine: HandSharing!
    private let secrets = InMemorySecretStore()

    var shares: LiveWorld.Shares {
        { [self] _ in
            (
                { [self] log, telling in
                    let made = HandSharing(log, telling)
                    engine = made
                    return made
                }, secrets
            )
        }
    }

    /// Berta follows.
    func isFollowed(_ state: SharingFacts.State = .sharing) {
        engine.facts = SharingFacts(
            state: state, reach: .connected,
            followers: [Follower(id: "a", name: "Berta", since: .now, canAdd: false)])
    }
}

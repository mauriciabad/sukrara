// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// Whether the wearer's stored treatments have been read to their end over the connections of now (PROTOCOL-v2 "Treatments"). Until
/// then an empty log is one that hasn't come yet, never *none*, and its totals may lack the newest dose. The cases are `stored` of
/// contracts/assistants/answers.json.
struct TreatmentsRead: Equatable, Sendable {
    private struct Relay: Equatable, Sendable {
        /// It gave one of the wearer's hours: it keeps what their phone sends.
        var hasHours = false
        /// It gave a treatment, also a deleted one, since it was asked for them.
        var gave = false
        /// The end of what it stores has come, after a treatment (true) or without any.
        var ended: Bool?
    }

    /// The wearer's phone sends its backlog in order: roster and settings, treatments, hours. Only the live event overtakes it.
    private enum Nearby { case none, connected, begun, whole }

    /// No question reaches further back (`AssistantQuestion`): an older treatment that can't be read is not missed.
    static let reach = 72 * 3600
    /// One relay proves little: it may have lost the newest, or all of them. As many as must keep a `leave`.
    static let enough = 2

    private var relays: [String: Relay] = [:]
    private var nearby = Nearby.none
    /// Treatments that came and can't be read: their key is on its way. By event id.
    private var unread: Set<String> = [], unreadNearby: Set<String> = []
    /// Those of another version, by their place in the log, with when they were sent. The wearer's phone can't read them either and leaves
    /// them out, so they count beside it too, until the same entry comes readable; also through sleep, for the phone may be all there is then.
    private var otherVersion: [String: Int] = [:]

    /// `listed`: how many relays the wearer's Sukrara sends to.
    func isWhole(of listed: Int, now: Int = 0) -> Bool {
        guard !otherVersion.values.contains(where: { $0 > now - Self.reach }) else { return false }
        if nearby == .whole, unreadNearby.isEmpty { return true }
        guard unread.isEmpty else { return false }
        // where one gave treatments, one without any has lost them
        let gave = relays.values.count { $0.ended == true }
        return (gave > 0 ? gave : relays.values.count { $0.ended == false && $0.hasHours })
            >= max(1, min(Self.enough, listed))
    }

    // MARK: over the relays

    /// The treatments are asked for (again): each relay has to come to its end anew.
    mutating func asked() {
        for relay in relays.keys {
            relays[relay]?.gave = false
            relays[relay]?.ended = nil
        }
        unread = []
    }

    mutating func hour(from relay: String) { relays[relay, default: Relay()].hasHours = true }

    /// `id`: the same event from another relay is no more readable than it was.
    mutating func treatment(_ id: String, from relay: String) {
        if !unread.contains(id) { relays[relay, default: Relay()].gave = true }
    }

    /// Judged by what came before it: a relay that wants to know who asks ends once with nothing, and again with all.
    mutating func ended(_ relay: String) {
        let gave = relays[relay]?.gave ?? false
        relays[relay, default: Relay()].ended = gave
    }

    /// The relay ended the question: until it is asked again and comes to its end, it speaks for nothing.
    mutating func closed(_ relay: String) { relays[relay]?.ended = nil }

    mutating func lost(_ relay: String) { relays[relay] = nil }

    mutating func lostAll() {
        relays = [:]
        unread = []
    }

    // MARK: over Bluetooth

    /// Their phone proved whose it is: its backlog comes now, all of it, also after an earlier one.
    mutating func nearbyConnected() { (nearby, unreadNearby) = (.connected, []) }

    mutating func nearbyLost() { (nearby, unreadNearby) = (.none, []) }

    /// Something of the backlog's beginning: an hour that was on its way before the backlog doesn't count.
    mutating func nearbyBegan() { if nearby == .connected { nearby = .begun } }

    mutating func nearbyHour() { if nearby == .begun { nearby = .whole } }

    // MARK: a treatment that can't be read

    mutating func isOfAnotherVersion(_ entry: String, sentAt: Int) {
        otherVersion[entry] = max(sentAt, otherVersion[entry] ?? 0)
    }

    /// `entry` came readable: as it is now only if it was sent after the one that can't be read, which may have corrected it.
    mutating func isKnown(_ entry: String, sentAt: Int) {
        if let other = otherVersion[entry], sentAt > other { otherVersion[entry] = nil }
    }

    mutating func anotherPerson() { otherVersion = [:] }

    /// Its key isn't here yet.
    mutating func cantRead(_ id: String, sentAt: Int, now: Int, nearby: Bool) {
        guard sentAt > now - Self.reach else { return }
        if nearby { unreadNearby.insert(id) } else { unread.insert(id) }
    }
}

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph

/// Whoever sends one's own glucose to the followers, as the hub hands it over (`LiveShare`): Android's engine
/// (`KotlinSharing`), or a test's. `history` comes first, always; what names another history than that one is dropped.
protocol SharingEngine: Sharing {
    /// What was chosen before this start, said before anything else.
    func goesOn(isOn: Bool, me: Me?)
    /// *Upload Interval*, in minutes; 0 = every reading.
    func goesOn(every minutes: Int)
    /// The same of Bluetooth: until it is said nothing goes out there.
    func goesOn(nearby: Bool)
    /// This iPhone was put back from a backup: who follows is asked of the relays before anything goes out (#410). Before `history`.
    func wasPutBack()
    /// The identity's own name, always the same, and its key, for the person's keychain; not at all without one. false = whether there
    /// is one can't be read now.
    func key(_ keep: @escaping @Sendable (_ name: String, _ key: String) -> Void) async -> Bool
    func bring(code: String, password: String?, replaces: Bool) async -> Result<Int, NotBrought>
    /// Whose glucose comes from here on, and from which source (contracts/sources); nil = nobody's, or someone else's. Before
    /// anything of the new one: nothing of the last one goes out after it (#402).
    func history(_ id: String?, from kind: String)
    /// New or corrected ones; `whole`: they are all there is of the last 25 hours.
    func readings(_ new: [Reading], from source: String, of history: String, whole: Bool)
    /// One that was stored just now: new, changed or deleted.
    func stored(_ entry: SharedEntry, in history: String)
    /// How it stands with the source, in the words of contracts/sources/status.json.
    func source(says state: String, until: Date?, of history: String)
    /// nil: none is known.
    func sensor(_ life: SensorInfo?, of history: String)
    /// One's own pump, as `SharedPump` writes it; nil = none.
    func pump(_ said: String?, of history: String)
    /// An alert that the rules decided, as it travels (PROTOCOL-v2 "Alerts").
    func alert(json: String, of history: String)
    /// What followers may mirror (PROTOCOL-v2 "Settings"), two JSON objects.
    func settings(graph: String, alerts: String)
    /// iOS woke the app: the relays are looked at again.
    func look()
    /// Whether a relay has all that was handed over, once it has or that many seconds later.
    func sent(within seconds: Double) async -> Bool
    /// Whether all that followers logged is here, once the relays gave it to its end or that many seconds later.
    func added(within seconds: Double) async -> Bool
}

extension SharingEngine {
    func pump(_ said: String?, of history: String) {}
    func goesOn(every minutes: Int) {}
    func goesOn(nearby: Bool) {}
}

/// The log of one history, as the hub keeps it. Sharing never writes it by itself: it hands over what a follower added.
nonisolated protocol SharedLog: AnyObject, Sendable {
    /// Changed since then, deleted ones too. Of that history alone, and none of one that isn't this iPhone's own.
    func changed(in history: String, since: Date) async -> [SharedEntry]
    func find(_ id: String, in history: String) async -> SharedEntry?
    /// true once it is on the disk; false if what is there is newer, or the disk refused.
    func store(_ entry: SharedEntry, in history: String) async -> Bool
}

/// An entry and the followers who wrote it first and last (nil = you): the log keeps both.
nonisolated struct SharedEntry: Equatable, Sendable {
    var treatment: Treatment
    var creator: String?
    var author: String?
}

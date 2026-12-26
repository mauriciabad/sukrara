// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare

/// Where every glucose comes from: it owns which source is chosen and runs one at a time. The hub gives the person's
/// answers on and gets one stream of news back, always about one history.
protocol Desk: AnyObject {
    /// Tells `.source` first, then whose glucose it reads (`.history`), then what comes. `newest`: the newest reading the
    /// hub has of a history, so that a gap can be filled.
    func start(newest: @escaping (String) async -> Date?, telling tell: @escaping (SourceNews) -> Void)
    /// iOS woke the app or it came to the front: look now.
    func look()
    /// A wake in the background: looks, and comes back when something new came or the time is over.
    func refresh(within seconds: Double) async
    /// iOS is about to put the app to sleep.
    func rest() async
    /// It is known where the glucose comes from, and that source can keep an entry: iOS may have started the app for just one.
    func begun() async

    // as in `Logic`
    func choose(_ person: Whose, _ kind: SourceKind) async -> Answer
    func lookUp(invite: String) async -> Result<InviteFacts, Refusal>
    func open(invite: String) async -> Answer
    func forgetInvite() async
    func join(_ invite: InviteFacts, whose: Whose, as name: String) async -> Answer
    /// How whoever is followed sees this phone's person, or will with the next `join`.
    func set(me: Me) async -> Answer
    /// That picture, as long as nobody is followed.
    var picture: Avatar? { get set }
    func stopFollowing() async -> Answer
    func scanSensor() async -> Result<ScanOutcome, Refusal>
    func signInToLibreView(email: String, password: String) async -> Answer
    func forgetSensor() async -> Answer
    /// `SensorSource.pair` and `isYours`.
    func pair(_ family: OtherSensorFamily) async -> Answer
    func isYours(_ yes: Bool)
    /// `SensorSource.resend`, if a sensor of this iPhone's own is in use.
    func resend(from minute: Int)

    /// Entries for a log the source keeps (the followed person's, a site's). nil = the log is this iPhone's: the hub's.
    func log(_ entries: [Treatment]) async -> Answer?

    /// What the source in use keeps of `history` by itself, maybe from years before what it told; nil = nothing.
    func stored(of history: String) async -> (any ReadingsStoring)?

    /// The accounts and sites, for the sign-in pages (`Logic.accounts`).
    var accounts: any Accounts { get }
    /// Which pump, whose, and Medtrum's account (`Logic.pumps`).
    var pumps: any Pumps { get }
    /// Following somebody beside this iPhone (`Logic.nearby`).
    var nearby: any NearbyFollowing { get }
}

extension Desk {
    var nearby: any NearbyFollowing { NobodyNearby.shared }
}

extension Desk {
    // nobody is followed
    func set(me: Me) async -> Answer { .success(()) }
    var picture: Avatar? {
        get { nil }
        set {}
    }
}

extension Desk {
    func pair(_ family: OtherSensorFamily) async -> Answer { .failure(.noLogic) }
    func isYours(_ yes: Bool) {}
}

extension Desk {
    func begun() async {}
    func stored(of history: String) async -> (any ReadingsStoring)? { nil }
}

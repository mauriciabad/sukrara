// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

// Sending the sensor's glucose to LibreView, as the screens know it: plain values. Android's uploader fills it.

/// `libreView`: whether the glucose goes up, and if not, why.
nonisolated struct LibreViewFacts: Equatable, Sendable {
    enum State: Equatable, Sendable {
        case off
        /// On, and no account yet; LibreView no longer takes the one it has.
        case signIn, signInAgain
        /// LibreView takes one uploading device for each account, and that is another one now: nothing goes up until `takeOver()`.
        case otherDevice
        /// On, and nothing went up yet.
        case waiting
        case sent
        /// LibreView lacks hours of what this iPhone has (`at`: since when), whatever the reason.
        case behind
        /// The last try failed: tried again by itself.
        case failing
    }

    enum Trouble: Equatable, Sendable { case offline, busy, maintenance, password, refused, noAnswer }

    var state = State.off
    var isOn = false
    /// This iPhone reads a sensor of its own person now: nothing else can go up.
    var readsSensor = false
    /// The LibreView account; nil = none.
    var email: String?
    /// The last upload, with `count` values; in `behind`: since when LibreView has nothing.
    var at: Date?
    var count = 0
    var trouble: Trouble?
    /// All glucose goes up by itself from here on.
    var from: Date?
    /// Since then this iPhone has glucose that goes up only when it is asked for (`sendEarlier`): LibreView may have it from another
    /// phone or app. nil = none.
    var earlier: Date?
    /// How often it goes up.
    var minutes = 5.0
    /// For home: since when LibreView lacks hours of glucose, whatever `state` says; nil also while only the internet is missing.
    var behind: Date?
}

/// What the page asks. Every question gets one answer; a state that changes with it may come a moment after.
protocol LibreViewUpload: AnyObject {
    /// Success = the account is kept, in the Keychain alone; `LibreViewFacts.State.otherDevice` may be what it says then. `.refused` =
    /// a wrong email or password, and nothing was kept.
    func signIn(email: String, password: String) async -> Answer
    /// Forgets the password. What LibreView has it keeps.
    func signOut() async -> Answer
    func set(on: Bool) async -> Answer
    /// The other device stops uploading for good.
    func takeOver() async -> Answer
    func sendEarlier() async -> Answer
    func set(minutes: Double) async -> Answer
}

/// A build that can't send.
final class NoLibreView: LibreViewUpload {
    func signIn(email: String, password: String) async -> Answer { .failure(.noLogic) }
    func signOut() async -> Answer { .failure(.noLogic) }
    func set(on: Bool) async -> Answer { .failure(.noLogic) }
    func takeOver() async -> Answer { .failure(.noLogic) }
    func sendEarlier() async -> Answer { .failure(.noLogic) }
    func set(minutes: Double) async -> Answer { .failure(.noLogic) }
}

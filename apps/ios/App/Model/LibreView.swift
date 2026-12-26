// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

// Sending a person's glucose, insulin, carbs and notes to LibreView, as the screens know it: plain values. Android's uploader fills it.

/// `libreView`: whether they go up, and if not, why.
nonisolated struct LibreViewFacts: Equatable, Sendable {
    enum State: Equatable, Sendable {
        case off
        /// On, and no account yet; LibreView no longer takes the one it has.
        case signIn, signInAgain
        /// LibreView takes one uploading device for each account, and that is another one now: nothing goes up until `takeOver()`.
        case otherDevice
        /// The Libre app uploads the glucose, and LibreLinkUp doesn't say which one it is: nothing goes up beside it.
        case libreAppUnknown
        /// It stopped uploading right after this iPhone signed in (`at`), so nothing goes up from here either until `sendAgain()`.
        case libreAppStopped
        /// On, and nothing went up yet.
        case waiting
        case sent
        /// LibreView lacks hours of what this iPhone has (`at`: since when), whatever the reason.
        case behind
        /// The last try failed: tried again by itself.
        case failing
    }

    enum Trouble: Equatable, Sendable { case offline, busy, maintenance, password, refused, noAnswer }

    /// What goes up, each from the moment it is chosen.
    struct Choice: Equatable, Sendable {
        var glucose = true
        /// Insulin, carbs and notes.
        var treatments = true
    }

    var state = State.off
    var isOn = false
    var sends = Choice()
    /// This iPhone reads a sensor of its own person now: only then glucose can go up.
    var readsSensor = false
    /// The Libre app uploads the person's glucose, and their insulin, carbs and notes can go up beside it: the device that LibreView
    /// shows them under. nil = not so.
    var beside: String?
    /// LibreView took the last insulin, carbs or note for wrong: they go up again once something in the log changes.
    var refusesTreatments = false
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
    func set(sends: LibreViewFacts.Choice) async -> Answer
    /// The other device stops uploading for good.
    func takeOver() async -> Answer
    func sendEarlier() async -> Answer
    /// After `libreAppStopped`, once the person signed in to the Libre app again.
    func sendAgain() async -> Answer
    func set(minutes: Double) async -> Answer
}

/// A build that can't send.
final class NoLibreView: LibreViewUpload {
    func signIn(email: String, password: String) async -> Answer { .failure(.noLogic) }
    func signOut() async -> Answer { .failure(.noLogic) }
    func set(on: Bool) async -> Answer { .failure(.noLogic) }
    func set(sends: LibreViewFacts.Choice) async -> Answer { .failure(.noLogic) }
    func takeOver() async -> Answer { .failure(.noLogic) }
    func sendEarlier() async -> Answer { .failure(.noLogic) }
    func sendAgain() async -> Answer { .failure(.noLogic) }
    func set(minutes: Double) async -> Answer { .failure(.noLogic) }
}

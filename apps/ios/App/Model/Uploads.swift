// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

// What goes by itself to a person's own Nightscout site and Tidepool account, as the screens know it: plain values. Android's
// uploaders fill them.

/// `uploads`: how each does; nil = this build can't send there.
nonisolated struct UploadsFacts: Equatable, Sendable {
    var nightscout: NightscoutUploadFacts?
    var tidepool: TidepoolFacts?
}

nonisolated enum SendState: Equatable, Sendable {
    case off
    /// On, and no site or account yet; the one it has is refused.
    case signIn, signInAgain
    /// Something else sends glucose there too, as the site names it: it waits for the person's word (`goOnBeside`).
    case beside(String)
    /// The site is where the glucose comes from: it gets nothing back.
    case sameAsSource
    /// On, and nothing went up yet.
    case waiting
    case sent
    /// The last try failed: tried again by itself.
    case failing
}

nonisolated struct NightscoutUploadFacts: Equatable, Sendable {
    struct Choice: Equatable, Sendable {
        var glucose = true
        var treatments = true
        var sensor = true
        var battery = true
    }

    var state = SendState.off
    var isOn = false
    /// The site's address; nil = none is connected.
    var site: String?
    /// It was connected with an access token, not the API secret: only then the site takes API v3.
    var hasToken = false
    var usesV3 = false
    var sends = Choice()
    /// The last upload that took something along, with `count` of them.
    var at: Date?
    var count = 0
    var trouble: LibreViewFacts.Trouble?
    /// `LibreViewFacts.behind`.
    var behind: Date?
}

nonisolated struct TidepoolFacts: Equatable, Sendable {
    struct Choice: Equatable, Sendable {
        var glucose = true
        var treatments = true
        /// The followed person's data too, to this account: the follower's own choice.
        var followed = false
        /// Glucose that a service sends there itself, maybe: then it would count twice. Of a Nightscout site or a pump, of
        /// LibreLinkUp, of Dexcom.
        var fromSource = false
        var fromLibreLinkUp = true
        var fromDexcom = true
    }

    var state = SendState.off
    var isOn = false
    var isSignedIn = false
    /// nil also when the Keychain didn't give it: `isSignedIn` says whether there is an account.
    var email: String?
    var sends = Choice()
    var at: Date?
    var count = 0
    var trouble: LibreViewFacts.Trouble?
    var behind: Date?
}

/// What the pages ask. Every question gets one answer; the state that changes with it is told first.
protocol NightscoutUpload: AnyObject {
    /// The site is asked first. Success = it took the token, which is in the Keychain now, and the upload is on. `.refused`: it
    /// doesn't take it; `.notFound`: there is no Nightscout at this address. Nothing was kept then. An empty `secret`: the kept one.
    func connect(site: String, secret: String) async -> Answer
    /// The site is asked with what is kept of it; nothing changes.
    func test() async -> Answer
    func set(on: Bool) async -> Answer
    func set(sends: NightscoutUploadFacts.Choice) async -> Answer
    func set(usesV3: Bool) async -> Answer
    /// It sends beside whatever else does: the site has both then.
    func goOnBeside() async -> Answer
    /// Forgets the site and its token. What the site has it keeps.
    func remove() async -> Answer
}

protocol TidepoolUpload: AnyObject {
    /// The password goes out once and isn't kept. `.refused`: a wrong email or password.
    func signIn(email: String, password: String) async -> Answer
    func signOut() async -> Answer
    func set(on: Bool) async -> Answer
    func set(sends: TidepoolFacts.Choice) async -> Answer
}

protocol Uploads: AnyObject {
    var nightscout: any NightscoutUpload { get }
    var tidepool: any TidepoolUpload { get }
}

/// A build that can't send.
final class NoUploads: Uploads, NightscoutUpload, TidepoolUpload {
    var nightscout: any NightscoutUpload { self }
    var tidepool: any TidepoolUpload { self }
    func connect(site: String, secret: String) async -> Answer { .failure(.noLogic) }
    func test() async -> Answer { .failure(.noLogic) }
    func set(on: Bool) async -> Answer { .failure(.noLogic) }
    func set(sends: NightscoutUploadFacts.Choice) async -> Answer { .failure(.noLogic) }
    func set(usesV3: Bool) async -> Answer { .failure(.noLogic) }
    func goOnBeside() async -> Answer { .failure(.noLogic) }
    func remove() async -> Answer { .failure(.noLogic) }
    func signIn(email: String, password: String) async -> Answer { .failure(.noLogic) }
    func signOut() async -> Answer { .failure(.noLogic) }
    func set(sends: TidepoolFacts.Choice) async -> Answer { .failure(.noLogic) }
}

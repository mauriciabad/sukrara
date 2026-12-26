// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// Why there is no glucose value to show and what can be done about it (Android `NoDataReason`, #72): the menu bar
/// panel says it with a sentence of why and its action, the widgets with the reason and where to go. Never a bare "No
/// readings yet". The app decides it (`AppModel.noDataReason`) and hands it to the widgets in their snapshot, so the
/// panel and the widgets give the same reason; each words it in the person's language.
public enum NoDataReason: Codable, Sendable, Equatable {
    /// A dev or snapshot run: nothing is monitored on purpose.
    case offlineBuild
    /// No source: this Mac left a link (*Stop following*) and reads nothing until one is picked.
    case noSource
    /// Nobody is followed (first run, after Stop following), or an invite is being looked up.
    case notFollowing
    /// This Mac asked to follow; the wearer allows it on their phone.
    case waitingApproval
    /// The wearer said no.
    case declined
    /// Another device used the invite first.
    case inviteUsed
    /// The invite expired before the wearer answered.
    case inviteExpired
    /// The wearer stopped sharing with this Mac.
    case revoked
    /// Following can't continue.
    case broken(LinkProblem)
    /// Following, but no readings: the wearer's phone isn't heard, or it is and its source says why (#265,
    /// contracts/sources/status.json `reasons`).
    case wearer(WearerQuiet)
    /// Following, but the wearer's readings are of another version (THE VERSION RULE, docs/48): `thisApp` = this Mac's
    /// Sukrara is the one to update, else the wearer's. Shown even while the last value shows: every new reading is
    /// being dropped.
    case updateToFollow(thisApp: Bool)
    /// Juggluco on this network gives no reading.
    case juggluco(JugglucoWait)
    /// The Nightscout site gives no reading (contracts/sources/health.json in the panel's words).
    case nightscout(NightscoutWait)
    /// LibreLinkUp gives no reading.
    case libreLinkUp(LibreLinkUpWait)
    /// MiniMed's CareLink gives no reading (docs/51 "States and exits").
    case careLink(CareLinkWait)
    /// Dexcom Share gives no reading (docs/56 "States and exits").
    case dexcomShare(DexcomShareWait)

    /// The Keychain won't give the account of an online source (its name, "LibreLinkUp") now: read again by itself (#353).
    case accountUnreadable(service: String)
    /// The person didn't let Sukrara read that account when macOS asked: it asks again only when they choose to (#353).
    case accountRefused(service: String)
    /// Someone was being read, and their account is no longer in the Keychain or is damaged: sign in again (#353).
    case accountLost(service: String)
    /// This Mac's clock is behind the readings by `minutes`, so the new ones are dropped: they'd look fresh for too long
    /// (Android's *Phone clock is behind*, #50, #353). Shown even while the last value shows.
    case clockBehind(minutes: Int)

    /// Why Juggluco gives no reading (`LanState` in words the widget can carry).
    public enum JugglucoWait: Codable, Sendable, Equatable {
        case looking, notFound, firstReading, refusedSecret, localNetworkDenied
        /// Another Juggluco answers, and nobody has said yet if it is the same person's (#323). Shown even while the last
        /// value shows: nothing of it is read.
        case another
        case unreachable(host: String)
        case notHomeNetwork(typed: String)
    }

    /// Why the Nightscout site gives no reading.
    public enum NightscoutWait: Codable, Sendable, Equatable {
        /// Nightscout is the source, no site connected yet.
        case noSite
        /// The first call is on its way.
        case connecting
        /// The site answers but has no glucose at all.
        case noGlucose
        /// The site answers, nothing new since `since` (epoch s): the uploader is the place to look.
        case silent(since: TimeInterval)
        /// No network on this Mac: it catches up when it's back.
        case offline
        /// A network, but no answer from the site.
        case unreachable(host: String)
        /// The site refused the token or API secret.
        case signedOut
        /// The site asked to wait.
        case rateLimited
    }

    /// Why LibreLinkUp gives no reading (contracts/sources/health.json with LibreLinkUp's own states).
    public enum LibreLinkUpWait: Codable, Sendable, Equatable {
        /// No account signed in, or no one picked yet: Connect.
        case notSignedIn
        /// The first call is on its way.
        case connecting
        /// LibreLinkUp answers but has no glucose at all (the Libre app sends it once its sensor runs).
        case noGlucose
        /// LibreLinkUp answers, nothing new since `since` (epoch s): the Libre app is the place to look.
        case silent(since: TimeInterval)
        /// No network on this Mac: it catches up when it's back.
        case offline
        /// A network, but no answer from LibreLinkUp: it tries again by itself.
        case unreachable
        /// LibreLinkUp refused the password.
        case signedOut
        /// LibreLinkUp asked to wait.
        case rateLimited
        /// New terms to accept in the LibreLinkUp app.
        case terms
        /// No one shares with this account now.
        case notShared
        /// The person picked stopped sharing with this account; others still do.
        case pickedGone
        /// LibreLinkUp stopped answering Sukrara: Abbott changed it.
        case stopped
        /// LibreView is down for maintenance in the account's region (HTTP 911): an expected wait, not an error, until
        /// `until` (epoch s) when Abbott's status page says it (nil = no end known). Its way out: change the source.
        case maintenance(until: TimeInterval?)
    }

    /// Why MiniMed's CareLink gives no reading (contracts/sources/health.json, the CareLink states of docs/51).
    public enum CareLinkWait: Codable, Sendable, Equatable {
        /// MiniMed is the source, nobody signed in to CareLink yet: sign in.
        case notSignedIn
        /// The first call is on its way.
        case connecting
        /// CareLink answers but has no glucose at all.
        case noGlucose
        /// Nothing new since `since` (epoch s): MiniMed Mobile hasn't uploaded (the phone offline, the pump or sensor
        /// out of range); it catches up when it's online.
        case silent(since: TimeInterval)
        case offline
        /// A network, but no answer from CareLink (down, a release): it tries again by itself.
        case unreachable
        /// CareLink signed Sukrara out (another sign-in with the login, a CareLink release): sign in again.
        case signedOut
        case rateLimited
        /// A care partner account no one shares with (yet, or any more).
        case notShared
        /// The person picked stopped sharing with the care partner account; others still do.
        case pickedGone
        /// A care partner account that follows several people: whose glucose?
        case choose
        /// CareLink stopped answering Sukrara (*Upgrade application*): Medtronic changed it.
        case stopped
    }

    /// Why Dexcom Share gives no reading (contracts/sources/health.json, docs/56).
    public enum DexcomShareWait: Codable, Sendable, Equatable {
        /// Dexcom Share is the source, no account signed in: sign in.
        case notSignedIn
        /// The first call is on its way.
        case connecting
        /// Signed in, and the account has no glucose at all: Share is off or has no follower, another account, no sensor.
        case noGlucose
        /// Nothing new since `since` (epoch s): the phone with the Dexcom app is the place to look.
        case silent(since: TimeInterval)
        case offline
        /// A network, but no answer from Dexcom: it tries again by itself.
        case unreachable
        /// Dexcom refused the password.
        case signedOut
        /// Dexcom asked to wait, or locked the account for a while: it tries again by itself.
        case rateLimited
        /// Dexcom Share stopped answering Sukrara: Dexcom changed it.
        case stopped
    }

    /// What the panel offers for it: follow someone (a new invite), the Following settings (cancel a request, stop
    /// following), Juggluco's settings (address, secret), the Nightscout source's (site, token) or LibreLinkUp's
    /// (sign in, whose glucose), this Mac's date and time, or the source asked again.
    public enum Action: Sendable, Equatable {
        case follow, following, source, juggluco, nightscout, libreLinkUp, careLink, dexcomShare, update, clock, retry
    }

    /// LibreView's maintenance: an expected wait (the clock symbol, never the "no readings" or an error mark).
    public var isMaintenance: Bool {
        if case .libreLinkUp(.maintenance) = self { return true }
        return false
    }

    public var action: Action? {
        switch self {
        case .notFollowing, .declined, .inviteUsed, .inviteExpired, .revoked: .follow
        case .waitingApproval, .broken: .following
        case .noSource: .source
        case .clockBehind: .clock
        case .accountUnreadable: nil
        case .accountRefused: .retry
        case .accountLost: .source
        case .juggluco(.looking), .juggluco(.firstReading): nil
        case .juggluco: .juggluco
        case .nightscout(.unreachable), .nightscout(.signedOut), .nightscout(.noSite): .nightscout
        case .nightscout: nil
        case .libreLinkUp(.notSignedIn), .libreLinkUp(.signedOut), .libreLinkUp(.notShared), .libreLinkUp(.pickedGone),
            .libreLinkUp(.terms),
            .libreLinkUp(.stopped), .libreLinkUp(.maintenance):
            .libreLinkUp
        case .libreLinkUp: nil
        case .careLink(.notSignedIn), .careLink(.signedOut), .careLink(.notShared), .careLink(.pickedGone),
            .careLink(.choose), .careLink(.stopped):
            .careLink
        case .careLink: nil
        case .dexcomShare(.notSignedIn), .dexcomShare(.noGlucose), .dexcomShare(.signedOut), .dexcomShare(.stopped):
            .dexcomShare
        case .dexcomShare: nil
        case .updateToFollow(let thisApp): thisApp ? .update : nil
        case .offlineBuild, .wearer: nil
        }
    }
}

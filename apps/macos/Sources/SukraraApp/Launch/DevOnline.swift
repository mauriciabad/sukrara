// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import Foundation
    import Synchronization
    import SukraraCore
    import SukraraShare

    /// Debug builds only (docs/44 Appendix G finding 17): a dev run (`SUKRARA_DEV=1`, its own data) can read the online
    /// sources from servers on this Mac, so their journeys are walked on the app and not only in unit tests:
    /// `SUKRARA_DEV_LIBRELINKUP=http://127.0.0.1:8766` sends LibreLinkUp's calls to `tools/librelinkup-probe/fake.py`,
    /// `SUKRARA_DEV_DEXCOMSHARE=http://127.0.0.1:8772` sends Dexcom Share's calls to `tools/dexcom-share-fake/fake.py`,
    /// `SUKRARA_DEV_CARELINK=http://127.0.0.1:8767` sends MiniMed's CareLink calls and its sign-in page to
    /// `tools/carelink-probe/fake.py`, `SUKRARA_DEV_NIGHTSCOUT=1` runs the Nightscout source for a site on this Mac (loopback http, which every run
    /// accepts). Off unless asked; never in a release build, a snapshot or a normal run. Secrets of such a run stay in
    /// memory (`DevSecrets`): it never writes the login Keychain.
    enum DevOnline {
        /// The fake LibreLinkUp's address, when this run asks for one (loopback http only).
        static func libreLinkUp(_ env: [String: String]) -> URL? {
            loopbackServer(env["SUKRARA_DEV_LIBRELINKUP"])
        }

        /// The fake Dexcom Share's address, when this run asks for one (loopback http only).
        static func dexcomShare(_ env: [String: String]) -> URL? {
            loopbackServer(env["SUKRARA_DEV_DEXCOMSHARE"])
        }

        /// The fake CareLink's address, when this run asks for one (loopback http only).
        static func careLink(_ env: [String: String]) -> URL? {
            loopbackServer(env["SUKRARA_DEV_CARELINK"])
        }

        /// The Nightscout source runs (for a site on this Mac).
        static func nightscout(_ env: [String: String]) -> Bool { env["SUKRARA_DEV_NIGHTSCOUT"] == "1" }

        /// Whether `plan` may run them: a debug dev run with its own data (not a snapshot), asked for.
        static func allowed(_ plan: LaunchPlan, _ env: [String: String]) -> Bool {
            guard plan.data.isIsolated, plan.mode == .normal || plan.mode == .fixture else { return false }
            return libreLinkUp(env) != nil || dexcomShare(env) != nil || careLink(env) != nil || nightscout(env)
        }
    }

    /// The secrets of a dev run with online sources: in memory only (never the login Keychain).
    final class DevSecrets: SecretStoring {
        private let items = Mutex<[String: Data]>([:])

        func read(account: String) -> Data? { items.withLock { $0[account] } }
        func write(_ data: Data, account: String) { items.withLock { $0[account] = data } }
        func delete(account: String) { _ = items.withLock { $0.removeValue(forKey: account) } }
    }
#endif

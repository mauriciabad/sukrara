// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import Foundation

    /// The uploads to Nightscout and Tidepool in a made-up state: `-uploads beside` beside `-scene`.
    enum UploadExample: String, CaseIterable {
        case off, missing, waiting, sent, beside, refused, sameSite, offline, busy, behind

        static var atLaunch: UploadExample {
            UserDefaults.standard.string(forKey: "uploads").flatMap(UploadExample.init) ?? .off
        }

        func facts(now: Date) -> UploadsFacts {
            var (site, tidepool) = (NightscoutUploadFacts(), TidepoolFacts())
            guard self != .off else { return UploadsFacts(nightscout: site, tidepool: tidepool) }
            (site.isOn, tidepool.isOn) = (true, true)
            if self != .missing {
                (site.site, site.hasToken) = ("https://ns.example.org", true)
                (tidepool.isSignedIn, tidepool.email) = (true, "alex@example.org")
            }
            var at: Date? = now.addingTimeInterval(-180)
            switch self {
            case .off: break
            case .missing: (site.state, tidepool.state, at) = (.signIn, .signIn, nil)
            case .waiting: (site.state, tidepool.state, at) = (.waiting, .waiting, nil)
            case .sent: (site.state, tidepool.state) = (.sent, .sent)
            case .beside: (site.state, tidepool.state, at) = (.beside("xDrip-DexcomG6"), .sent, nil)
            case .refused:
                (site.state, tidepool.state, tidepool.isSignedIn) = (.signInAgain, .signInAgain, false)
            case .sameSite: (site.state, tidepool.state) = (.sameAsSource, .waiting)
            case .offline:
                (site.state, tidepool.state) = (.failing, .failing)
                (site.trouble, tidepool.trouble) = (.offline, .offline)
            case .busy:
                (site.state, tidepool.state) = (.failing, .failing)
                (site.trouble, tidepool.trouble) = (.busy, .busy)
            case .behind:
                at = now.addingTimeInterval(-5 * 3600)
                (site.state, tidepool.state) = (.failing, .failing)
                (site.trouble, tidepool.trouble) = (.noAnswer, .noAnswer)
                (site.behind, tidepool.behind) = (at, at)
            }
            (site.at, tidepool.at) = (at, at)
            return UploadsFacts(nightscout: site, tidepool: tidepool)
        }
    }

    /// Both as a script: nothing leaves the iPhone, and any address and any password will do.
    final class ScriptedUploads: SendingAsks, Uploads {
        let nightscout: any NightscoutUpload
        let tidepool: any TidepoolUpload
        var uploads: any Uploads { self }

        init(_ door: SendingDoor, _ example: UploadExample) {
            door.facts = example.facts(now: .now)
            nightscout = ScriptedNightscout(door)
            tidepool = ScriptedTidepool(door)
        }

        fileprivate static func work() async { try? await Task.sleep(for: .seconds(0.7)) }
    }

    private final class ScriptedNightscout: NightscoutUpload {
        private weak var door: SendingDoor?
        init(_ door: SendingDoor) { self.door = door }

        private func change(_ what: (inout NightscoutUploadFacts) -> Void) async -> Answer {
            await ScriptedUploads.work()
            guard var facts = door?.facts.nightscout else { return .failure(.noLogic) }
            what(&facts)
            door?.facts.nightscout = facts
            return .success(())
        }

        func connect(site: String, secret: String) async -> Answer {
            guard secret != "wrong" else { return .failure(.refused) }
            return await change {
                ($0.site, $0.hasToken, $0.isOn, $0.state) = (site, secret.contains("-"), true, .waiting)
            }
        }
        func test() async -> Answer { await change { _ in } }
        func set(on: Bool) async -> Answer {
            await change { ($0.isOn, $0.state) = (on, !on ? .off : $0.site == nil ? .signIn : .waiting) }
        }
        func set(sends: NightscoutUploadFacts.Choice) async -> Answer { await change { $0.sends = sends } }
        func set(usesV3: Bool) async -> Answer { await change { $0.usesV3 = usesV3 } }
        func goOnBeside() async -> Answer { await change { $0.state = .waiting } }
        func remove() async -> Answer { await change { $0 = .init() } }
    }

    private final class ScriptedTidepool: TidepoolUpload {
        private weak var door: SendingDoor?
        init(_ door: SendingDoor) { self.door = door }

        private func change(_ what: (inout TidepoolFacts) -> Void) async -> Answer {
            await ScriptedUploads.work()
            guard var facts = door?.facts.tidepool else { return .failure(.noLogic) }
            what(&facts)
            door?.facts.tidepool = facts
            return .success(())
        }

        func signIn(email: String, password: String) async -> Answer {
            guard password != "wrong" else { return .failure(.refused) }
            return await change { ($0.email, $0.isSignedIn, $0.state) = (email, true, $0.isOn ? .waiting : .off) }
        }
        func signOut() async -> Answer {
            await change { ($0.email, $0.isSignedIn, $0.state) = (nil, false, $0.isOn ? .signIn : .off) }
        }
        func set(on: Bool) async -> Answer {
            await change { ($0.isOn, $0.state) = (on, !on ? .off : $0.isSignedIn ? .waiting : .signIn) }
        }
        func set(sends: TidepoolFacts.Choice) async -> Answer { await change { $0.sends = sends } }
    }
#endif

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import Foundation
    import SukraraCore
    import SukraraShare

    /// A made-up pump beside a scene, by `-pump <name>`: any login works, `wrong` as the password is refused.
    final class ScriptedPumps: Pumps {
        enum Scene: String {
            /// MiniMed through CareLink, one's own; a care partner's; a login that another device took.
            case miniMed, partner, signedOut
            /// Medtrum: beside one's own glucose, not said whose yet, someone else's, its account refused, two people.
            case medtrum, asks, elses, refused, several
            case tandem, none
        }

        let scene = UserDefaults.standard.string(forKey: "pump").flatMap(Scene.init)
        private(set) var facts = PumpFacts()
        private let tell: (Fact) -> Void

        init(tell: @escaping (Fact) -> Void) {
            self.tell = tell
            let ago = Date.now.addingTimeInterval(-170)
            facts.person = scene == .partner ? .theirs : .yours
            facts.isAnswered = scene != nil
            switch scene {
            case .miniMed, .partner: (facts.pump, facts.at) = (.miniMed, ago)
            case .signedOut: facts.pump = .miniMed
            case .medtrum: medtrum(said: true, .live)
            case .asks: medtrum(said: nil, .off)
            case .elses: medtrum(said: false, .off)
            case .refused: medtrum(said: true, .signedOut)
            case .several:
                medtrum(said: nil, .choose)
                facts.account = nil
                facts.easyView?.name = nil
                facts.easyView?.reads = nil
                facts.easyView?.people = [.init(id: "1", name: "Lucía"), .init(id: "2", name: "Marc")]
            case .tandem: facts.pump = .tandem
            case .some(.none), nil: break
            }
        }

        private func medtrum(said: Bool?, _ health: EasyViewSnapshot.Health) {
            facts.pump = .medtrum
            facts.held = said == true ? nil : said == false ? .someoneElses : .notSaid
            facts.account = AccountPump(id: "medtrum:1", follows: "Lucía", shown: "sensor-own", said: said)
            var easy = EasyViewFacts(email: "alex@example.org")
            (easy.reads, easy.name, easy.health) = ("1", "Lucía", health)
            if health == .live {
                facts.at = .now.addingTimeInterval(-70)
                easy.newest = facts.at
            }
            facts.easyView = easy
        }

        /// CareLink's scenes read their glucose from it.
        var source: (SourceFacts, AccountFacts)? {
            guard let scene, [.miniMed, .partner, .signedOut].contains(scene) else { return nil }
            let isPartner = scene == .partner
            let people = isPartner ? [Account.Person(id: "1", name: "Ana"), Account.Person(id: "2", name: "Pau")] : []
            let account = Account(
                login: isPartner ? "alex_family" : "alex_example", people: people, reads: isPartner ? "1" : nil,
                state: scene == .signedOut ? .trouble(.signedOut) : .works, newest: .now.addingTimeInterval(-170),
                careLink: Account.CareLink(isUS: false, isCarePartner: isPartner))
            return (
                SourceFacts(person: isPartner ? .theirs : .yours, kind: .careLink),
                AccountFacts(known: [.careLink: account])
            )
        }

        func choose(_ pump: PumpSystem?) async -> Answer {
            facts.pump = pump
            facts.isAnswered = true
            facts.held = nil
            tell(.pumpUse(facts))
            return .success(())
        }

        func answer(_ asked: AccountPump, same: Bool) async -> Answer {
            medtrum(said: same, same ? .live : .off)
            tell(.pumpUse(facts))
            return .success(())
        }

        func signInToEasyView(email: String, password: String, server: String) async -> EasyViewConnectResult {
            try? await Task.sleep(for: .seconds(0.7))
            guard password != "wrong" else { return .badCredentials }
            medtrum(said: nil, .off)
            tell(.pumpUse(facts))
            return .connected
        }

        func read(_ person: Account.Person) async {
            facts.easyView?.reads = person.id
            tell(.pumpUse(facts))
        }

        func retryEasyView() {}

        func signOutOfEasyView() async {
            (facts.easyView, facts.account, facts.held, facts.at) = (nil, nil, .notSaid, nil)
            tell(.pumpUse(facts))
        }
    }
#endif

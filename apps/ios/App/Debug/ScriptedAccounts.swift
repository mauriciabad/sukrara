// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import Foundation

    /// Accounts that are a script: any login works, `wrong` as the password is refused, and LibreLinkUp's account has two
    /// people.
    final class ScriptedAccounts: Accounts {
        private var facts = AccountFacts()
        private let tell: (Fact) -> Void

        init(tell: @escaping (Fact) -> Void) { self.tell = tell }

        private let people = [Account.Person(id: "1", name: "Ana"), Account.Person(id: "2", name: "Pau")]

        func signIn(_ login: SourceLogin) async -> Result<SignedIn, SignInTrouble> {
            try? await Task.sleep(for: .seconds(0.7))
            switch login {
            case .libreLinkUp(let email, let password):
                if password == "wrong" { return .failure(.refused(again: false)) }
                facts.known[.libreLinkUp] = Account(login: email, people: people)
            case .dexcomShare(let region, let name, let password):
                if password == "wrong" { return .failure(.refused(again: true)) }
                facts.known[.dexcomShare] = Account(login: name, region: region)
            case .nightscout(let address, let token):
                if address.hasPrefix("http://") { return .failure(.notSecure) }
                if token == "wrong" { return .failure(.refused(again: false)) }
                facts.known[.nightscout] = Account(login: address, bothWays: true)
            case .careLink(let country, _):
                facts.known[.careLink] = Account(
                    login: "alex_example", people: people,
                    careLink: Account.CareLink(isUS: country == "US", isCarePartner: true))
            case .juggluco(let address, let secret):
                if secret == "wrong" { return .failure(.juggluco(.secret)) }
                if address == "nowhere" { return .failure(.juggluco(.notHere)) }
                // `other`: another one answers; `two`: it reads two sensors
                facts.known[.lanJuggluco] = Account(
                    login: "", state: address == "other" ? .trouble(.juggluco(.another("192.168.1.77"))) : .works,
                    newest: .now,
                    juggluco: address == "other"
                        ? JugglucoFacts()
                        : JugglucoFacts(
                            host: "192.168.1.23", counts: "3MH00MADE1", other: address == "two" ? "3MH00MADE2" : nil))
            }
            tell(.accounts(facts))
            return .success([.libreLinkUp, .careLink].contains(login.kind) ? .choose(people) : .ready)
        }

        func signInAgain(_ kind: SourceKind) async -> Result<SignedIn, SignInTrouble> { .success(.ready) }
        func read(_ person: Account.Person, from kind: SourceKind) async -> Answer {
            facts.known[kind]?.reads = person.id
            facts.known[kind]?.state = .works
            facts.known[kind]?.newest = .now
            tell(.accounts(facts))
            return .success(())
        }
        func retry(_ kind: SourceKind) {}
        func set(nightscoutTreatments isOn: Bool) async -> Answer {
            facts.known[.nightscout]?.bothWays = isOn
            tell(.accounts(facts))
            return .success(())
        }
        func signOut(_ kind: SourceKind) async -> Answer {
            facts.known[kind] = nil
            tell(.accounts(facts))
            tell(.source(SourceFacts()))
            return .success(())
        }
        func keepCurrent() async -> Answer { .success(()) }
        func delete(_ kept: KeptPerson) async {}
    }
#endif

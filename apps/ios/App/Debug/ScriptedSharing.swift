// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import Foundation

    /// Who follows in a made-up state: `-sharing asked` beside `-scene`, or Settings › Debug.
    enum SharingScene: String, CaseIterable, Identifiable {
        case nobody, followers, asked, askedTwice, off, offline, elsewhere, starting, stuck, broken,
            left, allLeft, newIPhone, later

        var id: Self { self }

        var name: String {
            switch self {
            case .nobody: "Nobody yet"
            case .followers: "Three followers, one invite"
            case .asked: "Somebody asks"
            case .askedTwice: "Two ask, one needs the code"
            case .off: "Off"
            case .offline: "No internet"
            case .elsewhere: "Another phone shares"
            case .starting: "Starting"
            case .stuck: "Can't be read, though unlocked"
            case .broken: "Can't be read"
            case .left: "One stopped following"
            case .allLeft: "The only one stopped following"
            case .newIPhone: "A new iPhone"
            case .later: "As a release build"
            }
        }

        static var atLaunch: SharingScene {
            UserDefaults.standard.string(forKey: "sharing").flatMap(SharingScene.init) ?? .nobody
        }

        func facts(isYours: Bool, now: Date) -> SharingFacts {
            var facts = SharingFacts(state: .sharing, name: "Alex", reach: .connected)
            facts.followers = [
                Follower(id: "f1", name: "Marta", since: now.addingTimeInterval(-180 * 86_400), canAdd: true),
                Follower(id: "f2", name: "Joan", since: now.addingTimeInterval(-22 * 86_400), canAdd: false),
                Follower(
                    id: "f3", name: "Escola del Mar", since: now.addingTimeInterval(-3 * 86_400), canAdd: false,
                    updatesThere: true),
            ]
            switch self {
            case .nobody: facts = SharingFacts(state: .never)
            case .followers: facts.invites = [Self.invite(2, "Grandma", hoursAgo: 5, now)]
            case .asked: facts.requests = [Self.request(1, "Pau", for: "my brother", now)]
            case .askedTwice:
                facts.requests = [
                    Self.request(1, "Pau", for: "my brother", now), Self.request(2, "", for: "", needsCode: true, now),
                ]
            case .off: (facts.isOn, facts.reach) = (false, .off)
            case .offline: facts.reach = .connecting
            case .elsewhere: facts.state = .elsewhere(reaches: false)
            case .starting: facts = SharingFacts(state: .unreadable(passes: true))
            case .stuck: facts = SharingFacts(state: .unreadable(passes: true), isStuck: true)
            case .broken: facts = SharingFacts(state: .unreadable(passes: false))
            case .left:
                facts.left = [LeftFollower(id: "l1", name: "Berta", at: now.addingTimeInterval(-2 * 3600))]
            case .allLeft:
                facts.followers = []
                facts.left = [LeftFollower(id: "l1", name: "Berta", at: now.addingTimeInterval(-2 * 3600))]
            case .newIPhone: facts = SharingFacts(state: .never, name: "Alex", lost: ["Marta", "Joan"])
            case .later: break
            }
            if !isYours { (facts.state, facts.reach) = (.notYours, .off) }
            return facts
        }

        static func request(_ id: Int, _ name: String, for label: String, needsCode: Bool = false, _ now: Date)
            -> FollowRequest
        {
            FollowRequest(
                id: "r\(id)", name: name, label: label, asked: now.addingTimeInterval(-120 * Double(id)),
                canAdd: false, code: "4821", needsCode: needsCode, invite: "used\(id)")
        }

        static func invite(_ id: Int, _ label: String, hoursAgo: Double, _ now: Date) -> SentInvite {
            let sent = now.addingTimeInterval(-hoursAgo * 3600)
            return SentInvite(
                id: "i\(id)", label: label, sent: sent, ends: sent.addingTimeInterval(86_400), canAdd: false)
        }
    }

    /// Sharing that is a script: nothing leaves the iPhone. Whoever is invited asks after some seconds, as if they had
    /// scanned the code; the code typed for them is right when it is 4821.
    final class ScriptedSharing: Sharing {
        private(set) var facts: SharingFacts
        private let tell: (Fact) -> Void
        private let wait: Double
        private let asksAfter: Double
        private var count = 10

        init(_ facts: SharingFacts, wait: Double = 0.7, asksAfter: Double = 8, tell: @escaping (Fact) -> Void) {
            self.facts = facts
            self.facts.nearby = .atLaunch(facts.followers)
            self.wait = wait
            self.asksAfter = asksAfter
            self.tell = tell
        }

        private func work() async { try? await Task.sleep(for: .seconds(wait)) }

        private func done() -> Answer {
            tell(.sharing(facts))
            return .success(())
        }

        private var refusal: Refusal? {
            switch facts.lock {
            case .starting, .notYours, .unreadable, .elsewhere: .notAllowed
            case .off, nil: nil
            }
        }

        func invite(label: String, canAdd: Bool) async -> Result<SentInvite.Link, Refusal> {
            await work()
            if let refusal { return .failure(refusal) }
            guard facts.name != nil else { return .failure(.notAllowed) }
            guard facts.isOn else { return .failure(.offline) }
            count += 1
            let now = Date.now
            let invite = SentInvite(
                id: "i\(count)", label: label, sent: now, ends: now.addingTimeInterval(86_400), canAdd: canAdd)
            (facts.state, facts.reach) = (.sharing, .connected)
            // as long as a real one, so that its code is as fine
            let url = URL(string: "https://sukrara.mauri.app/join#example-\(String(repeating: "x", count: 150))")!
            facts.invites.append(invite)
            facts.links[invite.id] = url
            tell(.sharing(facts))
            Task {
                try? await Task.sleep(for: .seconds(asksAfter))
                ask(with: invite)
            }
            return .success(SentInvite.Link(invite: invite, url: url))
        }

        private func ask(with invite: SentInvite) {
            guard let at = facts.invites.firstIndex(where: { $0.id == invite.id }) else { return }
            facts.invites.remove(at: at)
            facts.requests.append(
                FollowRequest(
                    id: "r\(count)", name: "Lola", label: invite.label, asked: .now, canAdd: invite.canAdd,
                    code: "4821", needsCode: false, invite: invite.id))
            tell(.sharing(facts))
        }

        func allow(_ request: FollowRequest.ID, canAdd: Bool, code: String?) async -> Answer {
            await work()
            if let refusal { return .failure(refusal) }
            guard let asked = facts.requests.first(where: { $0.id == request }) else { return .failure(.used) }
            if asked.needsCode, code != asked.code { return .failure(.otherCode) }
            facts.requests.removeAll { $0.id == request }
            facts.followers.append(Follower(id: "f-" + request, name: asked.name, since: .now, canAdd: canAdd))
            facts.lost.removeAll { $0 == asked.name }
            return done()
        }

        func deny(_ request: FollowRequest.ID) async -> Answer {
            await work()
            if let refusal { return .failure(refusal) }
            facts.requests.removeAll { $0.id == request }
            return done()
        }

        func remove(_ follower: Follower.ID) async -> Answer {
            await work()
            if let refusal { return .failure(refusal) }
            facts.followers.removeAll { $0.id == follower }
            return done()
        }

        func set(canAdd: Bool, for follower: Follower.ID) async -> Answer {
            await work()
            if let refusal { return .failure(refusal) }
            for i in facts.followers.indices where facts.followers[i].id == follower {
                facts.followers[i].canAdd = canAdd
            }
            return done()
        }

        func set(name: String) async -> Answer {
            await work()
            facts.name = name
            return done()
        }

        func set(on: Bool) async -> Answer {
            await work()
            if let refusal { return .failure(refusal) }
            (facts.isOn, facts.reach) = (on, on ? .connected : .off)
            return done()
        }

        /// Also what can't be read is forgotten so, and begun anew.
        func stop() async -> Answer {
            await work()
            if let refusal, facts.state != .unreadable(passes: false) { return .failure(refusal) }
            facts = SharingFacts(state: .sharing, name: facts.name, reach: .off)
            return done()
        }

        func goOn() async -> Answer {
            await work()
            facts.state = .sharing
            return done()
        }

        func sawWhoLeft() async {
            facts.left = []
            _ = done()
        }

        func set(nearby: Bool) async -> Answer {
            await work()
            facts.nearby?.isOn = nearby
            facts.nearby?.state = nearby ? .on : .off
            if !nearby { facts.nearby?.devices = [] }
            return done()
        }

        /// Somebody beside asks after some seconds.
        func pairNearby() async -> Answer {
            await work()
            guard facts.name != nil else { return .failure(.notAllowed) }
            (facts.state, facts.reach) = (.sharing, .connected)
            facts.nearby?.pairingEnds = .now.addingTimeInterval(600)
            Task {
                try? await Task.sleep(for: .seconds(asksAfter))
                guard facts.nearby?.pairingEnds != nil else { return }
                facts.nearby?.pairingEnds = nil
                facts.requests.append(.beside)
                _ = done()
            }
            return done()
        }

        func endPairing() async {
            facts.nearby?.pairingEnds = nil
            _ = done()
        }

        func forgetLost() async {
            facts.lost = []
            _ = done()
        }
    }
#endif

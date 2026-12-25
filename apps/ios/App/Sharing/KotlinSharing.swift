// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if canImport(SukraraKotlin)
    import Foundation
    import SukraraCore
    import SukraraKotlin
    import SukraraShare

    /// `Sharing`, by Android's own engine. The hub hands it what goes out (`history` first, always); the screens ask it the rest.
    final class KotlinSharing: Sharing {
        private let engine: WearerSharing
        private let tell: (SharingFacts) -> Void

        /// `testRelays`: a test's own relay instead of the real ones; the app has none to give.
        init(
            log: any SharedLog, secrets: any SecretStoring, handled: URL, testRelays: [String]? = nil,
            telling tell: @escaping (SharingFacts) -> Void
        ) {
            self.tell = tell
            let (told, telling) = AsyncStream.makeStream(of: SharingFacts.self)
            engine = WearerSharing(
                crypto: SharingCrypto(), sockets: SharingSockets(), secrets: SharingSecrets(secrets),
                handled: SharingHandled(file: handled), log: SharingLog(log), network: SharingNetwork(),
                testRelays: testRelays, tell: { telling.yield(Self.facts($0)) })
            Task { [weak self] in
                for await facts in told { self?.tell(facts) }
            }
        }

        // MARK: What the hub hands over

        /// Whose glucose comes from here on, and from which source (contracts/sources); nil = nobody's, or someone else's. Before
        /// anything of the new one: nothing of the last one goes out after it (#402).
        func history(_ id: String?, from kind: String) { engine.history(id: id, kind: kind) }

        /// New or corrected ones; `whole`: they are all there is of the last 25 hours.
        func readings(_ new: [SukraraCore.Reading], from source: String, of history: String, whole: Bool = false) {
            engine.readings(
                of: history,
                new: new.map {
                    SukraraKotlin.Reading(
                        at: Int64(($0.t.timeIntervalSince1970 * 1000).rounded()), mgdl: Int32($0.mgdl),
                        rate: $0.sensorRate.map(KotlinDouble.init(double:)), source: source)
                }, whole: whole)
        }

        /// One that was stored just now: new, changed or deleted.
        func stored(_ entry: SharedEntry, in history: String) {
            engine.entry(of: history, entry: SharingLog.entry(entry))
        }

        /// How it stands with the source, in the words of contracts/sources/status.json.
        func source(says state: String, until: Date? = nil, of history: String) {
            engine.source(of: history, says: state, until: Int64(until?.timeIntervalSince1970 ?? 0))
        }

        func sensor(start: Date, end: Date, warmUpEnd: Date, of history: String) {
            engine.sensor(
                of: history, start: Int64(start.timeIntervalSince1970), end: Int64(end.timeIntervalSince1970),
                warmupEnd: Int64(warmUpEnd.timeIntervalSince1970))
        }

        /// An alert that rang or ended here, as it travels (PROTOCOL-v2 "Alerts").
        func alert(json: String, of history: String) { engine.alert(of: history, json: json) }

        /// iOS woke the app, or it was unlocked for the first time.
        func look() { engine.look() }

        /// Only a test ends it.
        func close() async { await withCheckedContinuation { done in engine.close { done.resume() } } }

        // MARK: What the screens ask

        func invite(label: String, canAdd: Bool) async -> Result<SentInvite.Link, Refusal> {
            await withCheckedContinuation { done in
                engine.invite(label: label, canAdd: canAdd) { outcome, link, invite in
                    if let invite, let url = link.flatMap(URL.init(string:)) {
                        done.resume(returning: .success(.init(invite: Self.invite(invite), url: url)))
                    } else {
                        done.resume(returning: .failure(Self.refusal(outcome) ?? .notStored))
                    }
                }
            }
        }

        func allow(_ request: FollowRequest.ID, canAdd: Bool, code: String?) async -> Answer {
            await answer { engine.allow(follower: request, canAdd: canAdd, code: code, answer: $0) }
        }

        func deny(_ request: FollowRequest.ID) async -> Answer {
            await answer { engine.deny(follower: request, answer: $0) }
        }

        func remove(_ follower: Follower.ID) async -> Answer {
            await answer { engine.remove(follower: follower, answer: $0) }
        }

        func set(canAdd: Bool, for follower: Follower.ID) async -> Answer {
            await answer { engine.canAdd(follower: follower, canAdd: canAdd, answer: $0) }
        }

        func set(name: String) async -> Answer { await answer { engine.name(name: name, answer: $0) } }

        func set(on: Bool) async -> Answer {
            engine.turn(on: on)
            return .success(())
        }

        func stop() async -> Answer { await answer { engine.stop(answer: $0) } }

        func goOn() async -> Answer { await answer { engine.goOn(answer: $0) } }

        private func answer(_ ask: (@escaping (Outcome) -> Void) -> Void) async -> Answer {
            await withCheckedContinuation { done in
                ask { outcome in done.resume(returning: Self.refusal(outcome).map(Result.failure) ?? .success(())) }
            }
        }

        // MARK: Kotlin's words in Swift's

        private nonisolated static func refusal(_ o: Outcome) -> Refusal? {
            switch o {
            case .done: nil
            case .offline: .offline
            case .notNow: .notAllowed
            case .gone: .used
            case .otherCode: .otherCode
            default: .notStored
            }
        }

        private nonisolated static func invite(_ i: InviteNow) -> SentInvite {
            SentInvite(id: i.token, label: i.label, sent: date(i.sent), ends: date(i.ends), canAdd: i.canAdd)
        }

        private nonisolated static func date(_ s: Int64) -> Date { Date(timeIntervalSince1970: Double(s)) }

        private nonisolated static func facts(_ n: SharingNow) -> SharingFacts {
            var f = SharingFacts()
            f.state =
                switch n.standing {
                case .notYours: .notYours
                case .never: .never
                case .unreadable: .unreadable(passes: false)
                case .unreadableForNow: .unreadable(passes: true)
                case .sharing: .sharing
                case .elsewhere: .elsewhere(reaches: true)
                case .elsewhereUnheard: .elsewhere(reaches: false)
                default: .starting
                }
            f.name = n.name
            f.isOn = n.isOn
            f.reach =
                switch f.state {
                case .sharing, .elsewhere: n.isOn ? (n.connected ? .connected : .connecting) : .off
                default: .off
                }
            f.followers = n.followers.map {
                Follower(
                    id: $0.key, name: $0.name, since: date($0.since), canAdd: $0.canAdd,
                    updatesThere: $0.version == 0 ? nil : $0.version < 0)
            }
            f.requests = n.requests.map {
                FollowRequest(
                    id: $0.key, name: $0.name, label: $0.label, asked: date($0.asked),
                    invited: $0.invited > 0 ? date($0.invited) : nil, canAdd: $0.canAdd, code: $0.code,
                    needsCode: $0.needsCode)
            }
            f.invites = n.invites.map(invite)
            f.updateHere = n.updateHere
            return f
        }
    }
#endif

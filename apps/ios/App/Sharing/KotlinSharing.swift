// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if canImport(SukraraKotlin)
    import Foundation
    import SukraraCore
    import SukraraGraph
    import SukraraKotlin
    import SukraraShare
    import Synchronization

    /// `Sharing`, by Android's own engine. The hub hands it what goes out (`history` first, always); the screens ask it the rest.
    final class KotlinSharing: SharingEngine {
        private let engine: WearerSharing
        private let radio: NearbyPeripheral?
        private let tell: (SharingFacts) -> Void
        /// The newest state that wasn't told yet.
        private let news = News()

        private nonisolated final class News: Sendable {
            let facts = Mutex<SharingFacts?>(nil)
        }

        /// `testRelays`: relays of this computer instead of the real ones, for a test or made-up glucose; any other is left out, and
        /// then nothing goes anywhere. `radio`: Bluetooth, or a test's; nil = none. `failed`: for the app's log.
        init(
            log: any SharedLog, secrets: any SecretStoring, handled: URL, testRelays: [String]? = nil,
            radio: (any SukraraKotlin.Radio)? = nil,
            failed: @escaping @Sendable (String) -> Void,
            telling tell: @escaping (SharingFacts) -> Void
        ) {
            self.tell = tell
            self.radio = radio as? NearbyPeripheral
            let news = news
            let (told, telling) = AsyncStream.makeStream(of: Void.self, bufferingPolicy: .bufferingNewest(1))
            engine = WearerSharing(
                crypto: SharingCrypto(), sockets: SharingSockets(), secrets: SharingSecrets(secrets),
                handled: SharingHandled(file: handled), log: SharingLog(log), network: SharingNetwork(),
                radio: radio, testRelays: testRelays?.filter(Self.isHere), failed: { @Sendable what in failed(what) },
                tell: { @Sendable now in
                    let facts = Self.facts(now)
                    news.facts.withLock { $0 = facts }
                    telling.yield()
                })
            Task { [weak self] in
                for await _ in told { self?.tellNews() }
            }
        }

        private nonisolated static func isHere(_ relay: String) -> Bool {
            ["127.0.0.1", "localhost", "::1"].contains(URL(string: relay)?.host() ?? "")
        }

        /// Also before an answer goes back, so that the state is there when it does.
        private func tellNews() {
            guard
                let facts = news.facts.withLock({ was in
                    defer { was = nil }; return was
                })
            else { return }
            tell(facts)
        }

        // MARK: What the hub hands over

        func goesOn(isOn: Bool, me: Me?) {
            engine.turn(on: isOn)
            if let me { engine.me(name: me.name, picture: me.picture?.json) { @Sendable _ in } }
        }

        func wasPutBack() { engine.wasPutBack() }
        func goesOn(every minutes: Int) { engine.interval(minutes: Int32(minutes)) }
        func goesOn(nearby: Bool) { engine.nearby(on: nearby) }

        func history(_ id: String?, from kind: String) { engine.history(id: id, kind: kind) }

        func readings(_ new: [SukraraCore.Reading], from source: String, of history: String, whole: Bool) {
            engine.readings(
                of: history,
                new: new.map {
                    SukraraKotlin.Reading(
                        at: Int64(($0.t.timeIntervalSince1970 * 1000).rounded()), mgdl: Int32(clamping: $0.mgdl),
                        rate: $0.sensorRate.map(KotlinDouble.init(double:)), source: source)
                }, whole: whole)
        }

        func stored(_ entry: SharedEntry, in history: String) {
            engine.entry(of: history, entry: SharingLog.entry(entry))
        }

        func source(says state: String, until: Date?, of history: String) {
            engine.source(of: history, says: state, until: Int64(until?.timeIntervalSince1970 ?? 0))
        }

        func sensor(_ life: SensorInfo?, of history: String) {
            // one whose end isn't known has no life to send
            guard let life, life.end.isFinite else { return engine.sensor(of: history, start: 0, end: 0, warmupEnd: 0) }
            engine.sensor(
                of: history, start: Int64(life.start), end: Int64(life.endedAt ?? life.end),
                warmupEnd: Int64(life.warmupEnd))
        }

        func pump(_ said: String?, of history: String) { engine.pump(of: history, said: said ?? "") }

        func alert(json: String, of history: String) { engine.alert(of: history, json: json) }

        func settings(graph: String, alerts: String) { engine.settings(graph: graph, alerts: alerts) }

        func look() { engine.look() }

        func sent(within seconds: Double) async -> Bool {
            await withCheckedContinuation { done in
                engine.sent(atMost: Int64(seconds * 1000)) { @Sendable in done.resume(returning: $0.boolValue) }
            }
        }

        func added(within seconds: Double) async -> Bool {
            await withCheckedContinuation { done in
                engine.added(atMost: Int64(seconds * 1000)) { @Sendable in done.resume(returning: $0.boolValue) }
            }
        }

        /// Only a test ends it.
        func close() async { await withCheckedContinuation { done in engine.close { @Sendable in done.resume() } } }

        // MARK: What the screens ask

        func invite(label: String, canAdd: Bool) async -> Result<SentInvite.Link, Refusal> {
            defer { tellNews() }
            return await withCheckedContinuation { done in
                engine.invite(label: label, canAdd: canAdd) { @Sendable outcome, link, invite in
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

        func set(me: Me) async -> Answer {
            await answer { engine.me(name: me.name, picture: me.picture?.json, answer: $0) }
        }

        func set(on: Bool) async -> Answer {
            engine.turn(on: on)
            return .success(())
        }

        func stop() async -> Answer { await answer { engine.stop(answer: $0) } }

        func goOn() async -> Answer { await answer { engine.goOn(answer: $0) } }

        func recoveryCode(password: String) async -> String? {
            await withCheckedContinuation { done in
                engine.recoveryCode(password: password) { @Sendable in done.resume(returning: $0) }
            }
        }

        func codeIsKept() async { _ = await answer { engine.codeIsKept(answer: $0) } }

        func key(_ keep: @escaping @Sendable (String, String) -> Void) async -> Bool {
            guard case .success = await answer({ engine.key(keep: { @Sendable in keep($0, $1) }, answer: $0) }) else {
                return false
            }
            return true
        }

        func bring(code: String, password: String?, replaces: Bool) async -> Result<Int, NotBrought> {
            defer { tellNews() }
            return await withCheckedContinuation { done in
                engine.restore(code: code, password: password, replaces: replaces) { @Sendable brought, followers in
                    if let why = Self.notBrought(brought) {
                        done.resume(returning: .failure(why))
                    } else {
                        done.resume(returning: .success(followers.intValue))
                    }
                }
            }
        }

        func startAnew() async -> Answer { await answer { engine.startAnew(answer: $0) } }

        func cancelReplace() { engine.cancelReplace() }

        func goOnWithOlderList() async -> Answer { await answer { engine.goOnWithOlder(answer: $0) } }

        func set(every minutes: Int) async -> Answer {
            engine.interval(minutes: Int32(minutes))
            return .success(())
        }

        func set(nearby: Bool) async -> Answer {
            engine.nearby(on: nearby)
            return .success(())
        }

        func pairNearby() async -> Answer { await answer { engine.pair(answer: $0) } }

        func endPairing() async { _ = await answer { engine.endPairing(answer: $0) } }

        func bluetoothAllowed() { radio?.look() }

        // kept beside the engine (`LiveShare`)
        func sawWhoLeft() async {}
        func forgetLost() async {}

        private func answer(_ ask: (@escaping (Outcome) -> Void) -> Void) async -> Answer {
            defer { tellNews() }
            return await withCheckedContinuation { done in
                ask { @Sendable outcome in
                    if let no = Self.refusal(outcome) {
                        done.resume(returning: .failure(no))
                    } else {
                        done.resume(returning: .success(()))
                    }
                }
            }
        }

        // MARK: Kotlin's words in Swift's

        private nonisolated static func refusal(_ o: Outcome) -> Refusal? {
            switch o {
            case .done: return nil
            case .offline: return .offline
            case .notnow: return .notAllowed
            case .gone: return .used
            case .othercode: return .otherCode
            default: return .notStored
            }
        }

        /// nil = done.
        private nonisolated static func notBrought(_ b: Brought) -> NotBrought? {
            switch b {
            case .done: nil
            case .needspassword: .needsPassword
            case .wrongpassword: .wrongPassword
            case .notacode: .notACode
            case .offline: .offline
            case .nobackup: .noList
            case .unreadable: .unreadable
            case .othershares: .otherShares
            case .same: .same
            case .cancelled: .cancelled
            case .notnow: .notAllowed
            default: .notStored
            }
        }

        private nonisolated static func picture(_ json: String?) -> Avatar? {
            json.flatMap { Avatar(wire: try? JSONSerialization.jsonObject(with: Data($0.utf8))) }
        }

        private nonisolated static func invite(_ i: InviteNow) -> SentInvite {
            SentInvite(id: i.token, label: i.label, sent: date(i.sent), ends: date(i.ends), canAdd: i.canAdd)
        }

        private nonisolated static func date(_ s: Int64) -> Date { Date(timeIntervalSince1970: Double(s)) }

        private nonisolated static func nearby(_ n: NearbyNow) -> SharingNearby {
            let state: SharingNearby.State =
                switch n.standing {
                case .starting: .starting
                case .notasked: .notAsked
                case .refused: .refused
                case .bluetoothoff: .bluetoothOff
                case .unsupported: .unsupported
                case .on: .on
                default: .off
                }
            return SharingNearby(
                isOn: n.isOn, state: state, devices: n.devices.map { .init(follower: $0.follower, isMac: $0.isMac) },
                known: Set(n.paired), pairingEnds: n.pairingEnds > 0 ? date(n.pairingEnds) : nil)
        }

        private nonisolated static func facts(_ n: SharingNow) -> SharingFacts {
            var f = SharingFacts()
            f.state =
                switch n.standing {
                case .notyours: .notYours
                case .never: .never
                case .unreadable: .unreadable(passes: false)
                case .unreadablefornow: .unreadable(passes: true)
                case .older: .older
                case .sharing: .sharing
                case .elsewhere: .elsewhere(reaches: true)
                case .elsewhereunheard: .elsewhere(reaches: false)
                default: .starting
                }
            f.name = n.name
            f.picture = picture(n.picture)
            f.isOn = n.isOn
            f.reach =
                switch f.state {
                case .sharing, .elsewhere: n.isOn ? (n.connected ? .connected : .connecting) : .off
                default: .off
                }
            f.followers = n.followers.map {
                Follower(
                    id: $0.key, name: $0.name, since: date($0.since), canAdd: $0.canAdd,
                    updatesThere: $0.version == 0 ? nil : $0.version < 0, picture: picture($0.picture))
            }
            f.requests = n.requests.map {
                FollowRequest(
                    id: $0.key, name: $0.name, label: $0.label, asked: date($0.asked),
                    canAdd: $0.canAdd, code: $0.code, needsCode: $0.needsCode, invite: $0.invite,
                    picture: picture($0.picture), isNearby: $0.isNearby)
            }
            f.invites = n.invites.map(invite)
            f.updateHere = n.updateHere
            f.taken = n.taken > 0 ? date(n.taken) : nil
            f.left = n.left.map {
                LeftFollower(id: $0.key, name: $0.name, at: date($0.at), picture: picture($0.picture))
            }
            f.past = n.past.map {
                PastFollower(
                    id: $0.key, name: $0.name, since: date($0.since), until: date($0.until), hasLeft: $0.left,
                    picture: picture($0.picture))
            }
            f.backup.list = n.backedUp > 0 ? date(n.backedUp) : nil
            f.backup.codeKept = n.codeKept > 0 ? date(n.codeKept) : nil
            f.telling = n.told < 0 ? nil : TellingFollowers(told: Int(n.told), of: Int(n.tellsOf))
            f.nearby = n.nearby.map(nearby)
            return f
        }
    }
#endif

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import Foundation
    import SukraraCore
    import SukraraGraph
    import SukraraShare

    /// Made-up glucose through the real hub: whatever is chosen, a sensor is on at once and sends a reading a minute
    /// (`-example live`; `everySeconds` for a hurry). Its files are apart from the real app's, and the yellow top says what
    /// it is.
    ///
    /// `-value 50`: always that. `-values 50,50,110,-`: one a reading, the last for ever; `-` = nothing comes. `-kind
    /// libreLinkUp`: as if from there, so asked and not heard; `-kind sukrara`: as if from Ana's phone, with `-theirNight 1` her
    /// night alerts on, with `-asks 1` still waiting for her yes. `-endsIn 62`: the sensor ends in so many minutes, with `-ends anew` counted from now again. On a simulator a push brings a reading too
    /// (`ExampleWake`), also with the app asleep, as a sensor would.
    final class ExampleDesk: Desk {
        private var tell: (SourceNews) -> Void = { _ in }
        private var source: SourceFacts
        private let every: Double
        private var sending: Task<Void, Never>?
        private var values = (UserDefaults.standard.string(forKey: "values") ?? "").split(separator: ",").map(
            String.init)

        init(every: Double = 60) {
            let kind = UserDefaults.standard.string(forKey: "kind").flatMap(SourceKind.init(rawValue:)) ?? .sensor
            source = SourceFacts(
                person: kind == .sukrara ? .theirs : .yours, kind: kind, pairing: kind == .sensor ? .paired : .none)
            self.every = every
            Self.current = self
        }
        /// The one that `ExampleWake` tells.
        private(set) static weak var current: ExampleDesk?

        func start(newest: @escaping (String) async -> Date?, telling tell: @escaping (SourceNews) -> Void) {
            self.tell = tell
            tell(.source(source))
            Task { await begin(since: newest("example")) }
        }

        private func begin(since: Date?) {
            sending?.cancel()
            guard source.kind != nil, source.kind != .sensor || source.pairing == .paired else {
                return tell(.history(nil))
            }
            if source.kind == .sukrara, UserDefaults.standard.bool(forKey: "asks") {
                tell(.link(LinkFacts(state: .requested(code: "4821"), name: "Ana")))
                return tell(.history(nil))
            }
            tell(.history("example"))
            if source.kind == .sukrara {
                var hers = FollowerSnapshot.empty
                let night = UserDefaults.standard.bool(forKey: "theirNight")
                hers.wearerSettings = MirroredSettings(u: 1, json: #"{"alerts":{"night":{"on":\#(night)}}}"#)
                tell(.link(LinkFacts(state: .following, name: "Ana")))
                tell(.wearer(hers))
            }
            let now = Date.now
            // a restart of the example doesn't move it
            let kept = UserDefaults.standard
            if kept.double(forKey: "example.end") < now.timeIntervalSince1970 - 3600
                || kept.string(forKey: "ends") == "anew"
            {
                let minutes = kept.double(forKey: "endsIn")
                kept.set(now.timeIntervalSince1970 + (minutes > 0 ? minutes * 60 : 9 * 86_400), forKey: "example.end")
            }
            let end = kept.double(forKey: "example.end")
            tell(
                .sensor(
                    SensorInfo(
                        start: now.timeIntervalSince1970 - 5 * 86_400, end: end,
                        warmupEnd: now.timeIntervalSince1970 - 5 * 86_400 + 3600, renew: .here)))
            let from = max(since ?? .distantPast, now.addingTimeInterval(-86_400))
            let missed = stride(from: 0.0, to: now.timeIntervalSince(from), by: 60).map { now.addingTimeInterval(-$0) }
            tell(.readings(missed.map(reading)))
            sending = Task { [weak self, every] in
                while !Task.isCancelled {
                    try? await Task.sleep(for: .seconds(every))
                    guard !Task.isCancelled else { return }
                    self?.send()
                }
            }
        }

        private func send() {
            var now = reading(at: .now)
            if let next = values.first {
                if values.count > 1 { values.removeFirst() }
                guard let value = Int(next) else { return }
                now = Reading(t: now.t, mgdl: value)
            }
            send(now)
        }

        func send(_ now: Reading) {
            tell(.why(WhyFacts()))
            tell(.answered(.now))
            tell(.readings([now]))
        }

        /// Up and down between 62 and 218 in three hours.
        private func reading(at t: Date) -> Reading {
            let wave = sin(t.timeIntervalSince1970 / 10_800 * 2 * .pi) + 0.25 * sin(t.timeIntervalSince1970 / 2_900)
            let fixed = values.compactMap(Int.init).first ?? UserDefaults.standard.integer(forKey: "value")
            if fixed > 0 {
                return Reading(t: Date(timeIntervalSince1970: t.timeIntervalSince1970.rounded()), mgdl: fixed)
            }
            return Reading(
                t: Date(timeIntervalSince1970: t.timeIntervalSince1970.rounded()), mgdl: Int(135 + 66 * wave))
        }

        func look() {}
        func refresh(within seconds: Double) async {}
        func rest() async {}
        let accounts: any Accounts = NoAccounts()

        func choose(_ person: Whose, _ kind: SourceKind) async -> Answer {
            source = SourceFacts(person: person, kind: kind)
            tell(.source(source))
            begin(since: nil)
            return .success(())
        }
        func lookUp(invite: String) async -> Result<InviteFacts, Refusal> { .failure(.noLogic) }
        func open(invite: String) async -> Answer { .failure(.noLogic) }
        func forgetInvite() async {}
        func join(_ invite: InviteFacts, whose: Whose, as name: String) async -> Answer { .failure(.noLogic) }
        func stopFollowing() async -> Answer { .failure(.noLogic) }
        func scanSensor() async -> Result<ScanOutcome, Refusal> {
            // scanned again it is the same one: what came goes on as it was (`-values 120,-`: nothing does)
            let isAgain = source.pairing == .paired
            source.pairing = .paired
            tell(.source(source))
            if !isAgain { begin(since: nil) }
            tell(.scanned)
            return .success(.paired)
        }
        func signInToLibreView(email: String, password: String) async -> Answer { .failure(.noLogic) }
        func forgetSensor() async -> Answer {
            source.pairing = .none
            tell(.source(source))
            tell(.history(nil))
            return .success(())
        }
        func log(_ entries: [Treatment]) async -> Answer? { nil }
    }
#endif

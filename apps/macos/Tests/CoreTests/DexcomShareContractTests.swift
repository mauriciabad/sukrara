// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraTesting
import Testing

@testable import SukraraCore

/// THE Dexcom Share client's rules (`DexcomShare`, `DexcomShareRound`, `DexcomSharePoll`) against
/// contracts/sources/dexcomshare: where it is asked, sign-in, readings, a round, when to ask again. Android's
/// `DexcomShareContractTest` passes the same cases.
@Suite struct DexcomShareContractTests {
    func file(_ name: String) throws -> [String: Any] {
        let data = try Data(contentsOf: Contracts.url("sources/dexcomshare/\(name)"))
        return try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
    }

    func list(_ any: Any?) throws -> [[String: Any]] { try #require(any as? [[String: Any]]) }

    static func int(_ v: Any?) -> Int? { (v as? NSNumber)?.intValue }
    static func double(_ v: Any?) -> Double? { (v as? NSNumber)?.doubleValue }

    @Test func dexcomShareIsAskedWhereTheContractSays() throws {
        let f = try file("regions.json")
        let service = try #require(f["service"] as? [String: Any])
        let path = try #require(service["path"] as? String)
        for call in [DexcomShare.Call.authenticate, .login, .read] {
            #expect(call.path == path + (service[call.rawValue] as? String ?? "?"))
        }
        #expect(Self.double(service["timeout_s"]) == DexcomShare.timeout)
        let regions = try #require(f["regions"] as? [String: [String: String]])
        #expect(Set(regions.keys) == Set(DexcomShare.Region.allCases.map(\.rawValue)))
        for r in DexcomShare.Region.allCases {
            #expect(r.host == regions[r.rawValue]?["host"])
            #expect(r.applicationId == regions[r.rawValue]?["applicationId"])
        }
        for c in try list(f["countries"]) {
            #expect(DexcomShare.Region.of(country: c["country"] as? String).rawValue == c["region"] as? String, "\(c)")
        }
        for c in try list(f["names"]) {
            #expect(DexcomShare.accountName(c["typed"] as? String ?? "") == c["sent"] as? String, "\(c)")
        }
    }

    @Test func everySignInAnswerMeansWhatTheContractSays() throws {
        for c in try list(file("signin.json")["cases"]) {
            let name = c["name"] as? String ?? ""
            let e = try #require(c["expect"] as? [String: Any])
            for call in [DexcomShare.Call.authenticate, .login] {
                let got = DexcomShare.answer(
                    call, code: Self.int(c["code"]) ?? 0, body: Data((c["text"] as? String ?? "").utf8),
                    retryAfter: Self.double(c["retryAfter"]))
                #expect(got == Self.expected(e), "\(name)")
                // an id never reaches a log line
                if case .id(let id) = got { #expect(!"\(got)".contains(id)) }
            }
        }
    }

    static func expected(_ e: [String: Any]) -> DexcomShareAnswer? {
        switch e["answer"] as? String {
        case "ok" where e["id"] != nil: .id(e["id"] as? String ?? "")
        case "ok":
            .readings(
                (e["readings"] as? [[Any]] ?? []).map {
                    Reading(
                        t: Date(timeIntervalSince1970: double($0[0]) ?? -1), mgdl: int($0[1]) ?? -1,
                        sensorRate: double($0[2]))
                })
        case "expired": .expired
        case "refused": .refused
        case "locked": .locked
        case "rateLimited": .rateLimited(retryAfter: double(e["retryAfter_s"]))
        case "retired": .retired
        case "server": .server
        case "odd": .odd
        default: nil
        }
    }

    @Test func everyReadingsAnswerBringsTheContractsReadings() throws {
        let f = try file("readings.json")
        for c in try list(f["cases"]) {
            let got = DexcomShare.answer(
                .read, code: Self.int(c["code"]) ?? 0, body: Data((c["text"] as? String ?? "").utf8),
                retryAfter: Self.double(c["retryAfter"]))
            #expect(got == Self.expected(try #require(c["expect"] as? [String: Any])), "\(c["name"] ?? "")")
        }
        let read = try #require(f["read"] as? [String: Any])
        #expect(Self.int(read["minutes_max"]) == DexcomShare.minutesMax)
        #expect(Self.int(read["count_max"]) == DexcomShare.countMax)
        #expect(Self.int(read["full_every_s"]) == DexcomShare.fullEvery)
        #expect(Self.int(read["minutes_min"]) == DexcomShare.minutesMin)
        #expect(Self.int(read["minutes_slack"]) == DexcomShare.minutesSlack)
        #expect(Self.int(read["double_s"]) == DexcomShare.double)
        #expect(Self.double(read["lowest"]) == DexcomShare.lowest)
        #expect((f["rates"] as? [String: NSNumber])?.mapValues(\.doubleValue) == DexcomShare.rates)
        let now = try #require(Self.int(f["now"]))
        for c in try list(f["asks"]) {
            let ask = DexcomShare.ask(now: now, newest: Self.int(c["newest"]), lastFull: Self.int(c["lastFull"]))
            let e = try #require(c["expect"] as? [String: Any])
            #expect(
                ask.minutes == Self.int(e["minutes"]) && ask.maxCount == Self.int(e["maxCount"]), "\(c["name"] ?? "")")
        }
    }

    /// The whole client: the calls of a round in order, how it ended and the ids it keeps; never two sign-ins.
    @Test func everyRoundMakesTheContractsCallsAndNeverSignsInTwice() throws {
        let f = try file("rounds.json")
        let health = try #require(f["health"] as? [String: String])
        for c in try list(f["cases"]) {
            let name = c["name"] as? String ?? ""
            let e = try #require(c["expect"] as? [String: Any])
            var answers = try list(c["answers"])
            var round = DexcomShareRound(
                account: c["account"] as? String, session: c["session"] as? String,
                maySignIn: c["maySignIn"] as? Bool ?? true, renew: c["renew"] as? Bool ?? false)
            var calls: [String] = []
            var step = round.next()
            var end: DexcomShareRound.End?
            while end == nil {
                switch step {
                case .ask(let call):
                    calls.append(call.rawValue)
                    guard !answers.isEmpty else {
                        Issue.record("\(name): one call too many")
                        return
                    }
                    let a = answers.removeFirst()
                    step = round.next(
                        DexcomShare.answer(
                            call, code: Self.int(a["code"]) ?? 0, body: Data((a["text"] as? String ?? "").utf8),
                            retryAfter: Self.double(a["retryAfter"])))
                case .end(let how): end = how
                }
            }
            #expect(calls == e["calls"] as? [String], "\(name)")
            #expect(calls.filter { $0 != "read" }.count <= 2, "\(name)")
            #expect(end?.outcome.rawValue == e["outcome"] as? String, "\(name)")
            #expect(round.account == e["account"] as? String && round.session == e["session"] as? String, "\(name)")
            if let n = Self.int(e["readings"]) { #expect(end?.readings.count == n, "\(name)") }
            #expect(end?.retryAfter == Self.double(e["retryAfter_s"]), "\(name)")
            #expect(end?.signedIn == e["signedIn"] as? Bool, "\(name)")
            #expect(end?.odd == e["odd"] as? Bool ?? false, "\(name)")
        }
        for (outcome, state) in health {
            let o = try #require(DexcomShareRound.Outcome(rawValue: outcome))
            #expect(o.health.rawValue == state, "\(outcome)")
        }
        // no answer at all ends the round as the network's, whatever was asked
        var round = DexcomShareRound(account: nil, session: nil)
        #expect(round.next() == .ask(.authenticate))
        #expect(round.next(.network) == .end(DexcomShareRound.End(outcome: .network)))
    }

    @Test func pollWaitsWhatTheContractSays() throws {
        let f = try file("poll.json")
        let poll = try #require(f["poll"] as? [String: Any])
        func ints(_ key: String) -> [Int]? { (poll[key] as? [NSNumber])?.map(\.intValue) }
        #expect(Self.int(poll["cadence_s"]) == DexcomSharePoll.cadence)
        #expect(Self.int(poll["margin_s"]) == DexcomSharePoll.margin)
        #expect(Self.int(poll["margin_down_s"]) == DexcomSharePoll.marginDown)
        #expect(Self.int(poll["margin_hold"]) == DexcomSharePoll.marginHold)
        #expect(Self.int(poll["margin_max_s"]) == DexcomSharePoll.marginMax)
        #expect(ints("retry_s") == DexcomSharePoll.retry)
        #expect(Self.int(poll["min_s"]) == DexcomSharePoll.minimum)
        #expect(ints("backoff_s") == DexcomSharePoll.backoff)
        #expect(ints("refused_s") == DexcomSharePoll.refused)
        #expect(ints("locked_s") == DexcomSharePoll.locked)
        #expect(Self.int(poll["rateLimited_min_s"]) == DexcomSharePoll.rateLimitedMin)
        #expect(Self.int(poll["retired_s"]) == DexcomSharePoll.retired)
        #expect(Self.int(poll["renew_after"]) == DexcomSharePoll.renewAfter)
        #expect(Self.int(poll["renew_every_s"]) == DexcomSharePoll.renewEvery)
        let now = try #require(Self.int(f["now"]))
        for c in try list(f["after"]) {
            let outcome = (c["outcome"] as? String).flatMap(DexcomShareRound.Outcome.init(rawValue:))
            let wait = DexcomSharePoll.after(
                outcome, failures: Self.int(c["failures"]) ?? 1, now: now, newest: Self.int(c["newest"]),
                timing: DexcomSharePoll.Timing(
                    margin: Self.int(c["margin"]) ?? DexcomSharePoll.margin, misses: Self.int(c["misses"]) ?? 0),
                retryAfter: Self.double(c["retryAfter_s"] ?? c["retryAfter"]))
            #expect(wait == Self.int(c["wait_s"]), "\(c["name"] ?? "")")
        }
        for c in try list(f["learned"]) {
            let was = DexcomSharePoll.Timing(
                margin: Self.int(c["margin"])!, streak: Self.int(c["streak"])!, misses: Self.int(c["misses"])!)
            let e = try #require(c["expect"] as? [String: Any])
            let got = was.learned(now: now, before: Self.int(c["before"]), found: Self.int(c["found"]))
            #expect(
                got
                    == DexcomSharePoll.Timing(
                        margin: Self.int(e["margin"])!, streak: Self.int(e["streak"])!, misses: Self.int(e["misses"])!),
                "\(c["name"] ?? "")")
        }
    }

    /// One account's sign-ins over time: whatever comes between two refusals, the second is the last by itself.
    @Test func signInsWaitWhatTheContractSays() throws {
        let f = try file("poll.json")
        let now = try #require(Self.int(f["now"]))
        for c in try list(f["tries"]) {
            var t = DexcomShareTries()
            for s in try list(c["steps"]) {
                let at = now + (Self.int(s["at_s"]) ?? 0)
                let outcome = s["outcome"] as? String
                t =
                    outcome == "signedIn"
                    ? t.after(DexcomShareRound.End(outcome: .ok, signedIn: true), now: at)
                    : t.after(outcome.flatMap(DexcomShareRound.Outcome.init(rawValue:)), now: at)
                #expect(t.wait(now: at) == Self.int(s["wait_s"]), "\(c["name"] ?? ""): \(s)")
            }
        }
        for c in try list(f["renewals"]) {
            let renews = DexcomSharePoll.renews(
                odd: Self.int(c["odd"]) ?? 0, now: now, renewed: Self.int(c["renewed"]))
            #expect(renews == c["renew"] as? Bool, "\(c["name"] ?? "")")
        }
    }

    /// The learned margin over hours (poll.json `simulated`, generate.py `simulate`): few calls, and a reading here some
    /// seconds after Share has it.
    @Test func hoursOfCallsStayFewAndClose() throws {
        for c in try list(file("poll.json")["simulated"]) where c["gap"] == nil {
            let lags = try #require((c["lags"] as? [NSNumber])?.map(\.intValue))
            let end = Self.int(c["hours"])! * 3600
            let has = (0...(end / 300)).map { (t: $0 * 300, up: $0 * 300 + lags[$0 % lags.count]) }
            var now = 7
            var timing = DexcomSharePoll.Timing()
            var newest: Int?
            var calls = 0
            while now < end {
                calls += 1
                let found = has.last { $0.up <= now }?.t
                timing = timing.learned(now: now, before: newest, found: found)
                newest = [newest, found].compactMap { $0 }.max()
                now += DexcomSharePoll.after(.ok, now: now, newest: newest, timing: timing)!
            }
            let e = try #require(c["expect"] as? [String: Any])
            #expect(
                abs(Double(calls) / Double(end) * 3600 - Self.double(e["callsPerHour"])!) < 1.5, "\(c["name"] ?? "")")
        }
    }
}

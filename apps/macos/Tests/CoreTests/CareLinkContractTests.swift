// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

/// THE CareLink client's rules (`CareLink`, `CareLinkPoll`, `CareLinkHealth`) against contracts/sources/carelink and
/// the CareLink half of contracts/sources/minimed/health.json. Android's `CareLinkContractTest` passes the same cases.
@Suite struct CareLinkContractTests {
    func file(_ name: String) throws -> [String: Any] {
        let data = try Data(contentsOf: Contracts.url("sources/carelink/\(name)"))
        return try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
    }

    func list(_ name: String, _ key: String) throws -> [[String: Any]] {
        try #require(try file(name)[key] as? [[String: Any]])
    }

    static func double(_ v: Any?) -> Double? { (v as? NSNumber)?.doubleValue }
    static func data(_ v: Any?) throws -> Data {
        guard let v, !(v is NSNull) else { return Data() }
        if let s = v as? String { return Data(s.utf8) }
        return try JSONSerialization.data(withJSONObject: v, options: [.fragmentsAllowed])
    }

    @Test func discoveryFindsTheRegionAndRefusesOtherHosts() throws {
        let f = try file("discovery.json")
        #expect(f["hosts"] as? [String] == CareLink.hosts)
        let discover = try #require(f["discover"] as? [String: String])
        #expect(discover["eu"] == CareLink.discoverURL(us: false).absoluteString)
        #expect(discover["us"] == CareLink.discoverURL(us: true).absoluteString)
        for c in try list("discovery.json", "cases") {
            let name = c["name"] as? String ?? ""
            let e = try #require(c["expect"] as? [String: Any])
            let got = CareLink.discover(c["answer"] as? [String: Any] ?? [:], country: c["country"] as? String ?? "")
            switch got {
            case .ok(let r):
                #expect(e["outcome"] as? String == "ok", "\(name)")
                #expect(r.region == e["region"] as? String, "\(name)")
                #expect(r.careLink == e["careLink"] as? String, "\(name)")
                #expect(r.cumulus == e["cumulus"] as? String, "\(name)")
                #expect(r.sso == e["sso"] as? String, "\(name)")
            case .unsupportedCountry: #expect(e["outcome"] as? String == "unsupportedCountry", "\(name)")
            case .changed: #expect(e["outcome"] as? String == "changed", "\(name)")
            case .badHost: #expect(e["outcome"] as? String == "badHost", "\(name)")
            }
        }
        for c in try list("discovery.json", "sso") {
            let name = c["name"] as? String ?? ""
            let e = try #require(c["expect"] as? [String: Any])
            switch CareLink.sso(c["config"] as? [String: Any] ?? [:]) {
            case .ok(let s):
                #expect(e["outcome"] as? String == "ok", "\(name)")
                #expect(s.authorize == e["authorize"] as? String, "\(name)")
                #expect(s.token == e["token"] as? String, "\(name)")
                #expect(s.revoke == e["revoke"] as? String, "\(name)")
                #expect(s.clientId == e["clientId"] as? String, "\(name)")
                #expect(s.scope == e["scope"] as? String, "\(name)")
                #expect(s.audience == e["audience"] as? String, "\(name)")
                #expect(s.redirect == e["redirect"] as? String, "\(name)")
            case .unsupportedCountry: Issue.record("\(name)")
            case .changed: #expect(e["outcome"] as? String == "changed", "\(name)")
            case .badHost: #expect(e["outcome"] as? String == "badHost", "\(name)")
            }
        }
    }

    static func signIn(_ o: [String: Any]) -> CareLinkSignIn {
        CareLinkSignIn(
            authorize: o["authorize"] as? String ?? "", token: o["token"] as? String ?? "",
            revoke: o["revoke"] as? String, clientId: o["clientId"] as? String ?? "",
            scope: o["scope"] as? String ?? "",
            audience: o["audience"] as? String ?? "", redirect: o["redirect"] as? String ?? "")
    }

    @Test func theSignInPageAndItsRedirectAreTheContracts() throws {
        for c in try list("auth.json", "authorize") {
            let e = try #require(c["expect"] as? [String: Any])
            let s = Self.signIn(c["sso"] as? [String: Any] ?? [:])
            let verifier = c["verifier"] as? String ?? ""
            let state = c["state"] as? String ?? ""
            #expect(CareLink.authorizeParams(s, verifier: verifier, state: state) == e["params"] as? [String: String])
            // the URL carries the same parameters (compared as parameters: encoders differ)
            let url = try #require(CareLink.authorizeURL(s, verifier: verifier, state: state))
            let comps = try #require(URLComponents(url: url, resolvingAgainstBaseURL: false))
            #expect("\(comps.scheme ?? "")://\(comps.host ?? "")\(comps.path)" == e["base"] as? String)
            let params = Dictionary(uniqueKeysWithValues: (comps.queryItems ?? []).map { ($0.name, $0.value ?? "") })
            #expect(params == e["params"] as? [String: String])
        }
        for c in try list("auth.json", "redirect") {
            let name = c["name"] as? String ?? ""
            let e = try #require(c["expect"] as? [String: Any])
            let got = CareLink.redirect(
                c["url"] as? String ?? "", redirectURI: c["redirect"] as? String ?? "",
                state: c["state"] as? String ?? "")
            switch e["outcome"] as? String {
            case "ok": #expect(got == .ok(code: e["code"] as? String ?? ""), "\(name)")
            case "refused":
                #expect(
                    got == .refused(error: e["error"] as? String ?? "", description: e["description"] as? String),
                    "\(name)")
            case "stateMismatch": #expect(got == .stateMismatch, "\(name)")
            case "noCode": #expect(got == .noCode, "\(name)")
            default: #expect(got == .notOurs, "\(name)")
            }
        }
    }

    @Test func tokenAnswersKeepWhatTheContractSays() throws {
        for kind in ["token", "refresh"] {
            for c in try list("auth.json", kind) {
                let name = c["name"] as? String ?? ""
                let e = try #require(c["expect"] as? [String: Any])
                let got = CareLink.token(
                    code: c["code"] as? Int ?? 0, body: try Self.data(c["body"]), now: c["now"] as? Int ?? 0,
                    oldRefresh: c["oldRefresh"] as? String, retryAfter: Self.double(c["retryAfter"]))
                switch e["outcome"] as? String {
                case "ok":
                    let want = CareLinkTokens(
                        access: e["access"] as? String ?? "", refresh: e["refresh"] as? String ?? "",
                        rotated: e["rotated"] as? Bool ?? false, expiresAt: e["expiresAt"] as? Int ?? 0)
                    #expect(got == .ok(want), "\(name)")
                case "signedOut": #expect(got == .signedOut, "\(name)")
                case "rateLimited": #expect(got == .rateLimited(retryAfter: Self.double(e["retryAfter"])), "\(name)")
                case "server": #expect(got == .server, "\(name)")
                default: #expect(got == .changed, "\(name)")
                }
                // a token never reaches a log line
                #expect(!String(describing: got).contains("SYNTHETIC"), "\(name)")
            }
        }
    }

    @Test func theCallsMeanWhatTheContractSays() throws {
        for c in try list("calls.json", "me") {
            let name = c["name"] as? String ?? ""
            let e = try #require(c["expect"] as? [String: Any])
            let got = CareLink.me(code: c["code"] as? Int ?? 0, body: try Self.data(c["body"]))
            #expect(got.0.rawValue == e["outcome"] as? String, "\(name)")
            if got.0 == .ok {
                #expect(got.role?.rawValue == e["role"] as? String, "\(name)")
                #expect(got.username == e["username"] as? String, "\(name)")
                #expect(got.country == e["country"] as? String, "\(name)")
            }
        }
        for c in try list("calls.json", "patients") {
            let name = c["name"] as? String ?? ""
            let e = try #require(c["expect"] as? [String: Any])
            let answer = CareLink.patients(try Self.data(c["answer"]))
            guard let patients = answer, e["why"] as? String != "unreadable" else {
                #expect(answer == nil && e["why"] as? String == "unreadable", "\(name)")
                continue
            }
            let got = CareLink.pick(patients, saved: c["saved"] as? String)
            #expect(got.pick == e["pick"] as? String, "\(name)")
            #expect(got.why?.rawValue == e["why"] as? String, "\(name)")
            if let choices = e["choices"] as? [String] { #expect(got.choices == choices, "\(name)") }
        }
        for c in try list("calls.json", "body") {
            let role = try #require(CareLinkRole(rawValue: c["role"] as? String ?? ""))
            let got = CareLink.displayBody(
                role: role, username: c["username"] as? String ?? "", patient: c["patient"] as? String)
            #expect(got == c["expect"] as? [String: String], "\(c["name"] ?? "")")
        }
        for c in try list("calls.json", "display") {
            let name = c["name"] as? String ?? ""
            let e = try #require(c["expect"] as? [String: Any])
            let got = CareLink.call(
                code: c["code"] as? Int ?? 0, body: try Self.data(c["body"]),
                refreshed: c["refreshed"] as? Bool ?? false)
            #expect(got.rawValue == e["outcome"] as? String, "\(name)")
        }
    }

    @Test func displayAnswersAnchorAndKeepWhatTheContractSays() throws {
        let f = try file("display.json")
        #expect(f["trends"] as? [String: Double] == CareLink.trends)
        #expect(f["newSensor_s"] as? Int == CareLink.newSensor)
        for (k, v) in try #require(f["sensorStates"] as? [String: Any]) {
            #expect(CareLink.sensorStates[k] == .some((v as? String).flatMap(CareLinkSensorState.init)), "\(k)")
        }
        for c in try list("display.json", "cases") {
            let name = c["name"] as? String ?? ""
            let e = try #require(c["expect"] as? [String: Any])
            let prev = (c["previousSensor"] as? [String: Any]).map {
                CareLinkSensor(id: $0["id"] as? String ?? "", end: $0["end"] as? Int ?? 0)
            }
            let got = CareLink.display(
                c["payload"] as? [String: Any] ?? [:], previous: prev, clocks: Self.clocks(c["clocks"]))
            guard e["outcome"] as? String == "ok" else {
                #expect(got == nil, "\(name)")
                continue
            }
            let d = try #require(got, "\(name)")
            #expect(d.offset == e["offset_s"] as? Int, "\(name)")
            #expect(d.blank == e["blank"] as? Bool, "\(name)")
            #expect(d.lastUpload == e["lastUpload"] as? Int, "\(name)")
            let want = (e["readings"] as? [[Any]] ?? []).map { r in
                "\(r[0]) \(r[1]) \(Self.double(r[2]).map { "\($0)" } ?? "nil")"
            }
            let readings = d.readings.map {
                "\(Int($0.t.timeIntervalSince1970)) \($0.mgdl) \($0.sensorRate.map { "\($0)" } ?? "nil")"
            }
            #expect(readings == want, "\(name)")
            let wantT = (e["treatments"] as? [[String: Any]] ?? []).map { x in
                CareLinkTreatment(
                    id: x["id"] as? String ?? "", t: x["t"] as? Int ?? 0,
                    kind: x["kind"] as? String == "carbs" ? .carbs : .rapid,
                    amount: Self.double(x["units"]) ?? Self.double(x["grams"]) ?? 0,
                    programmed: Self.double(x["programmed"]))
            }
            #expect(d.treatments == wantT, "\(name)")
            let s = e["sensor"] as? [String: Any]
            #expect(d.sensor?.id == s?["id"] as? String, "\(name)")
            #expect(d.sensor?.end == s?["end"] as? Int, "\(name)")
            #expect(d.sensor?.state?.rawValue == s?["state"] as? String, "\(name)")
            #expect(d.sensorState?.rawValue == e["sensorState"] as? String, "\(name)")
            #expect(
                CareLinkPumpForms.canon(CareLinkPumpForms.pump(d.pump)) == CareLinkPumpForms.canon(e["pump"]),
                "\(name): pump")
            let rows: [String: Any?] = [
                "doses": d.doses.map { [$0.t, $0.units, $0.bolus] as [Any] },
                "boluses": d.boluses.map(CareLinkPumpForms.bolus),
                "suspends": d.suspends.map { [$0.t, $0.on] as [Any] },
                "maxBasal": d.maxBasal,
                "pumpCovers": d.pumpCovers.map { [$0.lowerBound, $0.upperBound] },
            ]
            for (k, v) in rows {
                #expect(CareLinkPumpForms.canon(v) == CareLinkPumpForms.canon(e[k]), "\(name): \(k)")
            }
        }
    }

    static func date(_ v: Any?) -> Date? { double(v).map { Date(timeIntervalSince1970: $0) } }

    static func clocks(_ v: Any?) -> CareLinkClocks {
        let o = v as? [String: Any] ?? [:]
        return CareLinkClocks(
            pins: (o["pins"] as? [String: Any] ?? [:]).compactMapValues { ($0 as? NSNumber)?.intValue },
            anchors: (o["anchors"] as? [[Any]] ?? []).map {
                CareLinkAnchor(offset: ($0[0] as? NSNumber)?.intValue ?? 0, last: ($0[1] as? NSNumber)?.intValue ?? 0)
            })
    }

    static func entry(_ e: [Any]) -> CareLinkTreatment {
        CareLinkTreatment(
            id: e[0] as? String ?? "", t: (e[1] as? NSNumber)?.intValue ?? 0,
            kind: e[2] as? String == "carbs" ? .carbs : .rapid, amount: double(e[3]) ?? 0, programmed: double(e[4]))
    }

    @Test func travelAndAClockSetByHandNeverMoveOrDoubleAReadingOrAPumpEntry() throws {
        for c in try list("clock.json", "cases") {
            let name = c["name"] as? String ?? ""
            var kept = Dictionary(
                uniqueKeysWithValues: (c["kept"] as? [[Any]] ?? []).map(Self.entry).map { ($0.id, $0) })
            var clocks = CareLinkClocks()
            var sensor: CareLinkSensor?
            for (i, step) in (c["steps"] as? [[String: Any]] ?? []).enumerated() {
                let at = "\(name), step \(i)"
                let e = try #require(step["expect"] as? [String: Any])
                let d = try #require(
                    CareLink.display(step["payload"] as? [String: Any] ?? [:], previous: sensor, clocks: clocks))
                let r = CareLink.reconcile(kept, d, keepFrom: d.lastUpload - 7 * 86_400)
                #expect(d.offset == e["offset_s"] as? Int, "\(at)")
                let want = (e["readings"] as? [[Any]] ?? []).map { "\($0[0]) \($0[1])" }
                #expect(d.readings.map { "\(Int($0.t.timeIntervalSince1970)) \($0.mgdl)" } == want, "\(at)")
                #expect(r.fresh.map(\.id).sorted() == e["fresh"] as? [String], "\(at)")
                #expect(r.gone == e["gone"] as? [String], "\(at)")
                let keptNow = r.kept.values.sorted {
                    ($0.t, $0.kind.rawValue, $0.id) < ($1.t, $1.kind.rawValue, $1.id)
                }
                #expect(keptNow == (e["kept"] as? [[Any]] ?? []).map(Self.entry), "\(at)")
                kept = r.kept
                clocks = d.clocks
                sensor = d.sensor ?? sensor
            }
        }
    }

    @Test func pollAsksWhenTheContractSays() throws {
        let poll = try file("poll.json")
        #expect(Self.double(poll["cadence_s"]) == CareLinkPoll.cadence)
        #expect(Self.double(poll["margin_s"]) == CareLinkPoll.margin)
        #expect(Self.double(poll["margin_up_s"]) == CareLinkPoll.marginUp)
        #expect(Self.double(poll["margin_max_s"]) == CareLinkPoll.marginMax)
        #expect(Self.double(poll["min_s"]) == CareLinkPoll.minimum)
        #expect(Self.double(poll["renewBefore_s"]) == CareLinkPoll.renewBefore)
        #expect((poll["backoff_s"] as? [NSNumber])?.map(\.doubleValue) == CareLinkPoll.backoff)
        #expect(Self.double(poll["rateLimited_min_s"]) == CareLinkPoll.rateLimitedMin)
        #expect(Self.double(poll["retired_s"]) == CareLinkPoll.retired)
        let h = try #require(poll["headers"] as? [String: String])
        #expect(h["appVersion"] == CareLink.appVersion)
        #expect(h["os"] == CareLink.os)
        #expect(h["discoverVersion"] == CareLink.discoverVersion)
        let outcomes: [String: SourceHealth.Outcome] = [
            "ok": .ok, "network": .network, "server": .server, "rateLimited": .rateLimited, "retired": .retired,
            "signedOut": .refused,
        ]
        for c in try #require(poll["cases"] as? [[String: Any]]) {
            let name = c["name"] as? String ?? ""
            let e = try #require(c["expect"] as? [String: Any])
            let got = CareLinkPoll.after(
                try #require(outcomes[c["outcome"] as? String ?? ""]), now: try #require(Self.date(c["now"])),
                newest: Self.date(c["newest"]), fresh: c["fresh"] as? Bool ?? false,
                margin: try #require(Self.double(c["margin"])), failures: c["failures"] as? Int ?? 0,
                retryAfter: Self.double(c["retryAfter"]))
            #expect(got.next == Self.date(e["next"]), "\(name)")
            #expect(got.margin == Self.double(e["margin"]), "\(name)")
        }
        for c in try #require(poll["renew"] as? [[String: Any]]) {
            let got = CareLinkPoll.renew(
                expiresAt: c["expiresAt"] as? Int ?? 0, now: try #require(Self.date(c["now"])))
            #expect(got == c["renew"] as? Bool, "\(c["name"] ?? "")")
        }
    }

    /// The Mac runs MiniMed's CareLink-only cases: CareLink speaks while it flows, else its state is the source's.
    @Test func theMacsMiniMedHealthIsCareLinks() throws {
        let data = try Data(contentsOf: Contracts.url("sources/minimed/health.json"))
        let f = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
        let cases = try #require(f["combine"] as? [[String: Any]]).filter { $0["notification"] is NSNull }
        #expect(cases.count >= 4)
        for c in cases {
            let name = c["name"] as? String ?? ""
            let careLink = (c["careLink"] as? String).map { try? #require(SourceHealth.State(rawValue: $0)) } ?? nil
            let got = CareLinkHealth.combine(careLink)
            #expect(got.path.rawValue == c["path"] as? String, "\(name)")
            #expect(got.state.rawValue == c["state"] as? String, "\(name)")
        }
    }
}

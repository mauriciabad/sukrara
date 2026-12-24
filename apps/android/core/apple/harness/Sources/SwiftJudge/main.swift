// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Footprint
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare

func run() throws {
    say("start")
    let p = try Pushed()
    say("fixture read")
    let now = Date(timeIntervalSince1970: TimeInterval(p.now))
    measured { tell in
        var state = FollowerState(
            follower: SecretKeyHex(p.secret)!, identity: p.identity, token: "t", code: "0000", pair: nil,
            me: Profile(name: "Probe", avatar: nil), wearer: nil, relays: [])
        state.status = .requested
        guard var session = try? FollowerSession(state: state, crypto: NostrSDKCrypto()) else {
            return expect(false, "no session")
        }
        for e in p.before {
            let verdict = session.receive(SignedEvent.decode(json: e)!, now: p.now).verdict.description
            expect(verdict.hasPrefix("accepted"), "saved state: \(verdict)")
        }
        if tell { say("keys and roster known") }
        let outcome = session.receive(SignedEvent.decode(json: p.live)!, now: p.now)
        expect(outcome.verdict.description == "accepted:live", "event: \(outcome.verdict)")
        var opened: WireReading?
        for case .readings(let all) in outcome.deltas { opened = all.last }
        guard let reading = opened else { return expect(false, "no reading") }
        expect(reading.sgv == 80, "the reading is \(reading.sgv)")
        if tell { say("event opened: 80") }
        var context = AlertContext()
        context.settings[.low].threshold = 90
        var engine = AlertEngine(context: context)
        let effects = engine.handle(
            .reading(
                GlucoseSample(
                    at: Date(timeIntervalSince1970: TimeInterval(reading.t)), mgdl: Double(reading.sgv), rate: reading.rate)),
            at: now)
        var rings: [String] = []
        for case .fire(let firing) in effects { rings.append(firing.kind.rawValue) }
        expect(rings == ["low"], "rings \(rings)")
        if tell { say("judged, rings: low") }
    }
}

try run()

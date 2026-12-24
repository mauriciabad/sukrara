// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Footprint
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare

say("start")
let p = try Pushed()
let now = Date(timeIntervalSince1970: TimeInterval(p.now))
var session = try FollowerSession(
    state: FollowerState(
        follower: SecretKeyHex(p.secret)!, identity: p.identity, token: "t", code: "0000", pair: nil,
        me: Profile(name: "Probe", avatar: nil), wearer: nil, relays: []),
    crypto: NostrSDKCrypto())
for e in p.before { _ = session.receive(SignedEvent.decode(json: e)!, now: p.now) }
say("key and roster known")

var value = 0
for delta in session.receive(SignedEvent.decode(json: p.live)!, now: p.now).deltas {
    if case .readings(let rs) = delta { value = rs.last!.sgv }
}
say("event opened: \(value)")
var engine = AlertEngine(context: AlertContext())
var effects = engine.handle(.reading(GlucoseSample(at: now, mgdl: Double(value))), at: now)
effects += engine.handle(.reading(GlucoseSample(at: now + 60, mgdl: 48, rate: -2)), at: now + 60)
for case .fire(let f) in effects { say("rings: \(f.kind)") }

for i in 2...Int(ProcessInfo.processInfo.environment["PROBE_ROUNDS"] ?? "500")! {
    let at = now + TimeInterval(i * 60)
    _ = SukraraShare.SignedEvent.decode(json: p.live).map { NostrSDKCrypto().verify($0) }
    _ = engine.handle(.reading(GlucoseSample(at: at, mgdl: Double(50 + i % 200), rate: 0.5)), at: at)
}
say("after many rounds")
Thread.sleep(forTimeInterval: 2)
say("settled")

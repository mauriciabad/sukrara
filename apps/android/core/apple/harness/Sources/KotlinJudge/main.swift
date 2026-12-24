// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Footprint
import Foundation
import NostrSDK
import SukraraKt

/// Kotlin's `OpeningCrypto` over NostrSDK.
final class Opening: NSObject, OpeningCrypto {
    func verify(eventJson: String) -> Bool { (try? Event.fromJson(json: eventJson).verify()) ?? false }

    func decrypt(secret: String, sender: String, payload: String) -> String? {
        try? nip44Decrypt(
            secretKey: SecretKey.parse(secretKey: secret), publicKey: PublicKey.parse(publicKey: sender), payload: payload)
    }

    func unwrap(secret: String, wrapJson: String) -> [String]? {
        guard let keys = try? Keys.parse(secretKey: secret), let event = try? Event.fromJson(json: wrapJson),
            let gift = try? UnwrappedGift.fromGiftWrap(signer: keys, giftWrap: event)
        else { return nil }
        let r = gift.rumor()
        return [gift.sender().toHex(), String(r.kind().asU16()), r.content(), String(r.createdAt().asSecs())]
    }
}

say("start")
let env = ProcessInfo.processInfo.environment
if let heap = env["PROBE_HEAP"].flatMap(Int64.init), heap > 0 { Memory.shared.small(heapBytes: heap) }
let p = try Pushed()
let judge = PushJudge(crypto: Opening(), followerSecret: p.secret, followerPublic: p.pub, identity: p.identity)
let now = Int64(p.now)
for e in p.before { precondition(judge.open(eventJson: e, now: now).hasPrefix("accepted")) }
say("key and roster known")
precondition(judge.open(eventJson: p.live, now: now) == "accepted:live")
say("event opened: \(judge.newest.value)")
var effects = try judge.judge(mgdl: 80, rate: nil, now: now)
effects += try judge.judge(mgdl: 48, rate: -2, now: now + 60)
for case let fire as AlertEffectFire in effects { say("rings: \(fire.firing.kind)") }

for i in 2...Int64(env["PROBE_ROUNDS"] ?? "500")! {
    _ = judge.open(eventJson: p.live, now: now)
    _ = try judge.judge(mgdl: Int32(50 + i % 200), rate: 0.5, now: now + i * 60)
}
say("after many rounds")
Thread.sleep(forTimeInterval: 2)
say("settled")
Memory.shared.collect()
say("after a collection")

// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Footprint
import Foundation
import KotlinRuntime
import KtAlerts
import NostrSDK
import SukraraExport

/// Kotlin's `OpeningCrypto` over NostrSDK, through Swift export.
final class Opening: KotlinBase, OpeningCrypto {
    func verify(eventJson: String) -> Bool { (try? Event.fromJson(json: eventJson).verify()) ?? false }

    func decrypt(secret: String, sender: String, payload: String) -> String? {
        try? nip44Decrypt(
            secretKey: NostrSDK.SecretKey.parse(secretKey: secret), publicKey: NostrSDK.PublicKey.parse(publicKey: sender), payload: payload)
    }

    func unwrap(secret: String, wrapJson: String) -> [String]? {
        guard let keys = try? Keys.parse(secretKey: secret), let event = try? Event.fromJson(json: wrapJson),
            let gift = try? UnwrappedGift.fromGiftWrap(signer: keys, giftWrap: event)
        else { return nil }
        let r = gift.rumor()
        return [gift.sender().toHex(), String(r.kind().asU16()), r.content(), String(r.createdAt().asSecs())]
    }

    func secretOf(nsec: String) -> String? { try? Keys.parse(secretKey: nsec).secretKey().toHex() }

    func publicOf(secret: String) -> String? { try? Keys.parse(secretKey: secret).publicKey().toHex() }
}

say("start")
let p = try Pushed()
let judge = PushJudge(crypto: Opening(), followerSecret: p.secret, followerPublic: p.pub, identity: p.identity)
let now = Int64(p.now)
for e in p.before { precondition(judge.open(eventJson: e, now: now).hasPrefix("accepted")) }
precondition(judge.open(eventJson: p.live, now: now) == "accepted:live")
say("event opened: \(judge.newest.value)")
var effects = try judge.judge(mgdl: 80, rate: nil, now: now)
effects += try judge.judge(mgdl: 48, rate: -2, now: now + 60)
for effect in effects {
    switch effect.sealedType() {
    case .fire(let e): say("rings: \(e.value.firing.kind)")
    case .show, .clear, .back, .mirror, .answered, .escalated, .schedule: break
    }
}
Thread.sleep(forTimeInterval: 2)
say("settled")

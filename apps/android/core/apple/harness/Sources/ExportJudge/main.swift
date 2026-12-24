// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Footprint
import Foundation
import KotlinRuntime
import KtAlerts
import NostrSDK
import SukraraExport

/// Kotlin's `OpeningCrypto` over NostrSDK. `broken`: an answer Kotlin doesn't expect.
final class Opening: KotlinBase, OpeningCrypto {
    let broken: Bool

    init(broken: Bool = false) {
        self.broken = broken
        super.init()
    }

    func verify(eventJson: String) -> Bool { (try? Event.fromJson(json: eventJson).verify()) ?? false }

    func decrypt(secret: String, sender: String, payload: String) -> String? {
        guard let key = try? NostrSDK.SecretKey.parse(secretKey: secret),
            let from = try? NostrSDK.PublicKey.parse(publicKey: sender)
        else { return nil }
        return try? nip44Decrypt(secretKey: key, publicKey: from, payload: payload)
    }

    func unwrap(secret: String, wrapJson: String) -> [String]? {
        if broken { return ["only one answer"] }
        guard let keys = try? Keys.parse(secretKey: secret), let event = try? Event.fromJson(json: wrapJson),
            let gift = try? UnwrappedGift.fromGiftWrap(signer: keys, giftWrap: event)
        else { return nil }
        let r = gift.rumor()
        return [gift.sender().toHex(), String(r.kind().asU16()), r.content(), String(r.createdAt().asSecs())]
    }

    func secretOf(nsec: String) -> String? { try? Keys.parse(secretKey: nsec).secretKey().toHex() }

    func publicOf(secret: String) -> String? { try? Keys.parse(secretKey: secret).publicKey().toHex() }
}

func run() throws {
    say("start")
    let p = try Pushed()
    let now = Int64(p.now)
    measured { tell in
        let judge = PushJudge(crypto: Opening(), followerSecret: p.secret, followerPublic: p.pub, identity: p.identity)
        for e in p.before { expect(judge.open(eventJson: e, now: now).hasPrefix("accepted"), "saved state") }
        expect(judge.open(eventJson: p.live, now: now) == "accepted:live", "event")
        var rings: [String] = []
        for effect in judge.judge(now: now) {
            switch effect.sealedType() {
            case .fire(let e): rings.append(e.value.firing.kind.wire)
            case .show, .clear, .back, .mirror, .answered, .escalated, .schedule: break
            }
        }
        expect(rings == ["low"], "rings \(rings)")
        if tell { say("judged, rings: low") }
    }
}

try run()

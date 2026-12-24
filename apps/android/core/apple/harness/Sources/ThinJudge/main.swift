// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Footprint
import Foundation
import NostrSDK

// The thin design: check the signature, decrypt with the key the app saved, read the JSON. No rules, no Kotlin.
func run() throws {
    say("start")
    let p = try Pushed()
    say("fixture read")
    measured { tell in
        guard let event = try? Event.fromJson(json: p.live), event.verify(),
            let key = try? NostrSDK.SecretKey.parse(secretKey: p.readKey),
            let from = try? NostrSDK.PublicKey.parse(publicKey: p.author),
            let plain = try? nip44Decrypt(secretKey: key, publicKey: from, payload: event.content()),
            let body = try? JSONSerialization.jsonObject(with: Data(plain.utf8)) as? [String: Any]
        else { return expect(false, "the event doesn't open") }
        expect(body["sgv"] as? Int == 80, "the reading is \(body["sgv"] ?? "missing")")
        if tell { say("event opened: 80") }
    }
}

try run()

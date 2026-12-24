// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Footprint
import Foundation
import NostrSDK
import SukraraKt

/// Kotlin's `OpeningCrypto` over NostrSDK. `broken`: an answer Kotlin doesn't expect.
final class Opening: NSObject, OpeningCrypto {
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

/// One exception, thrown or caught in one way: does the process live to ring something else?
func trouble(_ name: String, _ p: Pushed) {
    note("-- \(name)")
    switch name {
    case "entry":
        let judge = PushJudge(
            crypto: Opening(broken: true), followerSecret: p.secret, followerPublic: p.pub, identity: p.identity)
        let rings = judge.push(events: p.before + [p.live], now: Int64(p.now))
        note(rings == nil ? "one try around the entry caught it" : "WRONG: it judged all the same")
    case "caught": note(Trouble.shared.caught())
    case "declared":
        do { note(try Trouble.shared.declared()) } catch { note("Swift caught: \(error.localizedDescription)") }
    case "backgroundCaught": note(Trouble.shared.backgroundCaught())
    case "background": note(Trouble.shared.background())
    case "undeclared": note(Trouble.shared.undeclared())
    case "tooDeep": note(Trouble.shared.tooDeep())
    default: expect(false, "no case \(name)")
    }
    Thread.sleep(forTimeInterval: 1)
    note("STILL ALIVE: the push's own text can ring")
}

func run() throws {
    let env = ProcessInfo.processInfo.environment
    if let name = env["PROBE_CASE"] { return trouble(name, try Pushed()) }
    say("start")
    if let heap = env["PROBE_HEAP"].flatMap({ Int64($0) }), heap > 0 { Memory.shared.small(heapBytes: heap) }
    let p = try Pushed()
    say("fixture read")
    let now = Int64(p.now)
    measured { tell in
        let judge = PushJudge(crypto: Opening(), followerSecret: p.secret, followerPublic: p.pub, identity: p.identity)
        for e in p.before {
            let verdict = judge.open(eventJson: e, now: now)
            expect(verdict.hasPrefix("accepted"), "saved state: \(verdict)")
        }
        if tell { say("keys and roster known") }
        let verdict = judge.open(eventJson: p.live, now: now)
        expect(verdict == "accepted:live", "event: \(verdict)")
        expect(judge.newestMgdl() == 80, "the reading is \(judge.newestMgdl())")
        if tell { say("event opened: 80") }
        let rings = judge.rings(now: now)
        expect(rings == ["low"], "rings \(rings)")
        if tell { say("judged, rings: low") }
    }
    Memory.shared.collect()
    say("after a collection")
    note("framework: \(Bundle(for: PushJudge.self).bundlePath)")
}

try run()

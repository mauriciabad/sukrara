// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

@testable import SukraraShare

/// contracts/treatments/received.json: what is in the follower's log after each entry the wearer's phone sends (Android's
/// FollowerEngineTest the same, #324).
@Suite(.endsInTime) struct TreatmentsReceivedTests {
    let v = OgsVectors.shared

    @Test func whatAFollowerKeepsOfAnEntry() async throws {
        var state = FollowerState(
            follower: v.secret("W"), identity: v.pub("I"), token: "t", code: "0000", pair: nil,
            me: Profile(name: "Mac", avatar: nil), wearer: nil, relays: Wire.defaultRelays)
        state.status = .requested
        let secrets = InMemorySecretStore()
        secrets.write(try state.encoded(), account: KeychainStore.followerAccount)
        let h = RuntimeHarness(now: v.now, secrets: secrets)
        await h.runtime.start()
        await h.hub.inject(try FollowerRuntimeTests().keyDelivery(to: v.pub("W")))
        await h.hub.inject(v.event("roster-1-writer"))
        #expect(await eventually { await h.runtime.isFollowing })
        let cases = loadJSON("treatments/received.json")["cases"] as! [[String: Any]]
        #expect(cases.count > 10)
        for (i, c) in cases.enumerated() {
            let name = c["name"] as! String
            let id = "6f1c2b9a-0d3e-4c5f-8a7b-0123456789" + String(format: "%02x", i)
            var body = c["entry"] as! [String: Any]
            body["v"] = Wire.treatmentVersion
            body["id"] = id
            let kept = c["kept"] as? [String: Any]
            #expect(((try? TreatmentPayload.decode(JSONText.encode(body))) != nil) == (kept != nil), "\(name)")
            await h.hub.inject(try fromTheWearer(body, id: id, at: v.now + i))
            guard let kept else { continue }
            #expect(await eventually { (try? await h.stores.treatments.load().entries[id]) != nil }, "\(name)")
            guard let t = try await h.stores.treatments.load().entries[id]?.treatment else { continue }
            #expect(t.k.rawValue == kept["k"] as? String && t.a == (kept["a"] as? NSNumber)?.doubleValue, "\(name)")
            #expect(t.n == kept["n"] as? String && t.del == kept["del"] as? Bool, "\(name)")
            #expect(t.o.rawValue == kept["o"] as? String, "\(name)")
            #expect(t.st == kept["st"] as? String && t.sd == (kept["sd"] as? NSNumber)?.intValue, "\(name)")
        }
        #expect(
            try await h.stores.treatments.load().entries.count == cases.filter { $0["kept"] is [String: Any] }.count)
        await h.runtime.stop()
    }

    /// The event the wearer's phone (device D) sends for an entry, its body as it is in the contract.
    private func fromTheWearer(_ body: [String: Any], id: String, at: Int) throws -> SignedEvent {
        let crypto = NostrSDKCrypto()
        let group = try crypto.publicKey(of: v.secret("G1"))
        return try crypto.sign(
            kind: Wire.kindData,
            content: try crypto.nip44Encrypt(JSONText.encode(body), from: v.secret("D"), to: group),
            tags: [
                ["d", Wire.treatmentD(sid: v.sid, id: id)], ["c", Wire.treatmentsC(sid: v.sid)],
                ["gk", Wire.gk(groupPublicKey: group)], ["expiration", String(at + Wire.ttlTreatment)],
            ], createdAt: at, with: v.secret("D"))
    }
}

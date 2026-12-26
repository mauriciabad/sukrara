// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Testing

@testable import SukraraShare

/// A *Set changed* entry on the wire (contracts/treatments/SPEC.md §1 `site`, `st`, `sd`; treatment format 2).
@Suite(.endsInTime) struct TreatmentSiteTests {
    static let id = "6f1c2b9a-0d3e-4c5f-8a7b-0123456789ab"

    static func json(_ extra: String) -> String {
        "{\"v\":3,\"id\":\"\(id)\",\"k\":\"site\",\"a\":0,\"t\":1792075020,\"n\":\"\",\"u\":1792075200000,"
            + "\"del\":false,\"o\":\"phone\"\(extra)}"
    }

    @Test func aSiteEntryKeepsItsTypeAndLength() throws {
        let p = try TreatmentPayload.decode(Self.json(",\"st\":\"minimed-extended\",\"sd\":7"))
        #expect(p.kind == "site" && p.setType == "minimed-extended" && p.setDays == 7)
        let back = try TreatmentPayload.decode(JSONText.encode(p.wireObject()))
        #expect(back == p)
        // through the store's model and back to the wire
        let t = try #require(FollowerRuntime.treatment(p))
        #expect(t.k == .site && t.st == "minimed-extended" && t.sd == 7)
        #expect(FollowerRuntime.payload(t) == p)
        let stored = try JSONDecoder().decode(Treatment.self, from: JSONEncoder().encode(t))
        #expect(stored == t)
    }

    @Test func withoutTypeOrLength() throws {
        let p = try TreatmentPayload.decode(Self.json(""))
        #expect(p.setType == nil && p.setDays == nil)
        #expect(p.wireObject()["st"] == nil && p.wireObject()["sd"] == nil)
    }

    @Test func refusals() {
        for bad in [",\"sd\":0", ",\"sd\":31", ",\"st\":\"" + String(repeating: "x", count: 33) + "\"", ",\"st\":3"] {
            #expect(throws: PayloadError.self, "\(bad)") { try TreatmentPayload.decode(Self.json(bad)) }
        }
        // version 1 is no longer read
        #expect(throws: PayloadError.self) {
            try TreatmentPayload.decode(Self.json("").replacingOccurrences(of: "\"v\":3", with: "\"v\":2"))
        }
    }
}

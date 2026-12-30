// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraTesting
import Testing

@testable import PhoneModel

/// One's own pump goes to one's followers with the glucose; of nobody else's a word (#402).
struct PumpShareTests {
    private final class Sharer {
        private(set) var world: LiveWorld!
        private(set) var engine: HandSharing!
        let secrets = InMemorySecretStore()

        init() {
            world = LiveWorld(shares: { [unowned self] _ in
                (
                    { log, telling in
                        let made = HandSharing(log, telling)
                        self.engine = made
                        return made
                    }, secrets
                )
            })
        }
        var now: Int64 { Int64(world.clock.now.timeIntervalSince1970) }
    }

    private func pump(at t: Int64, site: Int64? = nil) -> PumpState {
        var pump = PumpState()
        pump.source = CareLinkPumpMap.info
        pump.status = PumpStatus(
            t: t, model: "minimed_780g", algorithm: .pump, iob: PumpIob(units: 2.4, counts: .bolus, t: t))
        pump.parts = site.map { [PumpPart(kind: .site, look: .set, start: $0, by: .pump)] } ?? []
        return pump
    }

    private struct Said: Decodable {
        var info: PumpSourceInfo
        var data: PumpUpdate
    }
    private func read(_ text: String?) throws -> Said {
        try JSONDecoder().decode(Said.self, from: Data(#require(text).utf8))
    }

    @Test func onesOwnPumpGoesOutWithOnesOwnSet() async throws {
        let it = Sharer()
        await it.world.start()
        await it.world.reading(110)
        #expect(it.engine.pumps.isEmpty, "without a pump nothing is said of one")
        _ = await it.world.logic.parts.pump.care.put(MySet(id: "minimed-extended", days: 7))
        let site = it.now - 86_400
        await it.world.tell(.pump(pump(at: it.now, site: site)))
        let last = try #require(it.engine.pumps.last)
        let said = try read(last.said)
        #expect(last.history == "me" && said.info == CareLinkPumpMap.info)
        #expect(said.data.status?.iob?.units == 2.4 && said.data.status?.model == "minimed_780g")
        // no follower's device has this person's list: the set goes with its name and days
        #expect(said.data.parts.map(\.type) == ["minimed-extended"] && said.data.parts.map(\.lifeDays) == [7])
        // the same again is nothing new, whatever else happens
        let count = it.engine.pumps.count
        await it.world.reading(111)
        await it.world.tell(.pump(pump(at: it.now, site: site)))
        #expect(it.engine.pumps.count == count)
        await it.world.tell(.pump(.none))
        #expect(it.engine.pumps.last?.said == nil && it.engine.pumps.count == count + 1)
    }

    @Test func somebodyElsesPumpNeverGoesOut() async {
        let it = Sharer()
        await it.world.start(SourceFacts(person: .theirs, kind: .nightscout), "ana")
        await it.world.reading(110)
        await it.world.tell(.pump(pump(at: it.now)))
        #expect(it.engine.pumps.isEmpty)
        // one's own comes, and Ana's is not taken along
        await it.world.tell([.source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)), .history("me")])
        await it.world.reading(100)
        #expect(it.engine.pumps.allSatisfy { $0.said == nil })
        await it.world.tell(.pump(pump(at: it.now)))
        #expect(it.engine.pumps.last?.said != nil && it.engine.pumps.last?.history == "me")
        // and back: from the choice on nothing of the pump leaves
        let count = it.engine.pumps.count
        await it.world.tell(.source(SourceFacts(person: .theirs, kind: .nightscout)))
        await it.world.tell(.pump(pump(at: it.now + 60)))
        await it.world.tell(.history("ana"))
        await it.world.tell(.pump(pump(at: it.now + 120)))
        #expect(it.engine.pumps.count == count)
    }

    /// Through another Sukrara of one's own it goes out from there.
    @Test func fromAnotherPhoneOfOnesOwnItGoesOutThere() async {
        let it = Sharer()
        await it.world.start(SourceFacts(person: .yours, kind: .sukrara), "me")
        await it.world.tell(.pump(pump(at: it.now)))
        #expect(it.engine.pumps.isEmpty)
    }
}

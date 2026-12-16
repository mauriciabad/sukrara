// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

/// `SourceKind`, `SourceSpec` and `ReadingRank` against contracts/sources (the cases Android's `SourcesContractTest`
/// passes too).
@Suite struct SourcesTests {
    func json(_ path: String) throws -> [String: Any] {
        let data = try Data(contentsOf: Contracts.url(path))
        return try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
    }

    @Test func everyMacSourceDeclaresWhatTheContractSays() throws {
        let sources = try #require(try json("sources/sources.json")["sources"] as? [[String: Any]])
        let mac = sources.filter { ($0["platforms"] as? [String] ?? []).contains("mac") }
        #expect(Set(mac.compactMap { $0["id"] as? String }) == Set(SourceKind.allCases.map(\.rawValue)))
        for s in mac {
            let kind = try #require(SourceKind(rawValue: s["id"] as? String ?? ""))
            #expect(s["firstHand"] as? Bool == kind.firstHand)
            let d = Self.onMac(s)
            #expect(d.offline == kind.offline, "\(kind)")
            #expect(d.group == kind.group.rawValue, "\(kind)")
            #expect(d.delay == kind.delaySeconds, "\(kind)")
            #expect(d.startEvery == kind.startEverySeconds, "\(kind)")
            #expect(d.backfill == kind.backfill, "\(kind)")
            #expect(d.readings == kind.readings, "\(kind)")
            #expect(s["life"] as? String == kind.life.rawValue)
            #expect((s["wear"] as? String) == kind.wear?.id)
        }
        #expect(try json("sources/sources.json")["persons"] as? [String] == Person.allCases.map(\.rawValue))
    }

    /// What a source declares on the Mac: its own fields, or for a source with `channels` (MiniMed) what the channels
    /// the Mac offers give (sources.json `_about`): offline = any, group = offline when offline else online, the
    /// smallest delay, backfill = any, the readings' union.
    static func onMac(_ s: [String: Any]) -> (
        offline: Bool?, group: String?, delay: Int?, backfill: Bool?, readings: Set<String>, startEvery: Int?
    ) {
        guard let channels = s["channels"] as? [[String: Any]] else {
            return (
                s["offline"] as? Bool, s["group"] as? String, s["delay_s"] as? Int, s["backfill"] as? Bool,
                Set(s["readings"] as? [String] ?? []), s["start_every_s"] as? Int
            )
        }
        let mac = channels.filter { ($0["platforms"] as? [String] ?? []).contains("mac") }
        let offline = mac.contains { $0["offline"] as? Bool == true }
        return (
            offline, offline ? "offline" : "online", mac.compactMap { $0["delay_s"] as? Int }.min(),
            mac.contains { $0["backfill"] as? Bool == true },
            Set(mac.flatMap { $0["readings"] as? [String] ?? [] }), mac.compactMap { $0["start_every_s"] as? Int }.min()
        )
    }

    /// The Mac doesn't ask whose glucose: each source (and *Settings from*) gets what `macKeying` says, and no Mac
    /// source owns anyone's glucose (it never uploads, shares or reminds).
    @Test func eachSourceGetsTheBehaviourTheMacKeyingSays() throws {
        let keying = try #require(try json("sources/sources.json")["macKeying"] as? [[String: Any]])
        for c in keying {
            let spec = try #require(SourceSpec(kind: SourceKind(rawValue: c["source"] as? String ?? "")))
            #expect(c["owner"] as? Bool == false)
            #expect(c["stream"] as? Bool == spec.stream)
            #expect(
                c["alertRole"] as? String
                    == spec.alertRole(mirrorsWearer: c["settingsFrom"] as? String == "wearer").rawValue)
        }
        #expect(Set(keying.compactMap { $0["source"] as? String }) == Set(SourceKind.allCases.map(\.rawValue)))
    }

    /// Whose pump (`PumpPerson`, sources.json `pumps`, `pumpKeying`, `relayed`; Android's PumpPersonContractTest).
    @Test func aPumpShowsOnlyWithItsOwnPersonsGlucose() throws {
        let doc = try json("sources/sources.json")
        for p in try #require(doc["pumps"] as? [[String: Any]]) {
            let id = try #require(p["id"] as? String)
            #expect(PumpPerson.of(id)?.rawValue == p["of"] as? String, "\(id)")
            #expect(PumpPerson.source(id)?.rawValue == p["source"] as? String, "\(id)")
        }
        #expect(PumpPerson.of("unknown") == nil)
        var run = 0
        for c in try #require(doc["pumpKeying"] as? [[String: Any]]) {
            let name = c["name"] as? String ?? ""
            let source = c["source"] as? String
            // Android's own sources (the sensor, Juggluco on the phone) don't exist here
            if let source, SourceKind(rawValue: source) == nil { continue }
            run += 1
            let glucose = source.flatMap(SourceKind.init(rawValue:)).map {
                PumpGlucose(
                    person: (c["person"] as? String).flatMap(Person.init(rawValue:)), source: $0,
                    site: c["site"] as? String)
            }
            for id in c["shows"] as? [String] ?? [] { #expect(PumpPerson.shows(id, glucose), "\(name): \(id)") }
            for id in c["hides"] as? [String] ?? [] { #expect(!PumpPerson.shows(id, glucose), "\(name): \(id)") }
        }
        #expect(run > 10)
        let relayed = try #require(doc["relayed"] as? [String: [String]])
        for id in relayed["takes"] ?? [] { #expect(PumpPerson.relayed(id), "\(id)") }
        for id in relayed["refuses"] ?? [] { #expect(!PumpPerson.relayed(id), "\(id)") }
    }

    @Test func everyReadingIdRanksAsTheContractSays() throws {
        let dedup = try json("sources/dedup.json")
        #expect(dedup["rank"] as? [String] == ReadingRank.Rank.allCases.map(\.name))
        for (id, rank) in try #require(dedup["readingRank"] as? [String: String]) {
            #expect(ReadingRank.of(id).name == rank, "\(id)")
        }
        #expect(dedup["window_s"] as? Double == ReadingRank.window)
        #expect(dedup["slot_s"] as? Double == ReadingRank.slot)
        #expect(dedup["slot_mgdl"] as? Int == ReadingRank.sameMgdl)
        #expect(Set(dedup["slotSources"] as? [String] ?? []) == ReadingRank.fiveMinutes)
        #expect(dedup["gap_s"] as? Double == ReadingRank.gap)
    }

    @Test func aMiniMedAnswerPlacedAnotherWayNeverDoublesTheStoredReadings() {
        let at = { Date(timeIntervalSince1970: 1_000_000 + $0) }
        let stored = [0.0, 300, 900].map { Reading(t: at($0), mgdl: 100) }
        let again = [60.0, 360, 660, 960, 1260].map { Reading(t: at($0), mgdl: 100) }
        // 660 fills the missed slot, 1260 is new; a re-send of a stored time passes (the store keeps one per time)
        #expect(ReadingRank.freshSlots(stored: stored, incoming: again).map(\.t) == [at(660), at(1260)])
        #expect(ReadingRank.freshSlots(stored: stored, incoming: [Reading(t: at(300), mgdl: 100)]).count == 1)
        #expect(ReadingRank.freshSlots(stored: [], incoming: again).count == 5)
        // another value is another reading, however near: the newest is never dropped
        #expect(ReadingRank.freshSlots(stored: stored, incoming: [Reading(t: at(1000), mgdl: 52)]).count == 1)
    }

    @Test func theRankRuleKeepsOneReadingPerMeasurement() throws {
        let cases = try #require(try json("sources/dedup.json")["cases"] as? [[String: Any]])
        func readings(_ any: Any?) -> [ReadingRank.Sourced] {
            (any as? [[Any]] ?? []).map {
                ReadingRank.Sourced(
                    t: Date(timeIntervalSince1970: ($0[0] as? Double) ?? 0), mgdl: $0[2] as? Int ?? 0,
                    source: $0[1] as? String ?? "")
            }
        }
        for c in cases {
            let kept = ReadingRank.merge(stored: readings(c["stored"]), incoming: readings(c["incoming"]))
            #expect(kept == readings(c["kept"]), "\(c["name"] ?? "")")
        }
    }

    @Test func anUnansweredMacReadsWhatItFollows() {
        let store = InMemorySettingsStore()
        #expect(SourceSpec.running(in: store, following: false) == nil)
        #expect(SourceSpec.running(in: store, following: true) == .sukrara)
        let juggluco = SourceSpec(kind: .lanJuggluco)
        juggluco.store(in: store)
        #expect(SourceSpec.stored(in: store) == juggluco)
        #expect(SourceSpec.running(in: store, following: true) == juggluco)
    }
}
